@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package io.github.mobilebytelabs.worker.web

import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Real WasmJs online/offline watcher — replaces the former `emptyFlow()` stub, which meant
 * network-constrained work was never re-evaluated on reconnect on the wasm target (it relied
 * solely on the constraint-check polling fallback).
 *
 * Mirrors the jsMain actual: wires `window.addEventListener("online"/"offline")` and emits
 * [Unit] on each transition. The Kotlin handler is passed across the Kotlin↔JS boundary as a
 * callback (the same `@JsFun`-lambda idiom as `BroadcastChannelBridge.wasmJs.kt`); the JS side
 * returns the exact listener reference so `awaitClose` can remove it.
 */
internal actual fun onlineWatcher(): Flow<Unit> {
    if (!hasWindow()) return emptyFlow()
    return callbackFlow {
        val handler: () -> Unit = { trySend(Unit) }
        val listener = addOnlineOfflineListeners(handler)
        awaitClose { removeOnlineOfflineListeners(listener) }
    }
}

@JsFun("() => (typeof window !== 'undefined')")
private external fun hasWindow(): Boolean

@JsFun(
    """
    (handler) => {
        const listener = () => handler();
        window.addEventListener('online', listener);
        window.addEventListener('offline', listener);
        return listener;
    }
    """,
)
private external fun addOnlineOfflineListeners(handler: () -> Unit): JsAny

@JsFun(
    """
    (listener) => {
        try {
            window.removeEventListener('online', listener);
            window.removeEventListener('offline', listener);
        } catch (_) { /* swallow */ }
    }
    """,
)
private external fun removeOnlineOfflineListeners(listener: JsAny)
