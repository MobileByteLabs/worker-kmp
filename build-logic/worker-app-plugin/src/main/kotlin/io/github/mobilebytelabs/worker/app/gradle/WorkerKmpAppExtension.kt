package io.github.mobilebytelabs.worker.app.gradle

import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty

/**
 * Consumer-facing DSL block:
 *
 * ```kotlin
 * workerKmpApp {
 *     androidGenerator = true   // default — set false to skip Android codegen
 *     desktopGenerator = true
 *     iosGenerator = true
 *     webGenerator = true
 *     xcodegenPath = "xcodegen"   // override if not on PATH
 *     wasmJsBundleName = "myAppBundle"   // optional — defaults to project.name
 *
 *     // Expand the worker annotations the codegen recognizes (v4.0.15). The built-in
 *     // io.github.mobilebytelabs.worker.app.WorkerKmp is always included; add your own
 *     // class-level annotation(s) and any class carrying one self-registers — within its
 *     // module (KSP) AND cross-module (Gradle aggregation) — exactly like @WorkerKmp.
 *     // A custom annotation with a `tags: Array<String>` property has its tags honored.
 *     workerAnnotations.add("com.myapp.worker.MyAppWorker")
 * }
 * ```
 */
public abstract class WorkerKmpAppExtension {
    public abstract val androidGenerator: Property<Boolean>
    public abstract val desktopGenerator: Property<Boolean>
    public abstract val iosGenerator: Property<Boolean>
    public abstract val webGenerator: Property<Boolean>
    public abstract val xcodegenPath: Property<String>
    public abstract val wasmJsBundleName: Property<String>
    public abstract val androidExtraManifestEntries: ListProperty<String>

    /**
     * Fully-qualified names of the class-level annotations the worker codegen treats as
     * worker-registration triggers. The built-in `@WorkerKmp` FQN is added as a convention by the
     * plugin; a consumer adds their own here to expand the set (v4.0.15). Honored by BOTH the
     * within-module KSP processor and the cross-module Gradle aggregator.
     */
    public abstract val workerAnnotations: SetProperty<String>

    /**
     * Optional override for the package of the generated registration-only `WorkerKmpAuto` shim in
     * the v4.0.16 zero-local-anchor path — i.e. when this module applies the plugin with NO
     * worker-app annotation in its own source (KSP emits no model) yet depends on cross-module
     * `@WorkerKmp` workers. When unset, the plugin resolves it from the longest common package
     * prefix of this module's own `commonMain` sources (so `WorkerKmpAuto` stays at
     * `<module-package>.generated.WorkerKmpAuto`). Set this only when the module's `commonMain`
     * has no readable package (e.g. an otherwise-empty app-shell) and the heuristic can't resolve.
     * Ignored whenever a KSP model exists (Shape 1 `@WorkerKmpApp` / Shape 2 `@WorkerKmpWorker`).
     */
    public abstract val registrationPackage: Property<String>
}
