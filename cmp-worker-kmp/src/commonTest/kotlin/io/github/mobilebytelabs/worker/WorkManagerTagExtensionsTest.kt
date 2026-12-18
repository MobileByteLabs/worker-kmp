package io.github.mobilebytelabs.worker

import io.github.mobilebytelabs.worker.registry.workerRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Covers the v4.0.13 tag-group WorkManager extensions (`enqueueAllByTag` / `isAnyWorkActiveByTag`). */
class WorkManagerTagExtensionsTest {

    private fun registryWithTags() = workerRegistry {
        registerTags("AlphaSyncWorker", setOf("sync"))
        registerTags("BetaSyncWorker", setOf("sync", "net"))
        registerTags("ReportWorker", setOf("report"))
    }

    @Test
    fun `enqueueAllByTag enqueues every worker carrying the tag, sorted and tagged`() = runTest {
        val wm = TestWorkManager()

        val enqueued = wm.enqueueAllByTag("sync", registryWithTags())

        // Only the two "sync" workers, in deterministic (sorted) order; ReportWorker excluded.
        assertEquals(listOf("AlphaSyncWorker", "BetaSyncWorker"), enqueued)
        assertEquals(listOf("AlphaSyncWorker", "BetaSyncWorker"), wm.enqueuedRequests.map { it.workerClass })

        // Each enqueued request carries the group tag; BetaSyncWorker also carries its other
        // intrinsic tag so it stays observable under both.
        val beta = wm.enqueuedRequests.first { it.workerClass == "BetaSyncWorker" }
        assertTrue("sync" in beta.tags)
        assertTrue("net" in beta.tags)
    }

    @Test
    fun `enqueueAllByTag with no matching worker enqueues nothing`() = runTest {
        val wm = TestWorkManager()
        val enqueued = wm.enqueueAllByTag("absent", registryWithTags())
        assertTrue(enqueued.isEmpty())
        assertTrue(wm.enqueuedRequests.isEmpty())
    }

    @Test
    fun `isAnyWorkActiveByTag is true while tagged work is active, false once all terminal`() = runTest {
        val wm = TestWorkManager()
        wm.enqueueAllByTag("sync", registryWithTags())

        assertTrue(wm.isAnyWorkActiveByTag("sync").first())

        // Drive both "sync" workers to a terminal state → nothing active remains.
        wm.enqueuedRequests.forEach { wm.simulateSuccess(it.id) }
        assertFalse(wm.isAnyWorkActiveByTag("sync").first())
    }
}
