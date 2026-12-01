package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The village's colours are worked out once for a mountain colour, a night and a snow ([DistantVillage.palette]), not for
 * every house: what is kept must be worked out again whenever any of the three changes, and must be what each house would
 * have worked out for itself.
 */
class VillagePaletteTest {

    private val black = 0xFF000000.toInt()

    private fun wall(m: Int, n: Float) =
        SceneColour.blendArgb(SceneColour.blendArgb(DistantVillage.WALL_CREAM, m, 0.20f), SceneColour.blendArgb(m, black, 0.18f), n)

    private fun roof(paper: Int, m: Int, n: Float, snow: Int) =
        if (snow != DistantVillage.NO_SNOW) snow else SceneColour.blendArgb(SceneColour.blendArgb(paper, m, 0.35f), black, 0.5f * n)

    private fun glass(m: Int, n: Float) = SceneColour.blendArgb(
        SceneColour.blendArgb(SceneColour.blendArgb(DistantVillage.WALL_CREAM, m, 0.20f), DistantVillage.GLASS_INK, 0.6f),
        SceneColour.blendArgb(SceneColour.blendArgb(m, black, 0.18f), black, 0.3f),
        n,
    )

    private fun lit(n: Float) = (255 * ((n - 0.3f) / 0.4f).coerceIn(0f, 1f)).toInt()

    /** One of the village's private kept values, read as the drawing reads it. */
    private fun kept(v: DistantVillage, name: String): Any? =
        DistantVillage::class.java.getDeclaredField(name).apply { isAccessible = true }.get(v)

    private fun assertHolds(v: DistantVillage, m: Int, n: Float, snow: Int) {
        val at = "#%08x at %.2f, snow #%08x".format(m, n, snow)
        assertEquals("walls for $at", wall(m, n), v.wallColourNow())
        assertEquals("under-paper for $at", SceneColour.blendArgb(wall(m, n), black, 0.25f), kept(v, "underColour"))
        assertEquals("glass for $at", glass(m, n), kept(v, "glassColour"))
        assertEquals("lit windows' alpha for $at", lit(n), kept(v, "litWindowAlpha"))
        val doors = kept(v, "houseDoorColour") as IntArray
        for (p in DistantVillage.ROOF_COLOURS.indices) {
            val r = roof(DistantVillage.ROOF_COLOURS[p], m, n, snow)
            assertEquals("roof $p for $at", r, v.roofColourNow(p))
            assertEquals("door under roof $p for $at", SceneColour.blendArgb(r, black, 0.2f), doors[p])
        }
        val church = roof(DistantVillage.CHURCH_ROOF, m, n, snow)
        assertEquals("church roof for $at", church, kept(v, "churchRoofColour"))
        assertEquals("church door for $at", SceneColour.blendArgb(church, black, 0.2f), kept(v, "churchDoorColour"))
    }

    @Test
    fun `the colours follow each of the three inputs, and only them`() {
        val v = DistantVillage()
        val steps = listOf(
            Triple(0xFF6A7F96.toInt(), 0f, DistantVillage.NO_SNOW),
            Triple(0xFF6A7F96.toInt(), 0f, DistantVillage.NO_SNOW), // the same: kept
            Triple(0xFF8A6F56.toInt(), 0f, DistantVillage.NO_SNOW), // a new mountain colour
            Triple(0xFF8A6F56.toInt(), 0.6f, DistantVillage.NO_SNOW), // nightfall
            Triple(0xFF8A6F56.toInt(), 1f, DistantVillage.NO_SNOW),
            Triple(0xFF8A6F56.toInt(), 1f, 0xFFEFF3F7.toInt()), // the winter palette's snow on the roofs
            Triple(0xFF8A6F56.toInt(), 1f, 0xFFDDE4EC.toInt()), // the snow's colour at another hour
            Triple(0xFF8A6F56.toInt(), 1f, DistantVillage.NO_SNOW), // the palette off again
            Triple(0xFF6A7F96.toInt(), 0.25f, DistantVillage.NO_SNOW),
        )
        for ((m, n, snow) in steps) {
            v.palette(m, n, snow)
            assertHolds(v, m, n, snow)
        }
    }
}
