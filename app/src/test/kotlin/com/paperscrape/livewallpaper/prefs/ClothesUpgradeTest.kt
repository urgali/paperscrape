package com.paperscrape.livewallpaper.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.paperscrape.livewallpaper.engine.CustomThemeData
import com.paperscrape.livewallpaper.engine.CustomThemeRegistry
import com.paperscrape.livewallpaper.engine.defaultCustomizationFor
import com.paperscrape.livewallpaper.engine.sceneCustomizationFromJson
import com.paperscrape.livewallpaper.engine.toJson
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * **Who updates from the 5.21 keeps the clothes the people wore** (decision 130): the 5.21 dressed them by the winter
 * palette and wrote no *Winter clothes*, so a store, a saved theme or a theme file without the key reads the clothes from
 * the palette it holds; one with the key reads the key.
 */
class ClothesUpgradeTest {

    private lateinit var dir: File
    private lateinit var scope: CoroutineScope
    private lateinit var store: DataStore<Preferences>
    private lateinit var prefs: WallpaperPrefs

    @Before
    fun open() {
        dir = kotlin.io.path.createTempDirectory("clothes-upgrade").toFile()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        store = PreferenceDataStoreFactory.create(scope = scope) { File(dir, "prefs.preferences_pb") }
        prefs = WallpaperPrefs(store)
        CustomThemeRegistry.update(CustomThemeData.EMPTY)
    }

    @After
    fun close() {
        scope.cancel()
        dir.deleteRecursively()
        CustomThemeRegistry.update(CustomThemeData.EMPTY)
    }

    /** A store as the 5.21 wrote it for Autumn: the theme, its pending customization's id, and its winter palette. */
    private suspend fun plant521(winterPalette: Boolean) {
        store.edit {
            it[stringPreferencesKey("theme_id")] = "autumn"
            it[stringPreferencesKey("pending_customization_theme_id")] = "autumn"
            it[booleanPreferencesKey("auto_theme_by_date")] = false
            it[booleanPreferencesKey("winter_colors_enabled")] = winterPalette
        }
    }

    @Test
    fun `a store of the 5_21 with the winter palette on keeps the winter clothes`() = runBlocking {
        plant521(winterPalette = true)
        assertTrue("the palette was on, so were the coats", prefs.settingsFlow.first().pendingCustomization.winterClothes)
    }

    @Test
    fun `a store of the 5_21 with the palette off keeps the summer clothes`() = runBlocking {
        plant521(winterPalette = false)
        assertFalse(prefs.settingsFlow.first().pendingCustomization.winterClothes)
    }

    @Test
    fun `a store with the key reads the key, not the palette`() = runBlocking {
        plant521(winterPalette = true)
        store.edit { it[booleanPreferencesKey("winter_clothes")] = false }
        assertFalse(prefs.settingsFlow.first().pendingCustomization.winterClothes)
    }

    /**
     * "Reset decorations to defaults" takes the palette back to the theme's; the clothes are the People page's (decision
     * 130), so a store of the 5.21 whose palette dressed the people keeps their clothes through it (decision 42).
     */
    @Test
    fun `a store of the 5_21 keeps its clothes through the decorations reset`() = runBlocking {
        plant521(winterPalette = true)
        prefs.resetDecorations("autumn")
        val after = prefs.settingsFlow.first().pendingCustomization
        assertFalse("the reset took the palette back to Autumn's", after.winterColorsEnabled)
        assertTrue("and left the winter clothes the palette had put on", after.winterClothes)
    }

    @Test
    fun `a saved theme or a theme file of the 5_21 reads the clothes from its palette`() {
        for (palette in listOf(true, false)) {
            val written = defaultCustomizationFor("autumn").copy(winterColorsEnabled = palette).toJson()
            written.remove("winterClothes")
            val read = sceneCustomizationFromJson(written)
            assertEquals("a file of the 5.21 with the palette ${if (palette) "on" else "off"}", palette, read.winterClothes)
        }
        val now = defaultCustomizationFor("autumn").copy(winterColorsEnabled = true, winterClothes = false).toJson()
        assertFalse("a file of the 5.22 reads its own clothes", sceneCustomizationFromJson(now).winterClothes)
    }
}
