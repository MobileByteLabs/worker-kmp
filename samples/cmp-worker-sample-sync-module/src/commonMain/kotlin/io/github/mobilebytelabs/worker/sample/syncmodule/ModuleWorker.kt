package io.github.mobilebytelabs.worker.sample.syncmodule

import io.github.mobilebytelabs.worker.CoroutineWorker
import io.github.mobilebytelabs.worker.WorkResult
import io.github.mobilebytelabs.worker.WorkerContext

/**
 * A CONSUMER-DEFINED worker annotation (v4.0.15). The app shell opts in with
 * `workerKmpApp { workerAnnotations.add("….syncmodule.ModuleWorker") }`, after which any class
 * carrying it self-registers exactly like the built-in `@WorkerKmp` — within-module (KSP) and
 * cross-module (Gradle scan). A `tags: Array<String>` property is honored for grouping.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.SOURCE)
annotation class ModuleWorker(val tags: Array<String> = [])

/** Registered only because the app added `ModuleWorker` to `workerAnnotations` — proves extensibility. */
@ModuleWorker(tags = ["sync"])
class CustomModuleWorker(context: WorkerContext) : CoroutineWorker(context) {
    override suspend fun doWork(): WorkResult = WorkResult.success()
}
