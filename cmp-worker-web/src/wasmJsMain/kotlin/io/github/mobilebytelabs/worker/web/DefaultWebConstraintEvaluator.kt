@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package io.github.mobilebytelabs.worker.web

import io.github.mobilebytelabs.worker.NetworkType
import kotlinx.coroutines.await
import kotlin.js.Promise

/**
 * WasmJs constraint evaluator — now at full parity with the jsMain actual. The former wasm impl
 * only evaluated `navigator.onLine` and treated battery / charging / storage as conservative
 * `true` pass-throughs because those Web APIs are Promise-based; Kotlin/Wasm `@JsFun` externals
 * can return a `kotlin.js.Promise`, so they are now awaited for real (the SAM is `suspend`).
 *
 * Each async check mirrors jsMain: when the underlying API is unavailable the JS resolves `true`
 * (never block work on a browser that cannot report the signal).
 */
internal actual fun defaultConstraintEvaluator(): WebConstraintEvaluator = WebConstraintEvaluator { constraints ->
    if (constraints.requiredNetworkType != NetworkType.NOT_REQUIRED && !jsNavigatorOnline()) {
        return@WebConstraintEvaluator false
    }
    if (constraints.requiresBatteryNotLow && !jsBatteryNotLowPromise().await().toBoolean()) {
        return@WebConstraintEvaluator false
    }
    if (constraints.requiresCharging && !jsChargingPromise().await().toBoolean()) return@WebConstraintEvaluator false
    if (constraints.requiresStorageNotLow && !jsStorageNotLowPromise().await().toBoolean()) {
        return@WebConstraintEvaluator false
    }
    true
}

@JsFun("() => (typeof navigator !== 'undefined' && navigator.onLine === true)")
private external fun jsNavigatorOnline(): Boolean

@JsFun(
    """
    () => {
        if (typeof navigator === 'undefined' || !('getBattery' in navigator)) return Promise.resolve(true);
        return navigator.getBattery().then((b) => b.level > 0.2).catch(() => true);
    }
    """,
)
private external fun jsBatteryNotLowPromise(): Promise<JsBoolean>

@JsFun(
    """
    () => {
        if (typeof navigator === 'undefined' || !('getBattery' in navigator)) return Promise.resolve(true);
        return navigator.getBattery().then((b) => b.charging === true).catch(() => true);
    }
    """,
)
private external fun jsChargingPromise(): Promise<JsBoolean>

@JsFun(
    """
    () => {
        if (typeof navigator === 'undefined' || !navigator.storage || !navigator.storage.estimate)
            return Promise.resolve(true);
        return navigator.storage.estimate().then((e) => (e.quota - e.usage) > 5242880).catch(() => true);
    }
    """,
)
private external fun jsStorageNotLowPromise(): Promise<JsBoolean>
