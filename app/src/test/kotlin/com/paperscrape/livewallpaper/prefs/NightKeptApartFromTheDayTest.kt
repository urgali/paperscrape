package com.paperscrape.livewallpaper.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.paperscrape.livewallpaper.engine.AutoColorMode
import com.paperscrape.livewallpaper.engine.CustomThemeData
import com.paperscrape.livewallpaper.engine.CustomThemeRegistry
import com.paperscrape.livewallpaper.engine.SceneCustomization
import com.paperscrape.livewallpaper.engine.TestFiles
import com.paperscrape.livewallpaper.ui.snapshotEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **What the user set for the night stays the user's.** A night colour set aside by *Day sets night* goes with the theme when
 * it is saved, replaced or exported, as a backup keeps it; and the *Day density* of the people and of the cars moves the day
 * alone, also while the night's was never touched.
 */
class NightKeptApartFromTheDayTest {

    private class Store : DataStore<Preferences> {
        val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> get() = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    private val store = Store()
    private val prefs = WallpaperPrefs(store)

    @After
    fun none() = CustomThemeRegistry.update(CustomThemeData.EMPTY)

    private fun settings() = runBlocking { prefs.settingsFlow.first() }

    private fun shown(id: String): SceneCustomization = settings().let {
        CustomThemeRegistry.resolveActiveCustomization(id, it.pendingCustomization, it.pendingCustomizationThemeId, it.themeCustomizations)
    }

    @Test
    fun `a night colour under Day sets night is saved and exported with the theme`() = runBlocking {
        val mine = 0xFF123456.toInt()
        prefs.setCategoryColorNight1(ObjectCategory.HOUSES, mine, "autumn")
        prefs.setCategoryAutoMode1(ObjectCategory.HOUSES, AutoColorMode.FROM_DAY, "autumn")
        val drawn = shown("autumn")
        assertNotEquals("the pair is worked out from the day", mine, drawn.houses.colorNight1)

        val s = settings()
        val saved = snapshotEntry("custom:1", "Mine", "autumn", s.pendingCustomization, s.pendingCustomizationThemeId, s.themeCustomizations)
        assertEquals("saved", mine, saved.customization.houses.colorNight1)
        assertEquals(AutoColorMode.FROM_DAY, saved.customization.houses.autoMode1)
        CustomThemeRegistry.update(CustomThemeData(customThemes = listOf(saved)))
        assertEquals("and it looks as it did", drawn.houses, shown("custom:1").houses)

        val look = CustomThemeRegistry.activeCustomizationAsStored("autumn", s.pendingCustomization, s.pendingCustomizationThemeId, s.themeCustomizations)
        val read = parseThemeShare(ThemeShare.of("autumn", "Autumn", look, "6.1", 0L).toJsonString()) as ThemeParseResult.Ok
        assertEquals("exported", mine, read.share.customization.houses.colorNight1)
        // The user's colour is back when the night is theirs again.
        prefs.setCategoryAutoMode1(ObjectCategory.HOUSES, AutoColorMode.MANUAL, "custom:1")
        assertEquals(mine, shown("custom:1").houses.colorNight1)
        // The gallery's export takes it as stored.
        val export = TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/ui/ThemeGalleryScreen.kt").readText()
            .substringAfter("val themeExportLauncher =").substringBefore("val themeImportLauncher =")
        assertTrue(export.contains("val look = CustomThemeRegistry.activeCustomizationAsStored("))
    }

    @Test
    fun `the day's amount moves the day alone`() = runBlocking {
        for (category in listOf(ObjectCategory.PEOPLE, ObjectCategory.CARS)) {
            val theme = if (category == ObjectCategory.PEOPLE) "city" else "beach"
            fun night() = shown(theme).let { if (category == ObjectCategory.PEOPLE) it.peopleNightDensity else it.carsNightDensity }
            fun day() = shown(theme).let { if (category == ObjectCategory.PEOPLE) it.people.density else it.cars.density }
            val before = night()
            assertEquals("$category: never touched, the night reads as the day", day(), before)
            for (amount in listOf(0.4f, 0f, 0.7f)) {
                prefs.setCategoryDensity(category, amount, theme)
                assertEquals("$category", amount, day())
                assertEquals("$category: the night stays with the day at $amount", before, night())
            }
        }
    }

    /** Both at 0 % because the 6.0's day took the night with it: the tap that says it brings them back brings back both. */
    @Test
    fun `the tap at zero brings back the night never set, and not one set at zero`() = runBlocking {
        for (set in listOf(false, true)) {
            store.state.value = emptyPreferences().toMutablePreferences().apply {
                this[stringPreferencesKey("pending_customization_theme_id")] = "autumn"
                for (c in listOf("PEOPLE", "CARS")) this[floatPreferencesKey("obj_${c}_density")] = 0f
            }
            if (set) prefs.setPeopleNightDensity(0f, "autumn")
            assertEquals(0f, shown("autumn").peopleNightDensity)
            prefs.bringBack(ObjectCategory.PEOPLE, 0.7f, "autumn")
            prefs.bringBack(ObjectCategory.CARS, 0.4f, "autumn")
            assertEquals(0.7f, shown("autumn").people.density)
            assertEquals(if (set) 0f else 0.7f, shown("autumn").peopleNightDensity)
            assertEquals(0.4f, shown("autumn").carsNightDensity)
        }
        val page = TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/ui/WorldSceneScreen.kt").readLines().map { it.trim() }
        for (c in listOf("PEOPLE", "CARS")) assertTrue(c, "setAmount = { prefs.bringBack(ObjectCategory.$c, it, forThemeId) }," in page)
    }

    @Test
    fun `a day moved before this release, the night never touched, leaves the night where it was`() = runBlocking {
        store.state.value = emptyPreferences().toMutablePreferences().apply {
            this[stringPreferencesKey("pending_customization_theme_id")] = "autumn"
            this[floatPreferencesKey("obj_PEOPLE_density")] = 0.6f
            this[floatPreferencesKey("obj_CARS_density")] = 0.2f
        }
        assertEquals(0.6f, shown("autumn").peopleNightDensity)
        assertEquals(0.2f, shown("autumn").carsNightDensity)
        prefs.setCategoryDensity(ObjectCategory.PEOPLE, 0.3f, "autumn")
        prefs.setCategoryDensity(ObjectCategory.CARS, 0.9f, "autumn")
        prefs.setCategoryDensity(ObjectCategory.TREES, 0.5f, "autumn")
        assertEquals(0.6f, shown("autumn").peopleNightDensity)
        assertEquals(0.2f, shown("autumn").carsNightDensity)
        prefs.setPeopleNightDensity(0.1f, "autumn")
        prefs.setCategoryDensity(ObjectCategory.PEOPLE, 0.8f, "autumn")
        assertEquals("a night set stays set", 0.1f, shown("autumn").peopleNightDensity)
    }
}
