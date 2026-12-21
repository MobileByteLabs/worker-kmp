package io.github.mobilebytelabs.worker.app.ksp

import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.processing.SymbolProcessorProvider

/**
 * KSP service-loader entry. Registered via
 * `META-INF/services/com.google.devtools.ksp.processing.SymbolProcessorProvider`.
 */
public class WorkerKmpAppProcessorProvider : SymbolProcessorProvider {
    override fun create(environment: SymbolProcessorEnvironment): SymbolProcessor = WorkerKmpAppProcessor(
        codeGenerator = environment.codeGenerator,
        logger = environment.logger,
        // Consumer-configurable worker annotations (v4.0.15): the worker-app Gradle plugin passes
        // `workerKmpApp { workerAnnotations }` as the `worker.annotations` KSP option (CSV of FQNs).
        // Absent (direct KSP use / older plugin) → the built-in @WorkerKmp only.
        workerAnnotationFqns = environment.options["worker.annotations"]
            ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?.takeIf { it.isNotEmpty() }
            ?: listOf("io.github.mobilebytelabs.worker.app.WorkerKmp"),
    )
}
