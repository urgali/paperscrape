package com.paperscrape.livewallpaper.engine

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The star field of decision 120: *# of Stars* from 4 to 400 at equal steps (map A), every theme at 62 % (70 stars), a
 * stored value of the earlier linear meaning read as the stars it drew ("Stesse stelle"), the stars standing still as
 * the slider moves, the theme's own sky as the theme's data, and the rules of dusk and of the moon.
 */
class StarFieldTest {

    @Test
    fun `map A - none at 0, four at the first step, seventy at 62 percent, four hundred at the end`() {
        assertEquals(0, StarAmount.countFor(0f))
        assertEquals(0, StarAmount.countFor(-0.5f))
        assertEquals(4, StarAmount.countFor(0.0001f))
        assertEquals(4, StarAmount.countFor(0.01f))
        assertEquals(6, StarAmount.countFor(0.10f))
        assertEquals(13, StarAmount.countFor(0.25f))
        assertEquals(40, StarAmount.countFor(0.50f))
        assertEquals(70, StarAmount.countFor(StarAmount.FACTORY_DENSITY))
        assertEquals(126, StarAmount.countFor(0.75f))
        assertEquals(400, StarAmount.countFor(1f))
        assertEquals(400, StarAmount.countFor(1.5f))
        // Equal steps: every tenth of the slider multiplies the stars by about the same factor (100^0.1, 1.58).
        for (k in 1 until 10) {
            val ratio = StarAmount.countFor((k + 1) / 10f).toFloat() / StarAmount.countFor(k / 10f)
            assertTrue("step $k: x$ratio", ratio in 1.3f..1.9f)
        }
        var last = 0
        for (step in 0..1000) {
            val n = StarAmount.countFor(step / 1000f)
            assertTrue("never fewer as the slider rises ($step)", n >= last)
            last = n
        }
    }

    @Test
    fun `every theme ships at 62 percent, about seventy stars, random ones too`() {
        assertEquals(StarAmount.FACTORY_DENSITY, SceneCustomization.DEFAULT.stars.density, 0f)
        for (theme in ThemeCatalog.ALL) {
            assertEquals(theme.id, 70, StarAmount.countFor(defaultCustomizationFor(theme.id).stars.density))
        }
        val randomId = "random:777"
        assertEquals(70, StarAmount.countFor(defaultCustomizationFor(randomId, ThemeCatalog.byId("autumn").copy(id = randomId)).stars.density))
    }

    /** "Stesse stelle": every legacy value draws as many stars as it drew, 0 stays 0, one to four become the first step. */
    @Test
    fun `a stored legacy value keeps the number of stars it drew`() {
        assertEquals(0f, StarAmount.fromLegacy(0f), 0f)
        assertEquals("under 1/70 it drew none, and draws none", 0f, StarAmount.fromLegacy(1f / 71f), 0f)
        for (n in 1..70) {
            val legacy = n / 70f + 1e-4f
            val legacyCount = (70 * legacy).toInt()
            assertEquals(n, legacyCount)
            val count = StarAmount.countFor(StarAmount.fromLegacy(legacy))
            assertEquals("$n stars stored", maxOf(n, StarAmount.FEWEST), count)
        }
        assertEquals("the 5.21's factory sky, 1.0, is today's factory sky", 70, StarAmount.countFor(StarAmount.fromLegacy(1f)))
        assertEquals(28, StarAmount.countFor(StarAmount.fromLegacy(0.4f)))
    }

    /** Written back in the legacy meaning, an older build draws the same stars, up to its seventy. */
    @Test
    fun `the legacy value written beside the amount draws the same stars in an older build`() {
        for (step in 0..100) {
            val d = step / 100f
            val n = StarAmount.countFor(d)
            val olderCount = (70 * StarAmount.legacyOf(d)).toInt()
            assertEquals("at $step %", minOf(n, 70), olderCount)
        }
    }

    @Test
    fun `a theme file carries the amount, and a file with only the legacy density reads the stars it drew`() {
        val c = SceneCustomization.DEFAULT.copy(stars = StarsConfig(visible = true, density = 0.8f, shooting = true))
        val json = c.toJson()
        assertEquals(0.8, json.getJSONObject("stars").getDouble("amount"), 1e-6)
        assertEquals(StarAmount.legacyOf(0.8f).toDouble(), json.getJSONObject("stars").getDouble("density"), 1e-6)
        assertEquals(0.8f, sceneCustomizationFromJson(JSONObject(json.toString())).stars.density, 1e-6f)
        val legacy = JSONObject(json.toString()).apply { getJSONObject("stars").remove("amount"); getJSONObject("stars").put("density", 0.4) }
        assertEquals(28, StarAmount.countFor(sceneCustomizationFromJson(legacy).stars.density))
        val legacyNone = JSONObject(json.toString()).apply { getJSONObject("stars").remove("amount"); getJSONObject("stars").put("density", 0.0) }
        assertEquals(0f, sceneCustomizationFromJson(legacyNone).stars.density, 0f)
    }

    /** Moving the slider adds stars and moves none: the first n of the pool are the same at every count. */
    @Test
    fun `more stars add to the sky and move none`() {
        val few = StarField().apply { ensure(720, 1440, ThemeCatalog.AUTUMN.starSky, 0.3f) }
        val many = StarField().apply { ensure(720, 1440, ThemeCatalog.AUTUMN.starSky, 1f) }
        assertTrue(few.count < many.count)
        for (i in 0 until few.count) {
            assertEquals(few.xOf(i), many.xOf(i), 0f)
            assertEquals(few.yOf(i), many.yOf(i), 0f)
            assertEquals(few.kindOf(i), many.kindOf(i))
            assertEquals(few.sizeOf(i), many.sizeOf(i), 0f)
            assertEquals(few.colourOf(i), many.colourOf(i))
        }
    }

    /** Points, crosses and five-pointed stars, in the sky's four colours only, within the sky band. */
    @Test
    fun `the stars are paper points, crosses and five-pointed stars in the sky's colours`() {
        for (theme in ThemeCatalog.ALL) {
            val field = StarField().apply { ensure(720, 1440, theme.starSky, 1f) }
            val kinds = IntArray(3)
            for (i in 0 until field.count) {
                kinds[field.kindOf(i)]++
                assertTrue(theme.starSky.colours.contains(field.colourOf(i)))
                assertTrue(field.yOf(i) in 0f..1440f * StarField.SKY_BAND_FRACTION)
                assertTrue(field.sizeOf(i) <= StarField.STAR_REACH_MAX_UNITS)
                if (field.kindOf(i) == StarField.DOT) assertTrue(field.sizeOf(i) <= StarField.STAR_DOT_MAX_UNITS)
            }
            assertTrue("${theme.id}: mostly points ${kinds.toList()}", kinds[StarField.DOT] > field.count / 2)
            assertTrue("${theme.id}: crosses", kinds[StarField.CROSS] > 30)
            assertTrue("${theme.id}: five-pointed stars", kinds[StarField.STAR5] > 10)
        }
    }

    /** Each theme its own sky: a seed of its own and its colours, as the theme's data; random themes take one of them. */
    @Test
    fun `each theme its own sky, as its data, and a random theme one of theirs`() {
        val seeds = ThemeCatalog.ALL.map { it.starSky.seed }
        assertEquals("a seed each", ThemeCatalog.ALL.size, seeds.toSet().size)
        assertTrue(ThemeCatalog.CHRISTMAS.starSky.colours.contentEquals(StarSky.ICY_COLOURS))
        assertTrue(ThemeCatalog.HALLOWEEN.starSky.colours.contentEquals(StarSky.GOLD_COLOURS))
        assertTrue(ThemeCatalog.BEACH.starSky.colours.contentEquals(StarSky.WARM_COLOURS))
        assertTrue(ThemeCatalog.AUTUMN.starSky.colours.contentEquals(StarSky.PLAIN_COLOURS))
        val a = StarField().apply { ensure(720, 1440, ThemeCatalog.AUTUMN.starSky, 1f) }
        val b = StarField().apply { ensure(720, 1440, ThemeCatalog.WINTER.starSky, 1f) }
        assertNotEquals("two themes, two skies", a.xOf(0), b.xOf(0))
        val skies = ThemeCatalog.ALL.map { it.starSky }.toSet()
        val picked = (0 until 2_000).map { StarSky.forRandom("random:$it", ThemeCatalog.ALL) }
        assertTrue(picked.all { it in skies })
        assertTrue("random themes take more than one sky", picked.toSet().size > 6)
        // No case in the drawing: the renderer reads the sky from the theme.
        val renderer = java.io.File("src/main/kotlin/com/paperscrape/livewallpaper/engine/PaperRenderer.kt").readText()
        assertTrue(renderer.contains("theme.starSky"))
    }

    @Test
    fun `a saved theme keeps its sky, and one saved before the sky takes its built-in's`() {
        val theme = ThemeCatalog.HALLOWEEN
        val back = sceneThemeFromJson(JSONObject(theme.toJson().toString()))
        assertEquals(theme.starSky, back.starSky)
        val older = JSONObject(theme.toJson().toString()).apply { remove("starSkySeed"); remove("starSkyColours") }
        assertEquals(theme.starSky, sceneThemeFromJson(older).starSky)
        val custom = JSONObject(theme.toJson().toString()).apply { put("id", "custom:abc"); remove("starSkySeed"); remove("starSkyColours") }
        assertTrue(sceneThemeFromJson(custom).starSky in ThemeCatalog.ALL.map { it.starSky })
    }

    @Test
    fun `at dusk the largest come out first, one at a time`() {
        val field = StarField().apply { ensure(720, 1440, ThemeCatalog.AUTUMN.starSky, 1f) }
        val big = (0 until field.count).filter { field.sizeOf(it) > 6f }
        val small = (0 until field.count).filter { field.sizeOf(it) < 2f }
        val v = 0.35f
        val bigOut = big.count { StarField.duskVisibility(v, field.rankOf(it)) > 0f }.toFloat() / big.size
        val smallOut = small.count { StarField.duskVisibility(v, field.rankOf(it)) > 0f }.toFloat() / small.size
        assertTrue("at a third of the night: large out $bigOut, small $smallOut", bigOut > 0.5f && smallOut < 0.1f)
        assertEquals("all out at night", field.count, (0 until field.count).count { StarField.duskVisibility(1f, field.rankOf(it)) == 1f })
        assertEquals(0f, StarField.duskVisibility(0f, 0f), 0f)
    }

    @Test
    fun `near a bright moon the small stars vanish and the large dim`() {
        val r = 80f
        assertEquals("beyond its reach", 1f, StarField.moonKeep(1f, r * 5.1f, r, 1f), 0f)
        assertEquals("a new moon changes nothing", 1f, StarField.moonKeep(1f, r, r, 0f), 0f)
        assertEquals("a small star at the full moon vanishes", 0f, StarField.moonKeep(1.5f, 0f, r, 1f), 1e-6f)
        assertEquals("a large one dims", StarField.MOON_DIM_FLOOR, StarField.moonKeep(8f, 0f, r, 1f), 1e-6f)
        assertTrue(StarField.moonKeep(1.5f, r * 2.5f, r, 1f) < StarField.moonKeep(8f, r * 2.5f, r, 1f))
        assertEquals(1f, StarField.moonBrightness(0.5f), 0f)
        assertEquals(0f, StarField.moonBrightness(0f), 0f)
        assertEquals(0f, StarField.moonBrightness(1f), 0f)
    }

    /**
     * The breath a star is drawn at, over the whole swing of its sine: from 44 % to 100 %, never out (decisions 120 and
     * 155), and the drawing loop takes its alpha from it -- the line read whole, comments off.
     */
    @Test
    fun `never off - the breath stays between 44 and 100 percent`() {
        val breaths = (-1000..1000).map { StarField.breath(it / 1000f) }
        assertEquals(0.44f, breaths.min(), 1e-6f)
        assertEquals(1f, breaths.max(), 1e-6f)
        assertEquals(0.44f, StarField.breath(-1f), 1e-6f)
        assertEquals(1f, StarField.breath(1f), 1e-6f)
        val loop = java.io.File("src/main/kotlin/com/paperscrape/livewallpaper/engine/StarField.kt").readLines()
            .map { it.substringBefore("//").trim() }
        assertEquals(1, loop.count { it == "var a = vis * breath(time.sinAt(rate[i], phase[i]))" })
        assertEquals(0f, StarField.skyVisibility(1f), 0f)
        assertEquals(1f, StarField.skyVisibility(0f), 0f)
    }
}
