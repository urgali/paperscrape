package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.floor

/**
 * **The endless scene stays precise after 30 days, a year, ten years and a hundred at the fastest** (*Scroll speed* 100 %,
 * *Parallax strength* 2, 720 px). The position is `PaperRenderer.continuousScrollAccum`, a `Double` that grows
 * `deltaSeconds * scrollSpeed * 0.04` a frame and is kept as text ([SceneState]); the street's shift is
 * `-progress * width * parallax` in a `Double`, its remainder on the tile and the copy's number (`scrollTileBias`) worked out
 * from it by `PaperRenderer.wrappedShift` and `tilesTakenOff`, the two the renderer calls. For each age: a thousand frames added one at a time against the exact sum,
 * a frame's step on the screen against the exact step, the copy's number against the exact one, two neighbouring stretches told
 * apart, the hills' crest continuous at the seam, and the position after the thousand frames written as [SceneState] writes
 * it and read back unchanged (each age itself is a whole number a `Float` holds exactly; the position after it is not).
 */
class EndlessPrecisionTest {

    private val w = 720.0
    private val parallax = 0.15 * 2
    private val tile = 2 * w
    private val perSecond = 1.0 * 0.04
    private val dt = 1f / 30f

    private fun shift(p: Double): Float = PaperRenderer.wrappedShift(-p * w * parallax, tile.toFloat())

    private fun bias(p: Double): Int = PaperRenderer.tilesTakenOff(-p * w * parallax, shift(p), tile.toFloat())

    @Test
    fun `thirty days, a year, ten years, a hundred`() {
        val dir = java.nio.file.Files.createTempDirectory("scene-state").toFile()
        SceneState.forgetForTest()
        SceneState.loadFrom(dir)
        try {
            for ((label, seconds) in listOf("30 days" to 30 * 86400.0, "1 year" to 365 * 86400.0, "10 years" to 3650 * 86400.0, "100 years" to 36500 * 86400.0)) {
                val p0 = seconds * perSecond
                var p = p0
                repeat(1000) { p += dt * 1f * 0.04 }
                val exact = p0 + 1000 * (dt.toDouble() * 0.04f)
                val drift = abs(p - exact) * w * parallax
                val step = abs(shift(p0 + dt * 0.04).toDouble() - shift(p0)).let { if (it > tile / 2) tile - it else it }
                val exactStep = dt * 0.04 * w * parallax
                val copies = p0 * w * parallax / tile
                val b = bias(p0)
                val crestA = EndlessHills.crestYFraction(4242, -b - 1, 0.75f - 1e-4f, 1f)
                val crestB = EndlessHills.crestYFraction(4242, -b, -0.25f, 1f)
                assertTrue("$label drift $drift", drift < 0.01)
                assertEquals("$label step", exactStep, step, 1e-3)
                assertTrue("$label copy number $b against ${-floor(copies)}", abs(b + floor(copies)) <= 1)
                assertEquals("$label crest seam", crestA, crestB, 1e-3f)
                assertNotEquals(SceneSalt.stretchSalt(4242, SceneSalt.LAYER_STREET, -b), SceneSalt.stretchSalt(4242, SceneSalt.LAYER_STREET, -b + 1))
                // Kept as the writer keeps it, read back as the reader reads it. Set without [SceneState.save], which would wake
                // the writer's thread: a write of the age before, late, could land after this one.
                SceneState.setForTest(4242, p)
                SceneState.writeNowForTest()
                assertEquals("$label position kept", 4242 to p, SceneState.parse(java.io.File(dir, SceneState.FILE)))
            }
        } finally {
            SceneState.forgetForTest()
            dir.deleteRecursively()
        }
    }

    /** The layer is drawn from [PaperRenderer.wrappedShift], never right of the screen's edge, and the copies' numbers make up the rest. */
    @Test
    fun `the shift stays within one tile to the left, and the tiles taken off are the rest, whichever way the scene moved`() {
        val far = (1..500).map { -it * 1440.0 - it * 0.7 } // where a remainder rounded to a Float leaves the count a hair short of whole
        for (unwrapped in listOf(0.0, -0.5, -719.0, -1439.0, -1440.0, -1441.0, 0.5, 721.0, 1441.0) + far) {
            val s = PaperRenderer.wrappedShift(unwrapped, 1440f)
            assertTrue("$unwrapped: $s", s > -1440f && s <= 0f)
            assertEquals("$unwrapped", unwrapped, s + PaperRenderer.tilesTakenOff(unwrapped, s, 1440f) * 1440.0, 1e-3)
        }
    }
}
