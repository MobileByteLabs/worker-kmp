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

import kotlin.reflect.KClass

/**
 * Registers a single worker **with intrinsic tags across module boundaries** (v4.0.14).
 *
 * `@WorkerKmp(tags = [...])` self-registration is WITHIN-MODULE — the worker-app KSP only sees
 * the annotation on classes in the module it runs in. [WorkerKmpWorkers] is the cross-module
 * path (its `workers: Array<KClass<*>>` resolves worker classes that live in *other* modules the
 * annotation site depends on), but it carries no tags. `@WorkerKmpWorker` closes that gap: placed
 * at the aggregation site (the module that depends on every worker-owning module — the same place
 * `@WorkerKmpWorkers` goes), it names ONE worker by [KClass] AND its [tags], so a centrally-listed
 * cross-module worker lands in the generated `WorkerRegistry` **with its tags** — and therefore
 * participates in `WorkManager.enqueueAllByTag(tag, registry)` / `isAnyWorkActiveByTag(tag)`.
 *
 * `@Repeatable` — apply once per worker at the site:
 * ```kotlin
 * // cmp-shared (depends on core/sync + core-base/sync)
 * @WorkerKmpWorker(DataSyncWorker::class, tags = ["sync"])       // core/sync
 * @WorkerKmpWorker(NotificationWorker::class, tags = ["sync"])   // core-base/sync
 * fun workerManifest() = Unit
 * ```
 *
 * The referenced [worker] obeys the same contract the KSP enforces for `@WorkerKmpWorkers`
 * entries (public, extends `CoroutineWorker`, `WorkerContext`-first primary ctor; remaining
 * non-default params Koin-injected). Additive and de-duplicated: a worker named here AND via
 * `@WorkerKmp` / `@WorkerKmpWorkers` is registered once, with the **union** of all its tags.
 * Co-annotate the worker class with [WorkerForPlatforms] to restrict its platforms as usual.
 *
 * Added in v4.0.14.
 *
 * @property worker the `CoroutineWorker` subclass to register (may live in any module the
 *   annotation site depends on).
 * @property tags intrinsic grouping tags attached to the worker in the registry (default none).
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION, AnnotationTarget.FILE)
@Retention(AnnotationRetention.SOURCE)
@Repeatable
public annotation class WorkerKmpWorker(val worker: KClass<*>, val tags: Array<String> = [])
