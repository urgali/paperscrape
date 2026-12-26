package com.paperscrape.livewallpaper.engine

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * BCK-03: a number that is not a number cannot get into the scene, or into the store.
 *
 * `org.json` coerces strings to numbers, so a theme or backup file containing `"depthFraction":
 * "NaN"` reads back from it as [Double.NaN]. In the layout, every comparison against NaN is false,
 * so the object would stop being drawn or be drawn nowhere — and the value would be *persisted*,
 * so it would survive restarts and re-exports until somebody edited the key by hand.
 *
 * The first test here proves the premise rather than assuming it: `org.json` really does hand back
 * NaN for that string. The rest pin the two readers that stand in the way.
 */
class HostileNumberImportTest {

    @Test
    fun `org json really does turn the string NaN into a number`() {
        // The premise. If a future org.json stops doing this the readers below become belt and
        // braces rather than the fix, and this test says so out loud instead of quietly passing.
        val hostile = JSONObject("""{"x":"NaN","y":"Infinity","z":"-Infinity"}""")
        assertTrue("x", hostile.getDouble("x").isNaN())
        assertTrue("y", hostile.getDouble("y").isInfinite())
        assertTrue("z", hostile.getDouble("z").isInfinite())
    }

    @Test
    fun `a required field that is not finite makes the document malformed`() {
        for (poison in listOf("NaN", "Infinity", "-Infinity")) {
            val json = JSONObject("""{"depthFraction":"$poison"}""")
            val thrown = runCatching { json.requireFinite("depthFraction") }.exceptionOrNull()
            assertTrue(
                "a $poison depthFraction must be refused, not passed on",
                thrown is IllegalArgumentException,
            )
        }
    }

    @Test
    fun `a required field that is finite is read unchanged`() {
        val json = JSONObject("""{"depthFraction":0.375,"negative":-2.5}""")
        assertEquals(0.375f, json.requireFinite("depthFraction"), 1e-6f)
        assertEquals(-2.5f, json.requireFinite("negative"), 1e-6f)
    }

    /**
     * A value finite as a Double and infinite as the Float it is stored as.
     *
     * A reader that checked the Double and then narrowed it would pass `1e300` as Infinity, and the
     * next `JSONObject.put` of it would throw -- a 173-byte backup would close the app.
     * A real JSON number on purpose: this classpath's reference org.json reads
     * the *string* "NaN" as absent in `optDouble` (Android's reads it as NaN), so the optional-field
     * test above falls back here even without the check, and only a number reaches the check itself.
     */
    @Test
    fun `a number finite as a Double and infinite as a Float is not finite either`() {
        val json = JSONObject("""{"big":1e300,"small":-1e300}""")
        for (field in listOf("big", "small")) {
            assertEquals("optional $field must take the default", 0.5f, json.optFinite(field, 0.5f), 1e-6f)
            val thrown = runCatching { json.requireFinite(field) }.exceptionOrNull()
            assertTrue("a required $field must be refused, not passed on", thrown is IllegalArgumentException)
        }
        // And the largest Float is still a Float: the check is about infinity, not about size.
        assertEquals(Float.MAX_VALUE, JSONObject("""{"m":${Float.MAX_VALUE.toDouble()}}""").requireFinite("m"))
    }

    @Test
    fun `an optional field keeps working exactly as before for valid and missing values`() {
        // Backward compatibility, stated as a test: every payload written before this change must
        // read back identically. Only the values that were never legal change behaviour.
        val json = JSONObject("""{"density":0.25}""")
        assertEquals("a present value", 0.25f, json.optFinite("density", 0.5f), 1e-6f)
        assertEquals("a missing value", 0.5f, JSONObject("{}").optFinite("density", 0.5f), 1e-6f)
        assertEquals("zero is a value, not an absence", 0f, JSONObject("""{"d":0}""").optFinite("d", 0.5f), 1e-6f)
    }

    @Test
    fun `a whole layout carrying NaN is refused rather than half-imported`() {
        val layout = JSONObject(
            """
            {"staticObjects":[{"type":"HOUSE","depthFraction":"NaN","tileFractionX":0.5}],"cars":[]}
            """.trimIndent(),
        )
        val parsed = runCatching { sceneObjectLayoutFromJson(layout) }
        assertTrue("a layout with a NaN coordinate must not parse", parsed.isFailure)
    }

    @Test
    fun `a clean layout still parses`() {
        val layout = JSONObject(
            """
            {"staticObjects":[{"type":"HOUSE","depthFraction":0.4,"tileFractionX":0.5}],"cars":[]}
            """.trimIndent(),
        )
        val parsed = runCatching { sceneObjectLayoutFromJson(layout) }
        assertTrue("a valid layout must still parse: ${parsed.exceptionOrNull()}", parsed.isSuccess)
        assertEquals(1, parsed.getOrThrow().staticObjects.size)
    }
}
