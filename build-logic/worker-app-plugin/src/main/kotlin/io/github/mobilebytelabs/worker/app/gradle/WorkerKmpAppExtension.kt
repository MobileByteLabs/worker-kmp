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
}
