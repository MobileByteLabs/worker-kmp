import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/*
 * v4.0.16 ZERO-LOCAL-ANCHOR end-to-end sample (CSS-42).
 *
 * This app-shell module APPLIES the worker-app plugin but declares ZERO worker-app annotations in
 * its OWN source — no @WorkerKmpApp, no @WorkerKmpAppContent, no @WorkerKmpWorker, no @WorkerKmp.
 * Every worker lives CROSS-MODULE as @WorkerKmp in :samples:cmp-worker-sample-sync-module.
 *
 * It exists to prove the v4.0.16 fallback: when KSP emits no codegen-model.json (no local
 * annotation) BUT the Gradle cross-module scan finds >=1 @WorkerKmp worker on the compile
 * classpath, the plugin SYNTHESIZES a registration-only model (appGeneration=false) so
 * WorkerKmpAuto + the per-platform Generated_WorkerKmpInit still generate — NO launcher codegen.
 * The shim package is resolved from this module's own commonMain prefix, so WorkerKmpAuto lands at
 * io.github.mobilebytelabs.worker.sample.zeroanchor.generated.WorkerKmpAuto and ZeroAnchorInstall.kt
 * can call WorkerKmpAuto.install() with no import change. That this module COMPILES is the proof a
 * consumer can delete its central @WorkerKmpWorker manifest entirely.
 *
 * Deliberately NOT a Compose app and NO @WorkerKmpApp — registration-only, so it needs neither the
 * Compose plugins nor the generated launchers. Fine-grained per-platform factory deps only.
 */
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    id("io.github.mobilebytelabs.worker-app")
}

group = "io.github.mobilebytelabs"
version = providers.gradleProperty("worker.version").get()

kotlin {
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_11) }
    }
    iosArm64()
    iosSimulatorArm64()

    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        browser {}
    }

    compilerOptions {
        optIn.add("io.github.mobilebytelabs.worker.ExperimentalWorkerApi")
    }

    sourceSets {
        commonMain {
            dependencies {
                // Core worker API (WorkerContext, WorkResult, registry, config) + Koin host — the
                // generated Generated_WorkerKmpInit + WorkerKmpAuto reference these.
                implementation(project(":cmp-worker-kmp"))
                implementation(project(":cmp-worker-koin"))
                // The worker-OWNING module. Its @WorkerKmp workers aggregate cross-module into this
                // app's single WorkerRegistry — with ZERO worker-app annotation in THIS module.
                implementation(project(":samples:cmp-worker-sample-sync-module"))
                implementation(libs.koin.core)
                implementation(libs.kotlinx.coroutines.core)
            }
        }
        // Each platform's generated init dispatches to that platform's WorkManagerFactory.
        jvmMain {
            dependencies { implementation(project(":cmp-worker-desktop")) }
        }
        iosMain {
            dependencies { implementation(project(":cmp-worker-ios")) }
        }
        wasmJsMain {
            dependencies { implementation(project(":cmp-worker-web")) }
        }
    }
}
