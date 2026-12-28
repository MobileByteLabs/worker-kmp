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
    fun `const tag references resolve to their values (simple, qualified, mixed with literal)`() {
        // Tag SoT lives in another file in the scanned closure — exactly WorkerTags on the classpath.
        write(
            "tags/WorkerTags.kt",
            """
            package com.example.tags

            const val SYNC_TAG = "sync"

            object WorkerTags {
                const val DRAFT_TAG = "draft"
            }
            """,
        )
        write(
            "pkg/ConstWorkers.kt",
            """
            package com.example.sync

            import io.github.mobilebytelabs.worker.CoroutineWorker
            import io.github.mobilebytelabs.worker.WorkerContext
            import io.github.mobilebytelabs.worker.app.WorkerKmp
            import com.example.tags.SYNC_TAG
            import com.example.tags.WorkerTags

            @WorkerKmp(tags = [SYNC_TAG])
            class DataSyncWorker(
                context: WorkerContext,
                private val currencyRepository: CurrencyRepository,
                @Named("drafts") private val draftPersister: DraftPersister,
            ) : CoroutineWorker(context)

            @WorkerKmp(tags = [WorkerTags.DRAFT_TAG, "every:15m", "net:connected"])
            class DraftDrainWorker(context: WorkerContext) : CoroutineWorker(context)
            """,
        )

        val defs = CrossModuleWorkerScanner.scan(listOf(tmp), setOf("WorkerKmp")).associateBy { it.fqn }

        // (1) simple const SYNC_TAG → "sync", and (2) multi-param Koin autowiring on the same worker.
        val sync = defs.getValue("com.example.sync.DataSyncWorker")
        assertEquals(listOf("sync"), sync.tags, "SYNC_TAG const resolved, not stored as the token")
        assertEquals(listOf("currencyRepository", "draftPersister"), sync.koinDeps.map { it.paramName })
        assertEquals("drafts", sync.koinDeps.first { it.paramName == "draftPersister" }.namedQualifier)

        // (3) qualified const WorkerTags.DRAFT_TAG → "draft", mixed with literals, order preserved.
        val drain = defs.getValue("com.example.sync.DraftDrainWorker")
        assertEquals(listOf("draft", "every:15m", "net:connected"), drain.tags)
    }

    @Test
    fun `streaming scan finds workers among noise files and resolves a const from a worker-free file`() {
        // v4.0.18 memory-bounded streaming regression: scan() no longer slurps the whole closure into
        // a List<String>; it streams file-by-file with a cheap pre-gate (pass-1 skips files with no
        // `const`, pass-2 skips files with no `@<annotation>`). This must NOT change results:
        //  (1) the tag const SoT lives in a file that declares NO worker → pass-1 must still read it;
        //  (2) a worker in a separate file must resolve that cross-file const;
        //  (3) dozens of plain non-worker files must be ignored without perturbing the scan.
        write(
            "tags/Tags.kt",
            """
            package com.example.tags

            const val NIGHTLY_TAG: String = "nightly"
            """,
        )
        // Noise: many worker-free, const-free files the gates must skip.
        repeat(40) { idx ->
            write("noise/Noise$idx.kt", "package com.example.noise\n\nclass Noise$idx { fun f() = $idx }")
        }
        write(
            "pkg/NightlyWorker.kt",
            """
            package com.example.sync

            import io.github.mobilebytelabs.worker.CoroutineWorker
            import io.github.mobilebytelabs.worker.WorkerContext
            import io.github.mobilebytelabs.worker.app.WorkerKmp
            import com.example.tags.NIGHTLY_TAG

            @WorkerKmp(tags = [NIGHTLY_TAG])
            class NightlyWorker(
                context: WorkerContext,
                private val repo: Repo,
            ) : CoroutineWorker(context)
            """,
        )

        val defs = CrossModuleWorkerScanner.scan(listOf(tmp), setOf("WorkerKmp"))
        assertEquals(1, defs.size, "only the one @WorkerKmp class, all 40 noise files ignored")
        val def = defs.single()
        assertEquals("com.example.sync.NightlyWorker", def.fqn)
        assertEquals(listOf("nightly"), def.tags, "const from a worker-FREE file still resolved by pass-1")
        assertEquals(listOf("repo"), def.koinDeps.map { it.paramName })
    }

    @Test
    fun `interleaved line and block comments in a ctor never corrupt param names, tags, or class name`() {
        // v4.0.17 regression (CSS-43): a `// demo:begin` line before a param made the name regex
        // capture `demo` (from `demo:begin`) → wrong + duplicate Koin keys → generated init wouldn't
        // compile. White-label strip markers (// demo:begin / // demo:end) are common in fork ctors.
        write(
            "pkg/Commented.kt",
            """
            package com.example.sync

            import io.github.mobilebytelabs.worker.CoroutineWorker
            import io.github.mobilebytelabs.worker.WorkerContext
            import io.github.mobilebytelabs.worker.app.WorkerKmp

            @WorkerKmp(tags = ["sync"]) // trailing comment after the annotation
            class /* block before name */ DataSyncWorker(
                context: WorkerContext,
                // demo:begin  <- must NOT be read as the next param's name
                private val currencyRepository: CurrencyRepository,
                private val macroIndicatorsRepository: MacroIndicatorsRepository,
                /* demo:end */ @Named("db") private val persister: SyncStatePersister,
            ) : CoroutineWorker(context)
            """,
        )

        val def = CrossModuleWorkerScanner.scan(listOf(tmp), setOf("WorkerKmp")).single()
        // Class name read past the block comment; tags intact.
        assertEquals("com.example.sync.DataSyncWorker", def.fqn)
        assertEquals(listOf("sync"), def.tags)
        // Real param names — never "demo" from the strip-marker comments; no duplicate key.
        assertEquals(
            listOf("currencyRepository", "macroIndicatorsRepository", "persister"),
            def.koinDeps.map { it.paramName },
        )
        assertEquals("db", def.koinDeps.first { it.paramName == "persister" }.namedQualifier)
    }

    @Test
    fun `stripComments preserves slash-slash inside a string but removes real comments`() {
        // A const value containing "//" must survive — the stripper is string-literal aware.
        val out = CrossModuleWorkerScanner.stripComments(
            "const val URL = \"https://x\" /* block */ // tail\nval y = 1",
        )
        assertTrue(out.contains("\"https://x\""), "string literal containing // is preserved")
        assertTrue(!out.contains("/*") && !out.contains("*/"), "block comment removed")
        assertTrue(!out.contains("tail") && !out.contains("block"), "comment bodies removed")
        assertTrue(out.contains("val y = 1"), "code after the comments is preserved")
    }

    @Test
    fun `commonPackagePrefix resolves the module package for the zero-anchor shim`() {
        // Sibling files under one module package + a deeper sub-package → the common prefix is the
        // module package, so the v4.0.16 synthesized WorkerKmpAuto lands at `<prefix>.generated`.
        write("app/KoinExt.kt", "package cmp.shared\n\nfun x() = Unit")
        write("app/di/AppModule.kt", "package cmp.shared.di\n\nfun y() = Unit")
        write("app/ui/Screen.kt", "package cmp.shared.ui\n\nfun z() = Unit")
        assertEquals("cmp.shared", CrossModuleWorkerScanner.commonPackagePrefix(listOf(tmp)))
    }

    @Test
    fun `commonPackagePrefix is the full package when every file shares it`() {
        write("a/A.kt", "package com.acme.app\n")
        write("a/B.kt", "package com.acme.app\n")
        assertEquals("com.acme.app", CrossModuleWorkerScanner.commonPackagePrefix(listOf(tmp)))
    }

    @Test
    fun `commonPackagePrefix is null for an empty module`() {
        // No .kt / no package declarations → caller must fall back to the registrationPackage DSL.
        assertEquals(null, CrossModuleWorkerScanner.commonPackagePrefix(listOf(tmp)))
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
