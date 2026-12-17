package com.paperscrape.livewallpaper.prefs

import com.paperscrape.livewallpaper.engine.CustomThemeData
import com.paperscrape.livewallpaper.engine.CustomThemeEntry
import com.paperscrape.livewallpaper.engine.CustomThemeRegistry
import com.paperscrape.livewallpaper.engine.SceneObjectCatalog
import com.paperscrape.livewallpaper.engine.ThemeCatalog
import com.paperscrape.livewallpaper.engine.customThemeEntryFromJson
import com.paperscrape.livewallpaper.engine.toJson
import com.paperscrape.livewallpaper.ui.snapshotEntry
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **A theme saved from a random theme follows its month** (decision 139): the saved theme knows the random theme it
 * came from ([CustomThemeEntry.randomSourceId]), its street is that random theme's in every month, and the field goes
 * through the store and the backup (one JSON), a theme's file and its import, and a save of a save. A theme saved
 * without it -- by the 5.23, or from no random theme -- keeps its saved street every month.
 */
class SavedRandomThemeMonthTest {

    private val accent = 0xFF336699.toInt()

    @After
    fun clear() = CustomThemeRegistry.update(CustomThemeData.EMPTY)

    /** Random ids whose street builds on the JVM (their cars' colours need Android's HSV past one car). */
    private fun buildingRandomIds(count: Int): List<String> =
        (1..400).asSequence().map { "random:$it" }
            .filter { id -> runCatching { (0..2).forEach { SceneObjectCatalog.layoutFor(id, accent, 0, it) } }.isSuccess }
            .take(count).toList()

    private fun entry(id: String, randomSourceId: String?) = CustomThemeEntry(
        id = id, name = "Saved", theme = ThemeCatalog.SUNSET.copy(id = id, displayName = "Saved"),
        layout = SceneObjectCatalog.layoutFor("autumn", accent), randomSourceId = randomSourceId,
    )

    @Test
    fun `the field goes through the saved theme's JSON, and nothing but a random id is read as one`() {
        val saved = entry("custom:a", "random:77")
        assertEquals("random:77", customThemeEntryFromJson(saved.toJson()).randomSourceId)
        assertEquals("random:77", saved.toJson().getString("randomSourceId"))
        val old = entry("custom:b", null).toJson()
        assertTrue("no field written for none", !old.has("randomSourceId"))
        assertNull("a theme saved by the 5.23 has none", customThemeEntryFromJson(old).randomSourceId)
        for (bad in listOf("custom:x", "autumn", "", "random")) {
            assertNull(bad, customThemeEntryFromJson(JSONObject(old.toString()).put("randomSourceId", bad)).randomSourceId)
        }
    }

    @Test
    fun `a saved theme that knows its random theme has that theme's street in every month`() {
        val ids = buildingRandomIds(5)
        assertEquals("random themes built on the JVM", 5, ids.size)
        for ((k, random) in ids.withIndex()) {
            val savedId = "custom:s$k"
            CustomThemeRegistry.update(CustomThemeData(customThemes = listOf(entry(savedId, random))))
            for (month in 0..2) {
                assertEquals("$random month $month", SceneObjectCatalog.layoutFor(random, accent, 4, month),
                    SceneObjectCatalog.layoutFor(savedId, accent, 4, month))
            }
            assertNotEquals("$random: the month changes it",
                SceneObjectCatalog.layoutFor(savedId, accent, 4, 0).staticObjects, SceneObjectCatalog.layoutFor(savedId, accent, 4, 1).staticObjects)
        }
        // "Replace with current" on a built-in, from a random theme: the override follows it too.
        val random = ids.first()
        CustomThemeRegistry.update(CustomThemeData(overrides = mapOf("autumn" to entry("autumn", random))))
        assertEquals(SceneObjectCatalog.layoutFor(random, accent, 4, 2), SceneObjectCatalog.layoutFor("autumn", accent, 4, 2))
    }

    @Test
    fun `a saved theme without it keeps its saved street every month`() {
        CustomThemeRegistry.update(CustomThemeData(customThemes = listOf(entry("custom:old", null))))
        val month0 = SceneObjectCatalog.layoutFor("custom:old", accent, 4, 0)
        for (month in 1..3) assertEquals("month $month", month0, SceneObjectCatalog.layoutFor("custom:old", accent, 4, month))
    }

    @Test
    fun `a theme's file carries it, and the imported theme follows the same random theme`() {
        val random = buildingRandomIds(1).single()
        val saved = entry("custom:f", random)
        CustomThemeRegistry.update(CustomThemeData(customThemes = listOf(saved)))
        val share = ThemeShare.of("custom:f", "Saved", saved.customization, "5.23", 0L)
        assertEquals("the export reads the saved theme's", random, share.randomSourceId)
        val read = (parseThemeShare(share.toJsonString()) as ThemeParseResult.Ok).share
        assertEquals(random, read.randomSourceId)
        assertEquals("the imported theme follows it", random, read.asNewCustomTheme("custom:g").randomSourceId)
        // A file without the field (the 5.23's, or of a built-in) imports a theme with a street of its own.
        val plain = JSONObject(share.toJsonString()).apply { remove("randomSourceId") }.toString()
        assertNull((parseThemeShare(plain) as ThemeParseResult.Ok).share.asNewCustomTheme("custom:h").randomSourceId)
        assertNull("a built-in's file has none", ThemeShare.of("autumn", "Autumn", saved.customization, "5.23", 0L).randomSourceId)
    }

    @Test
    fun `a save of a theme that follows a random theme follows it too, a save of a built-in does not`() {
        val random = buildingRandomIds(1).single()
        CustomThemeRegistry.update(CustomThemeData(customThemes = listOf(entry("custom:first", random))))
        val again = snapshotEntry("custom:second", "Again", "custom:first", entry("custom:first", random).customization, null)
        assertEquals(random, again.randomSourceId)
        val builtIn = snapshotEntry("custom:third", "Copy", "autumn", entry("custom:first", random).customization, null)
        assertNull(builtIn.randomSourceId)
    }
}
