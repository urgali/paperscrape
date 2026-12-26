package com.paperscrape.livewallpaper.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.paperscrape.livewallpaper.engine.CustomThemeData
import com.paperscrape.livewallpaper.engine.CustomThemeEntry
import com.paperscrape.livewallpaper.engine.CustomThemeRegistry
import com.paperscrape.livewallpaper.engine.SceneObjectCatalog
import com.paperscrape.livewallpaper.engine.ThemeCatalog
import com.paperscrape.livewallpaper.engine.asSaved
import com.paperscrape.livewallpaper.engine.customThemeDataFromJsonString
import com.paperscrape.livewallpaper.engine.defaultCustomizationFor
import com.paperscrape.livewallpaper.engine.toJsonString
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **Two values the app wrote that no page would write read as they are written** (decision 162, the values left as they
 * are): a theme's name longer than the name field takes ([ThemeShare.MAX_NAME_CHARS]), which releases before the cut wrote
 * and `uniqueThemeName`'s " (2)" can make, reads whole from the saved themes and from a backup; a chosen theme that no longer
 * exists, deleted while in use, reads as its id, in the store and in a backup. A theme file cuts the name at the field's
 * length, as it always has (`ThemeNameLimitTest`); the people's and the scarecrows' colours, 0, are held as written by
 * `SceneWithinItsControlsTest` and `SceneWithinItsControlsStoreTest`.
 */
class ReadAsWrittenGuardsTest {

    private class Store : DataStore<Preferences> {
        val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> get() = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    @After
    fun clear() = CustomThemeRegistry.update(CustomThemeData.EMPTY)

    private val longName = buildString { while (length < 150) append("A seaside at dusk, with the lights on; ") }.take(150)

    private fun entry(id: String, name: String) = CustomThemeEntry(
        id = id,
        name = name,
        theme = ThemeCatalog.byId("beach").copy(id = id, displayName = name),
        layout = SceneObjectCatalog.layoutFor("beach", ThemeCatalog.byId("beach").accentColor).asSaved(),
        customization = defaultCustomizationFor("beach"),
    )

    private val data = CustomThemeData(
        overrides = mapOf("christmas" to entry("christmas", longName)),
        customThemes = listOf(entry("custom:1", longName)),
    )

    private fun parsed(raw: String): AppBackup {
        val result = parseAppBackup(raw)
        assertTrue("$result", result is BackupParseResult.Ok)
        return (result as BackupParseResult.Ok).backup
    }

    @Test
    fun `a theme's name past the name field's length reads whole from the saved themes and from a backup`() {
        assertTrue(longName.length > ThemeShare.MAX_NAME_CHARS)
        val stored = customThemeDataFromJsonString(data.toJsonString())
        assertEquals("saved theme", longName, stored.customThemes.single().name)
        assertEquals("replaced built-in", longName, stored.overrides.getValue("christmas").name)
        val backup = parsed(AppBackup.from(WallpaperSettings(), data, "5.16", 0L).toJsonString()).customThemeData
        assertEquals("saved theme, backup", longName, backup.customThemes.single().name)
        assertEquals("replaced built-in, backup", longName, backup.overrides.getValue("christmas").name)
    }

    @Test
    fun `a chosen theme that no longer exists reads as its id, in the store and in a backup`() = runBlocking {
        CustomThemeRegistry.update(CustomThemeData.EMPTY)
        for (gone in listOf("custom:999", "custom:1")) {
            val store = Store()
            store.state.value = emptyPreferences().toMutablePreferences().apply { this[stringPreferencesKey("theme_id")] = gone }
            val prefs = WallpaperPrefs(store, savedLookFor = { null })
            assertEquals("$gone, store", gone, prefs.settingsFlow.first().themeId)
            assertEquals("$gone, store once", gone, checkNotNull(prefs.readSettings()).themeId)
            val json = JSONObject(AppBackup.from(WallpaperSettings(), CustomThemeData.EMPTY, "6.0", 0L).toJsonString())
            json.getJSONObject("settings").put("themeId", gone)
            assertEquals("$gone, backup", gone, parsed(json.toString()).settings.themeId)
        }
    }
}
