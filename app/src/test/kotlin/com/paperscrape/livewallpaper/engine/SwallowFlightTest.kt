package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How the swallows fly ([SwallowFlight], decision 107): each crossing starts
 * and ends wholly beyond the screen's edges, in the upper sky; a crossing's height and way are its own, so a bird does not
 * fly the same route twice; the beat runs through the six poses, glide included; and the scene's sky salt changes the flock.
 */
class SwallowFlightTest {

    private val w = 720
    private val h = 1440
    private val half = SwallowFlight.CANVAS_W_PX / 2f

    /** Bird [i]'s flight every 1/30 s for [seconds] from [seed]. */
    private fun flights(seed: Int, i: Int, seconds: Int): List<SwallowFlight.Flight> {
        val out = ArrayList<SwallowFlight.Flight>()
        for (frame in 0..seconds * 30) {
            val f = SwallowFlight.Flight()
            SwallowFlight.place(f, seed, i, SceneTime(frame / 30.0), w, h)
            out += f
        }
        return out
    }

    @Test
    fun `every crossing starts and ends beyond the edges, in the upper sky`() {
        for (i in 0 until PaperRenderer.BIRD_POOL_SIZE) {
            val all = flights(1234, i, 240)
            for (f in all) {
                assertTrue("bird $i in the upper sky: ${f.y}", f.y >= 0.03f * h - SwallowFlight.SWOOP_PX - 0.01f && f.y <= 0.30f * h)
            }
            for ((a, b) in all.zipWithNext()) {
                if (a.crossing == b.crossing) continue
                // A new crossing: the last frame of the old one and the first of the new are both off screen.
                assertTrue("bird $i leaves off screen: ${a.x}", a.x < -half || a.x > w + half)
                assertTrue("bird $i comes in off screen: ${b.x}", b.x < -half || b.x > w + half)
            }
        }
    }

    @Test
    fun `a new crossing takes a new height and its own way`() {
        val heights = HashSet<Int>()
        var left = 0
        var right = 0
        for (i in 0 until PaperRenderer.BIRD_POOL_SIZE) {
            for (f in flights(99, i, 600).distinctBy { it.crossing }) {
                heights += (f.y / 4f).toInt()
                if (f.leftward) left++ else right++
            }
        }
        assertTrue("heights: ${heights.size}", heights.size > 30)
        assertTrue("both ways: $left left, $right right", left > 10 && right > 10)
    }

    @Test
    fun `the beat runs through every pose and the glide`() {
        val poses = flights(7, 0, 30).map { it.pose }.toSet()
        assertEquals((0 until SwallowFlight.POSES.size).toSet(), poses)
    }

    @Test
    fun `the scene's sky salt changes the flock, a salt of 0 is the seed itself`() {
        val seed = 4321
        val f0 = SwallowFlight.Flight().also { SwallowFlight.place(it, seed xor SceneSalt.skySalt(0), 0, SceneTime(5.0), w, h) }
        val f1 = SwallowFlight.Flight().also { SwallowFlight.place(it, seed xor SceneSalt.skySalt(1), 0, SceneTime(5.0), w, h) }
        val plain = SwallowFlight.Flight().also { SwallowFlight.place(it, seed, 0, SceneTime(5.0), w, h) }
        assertEquals(plain.x, f0.x, 0f)
        assertTrue("another flock for another scene", f0.x != f1.x || f0.y != f1.y)
    }
}
