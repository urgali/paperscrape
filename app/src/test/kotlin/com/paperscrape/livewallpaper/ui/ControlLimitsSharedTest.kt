package com.paperscrape.livewallpaper.ui

import com.paperscrape.livewallpaper.engine.TestFiles
import com.paperscrape.livewallpaper.prefs.WallpaperSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The pages' controls and the readers keep to the same limits, written in one place** (extends decision 162): every
 * slider whose value a read keeps within its limits states its range with the constants the readers use
 * (`AMOUNT_MIN`..`AMOUNT_MAX`, `OPENING_HOUR_MIN`..`OPENING_HOUR_MAX`, `WallpaperSettings.SCROLL_SPEED_*`), the coordinate
 * fields accept the latitudes and longitudes the readers keep, the *Hex* field gives a colour as the readers keep a
 * picker's, and the opening-hours sliders store the quarter hour the readers keep. Only the Sun/Cloud Height slider states
 * `0f..1f`: it moves a fraction of its stored range (`sunCloudHeightFraction`), not the stored value. The *Fixed time*
 * slider states its hours in numbers, `0f..23f` a whole hour a step, and they are held to the hours the readers keep
 * (`WallpaperSettings.FIXED_HOUR_MIN`..`FIXED_HOUR_MAX`). The customization is kept by one function, called by the two
 * readers: the file's and the store's.
 */
class ControlLimitsSharedTest {

    private fun source(name: String): List<String> =
        TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/$name").readLines().map { it.trim() }

    private fun ranges(name: String): List<String> = source(name).filter { it.startsWith("valueRange =") }

    @Test
    fun `the world and scene sliders state the readers' limits, in their order on the page`() {
        val amount = "valueRange = AMOUNT_MIN..AMOUNT_MAX,"
        val hour = "valueRange = OPENING_HOUR_MIN..OPENING_HOUR_MAX,"
        assertEquals(
            listOf(
                "valueRange = WallpaperSettings.SCROLL_SPEED_MIN..WallpaperSettings.SCROLL_SPEED_MAX,",
                "valueRange = WallpaperSettings.PARALLAX_STRENGTH_MIN..WallpaperSettings.PARALLAX_STRENGTH_MAX,",
                // Sun/Cloud Height: a fraction of its stored range.
                "valueRange = 0f..1f,",
                amount, amount, amount, amount, // stars, clouds, intensity, rainbow opacity
                hour, hour, // opening hours
                amount, amount, // hills variation, distant houses
                amount, amount, // people by day and by night
                amount, // cars by night
                amount, amount, // birds, each colour's weight
                amount, amount, amount, // lake height, sailboats, dolphins
            ),
            ranges("ui/WorldSceneScreen.kt"),
        )
    }

    @Test
    fun `the category and season sliders state the amounts' limits`() {
        val amount = "valueRange = AMOUNT_MIN..AMOUNT_MAX,"
        assertEquals("categories and mountains", listOf(amount, amount), ranges("ui/SceneCategorySections.kt"))
        assertEquals("snow and leaf piles", listOf(amount, amount), ranges("ui/SeasonsScreen.kt"))
    }

    @Test
    fun `the opening-hours sliders store the quarter hour the readers keep`() {
        val page = source("ui/WorldSceneScreen.kt")
        assertTrue(page.contains("import com.paperscrape.livewallpaper.engine.quantiseToQuarterHour"))
        assertFalse("a quarter hour of the page's own", page.any { it.contains("fun quantiseToQuarterHour") })
        assertEquals(2, page.count { it == "storedAs = ::quantiseToQuarterHour," })
    }

    @Test
    fun `the Fixed time slider offers the whole hours the readers keep`() {
        val page = source("ui/WeatherTimeScreen.kt")
        val start = page.indexOf("title = \"Fixed time\",")
        assertTrue("the Fixed time slider", start >= 0)
        val row = page.subList(start, page.size).takeWhile { it != ")" }
        val min = WallpaperSettings.FIXED_HOUR_MIN.toInt()
        val max = WallpaperSettings.FIXED_HOUR_MAX.toInt()
        assertEquals(WallpaperSettings.FIXED_HOUR_MIN, min.toFloat())
        assertEquals(WallpaperSettings.FIXED_HOUR_MAX, max.toFloat())
        assertTrue("$row", row.contains("valueRange = ${min}f..${max}f,"))
        // One stop a whole hour between the two ends.
        assertTrue("$row", row.contains("steps = ${max - min - 1},"))
    }

    @Test
    fun `the coordinate fields accept the latitudes and longitudes the readers keep`() {
        val page = source("ui/WeatherTimeScreen.kt")
        assertTrue(page.contains("val latitudes = WallpaperSettings.LATITUDE_MIN..WallpaperSettings.LATITUDE_MAX"))
        assertTrue(page.contains("val longitudes = WallpaperSettings.LONGITUDE_MIN..WallpaperSettings.LONGITUDE_MAX"))
        assertTrue(page.contains("val isValid = parsedLat != null && parsedLat in latitudes && parsedLon != null && parsedLon in longitudes"))
        assertFalse("a coordinate limit of the page's own", page.any { it.contains("90f") || it.contains("180f") })
    }

    @Test
    fun `the Hex field gives a colour as the readers keep a picker's`() {
        val components = source("ui/SettingsComponents.kt")
        assertTrue(components.contains("return opaqueAsThePickerWrites(cleaned.toInt(16))"))
    }

    @Test
    fun `the customization is kept by one function, called by the file's reader and the store's`() {
        val callers = TestFiles.mainSources()
            .flatMap { f ->
                f.readLines().filter { it.contains(".keptWithinItsControls(") && !it.trimStart().startsWith("fun ") }.map { f.name }
            }
        assertEquals(listOf("CustomThemeData.kt", "WallpaperPrefs.kt"), callers.sorted())
    }
}
