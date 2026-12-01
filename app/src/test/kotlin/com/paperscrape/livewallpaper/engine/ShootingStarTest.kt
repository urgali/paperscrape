package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The shooting stars are varied, about one in three minutes, and only while the stars show** ([ShootingStars], all
 * pure functions of the scene clock, decision 114): in each period of [ShootingStars.PERIOD_SECONDS] one star, in some
 * periods a second [ShootingStars.SECOND_DELAY] later, each with its own heading, length, duration and size; none by
 * day, none with *Show Stars* or *Shooting stars* off, the same star for the same moment; on in every theme as it
 * ships, and in a theme file that does not carry the switch.
 */
class ShootingStarTest {

    private val period = ShootingStars.PERIOD_SECONDS

    /** The periods swept: the first ones, where a fresh engine's clock is, and some far along. */
    private val periods: List<Long> = (0L until 400L) + listOf(1_000L, 54_321L, 9_999_999L)

    /** The moments of [index]'s period, every [STEP] s, counted rather than summed so none drifts. */
    private fun momentsOf(index: Long): Sequence<Double> {
        val steps = (period / STEP).toInt()
        return (0 until steps).asSequence().map { index * period + it * STEP }
    }

    @Test
    fun `one star a period, a second in some, each lasting 0_6 to 1_5 seconds`() {
        var pairs = 0
        for (index in periods.take(200)) {
            for (n in 0..1) {
                var runs = 0
                var inRun = false
                var samples = 0
                for (t in momentsOf(index)) {
                    val p = ShootingStars.progress(t, n)
                    val crossing = p >= 0f
                    if (crossing) {
                        assertTrue("period $index star $n at $t: progress $p", p <= 1f)
                        samples++
                        if (!inRun) runs++
                    }
                    inRun = crossing
                }
                val expectedRuns = if (n == 0 || ShootingStars.hasSecond(index)) 1 else 0
                assertEquals("period $index star $n: $runs crossings", expectedRuns, runs)
                if (runs == 1) {
                    val expected = (ShootingStars.durationSeconds(index, n) / STEP).toInt()
                    assertTrue("period $index star $n: $samples samples", samples in expected - 1..expected + 1)
                }
            }
            if (ShootingStars.hasSecond(index)) pairs++
        }
        // About three periods in ten have a pair: not none, not all.
        assertTrue("$pairs pairs in 200 periods", pairs in 40..80)
    }

    @Test
    fun `each star sets off between 15 and 75 percent of its period and ends inside it`() {
        for (index in periods) {
            val start = ShootingStars.startSeconds(index)
            val into = start - index * period
            assertTrue("period $index: sets off ${into}s in", into >= 0.15 * period - 1e-6 && into <= 0.75 * period + 1e-6)
            assertTrue("period $index: ends past its period", into + ShootingStars.SECOND_DELAY + 1.5 < period)
            assertEquals(index, ShootingStars.period(start))
            assertEquals("at its start it is at the start", 0f, ShootingStars.progress(start, 0), 1e-4f)
            assertEquals(-1f, ShootingStars.progress(start - 0.01, 0), 0f)
            assertEquals(-1f, ShootingStars.progress(start + ShootingStars.durationSeconds(index, 0) + 0.01, 0), 0f)
        }
    }

    /** Heading, length, duration, size and side are dealt: across the periods each takes its whole range. */
    @Test
    fun `heading, length, duration and side change from star to star`() {
        val headings = periods.map { ShootingStars.headingDegrees(it, 0) }
        val travels = periods.map { ShootingStars.travelUnits(it, 0) }
        val durations = periods.map { ShootingStars.durationSeconds(it, 0) }
        assertTrue(headings.all { it in 12f..50f } && headings.max() - headings.min() > 30f)
        assertTrue(travels.all { it in 150f..410f } && travels.max() - travels.min() > 200f)
        assertTrue(durations.all { it in 0.6f..1.5f } && durations.max() - durations.min() > 0.7f)
        val left = periods.count { ShootingStars.leftward(it, 0) }
        assertTrue("$left of ${periods.size} head left", left in periods.size / 3..periods.size * 2 / 3)
    }

    @Test
    fun `the same moment draws the same star`() {
        for (index in periods) {
            val t = ShootingStars.startSeconds(index) + 0.37
            assertEquals(ShootingStars.progress(t, 0), ShootingStars.progress(t, 0), 0f)
            assertEquals(ShootingStars.leftward(index, 0), ShootingStars.leftward(index, 0))
            assertEquals(ShootingStars.startX(index, 0, 720f), ShootingStars.startX(index, 0, 720f), 0f)
        }
    }

    /** It sets off high in the sky, within the screen's width. */
    @Test
    fun `it sets off high in the sky`() {
        for (index in 0L until 2_000L) for (n in 0..1) {
            val x0 = ShootingStars.startX(index, n, 720f)
            val y0 = ShootingStars.startY(index, n, 1440f)
            assertTrue("period $index: x $x0", x0 in 0.15f * 720f..0.85f * 720f)
            assertTrue("period $index: y $y0", y0 in 0.05f * 1440f..0.30f * 1440f)
        }
    }

    @Test
    fun `never by day, brightest at night halfway across`() {
        for (step in 0..20) {
            val p = step / 20f
            assertEquals("by day at $p", 0f, ShootingStars.fade(p, dayBlend = 1f), 0f)
            assertEquals("past dusk at $p", 0f, ShootingStars.fade(p, dayBlend = 0.625f), 0f)
        }
        assertEquals(1f, ShootingStars.fade(0.5f, dayBlend = 0f), 1e-6f)
        assertEquals("outside its run", 0f, ShootingStars.fade(-1f, dayBlend = 0f), 0f)
        assertTrue("half as bright at dayBlend 0.3125", ShootingStars.fade(0.5f, dayBlend = 0.3125f) in 0.49f..0.51f)
    }

    @Test
    fun `never with Show Stars off, no star in the field, or Shooting stars off`() {
        assertTrue(PaperRenderer.shootingStarsDrawn(StarsConfig(visible = true, density = 1f, shooting = true)))
        assertFalse("Show Stars off", PaperRenderer.shootingStarsDrawn(StarsConfig(visible = false, density = 1f, shooting = true)))
        assertFalse("Shooting stars off", PaperRenderer.shootingStarsDrawn(StarsConfig(visible = true, density = 1f, shooting = false)))
        assertFalse("# of Stars at 0", PaperRenderer.shootingStarsDrawn(StarsConfig(visible = true, density = 0f, shooting = true)))
        // Above 0 the field always holds stars (decision 120): the first step draws four.
        assertTrue(PaperRenderer.shootingStarsDrawn(StarsConfig(visible = true, density = 0.01f, shooting = true)))
    }

    @Test
    fun `on in every theme as it ships, built-in and random`() {
        assertTrue(SceneCustomization.DEFAULT.stars.shooting)
        for (theme in ThemeCatalog.ALL) {
            assertTrue("${theme.id} ships without shooting stars", defaultCustomizationFor(theme.id).stars.shooting)
        }
        // A random theme's colours need Android's HSV on the JVM: a built-in's theme under the random id.
        val randomId = "random:12345"
        assertTrue(defaultCustomizationFor(randomId, ThemeCatalog.byId("autumn").copy(id = randomId)).stars.shooting)
    }

    @Test
    fun `a theme file carries the switch, and one without it reads it on`() {
        val off = SceneCustomization.DEFAULT.copy(stars = SceneCustomization.DEFAULT.stars.copy(shooting = false))
        val json = off.toJson()
        assertFalse(json.getJSONObject("stars").getBoolean("shooting"))
        assertFalse("written off, read back off", sceneCustomizationFromJson(org.json.JSONObject(json.toString())).stars.shooting)
        assertTrue("written on, read back on", sceneCustomizationFromJson(SceneCustomization.DEFAULT.toJson()).stars.shooting)
        // A file written before the switch: the stars' object without it, or no stars' object at all.
        val withoutField = org.json.JSONObject(json.toString()).apply { getJSONObject("stars").remove("shooting") }
        val read = sceneCustomizationFromJson(withoutField).stars
        assertTrue("a file without the switch reads it on", read.shooting)
        assertEquals("and the rest of the stars as written", off.stars.copy(shooting = true), read)
        val withoutStars = org.json.JSONObject(json.toString()).apply { remove("stars") }
        assertTrue(sceneCustomizationFromJson(withoutStars).stars.shooting)
    }

    private companion object {
        const val STEP = 0.01
    }
}
