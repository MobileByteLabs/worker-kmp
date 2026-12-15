package io.github.mobilebytelabs.worker.app.gradle

import io.github.mobilebytelabs.worker.app.gradle.codegen.WorkerInitGenerator
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Regression lock for PR #74 — the generated `installWorkerKmp*` must read a consumer-registered
 * [io.github.mobilebytelabs.worker.config.WorkerConfig] from Koin, NOT the hardcoded-empty
 * `WorkerConfig()` that previously discarded iOS BGTask identifiers and left background workers
 * unscheduled. Without this test nothing stops a future edit from reverting the templates.
 *
 * Also locks the companion invariant: `getKoin()` is imported only when a worker-dependency
 * registration actually references it, so dependency-free generated files stay import-clean (the
 * config/host reads use the null-safe `KoinPlatformTools.defaultContext().getOrNull()` handle).
 */
class WorkerInitConfigReadbackTest {

    private fun model(withKoinDep: Boolean) = CodegenModel(
        title = "",
        iosBundleId = "",
        webCanvasId = "composeCanvas",
        androidApplicationId = "",
        androidPermissions = emptyList(),
        packageName = "com.example.app",
        koinModulesFnFqn = "",
        koinModulesFnTakesFactory = false,
        contentFnFqn = "",
        workers = listOf(
            WorkerDef(
                fqn = "com.example.work.DataSyncWorker",
                koinDeps = if (withKoinDep) {
                    listOf(DepType(paramName = "repo", fqn = "com.example.Repo"))
                } else {
                    emptyList()
                },
            ),
        ),
        appGeneration = false,
    )

    private fun tempDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    private fun generate(platform: WorkerInitGenerator.Platform, withKoinDep: Boolean): String {
        val out = tempDir("init-config-${platform.name}")
        return try {
            WorkerInitGenerator.run(model(withKoinDep), platform, out)
            File(out, "${platform.outputSourceSet}/kotlin/com/example/app/generated/Generated_WorkerKmpInit.kt")
                .readText()
        } finally {
            out.deleteRecursively()
        }
    }

    @Test
    fun `every platform init reads the consumer WorkerConfig from Koin`() {
        for (platform in WorkerInitGenerator.Platform.values()) {
            val text = generate(platform, withKoinDep = false)
            assertTrue(
                "koin?.getOrNull(WorkerConfig::class) ?: WorkerConfig()" in text,
                "[$platform] generated init must read WorkerConfig from the Koin context, got:\n$text",
            )
            assertFalse(
                "workKoinModulePrivateApi(WorkerConfig()," in text,
                "[$platform] generated init must NOT pass a hardcoded empty WorkerConfig() to the module",
            )
        }
    }

    @Test
    fun `getKoin import is present only when a registration references it`() {
        for (platform in WorkerInitGenerator.Platform.values()) {
            val withDep = generate(platform, withKoinDep = true)
            assertTrue(
                "import org.koin.mp.KoinPlatform.getKoin" in withDep,
                "[$platform] a worker with a Koin dependency must import getKoin, got:\n$withDep",
            )

            val withoutDep = generate(platform, withKoinDep = false)
            assertFalse(
                "import org.koin.mp.KoinPlatform.getKoin" in withoutDep,
                "[$platform] a dependency-free model must NOT emit an unused getKoin import, got:\n$withoutDep",
            )
        }
    }
}
