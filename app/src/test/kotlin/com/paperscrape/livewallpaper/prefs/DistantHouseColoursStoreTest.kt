package com.paperscrape.livewallpaper.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.paperscrape.livewallpaper.engine.AutoColorMode
import com.paperscrape.livewallpaper.engine.DistantHousesConfig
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
 * **The distant houses' wall colours in the store** (decision 135), with the app's own reader over a scratch file, as
 * `ShopsPreferenceStoreTest` does: a store written by the 5.22, without the keys, reads *Same colours as Houses* on and
 * the village's own pairs as every theme ships them; the setters write the switch, the four colours and the two modes of
 * the theme they are given; leaving a theme archives them and coming back restores them; resetting the theme's scene
 * takes them with the rest.
 */
class DistantHouseColoursStoreTest {

    private lateinit var dir: File
    private lateinit var scope: CoroutineScope
    private lateinit var store: DataStore<Preferences>
    private lateinit var prefs: WallpaperPrefs

    @Before
    fun open() {
        dir = kotlin.io.path.createTempDirectory("distant-colours-store").toFile()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        store = PreferenceDataStoreFactory.create(scope = scope) { File(dir, "prefs.preferences_pb") }
        prefs = WallpaperPrefs(store)
    }

    @After
    fun close() {
        scope.cancel()
        dir.deleteRecursively()
    }

    private val green = 0xFF2A6F3E.toInt()
    private val blue = 0xFF1B2F5C.toInt()

    @Test
    fun `a store of the 5_22 reads the walls in the houses' colours, and the village's own as they ship`() = runBlocking {
        store.edit {
            it[stringPreferencesKey("pending_customization_theme_id")] = "christmas"
            it[androidx.datastore.preferences.core.booleanPreferencesKey("distant_houses_visible")] = true
        }
        val christmas = prefs.settingsFlow.first().themeCustomizations.getValue("christmas").distantHouses
        assertTrue(christmas.visible)
        assertTrue(christmas.coloursFromHouses)
        assertEquals(DistantHousesConfig.OWN_COLOURS, christmas.colours)
    }

    @Test
    fun `the setters write the switch, the colours and the modes of the theme they are given`() = runBlocking {
        prefs.setDistantHousesColoursFromHouses(false, "winter")
        prefs.setDistantHousesColour(1, false, green, "winter")
        prefs.setDistantHousesColour(1, true, blue, "winter")
        prefs.setDistantHousesColour(2, false, blue, "winter")
        prefs.setDistantHousesColour(2, true, green, "winter")
        prefs.setDistantHousesAutoMode(1, AutoColorMode.FROM_DAY, "winter")
        prefs.setDistantHousesAutoMode(2, AutoColorMode.FROM_NIGHT, "winter")
        val winter = prefs.settingsFlow.first().themeCustomizations.getValue("winter").distantHouses
        assertFalse(winter.coloursFromHouses)
        assertEquals(green, winter.colours.colorDay1)
        assertEquals(blue, winter.colours.colorNight1)
        assertEquals(blue, winter.colours.colorDay2)
        assertEquals(green, winter.colours.colorNight2)
        assertEquals(AutoColorMode.FROM_DAY, winter.colours.autoMode1)
        assertEquals(AutoColorMode.FROM_NIGHT, winter.colours.autoMode2)
        // Written under their own names: the contract with the next version reading this store.
        val raw = store.data.first().asMap().keys.map { it.name }.toSet()
        for (k in listOf("distant_houses_colours_from_houses", "distant_houses_color_day_1", "distant_houses_color_night_1",
            "distant_houses_color_day_2", "distant_houses_color_night_2", "distant_houses_auto_mode_1", "distant_houses_auto_mode_2")) {
            assertTrue(k, k in raw)
        }
    }

    @Test
    fun `leaving a theme archives its wall colours, and coming back restores them`() = runBlocking {
        prefs.setDistantHousesColoursFromHouses(false, "beach")
        prefs.setDistantHousesColour(1, false, blue, "beach")
        prefs.setDistantHousesColour(1, true, green, "beach")
        prefs.setDistantHousesColour(2, false, green, "beach")
        prefs.setDistantHousesColour(2, true, blue, "beach")
        prefs.setDistantHousesAutoMode(1, AutoColorMode.FROM_DAY, "beach")
        prefs.setDistantHousesAutoMode(2, AutoColorMode.FROM_NIGHT, "beach")
        prefs.setCategoryDensity(ObjectCategory.HOUSES, 0.3f, "winter") // leaves Beach: archived
        val winter = prefs.settingsFlow.first().themeCustomizations.getValue("winter").distantHouses
        assertTrue("Winter starts from its own: nothing of Beach's leaked", winter.coloursFromHouses)
        assertEquals(DistantHousesConfig.OWN_COLOURS, winter.colours)
        prefs.setCategoryDensity(ObjectCategory.HOUSES, 0.4f, "beach") // back: restored
        val beach = prefs.settingsFlow.first().themeCustomizations.getValue("beach").distantHouses
        assertFalse(beach.coloursFromHouses)
        // The archive keeps what was set; the modes are read back as set (the derived colour is the registry's work).
        assertEquals(blue, beach.colours.colorDay1)
        assertEquals(green, beach.colours.colorNight1)
        assertEquals(green, beach.colours.colorDay2)
        assertEquals(blue, beach.colours.colorNight2)
        assertEquals(AutoColorMode.FROM_DAY, beach.colours.autoMode1)
        assertEquals(AutoColorMode.FROM_NIGHT, beach.colours.autoMode2)
    }

    @Test
    fun `resetting the theme's scene takes the wall colours`() = runBlocking {
        prefs.setDistantHousesColoursFromHouses(false, "spring")
        prefs.setDistantHousesColour(1, false, green, "spring")
        prefs.resetAllCategories("spring")
        prefs.setMoonVisible(true, "spring")
        val spring = prefs.settingsFlow.first().themeCustomizations.getValue("spring").distantHouses
        assertTrue(spring.coloursFromHouses)
        assertEquals(DistantHousesConfig.OWN_COLOURS, spring.colours)
    }
}
