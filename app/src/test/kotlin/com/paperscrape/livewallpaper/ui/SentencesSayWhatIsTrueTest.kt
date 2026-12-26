package com.paperscrape.livewallpaper.ui

import com.paperscrape.livewallpaper.engine.TestFiles
import com.paperscrape.livewallpaper.engine.defaultCustomizationFor
import com.paperscrape.livewallpaper.prefs.ThemeShare
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sentences of the settings that said what is not so: what they say now, and that the pages say these. */
class SentencesSayWhatIsTrueTest {

    private fun source(path: String): String =
        TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/$path").readText()

    @Test
    fun `Winter dresses nobody`() {
        val seasons = source("ui/SeasonsScreen.kt")
        val said = Regex("\"\\s*\\+\\s*\"").replace(seasons, "")
        assertTrue(said.contains("Winter turns the hills and mountains to snow and settles snow on trees, rooftops and cars. One at a time"))
        assertTrue(said.contains("\"Snow on trees and roofs is the Winter palette, on the previous screen.\""))
        assertFalse(said.contains("dresses"))
        assertFalse(said.contains("clothing is the Winter palette"))
    }

    @Test
    fun `one day is one day`() {
        assertEquals("1 day", dayCount(1))
        for (n in listOf(0, 2, 15, 366)) assertEquals("$n days", dayCount(n))
        assertFalse(Regex("\\} days").containsMatchIn(source("ui/HolidayCalendarScreen.kt")))
    }

    @Test
    fun `a theme of the user's own goes back to how it was saved`() {
        assertTrue(SettingsUiModel.sceneResetMessage("Autumn").contains("back to how Autumn ships - and"))
        val mine = SettingsUiModel.sceneResetMessage("Mine", savedByUser = true)
        assertTrue(mine, mine.contains("back to how Mine was when it was saved - and"))
        assertFalse(mine.contains("ships"))
        assertTrue(SettingsUiModel.decorationsResetMessage("Autumn").startsWith("This puts everything on this screen back to how Autumn ships: "))
        assertTrue(
            SettingsUiModel.decorationsResetMessage("Mine", savedByUser = true)
                .startsWith("This puts everything on this screen back to the app's defaults on Mine: "),
        )
    }

    @Test
    fun `an import names the theme, and the one of the twelve it came from`() {
        fun file(source: String, name: String) = ThemeShare.of("beach", name, defaultCustomizationFor("beach"), "6.1", 0L).copy(sourceThemeId = source)
        assertEquals("\"Seaside\" (from Beach)", file("beach", "Seaside").summary())
        assertEquals("its own name is said once", "\"Beach\"", file("beach", "Beach").summary())
        for (source in listOf("custom:1766000000000", "random:42", "")) assertEquals("\"Seaside\"", file(source, "Seaside").summary())
    }

    @Test
    fun `a per cent is rounded, not cut`() {
        for (n in 0..100) {
            assertEquals(n, percentOf(n / 100f))
            assertEquals(n, percentOf(Math.nextDown(n / 100f)))
        }
        assertEquals("cut, 58", 58, (0.58999997f * 100).toInt())
        assertEquals(59, percentOf(0.58999997f))
        val pages = TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/ui/SettingsScreen.kt").parentFile?.listFiles().orEmpty()
            .filter { it.extension == "kt" }
        assertEquals(emptyList<String>(), pages.filter { "* 100).toInt()" in it.readText() }.map { it.name })
    }
}
