package com.paperscrape.livewallpaper.prefs

import com.paperscrape.livewallpaper.engine.defaultCustomizationFor
import com.paperscrape.livewallpaper.engine.toJsonString
import java.io.File
import java.util.Random
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The two documents that enter this app from outside must never throw on the way in.**
 *
 * `parseAppBackup` and `parseThemeShare` both promise a *result* -- `Ok` or `Failed` -- and never
 * an exception. That promise is load-bearing: both call sites are inside a `scope.launch { }` with
 * no `catch` (`ui/AdvancedScreen.kt`, `ui/ThemeGalleryScreen.kt`), so a `Throwable` escaping a
 * parser does not become an error message, it closes the settings screen.
 *
 * ### Why a fuzzer and not more example documents
 *
 * A break in that promise is found by *breaking* the documents, not by reading the code. A colour read
 * with `getInt`, which throws on a present-but-wrong value (a backup with `"colorDay1":"nope"`), among
 * siblings read with `optInt`, which does not, is a line out of step with a dozen others: exactly the
 * kind of thing example-based tests miss, because every example anybody thinks to write has an
 * integer there.
 *
 * **And it needs no attacker.** One character flipped at random is what a half-finished download
 * or an ageing SD card does. A backup is the thing you reach for when something has *already* gone
 * wrong; it is the worst possible moment for the app to vanish.
 *
 * ### What it does
 *
 * From one valid document per format, three passes. 12 000 rounds of one to four structural
 * mutations: values replaced by NULL, empty strings, lone surrogates, `NaN`, `Infinity`, `1e300`,
 * integers past the `Int` range, arrays where objects belong; only a mutation that descends below
 * the top level changes the document, about one round in seven. 8 000 byte-level rounds: random
 * truncations and a random character flipped, and 200 nested brackets spliced in. And then,
 * deterministically, **every number in the document** replaced in turn by `NaN`, `Infinity` and
 * ±`1e300`. A document met again unchanged is parsed once. Every escaping `Throwable` is counted,
 * pass by pass, and its first signature recorded under `build/reports/fuzz/`.
 *
 * ### Accepted means writable
 *
 * "Never throws" holds past the parser's `return`. A **173-byte backup** whose one house has
 * `"scale":1e300` is finite as a `Double`, so a finiteness check lets it through, and infinite as the
 * `Float` it becomes, so the import's own staging copy -- `CustomThemeData.toJsonString` -- would
 * throw `Forbidden numeric value: Infinity` a line later, outside any catch. So every document a
 * parser accepts is also **written back** here, the way the import is about to, and a throw there
 * counts exactly like a throw in the parser. `1e300` is among the mutations, and that file is pinned
 * by name below.
 *
 * **And the value among the mutations is not enough**: the structural pass reaches a number three
 * objects deep about once in fifty thousand mutations. The numeric pass walks every leaf instead.
 *
 * ### The mutation control is not optional
 *
 * A green at the first run proves nothing on its own -- "zero exceptions" and "the fuzzer never
 * reached the parser" look identical from here. `the fuzzer itself can go red` runs the same harness
 * against a deliberately unguarded parser and requires each of the three passes to go **red** on it.
 * If that one ever passes silently, the two above are worthless.
 *
 * A note on the classpath: `org.json:json` is a unit-test-only dependency (see
 * `app/build.gradle.kts`) and Android's own implementation is Harmony-derived, not identical. For
 * the general "never throws" shape the two implementations agree, and the JVM is where some 17 000
 * parses in under twenty seconds are affordable.
 */
class ImportParserFuzzTest {

    private val outDir = File("build/reports/fuzz")

    /** Structural mutations applied to a valid document. */
    private fun mutate(node: Any?, rnd: Random, depth: Int = 0): Any? {
        if (depth > 6) return node
        return when (rnd.nextInt(15)) {
            0 -> JSONObject.NULL
            1 -> ""
            2 -> " ￿\uD800" // lone surrogate + non-character
            3 -> Double.NaN.toString()
            4 -> "Infinity"
            5 -> Long.MIN_VALUE
            6 -> Int.MAX_VALUE.toLong() + 1L
            7 -> -1
            8 -> JSONArray()
            9 -> JSONObject()
            10 -> JSONArray(listOf(1, 2, 3))
            11 -> "x".repeat(4096)
            12 -> true
            // Finite as a Double, infinite as a Float: the value the 173-byte backup below
            // carries, and the one no other mutation here produces.
            13 -> 1e300
            else -> when (node) {
                is JSONObject -> {
                    val keys = node.keys().asSequence().toList()
                    if (keys.isEmpty()) {
                        node
                    } else {
                        val k = keys[rnd.nextInt(keys.size)]
                        node.put(k, mutate(node.opt(k), rnd, depth + 1))
                        node
                    }
                }
                is JSONArray -> {
                    if (node.length() == 0) {
                        node
                    } else {
                        val i = rnd.nextInt(node.length())
                        node.put(i, mutate(node.opt(i), rnd, depth + 1))
                        node
                    }
                }
                else -> node
            }
        }
    }

    /** How many `Throwable`s escaped each of the three passes. */
    private data class Escapes(val structural: Int, val bytes: Int, val numeric: Int) {
        val total: Int get() = structural + bytes + numeric
    }

    /**
     * Throws the three passes of mutations at [parse] and returns how many `Throwable`s escaped each.
     * With [stopAtFirstEscape] each pass ends at its first escape, all the mutation control needs.
     *
     * The seed is fixed so a failure is reproducible: a run that reports an escape can be replayed
     * exactly, and its document minimised. A document met again unchanged -- the valid one, which most
     * structural rounds hand back as it was, and the deeply nested one -- is parsed once: the parsers
     * keep no state, so the same text ends the same way every time.
     */
    private fun fuzz(name: String, valid: String, stopAtFirstEscape: Boolean = false, parse: (String) -> Any): Escapes {
        val rnd = Random(SEED)
        val log = StringBuilder()
        log.append("# import parser fuzz: $name\n# seed=$SEED structural rounds=$STRUCTURAL_ROUNDS byte rounds=$BYTE_ROUNDS\n")
        log.append("# valid document parses to: ${parse(valid)::class.java.simpleName}\n")
        val seen = HashSet<String>()
        var parsed = 0

        /** Parses [doc]; an escape's signature is logged the first time it is seen, with [where] it came from. */
        fun escapes(doc: String, pass: String, where: (Throwable) -> String): Boolean {
            parsed++
            try {
                val _ = parse(doc)
                return false
            } catch (t: Throwable) {
                val sig = "$pass ${t::class.java.name}: ${t.message}"
                if (seen.add(sig)) log.append("\nESCAPED $sig\n  ${where(t)}\n")
                return true
            }
        }

        // 1. structural mutations of a valid document. `mutate` at the top level hands back a replacement,
        // which the round drops, so only a mutation that descends changes the document: the rounds that change
        // nothing give the valid document's own text, parsed once here.
        val unchanged = JSONObject(valid).toString()
        var structural = if (escapes(unchanged, "STRUCT") { "the valid document as JSONObject writes it" }) 1 else 0
        var changed = 0
        for (round in 0 until STRUCTURAL_ROUNDS) {
            if (stopAtFirstEscape && structural > 0) break
            val root = JSONObject(valid)
            repeat(1 + rnd.nextInt(4)) { mutate(root, rnd) }
            val doc = root.toString()
            if (doc == unchanged) continue
            changed++
            val escaped = escapes(doc, "STRUCT") { t ->
                "at ${t.stackTrace.take(4).joinToString("\n     ")}\n  document (first 600 chars): ${doc.take(600)}"
            }
            if (escaped) structural++
        }
        log.append("\n# structural pass: $changed rounds changed the document\n")

        // 2. byte-level truncation and corruption of the valid document, and deep nesting spliced in: the
        // same text every time its draw comes up, so it is parsed once here, and the draw stays so the
        // truncations and the flips get the same random numbers.
        val deep = valid.dropLast(1) + ",\"deep\":" + "[".repeat(200) + "]".repeat(200) + "}"
        var bytes = if (escapes(deep, "DEEP") { "200 nested brackets under \"deep\"" }) 1 else 0
        for (round in 0 until BYTE_ROUNDS) {
            if (stopAtFirstEscape && bytes > 0) break
            val chars = valid.toCharArray()
            when (rnd.nextInt(3)) {
                0 -> { // truncate
                    val cut = rnd.nextInt(chars.size)
                    if (escapes(String(chars, 0, cut), "TRUNC") { "cut=$cut" }) bytes++
                }
                1 -> { // flip one character -- what a corrupted download looks like
                    val i = rnd.nextInt(chars.size)
                    chars[i] = rnd.nextInt(0x110000).toChar()
                    if (escapes(String(chars), "FLIP") { "index=$i" }) bytes++
                }
                else -> Unit // the deep nesting, parsed above
            }
        }

        // 3. every number in the document, replaced in turn by every hostile number.
        //
        // The structural pass above replaces a node *or* descends into it, one level at a time, so
        // a number three objects deep -- a house's density in a theme's customization -- is reached
        // about once in fifty thousand mutations. Walking the leaves makes reaching every number
        // certain rather than likely.
        var numeric = 0
        var numbers = 0
        leaves@ for (path in numericLeaves(JSONObject(valid))) {
            for (hostile in HOSTILE_NUMBERS) {
                if (stopAtFirstEscape && numeric > 0) break@leaves
                numbers++
                val root = JSONObject(valid)
                replaceAt(root, path, hostile)
                if (escapes(root.toString(), "NUMBER") { "at ${path.joinToString(".")} = $hostile" }) numeric++
            }
        }
        log.append("\n# numeric pass: $numbers documents, one hostile number each\n")

        log.append("\n# documents parsed: $parsed\n")
        log.append("# escaping throwables: structural $structural, byte-level $bytes, numeric $numeric (distinct signatures: ${seen.size})\n")
        outDir.mkdirs()
        File(outDir, "fuzz_$name.txt").writeText(log.toString())
        return Escapes(structural, bytes, numeric)
    }

    /**
     * Every number in [node] put into a JSON object as the `Float` an import reads it as, with no fallback: org.json
     * refuses a `Float` that is not finite, as the import's staging copy would refuse the 173-byte backup's `1e300`.
     */
    private fun writeNumbersAsFloats(node: Any?) {
        when (node) {
            is JSONObject -> node.keys().forEach { writeNumbersAsFloats(node.opt(it)) }
            is JSONArray -> for (i in 0 until node.length()) writeNumbersAsFloats(node.opt(i))
            is Number -> { val _ = JSONObject().put("n", node.toFloat()) }
        }
    }

    /** The path, key by key or index by index, to every number in [node]. */
    private fun numericLeaves(node: Any?, prefix: List<Any> = emptyList()): List<List<Any>> = when (node) {
        is JSONObject -> node.keys().asSequence().toList().flatMap { numericLeaves(node.opt(it), prefix + it) }
        is JSONArray -> (0 until node.length()).flatMap { numericLeaves(node.opt(it), prefix + it) }
        is Number -> listOf(prefix)
        else -> emptyList()
    }

    private fun replaceAt(root: Any, path: List<Any>, value: Any) {
        var node: Any = root
        for (step in path.dropLast(1)) node = if (node is JSONObject) node.get(step as String) else (node as JSONArray).get(step as Int)
        when (val last = path.last()) {
            is String -> (node as JSONObject).put(last, value)
            else -> (node as JSONArray).put(last as Int, value)
        }
    }

    private fun validBackup(): String {
        val themeId = "beach"
        return AppBackup(
            schemaVersion = AppBackup.SCHEMA_VERSION,
            appVersionName = "5.2",
            createdAtMillis = 1_700_000_000_000L,
            settings = AppBackup.BackupSettings(
                themeId = themeId,
                syncWithRealTime = true,
                useLocationForSunTimes = false,
                useCustomLocation = false,
                deviceLocationKind = "coarse",
                customLocationLatitude = 45.5f,
                customLocationLongitude = 9.2f,
                customLocationLabel = "Milano",
                liveWeatherEnabled = false,
                liveWeatherApiKey = "",
                weatherProviderId = "openmeteo",
                weatherApiComApiKey = "",
                openWeatherApiKey = "",
                automaticUpdateCheckEnabled = true,
                updateNotificationsEnabled = true,
                fixedHour = 12f,
                parallaxStrength = 0.5f,
                scrollBackground = true,
                swipeScroll = true,
                paperGrain = true,
                scrollSpeed = 1f,
                autoThemeByDate = false,
                seasonalCalendarJson = "",
            ),
            themeCustomizations = mapOf(themeId to defaultCustomizationFor(themeId)),
            customThemeData = com.paperscrape.livewallpaper.engine.CustomThemeData(),
        ).toJsonString()
    }

    private fun validThemeShare(): String {
        val themeId = "beach"
        return ThemeShare.of(
            sourceThemeId = themeId,
            name = "Fuzz fixture",
            customization = defaultCustomizationFor(themeId),
            appVersionName = "5.2",
            nowMillis = 1_700_000_000_000L,
        ).toJsonString()
    }

    /**
     * Parses [raw] and, if the backup is accepted, writes it back the two ways the app does: the
     * import's staging copy of the saved themes, and the whole document as "Export backup" would.
     */
    private fun parseAndWriteBackBackup(raw: String): Any {
        val parsed = parseAppBackup(raw)
        if (parsed is BackupParseResult.Ok) {
            parsed.backup.customThemeData.toJsonString()
            parsed.backup.toJsonString()
        }
        return parsed
    }

    /** The same for a shared theme: what the gallery holds after an accepted import is written back whole. */
    private fun parseAndWriteBackThemeShare(raw: String): Any {
        val parsed = parseThemeShare(raw)
        if (parsed is ThemeParseResult.Ok) parsed.share.toJsonString()
        return parsed
    }

    @Test
    fun `the assessment's 173-byte backup is taken without closing the app`() {
        // Byte for byte a 173-byte backup whose one house has a scale of 1e300.
        val raw = "{\"kind\":\"paperscrape-app-backup\",\"schemaVersion\":1,\"settings\":{}," +
            "\"customThemeSchemaVersion\":1,\"customThemes\":[{\"layout\":{\"staticObjects\":" +
            "[{\"type\":\"HOUSE\",\"scale\":1e300}]}}]}"
        assertEquals("the fixture is not the assessment's file", 173, raw.toByteArray().size)
        // It may be accepted (the one bad number falls back) or refused; what it may not do is throw.
        parseAndWriteBackBackup(raw)
    }

    @Test
    fun `a backup's own numbers fall back when they are not finite`() {
        // The five settings numbers take the default when they are not finite, as every number in
        // the theme half does: read raw, they would be accepted, stored, and then refused by every
        // export.
        //
        // Numbers, not the strings "NaN" and "Infinity". Measured: this classpath's reference
        // org.json answers `optDouble` on the string "NaN" with the default, where Android's reads
        // it as NaN (see `requireFinite` in CustomThemeData.kt) -- so a string here would pass on the JVM
        // without the fallback. ±1e300 is a number to both, and infinite only once it is a Float.
        val raw = validBackup().let { JSONObject(it) }.apply {
            getJSONObject("settings").apply {
                put("fixedHour", 1e300)
                put("scrollSpeed", -1e300)
                put("customLocationLatitude", 1e300)
                put("customLocationLongitude", -1e300)
                put("parallaxStrength", 1e300)
            }
        }.toString()
        val parsed = parseAppBackup(raw)
        assertTrue("a readable backup was refused for one bad number", parsed is BackupParseResult.Ok)
        val settings = (parsed as BackupParseResult.Ok).backup.settings
        val defaults = WallpaperSettings()
        assertEquals(defaults.fixedHour, settings.fixedHour)
        assertEquals(defaults.scrollSpeed, settings.scrollSpeed)
        assertEquals(defaults.customLocationLatitude, settings.customLocationLatitude)
        assertEquals(defaults.customLocationLongitude, settings.customLocationLongitude)
        assertEquals(defaults.parallaxStrength, settings.parallaxStrength)
        parsed.backup.toJsonString()
    }

    @Test
    fun `a mutated backup is refused, never thrown on`() {
        val valid = validBackup()
        assertTrue("the fixture itself must parse, or the fuzzer starts from nothing", parseAppBackup(valid) is BackupParseResult.Ok)
        val escapes = fuzz("backup", valid) { parseAndWriteBackBackup(it) }
        assertEquals(
            "parseAppBackup let a Throwable escape -- its call site has no catch, so this closes the " +
                "settings screen while the user is restoring a backup. $escapes. See build/reports/fuzz/fuzz_backup.txt",
            0,
            escapes.total,
        )
    }

    @Test
    fun `a mutated shared theme is refused, never thrown on`() {
        val valid = validThemeShare()
        assertTrue("the fixture itself must parse, or the fuzzer starts from nothing", parseThemeShare(valid) is ThemeParseResult.Ok)
        val escapes = fuzz("themeshare", valid) { parseAndWriteBackThemeShare(it) }
        assertEquals(
            "parseThemeShare let a Throwable escape -- its call site has no catch, so this closes the " +
                "theme gallery. $escapes. See build/reports/fuzz/fuzz_themeshare.txt",
            0,
            escapes.total,
        )
    }

    /**
     * The two tests above are only worth their green if this harness can go red, pass by pass.
     *
     * Same fuzzer, pointed at a deliberately unguarded parser: the raw `JSONObject(...)` constructor,
     * which a truncation breaks; a `getString` of a field the structural mutations replace; and every
     * number written back as a `Float` with no fallback, which the numeric pass's `1e300` breaks. A zero
     * in a pass means that pass is not reaching its target and the greens above prove nothing about it.
     * Each pass stops at its first escape.
     */
    @Test
    fun `the fuzzer itself can go red`() {
        val valid = validBackup()
        val escapes = fuzz("mutation_control", valid, stopAtFirstEscape = true) { raw ->
            // No runCatching, and `getString` throws where `optString` would not.
            val root = JSONObject(raw)
            writeNumbersAsFloats(root)
            root.getString("kind")
        }
        for ((pass, count) in listOf("structural" to escapes.structural, "byte-level" to escapes.bytes, "numeric" to escapes.numeric)) {
            assertTrue(
                "MUTATION CONTROL FAILED: the $pass pass found no escape even against an unguarded parser, " +
                    "so the greens in this class prove nothing about it. $escapes",
                count > 0,
            )
        }
    }

    private companion object {
        /** Fixed, so a failing run is replayable character for character. */
        const val SEED = 20260916L

        /** The structural pass's rounds and the byte-level pass's. */
        const val STRUCTURAL_ROUNDS = 12_000
        const val BYTE_ROUNDS = 8_000

        /**
         * What the numeric pass puts in place of each number: the two non-finite strings Android's
         * `org.json` coerces (this classpath's reference implementation coerces them in `getDouble`
         * only, and reads them as absent in `optDouble`), and the two values that are finite as a
         * Double and infinite as a Float, which are numbers to both.
         */
        val HOSTILE_NUMBERS: List<Any> = listOf("NaN", "Infinity", 1e300, -1e300)
    }
}
