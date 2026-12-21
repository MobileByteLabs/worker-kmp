package io.github.mobilebytelabs.worker.sample.zeroanchor

import io.github.mobilebytelabs.worker.sample.zeroanchor.generated.WorkerKmpAuto

/**
 * The ENTIRE worker-app surface of this module. There is deliberately NO worker-app annotation
 * anywhere in this module's source — no @WorkerKmpApp, no @WorkerKmpAppContent, no @WorkerKmpWorker,
 * no @WorkerKmp. The workers this app registers (ModuleSyncWorker, ConstMultiParamWorker,
 * DraftDrainWorker) all self-annotate @WorkerKmp in their OWN module,
 * :samples:cmp-worker-sample-sync-module.
 *
 * That the import above RESOLVES — `...zeroanchor.generated.WorkerKmpAuto` is generated purely from
 * the v4.0.16 cross-module scan (plugin applied + >=1 @WorkerKmp on the compile classpath), with no
 * local annotation to anchor it — is the proof a consumer can drop its central manifest entirely.
 */
public fun installWorkers() {
    WorkerKmpAuto.install()
}
