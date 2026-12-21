package io.github.mobilebytelabs.worker.sample.syncmodule

import io.github.mobilebytelabs.worker.CoroutineWorker
import io.github.mobilebytelabs.worker.WorkResult
import io.github.mobilebytelabs.worker.WorkerContext
import io.github.mobilebytelabs.worker.app.WorkerKmp

/**
 * Lives in its OWN module (not the app shell that runs the worker-app KSP). With v4.0.15
 * cross-module aggregation it self-registers — tagged "sync" — into the single WorkerRegistry via
 * nothing but this `@WorkerKmp` annotation. No entry anywhere in the aggregation module.
 */
@WorkerKmp(tags = ["sync"])
class ModuleSyncWorker(context: WorkerContext) : CoroutineWorker(context) {
    override suspend fun doWork(): WorkResult = WorkResult.success()
}
