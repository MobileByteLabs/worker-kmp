/*
 * Copyright 2026 MobileByteLabs
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 */
package io.github.mobilebytelabs.worker.app

/**
 * Marks a [io.github.mobilebytelabs.worker.CoroutineWorker] subclass for **automatic factory
 * registration**. The worker-app KSP processor discovers every `@WorkerKmp`-annotated class in
 * the consumer module's compilation and adds it to the generated `WorkerRegistry` — so there is
 * **no central `@WorkerKmpWorkers` list to maintain by hand** as workers multiply. A fork adds a
 * worker by writing the annotated class only; nothing else needs editing.
 *
 * The annotated class MUST (same contract the KSP already enforces for `@WorkerKmpWorkers`
 * entries):
 *  - be `public` (the generated init references it from another file),
 *  - extend `io.github.mobilebytelabs.worker.CoroutineWorker`,
 *  - have a primary constructor whose **first** parameter is
 *    `io.github.mobilebytelabs.worker.WorkerContext`. Remaining non-default-valued parameters are
 *    Koin-injected in the generated registration (`getKoin().get()`); default-valued parameters
 *    are left to their defaults.
 *
 * Additive and back-compatible with [WorkerKmpWorkers]: both mechanisms may be used in the same
 * module, and a class registered by **both** is de-duplicated (registered once). Optionally
 * co-annotate the class with [WorkerForPlatforms] to restrict which platforms it registers on
 * (same semantics as when the class is listed in `@WorkerKmpWorkers`).
 *
 * [tags] declares intrinsic grouping tags for the worker. They are recorded in the generated
 * `WorkerRegistry` (`registry.tagsFor(className)` / `registry.classNamesWithTag(tag)`) and are
 * applied to work enqueued through the registry-aware helpers — notably
 * `WorkManager.enqueueAllByTag(tag, registry)`, which enqueues every registered worker carrying
 * that tag as unique work in one call. Pair with `WorkManager.isAnyWorkActiveByTag(tag)` for an
 * "is anything in group T running" `Flow<Boolean>`. This lets a caller group / observe / bulk-run
 * N workers by tag without naming any concrete worker class.
 *
 * ```kotlin
 * @WorkerKmp(tags = ["sync"])
 * class DataSyncWorker(
 *     context: WorkerContext,
 *     private val api: ApiClient,
 * ) : CoroutineWorker(context) { /* … */ }
 * ```
 *
 * Added in v4.0.13.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.SOURCE)
public annotation class WorkerKmp(val tags: Array<String> = [])
