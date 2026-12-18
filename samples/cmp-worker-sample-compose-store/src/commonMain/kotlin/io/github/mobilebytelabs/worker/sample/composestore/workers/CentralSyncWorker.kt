package io.github.mobilebytelabs.worker.sample.composestore.workers

import io.github.mobilebytelabs.worker.CoroutineWorker
import io.github.mobilebytelabs.worker.WorkResult
import io.github.mobilebytelabs.worker.WorkerContext

/**
 * Demonstrates **cross-module tagged registration** (v4.0.14). This worker carries NO
 * `@WorkerKmp` annotation — it is registered (with its "sync" tag) exclusively by a central
 * `@WorkerKmpWorker(CentralSyncWorker::class, tags = ["sync"])` entry at the aggregation site
 * (see [sampleKoinModules]). In a real multi-module app the worker would live in a different
 * module from the KSP site; the registration mechanism is identical (the `KClass` resolves
 * across module boundaries exactly as `@WorkerKmpWorkers` does).
 *
 * Because it lands in the registry tagged "sync", it participates in
 * `WorkManager.enqueueAllByTag("sync", registry)` / `isAnyWorkActiveByTag("sync")`.
 */
class CentralSyncWorker(context: WorkerContext) : CoroutineWorker(context) {
    override suspend fun doWork(): WorkResult = WorkResult.success()
}
