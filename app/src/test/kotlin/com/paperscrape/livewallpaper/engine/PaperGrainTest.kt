package com.paperscrape.livewallpaper.engine

import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The crumpled paper ([PaperGrain], [PaperGrainTile]): its mean is exactly the colour without it over a whole tile
 * (the same on average, measured on 240 x 240 pixels, decision 2), its GPU copy wraps without a seam, and
 * the Canvas's grey is the overlay's neutral on average. The tile itself is checked against its generator by
 * `tools/assets/tests/test_paper_grain.py`.
 */
class PaperGrainTest {

    private val side = PaperGrainTile.SIDE
    private val bytes = PaperGrain.tileBytes()

    /** The tile's value at a point, −1..1 about 0 (u), as the shader reads it back. */
    private fun u(i: Int): Float = ((bytes[i].toInt() and 0xFF) - 128) / PaperGrainTile.ENCODE

    /** The overlay the shader and `PorterDuff.Mode.OVERLAY` lay, channel [c] (0..1) moved by [n]. */
    private fun overlay(c: Float, n: Float): Float = if (c < 0.5f) c * (1f + 2f * n) else c + 2f * n * (1f - c)

    @Test
    fun `the tile is 120 points square, its bytes average exactly 128 and none saturates`() {
        assertEquals(side * side, bytes.size)
        var sum = 0L
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            assertTrue("a byte at 0 or 255 would cut the paper", v in 1..254)
            sum += v
        }
        assertEquals(128L * side * side, sum)
        assertEquals(240, PaperGrain.TILE_PIXELS)
    }

    @Test
    fun `every colour keeps its mean over a whole tile, within one level of 255`() {
        var worst = 0.0
        for (level in 0..255) {
            val c = level / 255f
            var sum = 0.0
            for (i in bytes.indices) sum += (overlay(c, u(i) * PaperGrain.STRENGTH) * 255f).roundToInt().coerceIn(0, 255)
            worst = maxOf(worst, abs(sum / bytes.size - level))
        }
        assertTrue("worst mean moved by $worst levels", worst < 1.0)
    }

    @Test
    fun `the GPU copy repeats the first row and column after the last, so its wrap has no seam`() {
        val gl = PaperGrain.glTile()
        val n = PaperGrain.GL_SIDE
        assertEquals(side + 1, n)
        assertEquals(n * n, gl.size)
        for (y in 0..side) for (x in 0..side) {
            assertEquals("texel $x,$y", bytes[(y % side) * side + (x % side)], gl[y * n + x])
        }
    }

    @Test
    fun `the Canvas tile is the overlay's neutral grey on average`() {
        val px = PaperGrain.canvasPixels()
        assertEquals(side * side, px.size)
        var sum = 0.0
        for (p in px) {
            assertEquals("opaque", 0xFF, p ushr 24)
            val g = p and 0xFF
            assertEquals("grey", g, (p shr 8) and 0xFF)
            assertEquals("grey", g, (p shr 16) and 0xFF)
            sum += g
        }
        assertEquals(127.5, sum / px.size, 0.1)
    }

    /** That the canvas moved draws the paper moved is `CanvasGradientAllocationTest`'s, on the phone. */
    @Test
    fun `on the Canvas the paper moves with the street and still covers the whole frame`() {
        val source = listOf("", "app/").map { java.io.File("${it}src/main/kotlin/com/paperscrape/livewallpaper/engine/PaperRenderer.kt") }.first { it.isFile }
        val lines = source.readLines().map { it.trim() }
        val at = lines.indexOf("canvas.translate(paperShift, 0f)")
        assertEquals(
            listOf("canvas.save()", "canvas.translate(paperShift, 0f)", "canvas.drawRect(-paperShift, 0f, screenWidth - paperShift, screenHeight.toFloat(), paint)", "canvas.restore()"),
            lines.subList(at - 1, at + 3),
        )
    }

    @Test
    fun `the shader's map reads a texel back as the tile's value`() {
        val m = PaperGrain.glMap
        for (i in bytes.indices step 97) {
            val texel = (bytes[i].toInt() and 0xFF) / 255f
            assertEquals(u(i), texel * m[2] + m[3], 1e-5f)
        }
        // the texel centres: the tile's place 0..1 lands on texel 0.5 .. SIDE + 0.5 of SIDE + 1
        assertEquals(0.5f / (side + 1), m[1], 0f)
        assertEquals((side + 0.5f) / (side + 1), 1f * m[0] + m[1], 1e-6f)
    }
}
