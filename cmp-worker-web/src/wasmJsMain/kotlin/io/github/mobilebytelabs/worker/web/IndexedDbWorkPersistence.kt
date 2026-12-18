@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package io.github.mobilebytelabs.worker.web

import io.github.mobilebytelabs.worker.WorkInfo
import kotlinx.coroutines.await
import kotlin.js.Promise
import kotlin.uuid.Uuid

/**
 * Real WasmJs [WebWorkPersistence] backed by IndexedDB — replaces the former unconditional
 * `NoOpWorkPersistence`, which silently dropped all scheduling metadata on the wasm target
 * (the template's primary web build), so enqueued / unique / constraint-deferred work did not
 * survive a page reload.
 *
 * Kotlin/Wasm cannot compile the jsMain impl's `dynamic` + `js("")` object literals, so this
 * uses Kotlin/Wasm JS interop (`@JsFun` externals + `kotlin.js.Promise` + `kotlinx.coroutines.await`)
 * to reach `indexedDB` directly — the same idiom the module's `BroadcastChannelBridge.wasmJs.kt`
 * and `DefaultWebConstraintEvaluator.kt` (wasmJs) already use.
 *
 * Contract parity with jsMain [IndexedDbWorkPersistence]:
 * - persists only scheduling METADATA (id / state / tags / runAttemptCount) — never payloads;
 * - guarded by `config.enablePersistence && isIndexedDbAvailable()`;
 * - best-effort: every op is wrapped in try/catch and in-memory state stays authoritative;
 * - same object-store (`work_infos`, keyPath `id`) + db-name so a mixed js/wasm origin interops.
 */
internal class IndexedDbWorkPersistence(private val dbName: String) : WebWorkPersistence {

    override suspend fun save(info: WorkInfo) {
        if (!jsIndexedDbAvailable()) return
        try {
            idbPut(
                dbName = dbName,
                id = info.id.toString(),
                state = info.state.name,
                runAttemptCount = info.runAttemptCount,
                tagsJson = tagsToJsonArray(info.tags),
            ).await()
        } catch (_: Throwable) {
            // Best-effort — in-memory is authoritative.
        }
    }

    override suspend fun loadAll(): List<WorkInfo> {
        if (!jsIndexedDbAvailable()) return emptyList()
        return try {
            val records = idbGetAll(dbName).await()
            val out = ArrayList<WorkInfo>()
            val len = records.length
            for (i in 0 until len) {
                val record = records[i] ?: continue
                recordToWorkInfo(record)?.let(out::add)
            }
            out
        } catch (_: Throwable) {
            emptyList()
        }
    }

    override suspend fun delete(id: Uuid) {
        if (!jsIndexedDbAvailable()) return
        try {
            idbDelete(dbName, id.toString()).await()
        } catch (_: Throwable) {
            // Best-effort.
        }
    }
}

private object NoOpPersistence : WebWorkPersistence {
    override suspend fun save(info: WorkInfo) = Unit
    override suspend fun loadAll(): List<WorkInfo> = emptyList()
    override suspend fun delete(id: Uuid) = Unit
}

internal actual fun createWebWorkPersistence(config: WebWorkManagerConfig): WebWorkPersistence =
    if (config.enablePersistence && jsIndexedDbAvailable()) {
        IndexedDbWorkPersistence(config.persistenceDbName)
    } else {
        NoOpPersistence
    }

// ────────────────────────────────────────────────────────────────────
// Record (de)serialization — no kotlinx-serialization in this module, so fields
// cross the Kotlin↔JS boundary as primitives + `@JsFun` accessors (no JSON parsing
// on the Kotlin side; tags round-trip via count + index).
// ────────────────────────────────────────────────────────────────────

private fun recordToWorkInfo(record: JsAny): WorkInfo? = try {
    val state = WorkInfo.State.entries.firstOrNull { it.name == recState(record) } ?: return null
    val tags = buildSet {
        val n = recTagCount(record)
        for (i in 0 until n) add(recTag(record, i))
    }
    WorkInfo(
        id = Uuid.parse(recId(record)),
        state = state,
        tags = tags,
        runAttemptCount = recRunAttemptCount(record),
    )
} catch (_: Throwable) {
    null
}

/** Builds a JSON array string of the tag set with correct escaping (no serialization dep). */
private fun tagsToJsonArray(tags: Set<String>): String =
    tags.joinToString(prefix = "[", postfix = "]", separator = ",") { "\"${jsonEscape(it)}\"" }

private fun jsonEscape(s: String): String = buildString {
    for (c in s) {
        when (c) {
            '\\' -> append("\\\\")

            '"' -> append("\\\"")

            '\n' -> append("\\n")

            '\r' -> append("\\r")

            '\t' -> append("\\t")

            else ->
                if (c < ' ') {
                    val code = c.code
                    append("\\u00")
                    append(HEX[(code shr 4) and 0xF])
                    append(HEX[code and 0xF])
                } else {
                    append(c)
                }
        }
    }
}

private const val HEX = "0123456789abcdef"

// ────────────────────────────────────────────────────────────────────
// @JsFun externals — minimal IndexedDB surface (kotlinx-browser's wasmJs IDB
// bindings are still alpha). Mirror the jsMain object store exactly.
// ────────────────────────────────────────────────────────────────────

@JsFun("() => (typeof indexedDB !== 'undefined' && indexedDB !== null)")
private external fun jsIndexedDbAvailable(): Boolean

@JsFun(
    """
    (dbName, id, state, runAttemptCount, tagsJson) => new Promise((resolve, reject) => {
        const req = indexedDB.open(dbName, 1);
        req.onupgradeneeded = (e) => { e.target.result.createObjectStore('work_infos', { keyPath: 'id' }); };
        req.onsuccess = (e) => {
            try {
                const db = e.target.result;
                const tx = db.transaction('work_infos', 'readwrite');
                const record = { id: id, state: state, runAttemptCount: runAttemptCount, tags: JSON.parse(tagsJson) };
                const r = tx.objectStore('work_infos').put(record);
                r.onsuccess = () => resolve(null);
                r.onerror = (ev) => reject(ev.target.error);
            } catch (err) { reject(err); }
        };
        req.onerror = (e) => reject(e.target.error);
    })
    """,
)
private external fun idbPut(
    dbName: String,
    id: String,
    state: String,
    runAttemptCount: Int,
    tagsJson: String,
): Promise<JsAny?>

@JsFun(
    """
    (dbName) => new Promise((resolve, reject) => {
        const req = indexedDB.open(dbName, 1);
        req.onupgradeneeded = (e) => { e.target.result.createObjectStore('work_infos', { keyPath: 'id' }); };
        req.onsuccess = (e) => {
            try {
                const db = e.target.result;
                const tx = db.transaction('work_infos', 'readonly');
                const r = tx.objectStore('work_infos').getAll();
                r.onsuccess = (ev) => resolve(ev.target.result);
                r.onerror = (ev) => reject(ev.target.error);
            } catch (err) { reject(err); }
        };
        req.onerror = (e) => reject(e.target.error);
    })
    """,
)
private external fun idbGetAll(dbName: String): Promise<JsArray<JsAny>>

@JsFun(
    """
    (dbName, id) => new Promise((resolve, reject) => {
        const req = indexedDB.open(dbName, 1);
        req.onupgradeneeded = (e) => { e.target.result.createObjectStore('work_infos', { keyPath: 'id' }); };
        req.onsuccess = (e) => {
            try {
                const db = e.target.result;
                const tx = db.transaction('work_infos', 'readwrite');
                const r = tx.objectStore('work_infos').delete(id);
                r.onsuccess = () => resolve(null);
                r.onerror = (ev) => reject(ev.target.error);
            } catch (err) { reject(err); }
        };
        req.onerror = (e) => reject(e.target.error);
    })
    """,
)
private external fun idbDelete(dbName: String, id: String): Promise<JsAny?>

@JsFun("(r) => String(r.id)")
private external fun recId(r: JsAny): String

@JsFun("(r) => String(r.state)")
private external fun recState(r: JsAny): String

@JsFun("(r) => (r.runAttemptCount | 0)")
private external fun recRunAttemptCount(r: JsAny): Int

@JsFun("(r) => (r.tags ? r.tags.length : 0)")
private external fun recTagCount(r: JsAny): Int

@JsFun("(r, i) => String(r.tags[i])")
private external fun recTag(r: JsAny, i: Int): String
