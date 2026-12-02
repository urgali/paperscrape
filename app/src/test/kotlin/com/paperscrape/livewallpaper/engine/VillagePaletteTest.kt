package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The village's colours are worked out once for a mountain colour, a night, a snow and the two wall colours
 * ([DistantVillage.palette]), not for every house: what is kept must be worked out again whenever any of the five
 * changes, and must be what each house would have worked out for itself. Since the 5.23 (decision 135) the walls are the
 * pair [DistantVillage.wallPair] gives with a fifth of the mountain, the roofs keep their own colour under the winter
 * palette too, and the snow is kept apart for the cap on top of them.
 */
class VillagePaletteTest {

    private val black = 0xFF000000.toInt()

    private fun wall(pair: Int, m: Int) = SceneColour.blendArgb(pair, m, 0.20f)

    private fun roof(paper: Int, m: Int, n: Float) = SceneColour.blendArgb(SceneColour.blendArgb(paper, m, 0.35f), black, 0.5f * n)

    private fun glass(m: Int, n: Float) = SceneColour.blendArgb(
        SceneColour.blendArgb(SceneColour.blendArgb(DistantVillage.WALL_CREAM, m, 0.20f), DistantVillage.GLASS_INK, 0.6f),
        SceneColour.blendArgb(SceneColour.blendArgb(m, black, 0.18f), black, 0.3f),
        n,
    )

    private fun lit(n: Float) = (255 * ((n - 0.3f) / 0.4f).coerceIn(0f, 1f)).toInt()

    /** One of the village's private kept values, read as the drawing reads it. */
    private fun kept(v: DistantVillage, name: String): Any? =
        DistantVillage::class.java.getDeclaredField(name).apply { isAccessible = true }.get(v)

    private class Step(val m: Int, val n: Float, val snow: Int, val w1: Int, val w2: Int)

    private fun assertHolds(v: DistantVillage, s: Step) {
        val at = "#%08x at %.2f, snow #%08x, walls #%08x #%08x".format(s.m, s.n, s.snow, s.w1, s.w2)
        assertEquals("wall 1 for $at", wall(s.w1, s.m), v.wallColourNow(0))
        assertEquals("wall 2 for $at", wall(s.w2, s.m), v.wallColourNow(1))
        val under = kept(v, "underColour") as IntArray
        assertEquals("under-paper 1 for $at", SceneColour.blendArgb(wall(s.w1, s.m), black, 0.25f), under[0])
        assertEquals("under-paper 2 for $at", SceneColour.blendArgb(wall(s.w2, s.m), black, 0.25f), under[1])
        assertEquals("glass for $at", glass(s.m, s.n), kept(v, "glassColour"))
        assertEquals("lit windows' alpha for $at", lit(s.n), kept(v, "litWindowAlpha"))
        assertEquals("the snow on the roofs for $at", s.snow, kept(v, "paletteSnow"))
        val doors = kept(v, "houseDoorColour") as IntArray
        for (p in DistantVillage.ROOF_COLOURS.indices) {
            // Decision 135: the roof keeps its colour with the snow too; the snow is only the cap on top.
            val r = roof(DistantVillage.ROOF_COLOURS[p], s.m, s.n)
            assertEquals("roof $p for $at", r, v.roofColourNow(p))
            if (s.snow != DistantVillage.NO_SNOW) assertNotEquals("roof $p is not the snow for $at", s.snow, v.roofColourNow(p))
            assertEquals("door under roof $p for $at", SceneColour.blendArgb(r, black, 0.2f), doors[p])
        }
        val church = roof(DistantVillage.CHURCH_ROOF, s.m, s.n)
        assertEquals("church roof for $at", church, kept(v, "churchRoofColour"))
        assertEquals("church door for $at", SceneColour.blendArgb(church, black, 0.2f), kept(v, "churchDoorColour"))
    }

    @Test
    fun `the colours follow each of the five inputs, and only them`() {
        val v = DistantVillage()
        val a = 0xFFC7BDAD.toInt()
        val b = 0xFFBFB1A6.toInt()
        val steps = listOf(
            Step(0xFF6A7F96.toInt(), 0f, DistantVillage.NO_SNOW, a, b),
            Step(0xFF6A7F96.toInt(), 0f, DistantVillage.NO_SNOW, a, b), // the same: kept
            Step(0xFF8A6F56.toInt(), 0f, DistantVillage.NO_SNOW, a, b), // a new mountain colour
            Step(0xFF8A6F56.toInt(), 0.6f, DistantVillage.NO_SNOW, a, b), // nightfall
            Step(0xFF8A6F56.toInt(), 1f, DistantVillage.NO_SNOW, a, b),
            Step(0xFF8A6F56.toInt(), 1f, 0xFFEFF3F7.toInt(), a, b), // the winter palette's snow, on top of the roofs
            Step(0xFF8A6F56.toInt(), 1f, 0xFFDDE4EC.toInt(), a, b), // the snow's colour at another hour
            Step(0xFF8A6F56.toInt(), 1f, 0xFFDDE4EC.toInt(), 0xFF584E43.toInt(), b), // a new wall 1
            Step(0xFF8A6F56.toInt(), 1f, 0xFFDDE4EC.toInt(), 0xFF584E43.toInt(), 0xFF4B3D39.toInt()), // a new wall 2
            Step(0xFF8A6F56.toInt(), 1f, DistantVillage.NO_SNOW, 0xFF584E43.toInt(), 0xFF4B3D39.toInt()), // the palette off again
            Step(0xFF6A7F96.toInt(), 0.25f, DistantVillage.NO_SNOW, a, b),
        )
        for (s in steps) {
            v.palette(s.m, s.n, s.snow, s.w1, s.w2)
            assertHolds(v, s)
        }
    }

    /**
     * The walls' pair (decision 135): **with *Same colours as Houses* on**, the houses' Color 1 and Color 2 at the hour's
     * blend a shade darker ([DistantVillage.HOUSE_SHADE]), as the houses' drawing shows them; **off**, the village's own
     * pair at the hour's blend, as they are. Nothing else enters it -- not the snow, not the Christmas lights, not the
     * theme: the same rule in every theme.
     */
    @Test
    fun `the walls wear the houses' pair a shade darker with the switch on, their own with it off, at every hour`() {
        val v = DistantVillage()
        val houses = SceneCustomization.DEFAULT.houses
        val own = DistantHousesConfig.OWN_COLOURS.copy(colorDay1 = 0xFF336699.toInt(), colorNight1 = 0xFF112233.toInt())
        val on = DistantHousesConfig(visible = true, density = 1f)
        val off = on.copy(coloursFromHouses = false, colours = own)
        for (n in listOf(0f, 0.25f, 0.5f, 0.9f, 1f)) {
            for (variant in 0..1) {
                val day = if (variant == 0) houses.colorDay1 else houses.colorDay2
                val night = if (variant == 0) houses.colorNight1 else houses.colorNight2
                val housesNow = SceneColour.blendArgb(night, day, 1f - n)
                assertEquals("houses' $variant at $n", SceneColour.blendArgb(housesNow, black, 0.18f), v.wallPair(on, houses, variant, n))
                val ownDay = if (variant == 0) own.colorDay1 else own.colorDay2
                val ownNight = if (variant == 0) own.colorNight1 else own.colorNight2
                assertEquals("own $variant at $n", SceneColour.blendArgb(ownNight, ownDay, 1f - n), v.wallPair(off, houses, variant, n))
            }
        }
        // Not the cream the 5.22 drew whatever the colours: the houses' factory pairs a shade darker, at noon and at
        // midnight, within three levels a channel of the village's own factory colours (the photos' #C7BDAD and #BFB1A6,
        // #584E43 and #4B3D39), so the switch moves nothing a theme ships by more than that.
        for ((n, photos) in listOf(0f to listOf(0xFFC7BDAD.toInt(), 0xFFBFB1A6.toInt()), 1f to listOf(0xFF584E43.toInt(), 0xFF4B3D39.toInt()))) {
            for (variant in 0..1) {
                val c = v.wallPair(on, houses, variant, n); val photo = photos[variant]
                for (shift in listOf(16, 8, 0)) assertTrue("#%08x against #%08x".format(c, photo), kotlin.math.abs((c ushr shift and 0xFF) - (photo ushr shift and 0xFF)) <= 3)
                assertEquals(photo, v.wallPair(off.copy(colours = DistantHousesConfig.OWN_COLOURS), houses, variant, n))
            }
        }
        assertNotEquals(DistantVillage.WALL_CREAM, v.wallPair(on, houses, 0, 0f))
        // The houses' colours changed by the user reach the walls with the switch on, and not with it off.
        val mine = houses.copy(colorDay1 = 0xFFAA2200.toInt())
        assertEquals(SceneColour.blendArgb(0xFFAA2200.toInt(), black, 0.18f), v.wallPair(on, mine, 0, 0f))
        assertEquals(own.colorDay1, v.wallPair(off, mine, 0, 0f))
    }

    /** The own palette as every theme ships it is the photos' colours, within three levels of the houses' factory pairs a shade darker (decision 135). */
    @Test
    fun `the village's own colours ship as the photos the maintainer chose`() {
        val own = DistantHousesConfig.OWN_COLOURS
        assertEquals(0xFFC7BDAD.toInt(), own.colorDay1)
        assertEquals(0xFF584E43.toInt(), own.colorNight1)
        assertEquals(0xFFBFB1A6.toInt(), own.colorDay2)
        assertEquals(0xFF4B3D39.toInt(), own.colorNight2)
        assertEquals(AutoColorMode.MANUAL, own.autoMode1)
        assertEquals(AutoColorMode.MANUAL, own.autoMode2)
    }
}
