package io.github.mobilebytelabs.worker

import io.github.mobilebytelabs.worker.registry.WorkerRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/*
 * Tag-group operations over the registered workers (v4.0.13). Pair with the class-level
 * `@WorkerKmp(tags = [...])` annotation: a caller can observe and bulk-schedule a whole group of
 * workers by tag without naming any concrete worker class (e.g. a global "is anything syncing" /
 * "refresh all syncs" affordance over N `@WorkerKmp(tags = ["sync"])` workers).
 */

/**
 * Emits `true` while at least one work unit tagged [tag] is [WorkInfo.State.ENQUEUED],
 * [WorkInfo.State.RUNNING] or [WorkInfo.State.BLOCKED]; `false` otherwise. A convenience over
 * [WorkManager.getWorkInfosByTag] for "is anything in group T active" indicators.
 *
 * Added in v4.0.13.
 */
public fun WorkManager.isAnyWorkActiveByTag(tag: String): Flow<Boolean> =
    getWorkInfosByTag(tag).map { infos -> infos.any { it.state.isActiveState() } }

private fun WorkInfo.State.isActiveState(): Boolean =
    this == WorkInfo.State.ENQUEUED || this == WorkInfo.State.RUNNING || this == WorkInfo.State.BLOCKED

/**
 * Enqueues EVERY worker registered (via `@WorkerKmp` or `@WorkerKmpWorkers`) whose intrinsic tag
 * set contains [tag] as unique one-time work — each under its own unique name (the worker's
 * registered class-name) — in a single call, without the caller naming any concrete worker class.
 * Each enqueued request carries [tag] plus the worker's other intrinsic tags, so the scheduled work
 * is observable via [isAnyWorkActiveByTag] / [WorkManager.getWorkInfosByTag].
 *
 * [registry] is the same [WorkerRegistry] that `workKoinModule(...)` loads into Koin — inject it
 * (`get()` / `koinInject()`) and pass it here. Workers are enqueued in a deterministic order
 * (class-name sorted).
 *
 * @param existingWorkPolicy conflict policy applied per worker (default [ExistingWorkPolicy.KEEP]
 *   — don't disturb a sync already in flight).
 * @param configure optional extra configuration applied to each request (constraints, input data…).
 * @return the registered class-names that were enqueued (empty when none carries [tag]).
 *
 * Added in v4.0.13.
 */
public suspend fun WorkManager.enqueueAllByTag(
    tag: String,
    registry: WorkerRegistry,
    existingWorkPolicy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP,
    configure: OneTimeWorkRequestBuilder<CoroutineWorker>.() -> Unit = {},
): List<String> {
    val classNames = registry.classNamesWithTag(tag).sorted()
    for (className in classNames) {
        val request = OneTimeWorkRequestBuilder<CoroutineWorker>(className)
            .apply {
                addTag(tag)
                registry.tagsFor(className).forEach { addTag(it) }
                configure()
            }
            .build()
        enqueueUniqueWork(uniqueWorkName = className, existingWorkPolicy, request)
    }
    return classNames
}
