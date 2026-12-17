package com.paperscrape.livewallpaper.prefs

import com.paperscrape.livewallpaper.engine.BuildingColourDice
import com.paperscrape.livewallpaper.engine.ObjectVariantConfig
import com.paperscrape.livewallpaper.engine.SceneCustomization
import com.paperscrape.livewallpaper.engine.rollsBuildingColours
import com.paperscrape.livewallpaper.engine.withStartingBuildingColours
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **A theme's file keeps the colours it carries; a group it gives none to starts from the die once imported**
 * (`DESIGN_NOTES.md` §12, decision 53).
 *
 * Files made from the one the 5.16 wrote (`update/theme-shared-by-v5.16.json`, the Halloween look): with its sky and hills
 * (a copy of a built-in), and with a sky and hills of their own (a theme of its own), each with or without the groups'
 * blocks.
 */
class ImportedThemeColoursTest {

    private fun resource(name: String): String =
        checkNotNull(javaClass.classLoader!!.getResource("update/$name")) { "update/$name" }.readText()

    /** The 5.16's file, its sky and hills its own unless [copy], without the blocks named in [drop]. */
    private fun file(copy: Boolean = false, vararg drop: String): String {
        val root = JSONObject(resource("theme-shared-by-v5.16.json"))
        if (!copy) {
            root.getJSONObject("theme").apply {
                put("id", "mio_tema_60")
                put("displayName", "Mio tema 60")
                put("skyDay", JSONArray(listOf(-6501912, -3152142)))
                put("hillColorsDay", JSONArray(listOf(-8412309, -10581419, -12160961)))
                put("hillColorsNight", JSONArray(listOf(-13746379, -14273236, -14800092)))
            }
        }
        val customization = root.getJSONObject("customization")
        for (key in drop) customization.remove(key)
        return root.toString()
    }

    private fun share(raw: String) = (parseThemeShare(raw) as ThemeParseResult.Ok).share

    private fun ObjectVariantConfig.pair() = intArrayOf(colorDay1, colorNight1, colorDay2, colorNight2)

    private fun SceneCustomization.group(g: Int) = when (g) {
        BuildingColourDice.TOWERS -> buildings
        BuildingColourDice.SHOPS -> shops
        else -> publics
    }

    private val all = (1 shl BuildingColourDice.TOWERS) or (1 shl BuildingColourDice.SHOPS) or (1 shl BuildingColourDice.PUBLICS)

    @Test
    fun `a file without the groups' colours starts all three from the die on the imported theme's own id`() {
        val share = share(file(copy = false, "buildings", "shops", "publics"))
        assertEquals(all, share.colourlessGroups)
        val entry = share.asNewCustomTheme("custom_import_1", "Mio tema 60")
        assertTrue("a sky and hills of its own: a theme the die colours", rollsBuildingColours(entry.theme))
        for (g in BuildingColourDice.TOWERS..BuildingColourDice.PUBLICS) {
            assertArrayEquals(
                "group $g: the die on the new id and the file's ground",
                BuildingColourDice.pair("custom_import_1", g, share.customization),
                entry.customization.group(g).pair(),
            )
            assertNotEquals("group $g: not the slate", SceneCustomization.DEFAULT.buildings.colorDay1, entry.customization.group(g).colorDay1)
            assertEquals("group $g: its switch as read", share.customization.group(g).visible, entry.customization.group(g).visible)
            assertEquals("group $g: its amount as read", share.customization.group(g).density, entry.customization.group(g).density, 0f)
        }
        // Everything else as the file says.
        assertEquals(share.customization.houses, entry.customization.houses)
        assertEquals(share.customization.cars, entry.customization.cars)
    }

    @Test
    fun `a file without the colours whose sky and hills are a built-in's starts from that built-in's`() {
        val share = share(file(copy = true, "buildings", "shops", "publics"))
        assertEquals(all, share.colourlessGroups)
        val entry = share.asNewCustomTheme("custom_import_2", "Halloween")
        assertFalse(rollsBuildingColours(entry.theme))
        val start = share.customization.withStartingBuildingColours(entry.theme)
        for (g in BuildingColourDice.TOWERS..BuildingColourDice.PUBLICS) {
            assertArrayEquals("group $g", start.group(g).pair(), entry.customization.group(g).pair())
        }
    }

    @Test
    fun `a file that carries the colours keeps them, and so does every file the app wrote`() {
        for (raw in listOf(file(copy = false), resource("theme-shared-by-v5.13.json"), resource("theme-shared-by-v5.14.json"),
            resource("theme-shared-by-v5.15.json"), resource("theme-shared-by-v5.16.json"))) {
            val share = share(raw)
            assertEquals(0, share.colourlessGroups)
            assertEquals(share.customization, share.asNewCustomTheme("custom_import_3", share.name).customization)
        }
    }

    /**
     * **A file of a release before the shops' or the public buildings' block** drew them in the colours it carries -- the
     * shops in the towers', the public buildings by the shops' -- and keeps them, as the store reads them.
     */
    @Test
    fun `a file with the towers' colours alone keeps them on the shops and the public buildings`() {
        val share = share(file(copy = false, "shops", "publics"))
        assertEquals(0, share.colourlessGroups)
        val entry = share.asNewCustomTheme("custom_import_4", share.name)
        assertEquals(share.customization, entry.customization)
        assertArrayEquals(entry.customization.buildings.pair(), entry.customization.shops.pair())
    }

    /** No release wrote it; a file made by hand gets the die for the towers only, its shops and public buildings as read. */
    @Test
    fun `a file with the shops' colours and no towers' starts the towers alone from the die`() {
        val share = share(file(copy = false, "buildings", "publics"))
        assertEquals(1 shl BuildingColourDice.TOWERS, share.colourlessGroups)
        val entry = share.asNewCustomTheme("custom_import_5", share.name)
        assertArrayEquals(BuildingColourDice.pair("custom_import_5", BuildingColourDice.TOWERS, share.customization), entry.customization.buildings.pair())
        assertEquals(share.customization.shops, entry.customization.shops)
        assertEquals(share.customization.publics, entry.customization.publics)
    }
}
