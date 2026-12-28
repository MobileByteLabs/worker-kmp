package io.github.mobilebytelabs.worker.app.gradle

import java.io.File

/**
 * Cross-module worker aggregation (v4.0.15).
 *
 * Class-level worker self-registration (`@WorkerKmp`, and any consumer-registered worker annotation)
 * is WITHIN-MODULE in KSP — `getSymbolsWithAnnotation` is source-scoped to the compilation that runs
 * the processor. A worker that lives in its OWN module (e.g. `core/sync`) therefore cannot
 * self-register at the aggregation module that runs the worker-app KSP, and KSP's cross-module
 * `getDeclarationsFromPackage` is not a fix (it resolves 0 declarations in the commonMain metadata
 * pass — proven in the sibling `FeatureAggregateConventionPlugin`, 2026-09-13 — and would force an
 * expect/actual across every target).
 *
 * So aggregation is done the same way the feature-destination aggregate is: a configuration-time
 * Gradle source scan of the dependency modules' `commonMain`. Each class annotated with one of the
 * [configured worker annotations][WorkerKmpAppExtension.workerAnnotations] becomes a [WorkerDef]
 * merged into the codegen model, so the existing `WorkerInitGenerator` emits its `register<…>` +
 * `registerTags(…)` into the single `WorkerRegistry` — no central edit.
 *
 * Extensible: the recognized annotation SIMPLE NAMES are supplied by the caller (derived from the
 * consumer-configured FQNs), so a fork's own `@MyAppWorker` aggregates exactly like the built-in
 * `@WorkerKmp`.
 *
 * The parse is a small hand-written scanner (NOT a single regex) so it is robust to nested parens in
 * the constructor — `@Named("db")` parameters, default values that call functions, generic `<…>`
 * type arguments — which a `[^)]*` capture would truncate. The generated registration needs only
 * each Koin-injected parameter's NAME + optional `@Named` qualifier (the generator emits
 * `paramName = getKoin().get(...)`, type-inferred at the call site) — never the dependency's resolved
 * type — so a source scan is sufficient; [DepType.fqn] is left blank for scanned deps (unused by codegen).
 */
internal object CrossModuleWorkerScanner {

    /**
     * Scans [sourceDirs] (each a module's `commonMain/kotlin`) for classes annotated with any of
     * [annotationSimpleNames] (e.g. `["WorkerKmp", "MyAppWorker"]`).
     */
    fun scan(sourceDirs: Collection<File>, annotationSimpleNames: Set<String>): List<WorkerDef> {
        if (annotationSimpleNames.isEmpty()) return emptyList()
        // Longest-first so a prefix name (e.g. "WorkerKmp") never shadows a longer configured one.
        val names = annotationSimpleNames.sortedByDescending { it.length }
        // Enumerate the closure's `.kt` files ONCE, deterministically ordered — but DO NOT slurp their
        // contents into a list. On a large (~50-module) dependency closure, holding every stripped
        // commonMain file as a List<String> (iterated twice, re-run per codegen task, several of which
        // run in parallel) ballooned the Gradle daemon heap and OOM-killed memory-constrained wasmJs CI
        // runners (CSS-rajans-macbook-pro-4-44, worker-kmp 4.0.15+). Stream instead: read → strip →
        // extract → DISCARD each file's text before the next, so the live footprint is O(largest single
        // file) + the small const map + the small WorkerDef list — never O(entire closure source).
        val files = sourceDirs.asSequence()
            .filter { it.isDirectory }
            .flatMap { root -> root.walkTopDown().filter { it.isFile && it.extension == "kt" } }
            .sortedBy { it.path }
            .toList()
        // Pass 1 — resolve compile-time const tag references (e.g. `SYNC_TAG`, `WorkerTags.DRAFT_TAG`)
        // the same way the within-module KSP does via the compile classpath: a tag's const SoT lives in
        // the scanned dependency-closure commonMain, so this pass builds a const → value map, keeping a
        // cross-module const-tagged worker in the SAME tag group as the within-module path (without it
        // the literal token "SYNC_TAG" would become a bogus group, invisible to isAnyWorkActiveByTag /
        // enqueueAllByTag / periodic-spec parsing). Only a file that declares a `const` can contribute,
        // so the vast majority of closure files are skipped before the comment strip. First writer wins
        // in path order (deterministic, identical to the former single-pass build).
        val constMap = HashMap<String, String>()
        for (f in files) {
            val raw = f.readText()
            if (!raw.contains("const")) continue
            // Strip comments so a `// const val …` or a const inside a block comment can't pollute the
            // map; string-literal aware so a value like "https://x" is never truncated. The stripped
            // text is released as soon as the consts are collected.
            collectConsts(stripComments(raw), constMap)
        }
        // Pass 2 — workers. Only a file that mentions a recognized annotation token can contribute a
        // worker, so skip the rest BEFORE the (more expensive) comment strip + hand-parse. Comment
        // stripping runs per file so EVERY downstream read (ctor param names, tags, class name,
        // annotation detection) is immune to interleaved // and /* */ comments — without it a
        // `// demo:begin` line before a ctor param made the name regex capture `demo` (v4.0.16 bug:
        // white-label strip markers in worker ctors → wrong/duplicate Koin keys → init won't compile).
        // A raw-text gate never yields a false negative: comment stripping only removes comments, never
        // real code, so a genuine `@WorkerKmp` is always present in the raw text too.
        val defs = mutableListOf<WorkerDef>()
        for (f in files) {
            val raw = f.readText()
            if (names.none { raw.contains("@$it") }) continue
            defs += parseFile(stripComments(raw), names, constMap)
        }
        return defs
    }

    /**
     * Longest common dotted-segment PACKAGE prefix across all `.kt` files under [sourceDirs]
     * (the applied module's `commonMain/kotlin`). Used by the v4.0.16 zero-local-anchor fallback:
     * when a module applies the worker-app plugin with ZERO local worker-app annotations (so KSP
     * emits no `codegen-model.json`) but depends on cross-module `@WorkerKmp` workers, the
     * synthesized registration-only model needs a package so the generated `WorkerKmpAuto` lands at
     * `<prefix>.generated.WorkerKmpAuto` — matching the module's own package so the consumer's
     * `WorkerKmpAuto.install()` import never changes. Returns null when no package can be read (an
     * empty module), in which case the caller logs a hint to set `workerKmpApp.registrationPackage`.
     */
    fun commonPackagePrefix(sourceDirs: Collection<File>): String? {
        val pkgs = sourceDirs.asSequence()
            .filter { it.isDirectory }
            .flatMap { root -> root.walkTopDown().filter { it.isFile && it.extension == "kt" } }
            .mapNotNull { PACKAGE_RX.find(it.readText())?.groupValues?.get(1) }
            .filter { it.isNotBlank() }
            .distinct()
            .toList()
        if (pkgs.isEmpty()) return null
        val split = pkgs.map { it.split('.') }
        val minLen = split.minOf { it.size }
        val prefix = mutableListOf<String>()
        for (idx in 0 until minLen) {
            val seg = split.first()[idx]
            if (split.all { it[idx] == seg }) prefix += seg else break
        }
        return prefix.takeIf { it.isNotEmpty() }?.joinToString(".")
    }

    private fun parseFile(text: String, names: List<String>, constMap: Map<String, String>): List<WorkerDef> {
        if (names.none { text.contains("@$it") }) return emptyList()
        val pkg = PACKAGE_RX.find(text)?.groupValues?.get(1) ?: return emptyList()
        val result = mutableListOf<WorkerDef>()
        var i = 0
        while (i < text.length) {
            val at = text.indexOf('@', i)
            if (at < 0) break
            val name = matchAnnotationName(text, at + 1, names)
            if (name == null) {
                i = at + 1
                continue
            }
            val parsed = parseWorkerAt(text, at, name.length, constMap)
            if (parsed != null) {
                val (def, next) = parsed
                result += def.copy(fqn = "$pkg.${def.fqn}")
                i = next
            } else {
                i = at + 1
            }
        }
        return result
    }

    /** Returns the matched annotation name at [idx] (one of [names], exact, no trailing ident char), or null. */
    private fun matchAnnotationName(text: String, idx: Int, names: List<String>): String? = names.firstOrNull { n ->
        text.startsWith(n, idx) && (idx + n.length >= text.length || !text[idx + n.length].isIdentChar())
    }

    /**
     * Parses `@<name>[(args)] [@other...] [modifiers] class Name[<T>](ctor)` starting at the `@` [at].
     * Returns a [WorkerDef] (its `fqn` holds only the simple class name here — caller prepends package)
     * + the index just past the ctor's closing `)`, or null if the shape doesn't match.
     */
    private fun parseWorkerAt(
        text: String,
        at: Int,
        nameLen: Int,
        constMap: Map<String, String>,
    ): Pair<WorkerDef, Int>? {
        var j = at + 1 + nameLen
        var tagsRaw = ""
        j = skipWs(text, j)
        if (j < text.length && text[j] == '(') {
            val (args, after) = extractBalanced(text, j, '(', ')') ?: return null
            tagsRaw = args
            j = after
        }
        // Skip any further annotations (e.g. @WorkerForPlatforms(...)) + whitespace.
        j = skipAnnotationsAndWs(text, j)
        // Skip class modifiers.
        j = skipModifiers(text, j)
        if (!text.startsWith("class", j)) return null
        // `class` must be a whole keyword.
        val afterClass = j + 5
        if (afterClass < text.length && text[afterClass].isIdentChar()) return null
        j = skipWs(text, afterClass)
        val className = readIdent(text, j)
        if (className.isEmpty()) return null
        j += className.length
        j = skipWs(text, j)
        if (j < text.length && text[j] == '<') {
            val (_, after) = extractBalanced(text, j, '<', '>') ?: return null
            j = skipWs(text, after)
        }
        if (j >= text.length || text[j] != '(') return null
        val (ctorParams, afterCtor) = extractBalanced(text, j, '(', ')') ?: return null
        val def = WorkerDef(
            fqn = className, // package prepended by caller
            koinDeps = parseKoinDeps(ctorParams),
            platformsFilter = emptySet(),
            tags = parseTags(tagsRaw, constMap),
        )
        return def to afterCtor
    }

    /**
     * Resolves the `tags = [...]` array from the annotation args to concrete tag strings. Each element
     * is either a string literal (`"every:15m"` → `every:15m`) or a const reference, simple or
     * qualified (`SYNC_TAG` / `WorkerTags.DRAFT_TAG` → its value via [constMap]). An unresolved const
     * is DROPPED, never stored as its token text — storing "SYNC_TAG" would put the worker in a bogus
     * tag group. A worker whose const SoT is outside the scanned dependency-closure commonMain
     * therefore loses that tag (documented limitation); literals and in-closure consts always resolve.
     */
    private fun parseTags(annotationArgs: String, constMap: Map<String, String>): List<String> {
        val open = annotationArgs.indexOf('[')
        if (open < 0) return emptyList()
        val (inner, _) = extractBalanced(annotationArgs, open, '[', ']') ?: return emptyList()
        return splitTopLevel(inner).map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { el ->
            val literal = STRING_LITERAL_RX.matchEntire(el)
            if (literal != null) literal.groupValues[1] else constMap[el.substringAfterLast('.').trim()]
        }
    }

    /**
     * Collects `const val NAME = "value"` entries (simple name → value), top-level or inside
     * object/companion, from ONE file's (comment-stripped) text into [into]. Called per file during
     * the streaming pass-1 so no file's text outlives the entries it contributes.
     */
    private fun collectConsts(text: String, into: HashMap<String, String>) {
        CONST_RX.findAll(text).forEach { m ->
            // First writer wins; a duplicate simple name across objects is rare and noted in docs.
            into.putIfAbsent(m.groupValues[1], m.groupValues[2])
        }
    }

    private fun parseKoinDeps(rawParams: String): List<DepType> {
        val params = splitTopLevel(rawParams).map { it.trim() }.filter { it.isNotEmpty() }
        if (params.isEmpty()) return emptyList()
        return params.drop(1) // first param is WorkerContext
            .filter { !it.containsTopLevel('=') } // default-valued params are passed through, not injected
            .mapNotNull { param ->
                val named = NAMED_RX.find(param)?.groupValues?.get(1)
                val name = PARAM_NAME_RX.find(param)?.groupValues?.get(1) ?: return@mapNotNull null
                DepType(paramName = name, fqn = "", namedQualifier = named)
            }
    }

    /** Extracts the balanced region starting at [open] (must be [openCh]); returns inner text + index past [closeCh]. */
    private fun extractBalanced(s: String, open: Int, openCh: Char, closeCh: Char): Pair<String, Int>? {
        if (open >= s.length || s[open] != openCh) return null
        var depth = 0
        var inString = false
        var i = open
        val start = open + 1
        while (i < s.length) {
            val c = s[i]
            when {
                c == '"' && (i == 0 || s[i - 1] != '\\') -> inString = !inString

                inString -> {}

                c == openCh -> depth++

                c == closeCh -> {
                    depth--
                    if (depth == 0) return s.substring(start, i) to (i + 1)
                }
            }
            i++
        }
        return null
    }

    /** Splits [s] at top-level commas (not nested inside (), <>, [] or ""). */
    private fun splitTopLevel(s: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var depth = 0
        var inString = false
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '"' && (i == 0 || s[i - 1] != '\\') -> {
                    inString = !inString
                    sb.append(c)
                }

                inString -> sb.append(c)

                c == '(' || c == '<' || c == '[' -> {
                    depth++
                    sb.append(c)
                }

                c == ')' || c == '>' || c == ']' -> {
                    depth--
                    sb.append(c)
                }

                c == ',' && depth == 0 -> {
                    out.add(sb.toString())
                    sb.setLength(0)
                }

                else -> sb.append(c)
            }
            i++
        }
        if (sb.isNotBlank()) out.add(sb.toString())
        return out
    }

    private fun String.containsTopLevel(ch: Char): Boolean {
        var depth = 0
        var inString = false
        for (i in indices) {
            val c = this[i]
            when {
                c == '"' && (i == 0 || this[i - 1] != '\\') -> inString = !inString
                inString -> {}
                c == '(' || c == '<' || c == '[' -> depth++
                c == ')' || c == '>' || c == ']' -> depth--
                c == ch && depth == 0 -> return true
            }
        }
        return false
    }

    private fun skipWs(s: String, from: Int): Int {
        var j = from
        while (j < s.length && s[j].isWhitespace()) j++
        return j
    }

    /** Skips whitespace and complete `@Annotation[(...)]` prefixes (NOT the final `class` keyword). */
    private fun skipAnnotationsAndWs(s: String, from: Int): Int {
        var j = skipWs(s, from)
        while (j < s.length && s[j] == '@') {
            j++ // '@'
            val n = readIdent(s, j)
            if (n.isEmpty()) break
            j += n.length
            // skip qualified-name dots (e.g. @foo.Bar)
            while (j < s.length && (s[j] == '.' || s[j].isIdentChar())) j++
            j = skipWs(s, j)
            if (j < s.length && s[j] == '(') {
                val after = extractBalanced(s, j, '(', ')')?.second ?: break
                j = after
            }
            j = skipWs(s, j)
        }
        return j
    }

    private val MODIFIERS = setOf(
        "public", "internal", "private", "protected", "open", "final", "abstract", "sealed", "data", "inner",
    )

    private fun skipModifiers(s: String, from: Int): Int {
        var j = skipWs(s, from)
        while (true) {
            val word = readIdent(s, j)
            if (word in MODIFIERS) {
                j += word.length
                j = skipWs(s, j)
            } else {
                return j
            }
        }
    }

    private fun readIdent(s: String, from: Int): String {
        var j = from
        while (j < s.length && s[j].isIdentChar()) j++
        return s.substring(from, j)
    }

    private fun Char.isIdentChar(): Boolean = isLetterOrDigit() || this == '_'

    /**
     * Removes Kotlin `//` line comments and `/* */` block comments (nestable) from [text], while
     * preserving everything inside string literals (`"…"`, `"""…"""`) and char literals (`'…'`) — so
     * a const value like `"http://x"` is never truncated. A block comment is replaced by a single
     * space plus any newlines it spanned (keeps token separation + line structure); a line comment is
     * dropped up to (not including) its newline. Applied once per file in [scan] so the hand-parser
     * reads real tokens only, immune to comments interleaved anywhere (notably ctor param lists).
     */
    internal fun stripComments(text: String): String {
        val sb = StringBuilder(text.length)
        val n = text.length
        var i = 0
        while (i < n) {
            val c = text[i]
            when {
                // Raw string """…""" — copy verbatim through the closing triple quote.
                c == '"' && i + 2 < n && text[i + 1] == '"' && text[i + 2] == '"' -> {
                    sb.append("\"\"\"")
                    i += 3
                    while (i < n) {
                        if (text[i] == '"' && i + 2 < n && text[i + 1] == '"' && text[i + 2] == '"') {
                            sb.append("\"\"\"")
                            i += 3
                            break
                        }
                        sb.append(text[i])
                        i++
                    }
                }

                // Normal string "…" — copy verbatim, honoring backslash escapes.
                c == '"' -> {
                    sb.append(c)
                    i++
                    while (i < n) {
                        val d = text[i]
                        sb.append(d)
                        if (d == '\\' && i + 1 < n) {
                            sb.append(text[i + 1])
                            i += 2
                            continue
                        }
                        i++
                        if (d == '"') break
                    }
                }

                // Char literal '…' — copy verbatim, honoring backslash escapes.
                c == '\'' -> {
                    sb.append(c)
                    i++
                    while (i < n) {
                        val d = text[i]
                        sb.append(d)
                        if (d == '\\' && i + 1 < n) {
                            sb.append(text[i + 1])
                            i += 2
                            continue
                        }
                        i++
                        if (d == '\'') break
                    }
                }

                // Line comment — drop to end of line (leave the newline for the next iteration).
                c == '/' && i + 1 < n && text[i + 1] == '/' -> {
                    i += 2
                    while (i < n && text[i] != '\n') i++
                }

                // Block comment (nestable) — replace with a space + any newlines it spanned.
                c == '/' && i + 1 < n && text[i + 1] == '*' -> {
                    i += 2
                    var depth = 1
                    val newlines = StringBuilder()
                    while (i < n && depth > 0) {
                        when {
                            text[i] == '/' && i + 1 < n && text[i + 1] == '*' -> {
                                depth++
                                i += 2
                            }

                            text[i] == '*' && i + 1 < n && text[i + 1] == '/' -> {
                                depth--
                                i += 2
                            }

                            else -> {
                                if (text[i] == '\n') newlines.append('\n')
                                i++
                            }
                        }
                    }
                    sb.append(' ').append(newlines)
                }

                else -> {
                    sb.append(c)
                    i++
                }
            }
        }
        return sb.toString()
    }

    private val PACKAGE_RX = Regex("""^package\s+([A-Za-z0-9_.]+)""", RegexOption.MULTILINE)
    private val STRING_LITERAL_RX = Regex(""""([^"]*)"""")

    // `const val NAME[: String] = "value"` — captures the simple const name + its string value.
    private val CONST_RX = Regex("""const\s+val\s+([A-Za-z0-9_]+)\s*(?::\s*String\s*)?=\s*"([^"]*)"""")
    private val NAMED_RX = Regex("""@Named\s*\(\s*"([^"]*)"\s*\)""")
    private val PARAM_NAME_RX = Regex("""(?:^|\s)(?:val\s+|var\s+|vararg\s+)?([A-Za-z0-9_]+)\s*:""")
}
