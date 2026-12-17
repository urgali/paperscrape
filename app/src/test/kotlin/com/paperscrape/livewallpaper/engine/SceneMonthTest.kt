package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The scene's month** ([SceneDay.monthSalt], [SceneDay.turn]): a random theme makes its street again on the first day of
 * each month (decision 139), at the first time the wallpaper is seen in a new
 * calendar month; month 0 is the street it was born with, and its cars never change.
 */
class SceneMonthTest {

    @Test
    fun `the calendar month of a date is java's, from 1900 to 2200`() {
        val first = java.time.LocalDate.of(1900, 1, 1).toEpochDay()
        val last = java.time.LocalDate.of(2200, 12, 31).toEpochDay()
        var d = first
        while (d <= last) {
            val date = java.time.LocalDate.ofEpochDay(d)
            assertEquals("$date", date.year * 12 + date.monthValue - 1, SceneDay.monthOf(d))
            d++
        }
    }

    @Test
    fun `the month count turns at the first turn in a new calendar month, and only then`() {
        val nov30 = java.time.LocalDate.of(2026, 11, 30).toEpochDay()
        val dec1 = nov30 + 1
        val dec13 = java.time.LocalDate.of(2026, 12, 13).toEpochDay()
        val jan5 = java.time.LocalDate.of(2027, 1, 5).toEpochDay()
        val apr2 = java.time.LocalDate.of(2027, 4, 2).toEpochDay()
        assertEquals("a store that never turned starts where it is", SceneDay.Turn(4, dec13, 0), SceneDay.turn(4, null, dec13, 0))
        assertEquals("the same date, the same month", SceneDay.Turn(4, dec13, 2), SceneDay.turn(4, dec13, dec13, 2))
        assertEquals("a new date in the same month, the same month", SceneDay.Turn(5, dec13, 2), SceneDay.turn(4, dec1, dec13, 2))
        assertEquals("the first day of a new month, one month more", SceneDay.Turn(5, dec1, 3), SceneDay.turn(4, nov30, dec1, 2))
        assertEquals("a new year, one month more", SceneDay.Turn(6, jan5, 4), SceneDay.turn(5, dec13, jan5, 3))
        assertEquals("months away are still one month more", SceneDay.Turn(7, apr2, 5), SceneDay.turn(6, jan5, apr2, 4))
        assertEquals("a clock set back to another month turns it too", SceneDay.Turn(8, nov30, 6), SceneDay.turn(7, apr2, nov30, 5))
    }

    @Test
    fun `month 0 salts nothing, every other month salts the street in its own way`() {
        assertEquals(0, SceneDay.monthSalt(0))
        val salts = (1..120).map { SceneDay.monthSalt(it) }
        assertTrue("a month's salt is 0", salts.none { it == 0 })
        assertEquals("two months share a salt", salts.size, salts.toSet().size)
        assertTrue("a month's salt is a day's", salts.none { m -> (1..400).any { SceneDay.streetSalt(it) == m || SceneDay.skySalt(it) == m } })
    }

    @Test
    fun `a random theme's street is made again each month, the cars stay, month 0 is the street it was born with`() {
        var made = 0
        for (n in 1..400) {
            val id = "random:$n"
            val born = RandomSceneGenerator.born(id)
            assertEquals("$id: salt 0 is the street it was born with", born.staticObjects, RandomSceneGenerator.born(id, 0).staticObjects)
            val again = RandomSceneGenerator.born(id, SceneDay.monthSalt(1))
            assertNotEquals("$id: month 1 is month 0's street", born.staticObjects, again.staticObjects)
            val layouts = runCatching {
                (0..2).map { SceneObjectCatalog.layoutFor(id, 0xFF336699.toInt(), day = 5, month = it) }
            }.getOrNull() ?: continue
            made++
            assertEquals("$id: month 0's street", layouts[0], SceneObjectCatalog.layoutFor(id, 0xFF336699.toInt(), day = 9))
            assertNotEquals("$id: month 1 is month 0's street", layouts[0].staticObjects, layouts[1].staticObjects)
            assertNotEquals("$id: month 2 is month 1's street", layouts[1].staticObjects, layouts[2].staticObjects)
            assertEquals("$id: the cars changed with the month", layouts[0].cars, layouts[1].cars)
            assertEquals("$id: the cars changed with the month", layouts[0].cars, layouts[2].cars)
        }
        assertTrue("only $made random themes built on the JVM", made > 100)
    }

    @Test
    fun `a built-in street does not read the month`() {
        for (theme in ThemeCatalog.ALL) {
            assertEquals(theme.id, SceneObjectCatalog.layoutFor(theme.id, theme.accentColor, 3, 0), SceneObjectCatalog.layoutFor(theme.id, theme.accentColor, 3, 7))
        }
    }

    @Test
    fun `the renderer builds the street again when the month turns, and the service hands it in`() {
        val renderer = java.io.File("src/main/kotlin/com/paperscrape/livewallpaper/engine/PaperRenderer.kt").readLines().map { it.trim() }
        assertTrue(renderer.contains("SceneObjectCatalog.layoutFor(theme.id, theme.accentColor, sceneDay, sceneMonth),"))
        assertTrue(renderer.contains("objectRendererMonth == sceneMonth &&"))
        val service = java.io.File("src/main/kotlin/com/paperscrape/livewallpaper/engine/PaperWallpaperService.kt").readLines().map { it.trim() }
        assertTrue(service.contains("renderer?.sceneMonth = month"))
        assertTrue(service.contains("scope.launch { val _ = runCatching { prefs.setSceneDay(turned.day, turned.date, turned.month) } }"))
        assertTrue(service.contains("sceneMonth = engineMonth"))
    }
}
