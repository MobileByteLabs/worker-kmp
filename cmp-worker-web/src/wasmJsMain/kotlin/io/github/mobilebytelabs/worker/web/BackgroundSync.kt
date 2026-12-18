@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package io.github.mobilebytelabs.worker.web

import kotlinx.coroutines.await
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlin.js.Promise

/**
 * Real WasmJs Background Sync bridge — replaces the former stubs
 * (`isBackgroundSyncSupported() = false`, `backgroundSyncFlow = emptyFlow()`, register = no-op),
 * which meant the Service Worker → page sync signal never reached the wasm target even when the
 * browser supported it.
 *
 * Mirrors the jsMain actual via `@JsFun` interop: feature-detects `serviceWorker` + `SyncManager`,
 * registers the SW + one-shot / periodic sync tags, and relays the SW's
 * `{ type: "WORKER_KMP_SYNC", tag }` message to the Kotlin flow. All registration is best-effort
 * (try/catch); on any failure the polling + online-watcher fallback takes over.
 */
internal actual fun isBackgroundSyncSupported(): Boolean = jsBackgroundSyncSupported()

internal actual fun backgroundSyncFlow(tag: String): Flow<Unit> {
    if (!jsServiceWorkerAvailable()) return emptyFlow()
    return callbackFlow {
        val handler: () -> Unit = { trySend(Unit) }
        val listener = addSwSyncMessageListener(tag, handler)
        awaitClose { removeSwMessageListener(listener) }
    }
}

internal actual suspend fun registerBackgroundSyncTag(tag: String, swScript: String) {
    if (!isBackgroundSyncSupported()) return
    try {
        jsRegisterBackgroundSyncTag(swScript, tag).await()
    } catch (_: Throwable) {
        // SW registration or sync.register() failed — polling fallback takes over.
    }
}

internal actual suspend fun registerPeriodicSyncTag(tag: String, minIntervalMs: Long, swScript: String) {
    if (!jsServiceWorkerAvailable()) return
    try {
        jsRegisterPeriodicSyncTag(swScript, tag, minIntervalMs.toDouble()).await()
    } catch (_: Throwable) {
        // Periodic Sync unsupported, permission denied, or origin not eligible — polling continues.
    }
}

// ────────────────────────────────────────────────────────────────────
// @JsFun externals
// ────────────────────────────────────────────────────────────────────

@JsFun(
    "() => (typeof navigator !== 'undefined' && 'serviceWorker' in navigator " +
        "&& typeof window !== 'undefined' && 'SyncManager' in window)",
)
private external fun jsBackgroundSyncSupported(): Boolean

@JsFun("() => (typeof navigator !== 'undefined' && 'serviceWorker' in navigator)")
private external fun jsServiceWorkerAvailable(): Boolean

@JsFun(
    """
    (tag, handler) => {
        const listener = (e) => {
            try {
                const d = e.data || {};
                if (d.type === 'WORKER_KMP_SYNC' && d.tag === tag) handler();
            } catch (_) { /* swallow */ }
        };
        navigator.serviceWorker.addEventListener('message', listener);
        return listener;
    }
    """,
)
private external fun addSwSyncMessageListener(tag: String, handler: () -> Unit): JsAny

@JsFun(
    """
    (listener) => {
        try { navigator.serviceWorker.removeEventListener('message', listener); } catch (_) { /* swallow */ }
    }
    """,
)
private external fun removeSwMessageListener(listener: JsAny)

@JsFun(
    """
    (swScript, tag) => navigator.serviceWorker.register(swScript)
        .then(() => navigator.serviceWorker.ready)
        .then((registration) => registration.sync.register(tag))
    """,
)
private external fun jsRegisterBackgroundSyncTag(swScript: String, tag: String): Promise<JsAny?>

@JsFun(
    """
    (swScript, tag, minInterval) => navigator.serviceWorker.register(swScript)
        .then(() => navigator.serviceWorker.ready)
        .then((registration) => {
            if (!registration.periodicSync) return Promise.reject(new Error('periodicSync unavailable'));
            return registration.periodicSync.register(tag, { minInterval: minInterval });
        })
    """,
)
private external fun jsRegisterPeriodicSyncTag(swScript: String, tag: String, minInterval: Double): Promise<JsAny?>
