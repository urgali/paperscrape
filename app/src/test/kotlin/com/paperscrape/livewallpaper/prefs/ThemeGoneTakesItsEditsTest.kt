package com.paperscrape.livewallpaper.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.paperscrape.livewallpaper.engine.CustomThemeData
import com.paperscrape.livewallpaper.engine.CustomThemeEntry
import com.paperscrape.livewallpaper.engine.CustomThemeRegistry
import com.paperscrape.livewallpaper.engine.SceneObjectCatalog
import com.paperscrape.livewallpaper.engine.TestFiles
import com.paperscrape.livewallpaper.engine.ThemeCatalog
import com.paperscrape.livewallpaper.engine.defaultCustomizationFor
import com.paperscrape.livewallpaper.ui.deleteSavedTheme
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * **A theme that goes takes with it what the settings hold of it**: a saved theme deleted while it is the one picked passes
 * the pick to Sunset, the theme drawn when the picked one does not exist, and its edits go; a random theme replaced by
 * another pick loses its edits, since nothing leads back to it. And a pick that names no theme, from a store of before, is
 * Sunset for the wallpaper and for every page alike ([ThemeCatalog.knownId]).
 */
class ThemeGoneTakesItsEditsTest {

    private class Store : DataStore<Preferences> {
        val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> get() = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    private val store = Store()
    private val prefs = WallpaperPrefs(store)

    private fun mine(id: String): CustomThemeEntry {
        val theme = ThemeCatalog.byId("city").copy(id = id, displayName = id)
        return CustomThemeEntry(id, id, theme, SceneObjectCatalog.layoutFor("city", theme.accentColor), defaultCustomizationFor("city"))
    }

    @Before
    fun saved() = CustomThemeRegistry.update(CustomThemeData(customThemes = listOf(mine("custom:1"), mine("custom:2"))))

    @After
    fun none() = CustomThemeRegistry.update(CustomThemeData.EMPTY)

    private fun settings() = runBlocking { prefs.settingsFlow.first() }

    /** The themes whose edits the store holds, in the live edit or put aside, read off its keys: a random theme's look needs Android's colours. */
    private fun edited(): Set<String> {
        val held = store.state.value.asMap().mapKeys { it.key.name }
        return held.keys.filter { it.startsWith(ASIDE) }.map { it.removePrefix(ASIDE) }.toSet() + setOfNotNull(held[LIVE] as String?)
    }

    private fun edit(vararg themes: String) = runBlocking { for (theme in themes) prefs.setStarsVisible(false, theme) }

    /** Edits of [aside] put aside and of [live] under way, as the setters leave them. */
    private fun holds(live: String, vararg aside: String) {
        store.state.value = emptyPreferences().toMutablePreferences().apply {
            this[stringPreferencesKey("theme_id")] = store.state.value[stringPreferencesKey("theme_id")] ?: "sunset"
            this[stringPreferencesKey(LIVE)] = live
            this[booleanPreferencesKey("stars_visible")] = false
            for (theme in aside) this[stringPreferencesKey(ASIDE + theme)] = "{}"
        }
        assertEquals(aside.toSet() + live, edited())
    }

    private companion object {
        const val LIVE = "pending_customization_theme_id"
        const val ASIDE = "theme_customization_"
    }

    @Test
    fun `the saved theme picked, deleted, leaves Sunset picked and no edit of its own`() = runBlocking {
        prefs.setTheme("custom:1")
        edit("autumn", "custom:2", "custom:1")
        assertEquals(setOf("autumn", "custom:1", "custom:2"), edited())
        prefs.forgetSavedTheme("custom:1", setOf("custom:1", "custom:2"))
        assertEquals("sunset", settings().themeId)
        assertEquals(setOf("autumn", "custom:2"), edited())
        // The one whose edits were put aside goes the same way, and a pick it does not name stays.
        prefs.setTheme("autumn")
        edit("autumn")
        prefs.forgetSavedTheme("custom:2", setOf("custom:2"))
        assertEquals("autumn", settings().themeId)
        assertEquals(setOf("autumn"), edited())
        assertEquals("the live edit is Autumn's still", false, settings().pendingCustomization.stars.visible)
    }

    @Test
    fun `deleting is one act, the settings first, and leaving the page does not cut it short`() {
        val done = mutableListOf<String>()
        val _ = runCatching {
            runBlocking {
                coroutineScope {
                    launch {
                        deleteSavedTheme(
                            "custom:1",
                            forget = { done += "forget $it"; this@coroutineScope.cancel(); kotlinx.coroutines.delay(5) },
                            delete = { done += "delete $it" },
                        )
                    }
                }
            }
        }
        assertEquals(listOf("forget custom:1", "delete custom:1"), done)
        val gallery = TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/ui/ThemeGalleryScreen.kt").readText()
        assertTrue(gallery.contains("deleteSavedTheme(entry.id, forget = { prefs.forgetSavedTheme(it, saved) }, delete = { customThemeStore.deleteCustomTheme(it) })"))
        assertEquals("deleted nowhere else", 1, gallery.lines().count { "deleteCustomTheme(" in it })
    }

    @Test
    fun `a random theme replaced loses its edits, every other theme keeps its own`() = runBlocking {
        prefs.setTheme("random:1")
        holds(live = "random:1", "autumn", "custom:1")
        prefs.setTheme("random:1")
        assertEquals("picked again it is not replaced", setOf("autumn", "custom:1", "random:1"), edited())
        prefs.setTheme("random:2")
        assertEquals("in the live edit", setOf("autumn", "custom:1"), edited())
        assertEquals("its keys too", null, store.state.value[booleanPreferencesKey("stars_visible")])
        holds(live = "autumn", "random:2", "custom:1")
        prefs.setThemeTurningAutoThemeOff("beach")
        assertEquals("put aside", setOf("autumn", "custom:1"), edited())
        assertEquals("beach", settings().themeId)
        assertEquals("the live edit is Autumn's still", false, settings().pendingCustomization.stars.visible)
    }

    @Test
    fun `random themes replaced before this release lose their edits at the next pick`() = runBlocking {
        holds(live = "winter", "random:7", "random:8", "custom:1")
        prefs.setTheme("random:8")
        assertEquals(setOf("random:8", "winter", "custom:1"), edited())
    }

    /** The releases to 6.0 left a deleted theme's edits in the store: the next deletion takes them too, and no other theme's. */
    @Test
    fun `edits left by themes deleted before this release go at the next deletion`() = runBlocking {
        holds(live = "custom:9", "custom:1", "custom:2", "custom:8", "autumn", "random:3")
        prefs.forgetSavedTheme("custom:1", setOf("custom:1", "custom:2"))
        assertEquals(setOf("custom:2", "autumn", "random:3"), edited())
        // A saved theme this version cannot read is no deleted one: its edits wait with it.
        holds(live = "custom:9", "custom:1", "custom:2")
        prefs.forgetSavedTheme("custom:1", saved = null)
        assertEquals(setOf("custom:9", "custom:2"), edited())
        assertTrue(TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/ui/ThemeGalleryScreen.kt").readText()
            .contains("val saved = if (customThemeData.unreadable.isEmpty()) customThemeData.customThemes.map { it.id }.toSet() else null"))
    }

    @Test
    fun `a pick that names no theme is Sunset for the wallpaper and the pages`() {
        val override = mine("beach")
        CustomThemeRegistry.update(CustomThemeData(overrides = mapOf("beach" to override), customThemes = listOf(mine("custom:1"))))
        for (id in ThemeCatalog.ALL.map { it.id } + listOf("random:5", "custom:1")) assertEquals(id, ThemeCatalog.knownId(id))
        for (gone in listOf("custom:2", "custom:999", "", "nothing")) {
            assertEquals("sunset", ThemeCatalog.knownId(gone))
            assertEquals("$gone is drawn as Sunset", "sunset", ThemeCatalog.byId(gone).id)
        }
        val service = TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/engine/PaperWallpaperService.kt").readText()
        assertEquals("the wallpaper asks for the known id wherever it reads the pick", 2, Regex("current\\.themeId").findAll(service).count())
        assertEquals(2, Regex("ThemeCatalog\\.knownId\\(current\\.themeId\\)").findAll(service).count())
        val ui = TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/ui/SettingsScreen.kt").parentFile?.listFiles().orEmpty()
            .filter { it.extension == "kt" }.flatMap { it.readLines() }.map { it.trim() }.filter { "settings.themeId" in it }
        assertEquals(
            "and so do the pages, once the saved themes are read",
            listOf("val pickedThemeId = if (savedThemes.value == null) settings.themeId else ThemeCatalog.knownId(settings.themeId)"),
            ui,
        )
    }

    @Test
    fun `the store reads a pick as written`() = runBlocking {
        store.state.value = emptyPreferences().toMutablePreferences().apply { this[stringPreferencesKey("theme_id")] = "custom:999" }
        assertEquals("custom:999", settings().themeId)
    }
}
