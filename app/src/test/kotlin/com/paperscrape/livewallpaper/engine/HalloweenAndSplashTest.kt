package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two Halloween flags, and the arithmetic the dolphin's splash is triggered from.
 *
 * **Why the flags need a test at all.** Two settings hung off one boolean each stay internally
 * consistent, and the only way to see the coupling is to want one without the other and find it
 * unreachable. Halloween and the horror sky are the same shape of thing — a decoration layer and a
 * palette — so the property worth pinning is not that either works but that **all four
 * combinations of the two exist, and that neither reaches any of the other seasonal flags**.
 *
 * **Why the splash needs one.** Its trigger is derived from the leap's own phase rather than
 * remembered between frames, which is the whole reason it survives a surface change and a resume
 * mid-leap. That derivation is a piece of arithmetic with an off-by-a-half in it, and an off-by-a-
 * half puts the splash at the top of the arc instead of at the water. The tests below call the
 * renderer's own [PaperRenderer.splashProgressAt] on the leap's cycle read as `drawDolphin` reads it.
 */
class HalloweenAndSplashTest {

    // --- The flags -----------------------------------------------------------------------------

    private fun customization(
        halloween: Boolean = false,
        horrorSky: Boolean = false,
        winter: Boolean = false,
        christmas: Boolean = false,
        fall: Boolean = false,
    ) = defaultCustomizationFor(ThemeCatalog.ALL.first().id).copy(
        halloweenEnabled = halloween,
        horrorSkyEnabled = horrorSky,
        winterColorsEnabled = winter,
        christmasBuildingLightsEnabled = christmas, christmasTreeLightsEnabled = christmas, christmasFirsEnabled = christmas,
        fallColorsEnabled = fall,
    )

    @Test
    fun `both halloween flags are off by default`() {
        val defaults = SceneCustomization.DEFAULT
        assertFalse("Halloween must be opt-in, like every other seasonal decoration", defaults.halloweenEnabled)
        assertFalse("the horror sky must be opt-in too", defaults.horrorSkyEnabled)
    }

    @Test
    fun `only the halloween theme turns either flag on`() {
        for (theme in ThemeCatalog.ALL.filter { it.id != "halloween" }) {
            val defaults = defaultCustomizationFor(theme.id)
            assertFalse("${theme.id} enables Halloween by default", defaults.halloweenEnabled)
            assertFalse("${theme.id} enables the horror sky by default", defaults.horrorSkyEnabled)
        }
    }

    @Test
    fun `the halloween theme presents as halloween without touching a switch`() {
        val defaults = defaultCustomizationFor("halloween")
        assertTrue("choosing the theme must carve the moon", defaults.halloweenEnabled)
        assertTrue("choosing the theme must blacken the sky", defaults.horrorSkyEnabled)
    }

    @Test
    fun `presetting the two flags is not coupling them`() {
        // The theme seeds both; the user still owns both afterwards. Each has to be reachable in
        // either state from the theme's own starting point, or the preset has quietly become a
        // dependency.
        val seeded = defaultCustomizationFor("halloween")
        assertFalse(seeded.copy(halloweenEnabled = false).halloweenEnabled)
        assertTrue(seeded.copy(halloweenEnabled = false).horrorSkyEnabled)
        assertFalse(seeded.copy(horrorSkyEnabled = false).horrorSkyEnabled)
        assertTrue(seeded.copy(horrorSkyEnabled = false).halloweenEnabled)
    }

    @Test
    fun `the halloween theme leaves winter and christmas alone`() {
        val defaults = defaultCustomizationFor("halloween")
        assertFalse("bare branches are not a snowfall", defaults.winterColorsEnabled)
        assertFalse("October is not December", DecorationExclusion.christmasOn(defaults))
        assertFalse("bare branches are not autumn leaves", defaults.fallColorsEnabled)
        assertFalse(defaults.santaEnabled)
    }

    @Test
    fun `all four combinations of halloween and horror sky are expressible`() {
        val seen = mutableSetOf<Pair<Boolean, Boolean>>()
        for (halloween in listOf(false, true)) {
            for (horrorSky in listOf(false, true)) {
                val c = customization(halloween = halloween, horrorSky = horrorSky)
                seen += c.halloweenEnabled to c.horrorSkyEnabled
            }
        }
        assertEquals(
            "each flag must be reachable independently of the other, which is the reason there " +
                "are two of them",
            4, seen.size,
        )
    }

    @Test
    fun `halloween reaches none of the existing seasonal flags`() {
        val plain = customization()
        val spooky = customization(halloween = true, horrorSky = true)
        assertEquals(plain.winterColorsEnabled, spooky.winterColorsEnabled)
        assertEquals(DecorationExclusion.christmasOn(plain), DecorationExclusion.christmasOn(spooky))
        assertEquals(plain.fallColorsEnabled, spooky.fallColorsEnabled)
        assertEquals(plain.santaEnabled, spooky.santaEnabled)
    }

    @Test
    fun `winter and christmas stay reachable while halloween is on`() {
        val both = customization(halloween = true, winter = true, christmas = true)
        assertTrue(both.halloweenEnabled)
        assertTrue("a snowy Halloween is a scene somebody might want", both.winterColorsEnabled)
        assertTrue((both.christmasBuildingLightsEnabled && both.christmasTreeLightsEnabled && both.christmasFirsEnabled))
    }

    @Test
    fun `a theme carries both flags through a json round trip`() {
        val original = customization(halloween = true, horrorSky = true)
        val restored = sceneCustomizationFromJson(
            org.json.JSONObject(original.toJson().toString()),
        )
        assertTrue(restored.halloweenEnabled)
        assertTrue(restored.horrorSkyEnabled)
    }

    @Test
    fun `a theme saved before halloween existed loads with both flags off`() {
        val payload = org.json.JSONObject(customization().toJson().toString())
        payload.remove("halloweenEnabled")
        payload.remove("horrorSkyEnabled")
        val restored = sceneCustomizationFromJson(payload)
        assertFalse(restored.halloweenEnabled)
        assertFalse(restored.horrorSkyEnabled)
    }

    // --- The carved face, and the horror sky's own colours ------------------------------------

    /**
     * The carved face is drawn **only** while the flag is on, and off the same switch that strips
     * the tree crowns.
     *
     * `pumpkin_face` has no setting of its own: `halloweenEnabled`, per theme and in the backups,
     * is its setting. That holds only while the blit stays inside that branch -- a face drawn
     * unconditionally would be a pumpkin that is always a lantern and a flag that no longer says
     * what it says. Read off the renderer rather than asserted about a constant, because the
     * property is where the call sits.
     */
    @Test
    fun `the carved face is drawn only under the halloween flag`() {
        val body = rendererSource().readText()
            .substringAfter("private fun drawPumpkin(")
            .substringBefore("\n    private fun ")
        val faceAt = body.indexOf("R.drawable.pumpkin_face")
        val gateAt = body.indexOf("customization.halloweenEnabled")
        assertTrue("drawPumpkin must blit the face", faceAt >= 0)
        assertTrue("drawPumpkin must read the halloween flag", gateAt >= 0)
        assertTrue("the face must sit inside the halloween branch", gateAt < faceAt)
        // And on the body's own origin, which is what keeps the two registered without a second
        // constant to keep in step.
        assertTrue(
            "the face must be blitted at the body's own origin",
            body.contains("R.drawable.pumpkin_body, -19f, -30f") &&
                body.contains("R.drawable.pumpkin_face, -19f, -30f"),
        )
    }

    private fun rendererSource(): java.io.File {
        val suffix = "src/main/kotlin/com/paperscrape/livewallpaper/engine/SceneObjectRenderer.kt"
        var dir: java.io.File? = java.io.File(".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = java.io.File(dir, "$prefix$suffix")
                if (candidate.isFile) return candidate
            }
            dir = dir.parentFile
        }
        error("could not locate $suffix")
    }

    @Test
    fun `the horror sky is dark overhead and warm at the horizon at every hour`() {
        for (lift in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            val top = SkyGradient.horrorTop(lift)
            val low = SkyGradient.horrorBottom(lift)
            assertTrue("the top of the horror sky must stay near black at lift=$lift", luminance(top) < 0.14f)
            assertTrue("the horizon must stay bright at lift=$lift", luminance(low) > 0.25f)
            assertTrue(
                "the horizon must read as orange at lift=$lift, not as a neutral glow",
                red(low) > green(low) && green(low) > blue(low),
            )
        }
    }

    @Test
    fun `the horror sky still changes across a day`() {
        val night = SkyGradient.horrorBottom(0f)
        val day = SkyGradient.horrorBottom(1f)
        assertNotEquals(
            "a sky that never changed would stop the sun and the moon meaning anything",
            night, day,
        )
    }

    // --- The splash trigger --------------------------------------------------------------------

    /** The leap's place in its 0..1 cycle at [seconds], read with the same [SceneTime.cycle] call as `drawDolphin`. */
    private fun cyclePosition(seconds: Float, phase: Float): Float =
        SceneTime(seconds.toDouble()).cycle(
            PaperRenderer.DOLPHIN_LEAP_RATE / PaperRenderer.TWO_PI,
            phase * 6.28f / PaperRenderer.TWO_PI,
        )

    /** The leap's height as `drawDolphin` reads it: above zero, the body is out of the water. */
    private fun arc(seconds: Float, phase: Float): Float =
        SceneTime(seconds.toDouble()).sinAt(PaperRenderer.DOLPHIN_LEAP_RATE, phase * 6.28f)

    /** The renderer's splash at [seconds]: 0..1 inside a window, below zero (no splash drawn) outside both. */
    private fun splash(seconds: Float, phase: Float): Float =
        PaperRenderer.splashProgressAt(cyclePosition(seconds, phase))

    @Test
    fun `the splash fires on the way out as well as on the way back in`() {
        val phase = 0.23f
        val period = PaperRenderer.TWO_PI / PaperRenderer.DOLPHIN_LEAP_RATE
        val step = period / 8000f
        var previousAbove = arc(0f, phase) > 0f
        var exits = 0
        var entries = 0
        var t = step
        while (t < period * 2f) {
            val above = arc(t, phase) > 0f
            if (above != previousAbove) {
                assertTrue(
                    "a splash must be showing at every crossing of the surface",
                    splash(t, phase) >= 0f,
                )
                if (above) exits++ else entries++
            }
            previousAbove = above
            t += step
        }
        assertEquals("two exits in two periods", 2, exits)
        assertEquals("two re-entries in two periods", 2, entries)
    }

    @Test
    fun `each crossing fires exactly one splash and the two never merge`() {
        val phase = 0.71f
        val period = PaperRenderer.TWO_PI / PaperRenderer.DOLPHIN_LEAP_RATE
        var windows = 0
        var showing = false
        var lastProgress = -1f
        var t = 0f
        while (t < period) {
            val progress = splash(t, phase)
            if (progress >= 0f) {
                if (!showing) windows++
                showing = true
                assertTrue("progress runs forwards inside one window", progress > lastProgress)
                lastProgress = progress
                assertTrue(progress in 0f..1f)
            } else {
                showing = false
                lastProgress = -1f
            }
            t += period / 20000f
        }
        assertEquals("one splash out, one splash in, per leap", 2, windows)
    }

    @Test
    fun `the two windows cannot overlap`() {
        assertTrue(
            "a window as long as half a cycle would make the splash continuous",
            PaperRenderer.SPLASH_WINDOW_CYCLES < 0.5f,
        )
    }

    @Test
    fun `nothing is drawn between the two crossings`() {
        val phase = 0.44f
        val period = PaperRenderer.TWO_PI / PaperRenderer.DOLPHIN_LEAP_RATE
        val w = PaperRenderer.SPLASH_WINDOW_CYCLES
        var t = 0f
        while (t < period * 3f) {
            val u = cyclePosition(t, phase)
            val insideWindow = u < w || (u >= 0.5f && u < 0.5f + w)
            if (!insideWindow) {
                assertTrue(
                    "the splash must not follow the animal across the lake",
                    PaperRenderer.splashProgressAt(u) < 0f,
                )
            }
            t += 0.003f
        }
    }

    @Test
    fun `the first frame gives way to the second inside the window`() {
        assertTrue(
            "both frames must get some of the window, or one of the two sprites never shows",
            PaperRenderer.SPLASH_FRAME_SPLIT > 0f && PaperRenderer.SPLASH_FRAME_SPLIT < 1f,
        )
    }

    @Test
    fun `the splash is short enough to read as an impact`() {
        val period = PaperRenderer.TWO_PI / PaperRenderer.DOLPHIN_LEAP_RATE
        val seconds = PaperRenderer.SPLASH_WINDOW_CYCLES * period
        assertTrue("a splash lasting $seconds s would sit in the lake", seconds < 0.6f)
        assertTrue("a splash shorter than a couple of frames would flicker", seconds > 0.1f)
    }

    // --- helpers -------------------------------------------------------------------------------

    private fun red(c: Int) = (c ushr 16) and 0xFF
    private fun green(c: Int) = (c ushr 8) and 0xFF
    private fun blue(c: Int) = c and 0xFF
    private fun luminance(c: Int) = (0.299f * red(c) + 0.587f * green(c) + 0.114f * blue(c)) / 255f
}
