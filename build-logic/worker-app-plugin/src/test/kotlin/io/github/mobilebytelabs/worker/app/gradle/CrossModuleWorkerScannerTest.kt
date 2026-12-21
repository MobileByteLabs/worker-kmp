package io.github.mobilebytelabs.worker.app.gradle

import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Unit tests for the v4.0.15 cross-module worker scan + consumer-configurable annotation set.
 * Hermetic: writes fixture `.kt` source into a temp dir and asserts the extracted [WorkerDef]s.
 */
class CrossModuleWorkerScannerTest {

    private val tmp = Files.createTempDirectory("worker-scan").toFile()

    @AfterTest
    fun cleanup() {
        tmp.deleteRecursively()
    }

    private fun write(rel: String, content: String) {
        val f = tmp.resolve(rel)
        f.parentFile.mkdirs()
        f.writeText(content.trimIndent() + "\n")
    }

    @Test
    fun `scans built-in WorkerKmp with tags + koin deps, ignores WorkerKmpWorker site`() {
        write(
            "pkg/Workers.kt",
            """
            package com.example.sync

            import io.github.mobilebytelabs.worker.CoroutineWorker
            import io.github.mobilebytelabs.worker.WorkerContext
            import io.github.mobilebytelabs.worker.app.WorkerKmp
            import io.github.mobilebytelabs.worker.app.WorkerKmpWorker

            @WorkerKmp(tags = ["sync", "net"])
            class DataSyncWorker(
                context: WorkerContext,
                private val api: ApiClient,
                @Named("db") private val repo: Repo,
                private val retries: Int = 3,
            ) : CoroutineWorker(context)

            // A @WorkerKmpWorker site must NOT be mistaken for a @WorkerKmp class (word boundary).
            @WorkerKmpWorker(DataSyncWorker::class, tags = ["sync"])
            fun manifest() = Unit
            """,
        )

        val defs = CrossModuleWorkerScanner.scan(listOf(tmp), setOf("WorkerKmp"))

        assertEquals(1, defs.size, "only the @WorkerKmp class, not the @WorkerKmpWorker function")
        val def = defs.single()
        assertEquals("com.example.sync.DataSyncWorker", def.fqn)
        assertEquals(listOf("sync", "net"), def.tags)
        // WorkerContext (first) + the default-valued `retries` are skipped; api + repo remain.
        assertEquals(listOf("api", "repo"), def.koinDeps.map { it.paramName })
        assertEquals("db", def.koinDeps.first { it.paramName == "repo" }.namedQualifier)
    }

    @Test
    fun `custom consumer annotation is recognized when added to the set`() {
        write(
            "pkg/Custom.kt",
            """
            package com.example.custom

            import io.github.mobilebytelabs.worker.CoroutineWorker
            import io.github.mobilebytelabs.worker.WorkerContext
            import com.example.custom.DemoWorker

            @DemoWorker(tags = ["demo"])
            class DemoSyncWorker(context: WorkerContext) : CoroutineWorker(context)
            """,
        )

        // Default set (WorkerKmp only) → nothing.
        assertTrue(CrossModuleWorkerScanner.scan(listOf(tmp), setOf("WorkerKmp")).isEmpty())

        // Consumer expands the set with their own annotation → DemoSyncWorker aggregates with tags.
        val defs = CrossModuleWorkerScanner.scan(listOf(tmp), setOf("WorkerKmp", "DemoWorker"))
        assertEquals(1, defs.size)
        assertEquals("com.example.custom.DemoSyncWorker", defs.single().fqn)
        assertEquals(listOf("demo"), defs.single().tags)
        assertTrue(defs.single().koinDeps.isEmpty())
    }

    @Test
    fun `no tags + no deps worker scans clean`() {
        write(
            "pkg/Plain.kt",
            """
            package com.example.plain

            import io.github.mobilebytelabs.worker.CoroutineWorker
            import io.github.mobilebytelabs.worker.WorkerContext
            import io.github.mobilebytelabs.worker.app.WorkerKmp

            @WorkerKmp
            class HeartbeatWorker(context: WorkerContext) : CoroutineWorker(context)
            """,
        )
        val def = CrossModuleWorkerScanner.scan(listOf(tmp), setOf("WorkerKmp")).single()
        assertEquals("com.example.plain.HeartbeatWorker", def.fqn)
        assertTrue(def.tags.isEmpty())
        assertTrue(def.koinDeps.isEmpty())
    }
}
