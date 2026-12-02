package com.paperscrape.livewallpaper.engine

import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Two smaller things: the door lamps that light with the windows, and the distant houses on the gallery card, which
 * follows their switch as it follows every other.
 */
class LampsAndCardHousesTest {

    @Test
    fun `a lamp is paper by day and the lamp it always was at night`() {
        assertEquals(SceneObjectRenderer.LAMP_UNLIT, SceneObjectRenderer.lampBulbColour(0f))
        assertEquals(0, SceneObjectRenderer.lampGlowAlpha(0f))
        // Fully lit: the bulb and the glow every lamp had at night until v5.11.
        assertEquals(0xFFFFD97A.toInt(), SceneObjectRenderer.lampBulbColour(1f))
        assertEquals(150, SceneObjectRenderer.lampGlowAlpha(1f))
        // On the way, monotone: it lights as the glass does.
        var last = -1
        for (step in 0..10) {
            val alpha = SceneObjectRenderer.lampGlowAlpha(step / 10f)
            assertTrue(alpha >= last)
            last = alpha
        }
    }

    /**
     * The bar's lantern is glass since v5.11 (I-408): it was yellow in the fixed layer, lit at noon. Its
     * light is now in the bar's glass mask, which takes the window's colour -- cool by day, warm at
     * night, dark while the bar is closed -- and none of it is left yellow in the fixed layer.
     */
    @Test
    fun `the bar's lantern is in its glass, not in its fixed layer`() {
        // The chamfered bar carries no yellow but the lantern and its door's handle (its plaque's
        // emblem is red), so the solid yellow left in its fixed layer is the handle alone: a dot of
        // 0.9 units, a handful of sprite pixels, where the lantern was 4.4 x 5 units of them.
        val image = ImageIO.read(File(drawableDir(), "bar_chamfer_fx.png"))
        var yellow = 0
        for (y in 0 until image.height) for (x in 0 until image.width) {
            val argb = image.getRGB(x, y)
            if ((argb ushr 24) == 0xFF && (argb and 0xFFFFFF) == 0xF7CE64) yellow++
        }
        assertTrue("$yellow solid yellow pixels left in the chamfered bar's fixed layer", yellow < 40)
        val generator = File(repoRoot(), "tools/assets/buildings/vocab.py").readText()
        val lantern = generator.substring(generator.indexOf("def lantern("))
        assertTrue(lantern.substringBefore("\n\ndef ").contains("), GLASS, relief=relief"))
    }

    /**
     * The card stands the wallpaper's village ([DistantVillage]) on each of its mountains while *Distant houses* draws
     * any, and none otherwise: as many houses as the wallpaper's village holds at that amount, dark as the card's hour,
     * the card's snow on the top of the roofs under the winter palette, the bulbs hung while *Lights on the buildings* is on.
     */
    @Test
    fun `the card stands distant houses on its mountains only while the wallpaper would`() {
        val theme = ThemeCatalog.byId("autumn")
        val base = defaultCustomizationFor("autumn")
        fun villagesOn(c: SceneCustomization) = ThemePreviewScenes.forTheme(theme, c).peaks.count { it.village != null }
        assertEquals("off as it ships", 0, villagesOn(base))
        val on = base.copy(distantHouses = DistantHousesConfig(visible = true, density = 0.5f))
        val peaks = ThemePreviewScenes.forTheme(theme, on).peaks
        assertTrue("on: a village on every mountain", peaks.isNotEmpty() && peaks.all { it.village != null })
        assertEquals("none at 0 %", 0, villagesOn(on.copy(distantHouses = DistantHousesConfig(true, 0f))))
        val noMountains = on.copy(
            mountainsFront = on.mountainsFront.copy(visible = false),
            mountainsBack = on.mountainsBack.copy(visible = false),
        )
        assertEquals("nowhere to stand", 0, villagesOn(noMountains))
        // The wallpaper's count at the amount, from each mountain's own seed; the seeds differ mountain to mountain.
        for (peak in peaks) {
            val v = peak.village!!
            assertEquals("the wallpaper's house count", DistantVillage.houseCount(0.5f, v.seed), v.houses)
            assertTrue("two to six houses", v.houses in DistantVillage.FEWEST..DistantVillage.MOST)
        }
        assertEquals("one seed a mountain", peaks.size, peaks.map { it.village!!.seed }.toSet().size)
        // The night is the card's: 1 - dayBlend at the card's moment, which is night at the card's midnight and, on the
        // themes whose subject is the night (the horror sky, the fireworks, Halloween's night by day), at every hour.
        for (t in ThemeCatalog.ALL) for (forceNight in listOf(false, true)) {
            val c = defaultCustomizationFor(t.id).copy(distantHouses = DistantHousesConfig(visible = true, density = 1f))
            val cardNight = forceNight || c.nightOverDayActive()
            val night = 1f - ThemePreviewScenes.cardPhase(t, cardNight).dayBlend
            for (peak in ThemePreviewScenes.forTheme(t, c, forceNight = forceNight).peaks) {
                val v = peak.village!!
                assertEquals("${t.id}: the village's night", night.coerceIn(0f, 1f), v.night, 1e-6f)
                assertEquals("${t.id}: the village's bulbs follow the lights", c.christmasBuildingLightsEnabled, v.christmas)
                assertEquals("${t.id}: snow on the roofs only under the winter palette", c.winterColorsEnabled, v.snow != null)
            }
        }
    }

    /**
     * More houses as the amount grows, never fewer: from two at the lowest to six at full on every mountain of every card,
     * as the wallpaper's [DistantVillage.houseCount] gives them.
     */
    @Test
    fun `the card's villages grow with the amount`() {
        for (t in ThemeCatalog.ALL) {
            val base = defaultCustomizationFor(t.id)
            fun counts(d: Float) =
                ThemePreviewScenes.forTheme(t, base.copy(distantHouses = DistantHousesConfig(true, d))).peaks.map { it.village!!.houses }
            val steps = listOf(0.01f, 0.25f, 0.5f, 0.75f, 1f).map { counts(it) }
            if (steps.first().isEmpty()) continue
            for (k in 1 until steps.size) for (m in steps[k].indices) {
                assertTrue("${t.id}: fewer houses at a larger amount: ${steps.map { it[m] }}", steps[k][m] >= steps[k - 1][m])
            }
            assertTrue("${t.id}: two or three at the lowest", steps.first().all { it in 2..3 })
            assertTrue("${t.id}: six at full", steps.last().all { it == DistantVillage.MOST })
        }
    }

    private fun repoRoot(): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            if (File(dir, "app/src/main/res/drawable-nodpi").isDirectory) return dir
            dir = dir.parentFile
        }
        error("repository root not found from ${File(".").absolutePath}")
    }

    private fun drawableDir(): File = File(repoRoot(), "app/src/main/res/drawable-nodpi")
}
