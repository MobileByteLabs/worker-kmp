package io.github.mobilebytelabs.worker.registry

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Covers the v4.0.13 intrinsic-tag registry surface backing `@WorkerKmp(tags = [...])`. */
class WorkerRegistryTagsTest {

    @Test
    fun `registerTags records tags and classNamesWithTag queries them`() {
        val registry = workerRegistry {
            registerTags("AlphaWorker", setOf("sync"))
            registerTags("BetaWorker", setOf("sync", "net"))
            registerTags("ReportWorker", setOf("net"))
        }

        assertEquals(setOf("sync"), registry.tagsFor("AlphaWorker"))
        assertEquals(setOf("sync", "net"), registry.tagsFor("BetaWorker"))
        assertEquals(setOf("AlphaWorker", "BetaWorker"), registry.classNamesWithTag("sync"))
        assertEquals(setOf("BetaWorker", "ReportWorker"), registry.classNamesWithTag("net"))
    }

    @Test
    fun `unknown class-name and absent tag return empty`() {
        val registry = workerRegistry { registerTags("AlphaWorker", setOf("sync")) }
        assertTrue(registry.tagsFor("Nope").isEmpty())
        assertTrue(registry.classNamesWithTag("absent").isEmpty())
    }

    @Test
    fun `registering an empty tag set is a no-op`() {
        val registry = workerRegistry { registerTags("AlphaWorker", emptySet()) }
        assertTrue(registry.tagsFor("AlphaWorker").isEmpty())
        assertTrue(registry.classNamesWithTag("sync").isEmpty())
    }

    @Test
    fun `registerTags after lock throws`() {
        val registry = workerRegistry { }
        registry.lock()
        assertFailsWith<WorkerRegistryAlreadyLoadedException> {
            registry.registerTags("AlphaWorker", setOf("sync"))
        }
    }
}
