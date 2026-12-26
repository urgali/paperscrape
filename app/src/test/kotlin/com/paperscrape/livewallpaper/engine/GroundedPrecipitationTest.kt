package com.paperscrape.livewallpaper.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **Rain and snow that stop on the ground** (decision 138, [GroundedPrecipitation]): where each drop lands, that the near
 * ones are drawn in the street's order, and the times and sizes of the splashes and rings (decision 138).
 */
class GroundedPrecipitationTest {

    private val w = 720
    private val h = 1440

    @Test
    fun `every drop lands once, the far ones above the street and the near ones from the street's top to the bottom, in order`() {
        for (seed in listOf(0, 1, 7, -991, 123456)) {
            for (lakeTop in listOf(Float.NaN, h * 0.50f, h * 0.60f)) {
                val p = GroundedPrecipitation()
                p.build(seed, w, h, lakeTop)
                val near = p.nearLines()
                assertEquals("seed $seed, lake $lakeTop: every candidate lands, far or near", GroundedPrecipitation.POOL, p.farCount() + near.size)
                val bandTop = h * SceneSpace.OBJECT_BAND_TOP_Y_FRACTION
                for (k in near.indices) {
                    assertTrue("seed $seed: a near drop above the street's top", near[k] >= bandTop - 0.01f)
                    assertTrue("seed $seed: a near drop below the screen", near[k] <= h * GroundedPrecipitation.BOTTOM_FRACTION + 0.01f)
                    if (k > 0) assertTrue("seed $seed: the near drops out of the street's order", near[k] >= near[k - 1])
                }
                // As many landing per screen row: the far share is the far ground's share of the ground's rows.
                val groundTop = if (lakeTop.isNaN()) {
                    SceneSpace.HILL_LAYER_TOP_FRACTION + SceneSpace.HILL_LAYER_HEIGHT_FRACTION * SceneSpace.HILL_CREST_CENTRE_FRACTION
                } else lakeTop / h
                val share = (SceneSpace.OBJECT_BAND_TOP_Y_FRACTION - groundTop) / (GroundedPrecipitation.BOTTOM_FRACTION - groundTop)
                assertEquals("seed $seed, lake $lakeTop: the far share", share, p.farCount() / GroundedPrecipitation.POOL.toFloat(), 0.08f)
            }
        }
    }

    @Test
    fun `the pool is the renderer's and the times are the chosen ones`() {
        assertEquals(PaperRenderer.PRECIPITATION_POOL_SIZE, GroundedPrecipitation.POOL)
        assertEquals(0.18f, GroundedPrecipitation.SPLASH_SECONDS)
        assertEquals(0.7f, GroundedPrecipitation.RING_SECONDS)
        assertEquals(1.6f, GroundedPrecipitation.SNOW_REST_SECONDS)
        assertEquals(0.45f, GroundedPrecipitation.MIN_SCALE)
    }

    /** A flake on the ground lies still where it struck: its sway is the one it struck at for as long as it rests. */
    @Test
    fun `a landed flake does not slide, and falls to where it lies`() {
        var most = 0f
        for (start in doubleArrayOf(0.0, 12.5, 86_400.25, 2_000_000.0)) for (k in 0..20) {
            val phase = k / 20f
            val struck = GroundedPrecipitation.flakeSway(SceneTime(start), phase, 0f)
            var since = 0f
            while (since < GroundedPrecipitation.SNOW_REST_SECONDS) {
                val now = SceneTime(start + since)
                assertEquals("phase $phase, $since s after it struck", struck, GroundedPrecipitation.flakeSway(now, phase, since), 0.002f)
                most = maxOf(most, kotlin.math.abs(GroundedPrecipitation.flakeSway(now, phase, 0f) - struck))
                since += 1f / 30f
            }
        }
        assertTrue("a flake still falling sways on", most > 1f)
        val lines = source("GroundedPrecipitation.kt")
        val falling = indexOf(lines, "val x = baseX + flakeSway(elapsed, phase[i], 0f) * sway * s")
        val lying = indexOf(lines, "val x = baseX + flakeSway(elapsed, phase[i], t - landedAt) * sway * s")
        assertTrue(lines[falling + 1].startsWith("sprites.drawDisc(canvas, x, head, r,"))
        assertTrue(lines[lying + 1].startsWith("sprites.drawDisc(canvas, x, landY - r, r,"))
    }

    private fun source(name: String): List<String> {
        var dir: File? = File(".").absoluteFile
        while (dir != null && !File(dir, "app/src/main").isDirectory && !File(dir, "src/main").isDirectory) dir = dir.parentFile
        val root = if (File(dir, "app/src/main").isDirectory) File(dir, "app/src/main") else File(dir, "src/main")
        return File(root, "kotlin/com/paperscrape/livewallpaper/engine/$name").readLines().map { it.trim() }
    }

    private fun indexOf(lines: List<String>, line: String, from: Int = 0): Int {
        for (i in from until lines.size) if (lines[i] == line) return i
        throw AssertionError("no line: $line")
    }

    @Test
    fun `the far drops after the hills, the near ones with the street back to front, the rest at the end`() {
        val r = source("PaperRenderer.kt")
        val hills = indexOf(r, "drawHillLayers(canvas, dayPhase)")
        val idle = indexOf(r, "groundedPrecipitation.idle()", hills)
        val hand = indexOf(r, "objectRenderer.precipitation = groundedPrecipitation", idle)
        val begin = indexOf(r, "drawPrecipitation(canvas, dayPhase, elapsedSeconds)", hand)
        val street = indexOf(r, "objectRenderer.draw(canvas, objectGroundGeometry, dayPhase.dayBlend, elapsedSeconds, screenWidth.toFloat(), screenHeight.toFloat(), dayPhase.hour24)", begin)
        val horseman = indexOf(r, "headlessHorsemanEffect.draw(canvas, elapsedSeconds, screenWidth.toFloat(), drawHorseman, drawThrownPumpkin)", street)
        indexOf(r, "groundedPrecipitation.endFrame()", horseman)
        assertEquals("one frame's precipitation is begun once", 1, r.count { it == "drawPrecipitation(canvas, dayPhase, elapsedSeconds)" })

        val s = source("SceneObjectRenderer.kt")
        val draw = indexOf(s, "fun draw(canvas: SceneCanvas, geom: GroundGeometry, dayBlend: Float, elapsedSeconds: SceneTime, screenWidth: Float, screenHeight: Float, hour24: Float = 12f) {")
        val ground = indexOf(s, "val groundY = screenHeight * SceneSpace.groundYFraction(r.drawDepth)", draw)
        assertEquals("before each object of the street", "precip?.drawUpTo(groundY)", s[ground + 2])
        val road = indexOf(s, "drawRoad(canvas, dayBlend, screenWidth, screenHeight, geom.shiftXWrapped, geom.tileWidth)", ground)
        assertEquals("before the road", "precip?.drawUpTo(screenHeight * SceneSpace.roadTopYFraction())", s[road - 1])
        val meadow = indexOf(s, "drawGroundFlowers(canvas, geom, screenWidth, screenHeight, near = true)", road)
        assertEquals("before the near row", "precip?.drawUpTo(screenHeight * SceneSpace.NEAR_MEADOW_TOP_Y_FRACTION)", s[meadow - 1])
        val near = indexOf(s, "val groundY = screenHeight * SceneSpace.nearRowFeetYFraction(r.spec.depthFraction)", indexOf(s, "private fun drawNearRow(", meadow))
        assertEquals("before each object of the near row", "precipitation?.drawUpTo(groundY)", s[near + 2])

        // The endless scene's street: every stretch on the screen back to front together, the drops in the same order.
        val endless = indexOf(s, "private fun drawEndless(e: EndlessStreet, canvas: SceneCanvas, geom: GroundGeometry, dayBlend: Float, elapsedSeconds: SceneTime, screenWidth: Float, screenHeight: Float, hour24: Float) {")
        val eStatic = indexOf(s, "e.child(best).endlessDrawStatic(cursor[best], canvas, geom, e.copy(best), dayBlend, elapsedSeconds, screenWidth, screenHeight)", endless)
        assertEquals("before each object of the stretches' streets", "precip?.drawUpTo(screenHeight * SceneSpace.groundYFraction(bestDepth))", s[eStatic - 1])
        val eRoad = indexOf(s, "drawRoad(canvas, dayBlend, screenWidth, screenHeight, geom.shiftXWrapped, geom.tileWidth)", eStatic)
        assertEquals("before the road", "precip?.drawUpTo(screenHeight * SceneSpace.roadTopYFraction())", s[eRoad - 1])
        val eMeadow = indexOf(s, "for (j in 0 until n) e.child(j).endlessDrawGround(canvas, geom, e.copy(j), screenWidth, screenHeight, near = true)", eRoad)
        assertEquals("before the near row", "precip?.drawUpTo(screenHeight * SceneSpace.NEAR_MEADOW_TOP_Y_FRACTION)", s[eMeadow - 1])
        val eNear = indexOf(s, "e.child(best).endlessDrawNear(cursor[best], canvas, geom, e.copy(best), dayBlend, elapsedSeconds, screenWidth, screenHeight)", eMeadow)
        assertEquals("before each object of the near rows", "precip?.drawUpTo(screenHeight * SceneSpace.nearRowFeetYFraction(bestDepth))", s[eNear - 1])
        assertEquals("the scene's renderer draws the stretches", 1,
            s.count { it == "endless?.let { drawEndless(it, canvas, geom, dayBlend, elapsedSeconds, screenWidth, screenHeight, hour24); return }" })
    }

    /**
     * **A crest that scrolls never moves a drop's cycle**: over the lake a far drop lands on the water or on the crest as
     * the crest scrolls past it, so its cycle is built on the same rest either way (the longer), and what it shows after
     * landing is the ground's own; away from the lake the rest is the ground's.
     */
    @Test
    fun `over the lake a far drop's cycle is the same on the water and on the crest`() {
        for (rain in listOf(true, false)) {
            assertEquals(
                "rain=$rain", GroundedPrecipitation.cycleRestSeconds(rain, farOverLake = true, onWater = true),
                GroundedPrecipitation.cycleRestSeconds(rain, farOverLake = true, onWater = false), 0f,
            )
            for (water in listOf(true, false)) {
                assertTrue("rain=$rain water=$water: the shown rest fits in the cycle's",
                    GroundedPrecipitation.restSeconds(rain, water) <= GroundedPrecipitation.cycleRestSeconds(rain, true, water))
                assertEquals("away from the lake the ground's own", GroundedPrecipitation.restSeconds(rain, water),
                    GroundedPrecipitation.cycleRestSeconds(rain, farOverLake = false, onWater = water), 0f)
            }
        }
        val source = source("GroundedPrecipitation.kt")
        assertTrue("the cycle is built on it",
            "val period = nominalFall + cycleRestSeconds(isRain, farOverLake = landsFar[i] && !lakeTopPx.isNaN(), onWater = onWater)" in source)
    }
}
