package com.paperscrape.livewallpaper.engine

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * **A theme that is not built in starts its towers and shops from the die** ([BuildingColourDice], thrown again while
 * a wall does not stand out from its ground by night or by day; a copy of a built-in from that theme's own colours;
 * `DESIGN_NOTES.md` §12, decision 53): [withStartingBuildingColours]. Without it such a theme would start from
 * [SceneCustomization.DEFAULT]'s slate, which a random theme's hills swallow at night about one time in eight
 * and Big City's hills swallow by day (3.8).
 *
 * Measured on the host over the whole space the random themes are drawn from,
 * and over a copy of every built-in theme.
 */
class StartingBuildingColoursTest {

    @After
    fun clear() = CustomThemeRegistry.update(CustomThemeData.EMPTY)

    private val shopVariants = listOf(SceneSpace.SceneVariant.RESTAURANT, SceneSpace.SceneVariant.SCHOOL, SceneSpace.SceneVariant.BAR)

    private fun ObjectVariantConfig.pair() = intArrayOf(colorDay1, colorNight1, colorDay2, colorNight2)

    private fun repoFile(path: String): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val f = File(dir, path)
            if (f.isFile) return f
            dir = dir.parentFile
        }
        error("not found: $path")
    }

    /**
     * `Color.HSVToColor` written out (it is a framework call, not mocked on the JVM): Skia's
     * `SkHSVToColor`, the arithmetic it delegates to, value rounded to a byte first.
     */
    private fun hsv(h: Float, s: Float, v: Float): Int {
        val value = (v.coerceIn(0f, 1f) * 255f).roundToInt()
        val sat = s.coerceIn(0f, 1f)
        if (sat == 0f) return (0xFF shl 24) or (value shl 16) or (value shl 8) or value
        val hue = ((h % 360f) + 360f) % 360f
        val hx = if (hue >= 360f) 0f else hue / 60f
        val w = floor(hx)
        val f = hx - w
        val p = ((1f - sat) * value).roundToInt()
        val q = ((1f - sat * f) * value).roundToInt()
        val t = ((1f - sat * (1f - f)) * value).roundToInt()
        val (r, g, b) = when (w.toInt()) {
            0 -> Triple(value, t, p)
            1 -> Triple(q, value, p)
            2 -> Triple(p, value, t)
            3 -> Triple(p, q, value)
            4 -> Triple(t, p, value)
            else -> Triple(value, p, q)
        }
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * The hill colours [RandomSceneGenerator] draws, read from its source so that this test follows the
     * generator: the farthest hill (the one `defaultCustomizationFor` takes) at `hsv(hillHue, S, V)` by
     * day and by night, the hue anywhere on the circle (a uniform sky hue plus one of six offsets).
     */
    private fun generatorHill(night: Boolean): Pair<Float, Float> {
        val source = repoFile("app/src/main/kotlin/com/paperscrape/livewallpaper/engine/RandomSceneGenerator.kt").readText()
        val block = Regex(if (night) """hillColorsNight = intArrayOf\(\s*hsv\(hillHue, ([0-9.]+)f, ([0-9.]+)f\)""" else """hillColorsDay = intArrayOf\(\s*hsv\(hillHue, ([0-9.]+)f, ([0-9.]+)f\)""")
        val m = requireNotNull(block.find(source)) { "RandomSceneGenerator's first hill is not hsv(hillHue, s, v) any more" }
        return m.groupValues[1].toFloat() to m.groupValues[2].toFloat()
    }

    @Test
    fun `every random theme starts its towers and shops clear of its own ground`() {
        val (sd, vd) = generatorHill(night = false)
        val (sn, vn) = generatorHill(night = true)
        val chosen = HashMap<String, Int>()
        var worstTower = Float.MAX_VALUE
        var worstShop = Float.MAX_VALUE
        var worstPublic = Float.MAX_VALUE
        var hue = 0f
        while (hue < 360f) {
            val day = hsv(hue, sd, vd)
            val night = hsv(hue, sn, vn)
            // What defaultCustomizationFor builds for a random theme before the rule: DEFAULT, the theme's
            // farthest hill, DEFAULT's mountains shown.
            val theme = ThemeCatalog.SUNSET.copy(
                id = "random:test", skyDay = intArrayOf(hsv(hue + 7f, 0.45f, 0.95f)),
                hillColorsDay = intArrayOf(day), hillColorsNight = intArrayOf(night),
            )
            val base = SceneCustomization.DEFAULT.copy(hillsColorDay = day, hillsColorNight = night)
            val c = base.withStartingBuildingColours(theme)
            assertTrue("hue $hue: the towers", BuildingGroundContrast.passes(c, SceneSpace.SceneVariant.TOWER))
            // A place among the houses is checked for both its groups: the shops' and the public buildings'.
            for (v in shopVariants) assertTrue("hue $hue: $v", BuildingGroundContrast.passes(c, v))
            for (v in shopVariants) assertTrue("hue $hue: the public buildings at $v", BuildingGroundContrast.passes(c, StorefrontGroup.PUBLIC, v))
            worstTower = minOf(worstTower, BuildingGroundContrast.margin(c, SceneSpace.SceneVariant.TOWER, c.buildings.pair()))
            worstShop = minOf(worstShop, BuildingGroundContrast.margin(c, SceneSpace.SceneVariant.RESTAURANT, c.shops.pair()))
            worstPublic = minOf(worstPublic, BuildingGroundContrast.margin(c, SceneSpace.SceneVariant.SCHOOL, c.publics.pair()))
            val key = "%08X".format(c.buildings.colorDay1)
            chosen[key] = (chosen[key] ?: 0) + 1
            hue += 0.5f
        }
        println("random themes, 720 hill hues: tower pairs chosen by day colour 1 $chosen; worst margin towers $worstTower, shops $worstShop, public buildings $worstPublic")
    }

    @Test
    fun `a copy of every built-in theme starts from that theme's own towers and shops`() {
        val copies = ThemeCatalog.ALL.map { theme ->
            val id = "custom:copy-${theme.id}"
            CustomThemeEntry(id, "Copy", theme.copy(id = id, displayName = "Copy"), SceneObjectCatalog.layoutFor(theme.id, theme.accentColor), defaultCustomizationFor(theme.id))
        }
        CustomThemeRegistry.update(CustomThemeData(customThemes = copies))
        for (theme in ThemeCatalog.ALL) {
            val c = defaultCustomizationFor("custom:copy-${theme.id}")
            assertArrayEquals("towers of a copy of ${theme.id}", builtInTowerColours(theme.id)!!.pair(), c.buildings.pair())
            assertArrayEquals("shops of a copy of ${theme.id}", builtInShopColours(theme.id)!!.pair(), c.shops.pair())
            assertArrayEquals("public buildings of a copy of ${theme.id}", builtInPublicColours(theme.id)!!.pair(), c.publics.pair())
            // Only the colours: the switch and the amount are the base's, not the built-in theme's own.
            assertEquals(SceneCustomization.DEFAULT.buildings.density, c.buildings.density)
        }
    }

    /**
     * Big City, by colour: [SceneCustomization.DEFAULT]'s slate is 3.8 from its hills by day; a copy of Big
     * City starts from its steel and sand, 20.6 or more (the mountains off, as Big City ships them).
     */
    @Test
    fun `a copy of Big City no longer starts from the slate its hills swallowed`() {
        val city = ThemeCatalog.byId("city")
        CustomThemeRegistry.update(
            CustomThemeData(
                customThemes = listOf(
                    CustomThemeEntry("custom:town", "Town", city.copy(id = "custom:town", displayName = "Town"), SceneObjectCatalog.layoutFor("city", city.accentColor), defaultCustomizationFor("city")),
                ),
            ),
        )
        val c = defaultCustomizationFor("custom:town")
        val asSaved = c.copy(mountainsFront = c.mountainsFront.copy(visible = false), mountainsBack = c.mountainsBack.copy(visible = false))
        assertTrue(BuildingGroundContrast.passes(asSaved, SceneSpace.SceneVariant.TOWER))
        assertTrue(BuildingGroundContrast.worstDeltaE(asSaved, SceneSpace.SceneVariant.TOWER, day = true) > 20f)
        assertTrue(c.buildings.colorDay1 != SceneCustomization.DEFAULT.buildings.colorDay1)
    }

    /**
     * A tower is chosen against the mountains it rises in front of, as the twelve's are measured (decision 46), and a shop
     * against the hills alone: a mountain shown in the colour the die gives the towers with the mountains hidden makes the
     * die roll on for the towers, and not for the shops.
     */
    @Test
    fun `the towers are chosen against the mountains they rise in front of`() {
        val theme = ThemeCatalog.SUNSET.copy(
            id = "random:mountains", skyDay = intArrayOf(0xFF102030.toInt()),
            hillColorsDay = intArrayOf(0xFF1E5E2E.toInt()), hillColorsNight = intArrayOf(0xFF061206.toInt()),
        )
        val hidden = SceneCustomization.DEFAULT.copy(
            hillsColorDay = 0xFF1E5E2E.toInt(), hillsColorNight = 0xFF061206.toInt(),
            mountainsFront = SceneCustomization.DEFAULT.mountainsFront.copy(visible = false),
            mountainsBack = SceneCustomization.DEFAULT.mountainsBack.copy(visible = false),
        )
        val tower = hidden.withStartingBuildingColours(theme).buildings
        val shown = hidden.copy(mountainsFront = hidden.mountainsFront.copy(visible = true, colorDay = tower.colorDay1, colorNight = tower.colorNight1))
        val c = shown.withStartingBuildingColours(theme)
        assertTrue("a tower the colour of the mountain behind it", c.buildings.colorDay1 != tower.colorDay1)
        assertTrue(BuildingGroundContrast.passes(c, SceneSpace.SceneVariant.TOWER))
        assertEquals("the shops do not stand before the mountains", hidden.withStartingBuildingColours(theme).shops, c.shops)
    }

    /** The twelve built-in themes are not touched by the rule: their pairs are the ones chosen for them. */
    @Test
    fun `a built-in theme keeps its own pairs`() {
        for (theme in ThemeCatalog.ALL) {
            val c = defaultCustomizationFor(theme.id)
            assertArrayEquals(theme.id, builtInTowerColours(theme.id)!!.pair(), c.buildings.pair())
            assertArrayEquals(theme.id, builtInShopColours(theme.id)!!.pair(), c.shops.pair())
        }
    }

    /** The die: the same theme on the same ground rolls the same colours; another theme, others. */
    @Test
    fun `the die rolls the same colours for the same theme and ground`() {
        val ground = SceneCustomization.DEFAULT.copy(hillsColorDay = 0xFF6A8F4E.toInt(), hillsColorNight = 0xFF1C2A18.toInt())
        for (group in BuildingColourDice.TOWERS..BuildingColourDice.PUBLICS) {
            assertArrayEquals(BuildingColourDice.pair("random:12", group, ground), BuildingColourDice.pair("random:12", group, ground))
            assertTrue(!BuildingColourDice.pair("random:12", group, ground).contentEquals(BuildingColourDice.pair("random:13", group, ground)))
            assertTrue(BuildingGroundContrast.margin(ground, BuildingColourDice.variantOf(group), BuildingColourDice.pair("random:12", group, ground)) >= 1f)
        }
    }

    /**
     * New ground: a group still wearing the die's colours for the ground before is rolled again for the ground after; one the
     * user changed stays; and a colour chosen by hand equal to the die's is read as the die's (decision 53).
     */
    @Test
    fun `new ground rolls again what is still the die's and nothing else`() {
        val id = "random:77"
        val before = SceneCustomization.DEFAULT.copy(hillsColorDay = 0xFF6A8F4E.toInt(), hillsColorNight = 0xFF1C2A18.toInt())
        fun ObjectVariantConfig.with(p: IntArray) = copy(colorDay1 = p[0], colorNight1 = p[1], colorDay2 = p[2], colorNight2 = p[3])
        val started = before.copy(
            buildings = before.buildings.with(BuildingColourDice.pair(id, BuildingColourDice.TOWERS, before)),
            shops = before.shops.with(BuildingColourDice.pair(id, BuildingColourDice.SHOPS, before)).copy(colorDay2 = 0xFF3355AA.toInt()),
            publics = before.publics.with(BuildingColourDice.pair(id, BuildingColourDice.PUBLICS, before)),
        )
        val moved = started.copy(hillsColorDay = 0xFFB0B8C0.toInt(), hillsColorNight = 0xFF303840.toInt())
        val after = BuildingColourDice.rerolledOver(started, moved, id)
        assertArrayEquals(BuildingColourDice.pair(id, BuildingColourDice.TOWERS, moved), after.buildings.pair())
        assertArrayEquals(BuildingColourDice.pair(id, BuildingColourDice.PUBLICS, moved), after.publics.pair())
        assertArrayEquals("the shops' pair the user touched stays", started.shops.pair(), after.shops.pair())
        assertEquals("the rest of the customization as it was", moved.hillsColorDay, after.hillsColorDay)
        // A pair chosen by hand that is the die's own is the die's.
        val byHand = moved.copy(shops = moved.shops.with(BuildingColourDice.pair(id, BuildingColourDice.SHOPS, before)))
        assertArrayEquals(BuildingColourDice.pair(id, BuildingColourDice.SHOPS, moved), BuildingColourDice.rerolledOver(started, byHand, id).shops.pair())
    }

    /** A pair the releases to 6.0 rolled, on the ground as stored, is still the die's: it is rolled again, not kept as chosen. */
    @Test
    fun `a pair rolled on the stored ground is still the die's`() {
        val id = "random:77"
        val start = SceneCustomization.DEFAULT.copy(hillsColorDay = 0xFF6A8F4E.toInt(), hillsColorNight = 0xFF1C2A18.toInt())
        // The stored night is the first roll's own wall, and is not drawn: the two readings of this ground roll two pairs.
        val ground = start.copy(hillsColorNight = BuildingColourDice.pair(id, BuildingColourDice.TOWERS, start)[1], hillsAutoMode = AutoColorMode.FROM_DAY)
        val asStored = BuildingColourDice.pair(id, BuildingColourDice.TOWERS, ground.copy(hillsAutoMode = AutoColorMode.MANUAL))
        assertTrue(!asStored.contentEquals(BuildingColourDice.pair(id, BuildingColourDice.TOWERS, ground)))
        val old = ground.copy(buildings = ground.buildings.copy(colorDay1 = asStored[0], colorNight1 = asStored[1], colorDay2 = asStored[2], colorNight2 = asStored[3]))
        val moved = old.copy(hillsColorDay = 0xFFB0B8C0.toInt())
        val after = BuildingColourDice.rerolledOver(old, moved, id)
        assertArrayEquals(BuildingColourDice.pair(id, BuildingColourDice.TOWERS, moved), after.buildings.pair())
    }

    /** Which themes roll: not a built-in, not a copy of one. */
    @Test
    fun `the built-ins and their copies do not roll, a theme of its own does`() {
        for (theme in ThemeCatalog.ALL) {
            assertTrue(theme.id, !rollsBuildingColours(theme))
            assertTrue("a copy of ${theme.id}", !rollsBuildingColours(theme.copy(id = "custom:copy-${theme.id}")))
        }
        assertTrue(rollsBuildingColours(ThemeCatalog.SUNSET.copy(id = "random:5", skyDay = intArrayOf(0xFF102030.toInt()))))
    }
}
