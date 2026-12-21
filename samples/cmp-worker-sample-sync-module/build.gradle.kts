import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/*
 * A separate worker-owning module (v4.0.15 cross-module aggregation demo). It does NOT apply the
 * worker-app plugin — the aggregation module (cmp-worker-sample-compose-store) scans this module's
 * commonMain for @WorkerKmp / consumer-custom worker annotations and aggregates them into the single
 * WorkerRegistry with zero central edit. Targets match the aggregation module so the dependency
 * resolves on every platform.
 */
plugins {
    alias(libs.plugins.kotlin.multiplatform)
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

    sourceSets {
        commonMain {
            dependencies {
                api(project(":cmp-worker-kmp"))
                implementation(project(":cmp-worker-app-annotations"))
                implementation(libs.kotlinx.coroutines.core)
            }
        }
    }
}
