package io.github.mobilebytelabs.worker.sample.syncmodule

import io.github.mobilebytelabs.worker.CoroutineWorker
import io.github.mobilebytelabs.worker.WorkResult
import io.github.mobilebytelabs.worker.WorkerContext
import io.github.mobilebytelabs.worker.app.WorkerKmp

/**
 * Tag source-of-truth (v4.0.15 cross-module const-tag demo). Mirrors a real app's `WorkerTags`:
 * tags are COMPILE-TIME CONSTANTS, not string literals. The cross-module scanner resolves these from
 * the scanned dependency-closure commonMain exactly as the within-module KSP resolves them via the
 * compile classpath — so a const-tagged worker lands in the SAME tag group either way.
 */
const val SYNC_TAG: String = "sync"

object WorkerTags {
    const val DRAFT_TAG: String = "draft"
}

/** Stand-in Koin-injected dependencies — proves MULTIPLE ctor params autowire on the cross-module path. */
interface CurrencyRepository

interface MacroIndicatorsRepository

/**
 * Cross-module worker with a SIMPLE const tag AND multiple Koin-autowired constructor params beyond
 * WorkerContext. The generated init must (1) resolve `SYNC_TAG` → "sync" and (2) emit one Koin `get()`
 * per injected param.
 */
@WorkerKmp(tags = [SYNC_TAG])
class ConstMultiParamWorker(
    context: WorkerContext,
    // demo:begin  (v4.0.17 regression guard, CSS-43: a white-label strip marker interleaved in the
    // ctor param list — the cross-module scanner must read `currencyRepository`, NOT `demo` from
    // this `demo:begin` comment. If the scanner regressed, the generated init would emit a bogus
    // duplicate `demo = getKoin().get()` key here and this sample would FAIL to compile.)
    private val currencyRepository: CurrencyRepository,
    private val macroIndicatorsRepository: MacroIndicatorsRepository,
    // demo:end
) : CoroutineWorker(context) {
    override suspend fun doWork(): WorkResult {
        // Touch the injected deps so they are not unused.
        check(currencyRepository is CurrencyRepository && macroIndicatorsRepository is MacroIndicatorsRepository)
        return WorkResult.success()
    }
}

/** Cross-module worker mixing a QUALIFIED const tag (`WorkerTags.DRAFT_TAG`) with string literals. */
@WorkerKmp(tags = [WorkerTags.DRAFT_TAG, "every:15m", "net:connected"])
class DraftDrainWorker(context: WorkerContext) : CoroutineWorker(context) {
    override suspend fun doWork(): WorkResult = WorkResult.success()
}
