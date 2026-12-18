package io.github.mobilebytelabs.worker.sample.composestore.workers

import io.github.mobilebytelabs.worker.CoroutineWorker
import io.github.mobilebytelabs.worker.WorkResult
import io.github.mobilebytelabs.worker.WorkerContext
import io.github.mobilebytelabs.worker.app.WorkerKmp

/**
 * Demonstrates **class-level self-registration** (v4.0.13): annotating the worker with
 * [WorkerKmp] is the ONLY wiring needed — the worker-app KSP processor discovers it and adds
 * it to the generated `WorkerRegistry`. There is no entry for it in [AppModule.workers]'s
 * `workerRegistry { }` block and no `@WorkerKmpWorkers` list — contrast with
 * [ArticleSyncWorker], which is registered by hand because its Store5 generic dependency needs
 * a Koin `@Named` qualifier.
 *
 * A self-registered worker still follows the standard contract: `public`, extends
 * [CoroutineWorker], and its primary constructor takes [WorkerContext] first (here it is the
 * only parameter, so there is nothing for Koin to inject).
 */
@WorkerKmp(tags = ["heartbeat"])
class HeartbeatWorker(context: WorkerContext) : CoroutineWorker(context) {
    override suspend fun doWork(): WorkResult = WorkResult.success()
}
