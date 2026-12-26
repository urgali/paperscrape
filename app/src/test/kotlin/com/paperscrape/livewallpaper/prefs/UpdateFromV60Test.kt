package com.paperscrape.livewallpaper.prefs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import com.paperscrape.livewallpaper.engine.CustomThemeData
import com.paperscrape.livewallpaper.engine.CustomThemeRegistry
import com.paperscrape.livewallpaper.engine.SceneState
import com.paperscrape.livewallpaper.engine.customThemeDataFromJsonString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **Who updates from the 6.0**: the files a 6.0 user has, written by the 6.0's own code (the `v6.0` files of `resources/update/`, written
 * by a probe run in the published 6.0's tree and kept outside the repository) -- the preference store as its setters left
 * it, a backup, the saved-theme store and a shared theme -- and the scene's file as this release writes it
 * (`scene-state-written-by-v6.1.txt`, `SceneState`).
 *
 * The 6.0 user's settings are far from the factory's: Autumn chosen by hand and edited (shops off, trees at 40 %, hills at
 * 0.7, the villages at 60 %, *Halloween* and the laughing moon on, winter clothes), Halloween edited and left (pumpkins at
 * 70 %, night by day off), a fixed hour of 7.5, *Parallax strength* 1.6, scroll speed 0.3, the background scrolling, no
 * paper grain, a place typed by hand, both update switches on, the calendar off; a theme saved from Autumn, one saved from a
 * random theme, Halloween replaced. Every one reads back as the 6.0 wrote it but the fixed hour: 7.5, which the probe gave
 * the 6.0's setter and no slider writes, reads at the nearest whole hour, 8 (decision 162). The store's `scene_day`,
 * `scene_day_date` and `scene_month` stay where the 6.0 left them, read by nothing and never cleared, through a write of this
 * release too (decision 148).
 */
class UpdateFromV60Test {

    private fun resource(name: String): String =
        checkNotNull(javaClass.classLoader!!.getResource("update/$name")) { "update/$name" }.readText()

    private fun resourceFile(name: String): File =
        File(checkNotNull(javaClass.classLoader!!.getResource("update/$name")) { "update/$name" }.toURI())

    private fun backup(): AppBackup {
        val parsed = parseAppBackup(resource("backup-written-by-v6.0.json"))
        assertTrue("$parsed", parsed is BackupParseResult.Ok)
        return (parsed as BackupParseResult.Ok).backup
    }

    @After
    fun clear() = CustomThemeRegistry.update(CustomThemeData.EMPTY)

    @Test
    fun `the preference store the 6_0 wrote reads as the 6_0 wrote it, its scene day kept`() = runBlocking {
        val dir = kotlin.io.path.createTempDirectory("from60").toFile()
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            CustomThemeRegistry.update(CustomThemeData.EMPTY)
            resourceFile("preferences-saved-by-v6.0.preferences_pb").copyTo(File(dir, "paperscrape_prefs.preferences_pb"))
            val store = PreferenceDataStoreFactory.create(scope = scope) { File(dir, "paperscrape_prefs.preferences_pb") }
            val s = WallpaperPrefs(store).settingsFlow.first()
            assertEquals("autumn", s.themeId)
            assertFalse(s.autoThemeByDate)
            assertFalse(s.syncWithRealTime)
            assertEquals("7.5 at the nearest whole hour", 8f, s.fixedHour, 0f)
            assertEquals(1.6f, s.parallaxStrength, 0f)
            assertEquals(0.3f, s.scrollSpeed, 0f)
            assertTrue(s.scrollBackground)
            assertFalse(s.paperGrain)
            assertTrue(s.swipeReported)
            assertTrue(s.useCustomLocation)
            assertFalse(s.useLocationForSunTimes)
            assertEquals(41.9028f, s.customLocationLatitude, 0f)
            assertEquals(12.4964f, s.customLocationLongitude, 0f)
            assertEquals("Roma", s.customLocationLabel)
            assertFalse(s.liveWeatherEnabled)
            assertTrue(s.automaticUpdateCheckEnabled)
            assertTrue(s.updateNotificationsEnabled)
            assertEquals("autumn", s.pendingCustomizationThemeId)
            val autumn = s.pendingCustomization
            assertFalse("Autumn's shops, as turned off", autumn.shopsVisible)
            assertEquals(0.4f, autumn.trees.density, 0f)
            assertEquals(0.7f, autumn.hillsVariation, 0f)
            assertEquals(0.6f, autumn.distantHouses.density, 0f)
            assertTrue(autumn.halloweenEnabled && autumn.laughingMoonEnabled && autumn.winterClothes)
            val halloween = s.themeCustomizations.getValue("halloween")
            assertEquals(0.7f, halloween.pumpkins.density, 0f)
            assertFalse(halloween.nightSkyByDayEnabled)
            // The backup the 6.0 wrote from the same reading holds the same two looks.
            val b = backup()
            assertEquals(b.themeCustomizations.getValue("autumn"), autumn)
            assertEquals(b.themeCustomizations.getValue("halloween"), halloween)
            // The 6.0's scene day, month and date: in the store as it left them, and still there after this release writes.
            val day = intPreferencesKey("scene_day")
            val date = longPreferencesKey("scene_day_date")
            val month = intPreferencesKey("scene_month")
            suspend fun kept(when_: String) {
                val raw = store.data.first()
                assertEquals(when_, 12, raw[day])
                assertEquals(when_, 20_804L, raw[date])
                assertEquals(when_, 24_323, raw[month])
            }
            kept("as the 6.0 left them")
            WallpaperPrefs(store).setParallaxStrength(1.2f)
            WallpaperPrefs(store).setTheme("winter")
            kept("after this release wrote the store")
            val after = WallpaperPrefs(store).settingsFlow.first()
            assertEquals(1.2f, after.parallaxStrength, 0f)
            assertEquals("winter", after.themeId)
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun `a backup the 6_0 wrote comes back whole, and reads back as written`() {
        val b = backup()
        assertEquals("6.0", b.appVersionName)
        with(b.settings) {
            assertEquals("autumn", themeId)
            assertFalse(syncWithRealTime)
            assertEquals("7.5 at the nearest whole hour", 8f, fixedHour, 0f)
            assertEquals(1.6f, parallaxStrength, 0f)
            assertEquals(0.3f, scrollSpeed, 0f)
            assertTrue(scrollBackground)
            assertFalse(paperGrain)
            assertTrue(useCustomLocation)
            assertEquals("Roma", customLocationLabel)
            assertTrue(automaticUpdateCheckEnabled && updateNotificationsEnabled)
            assertFalse(autoThemeByDate)
        }
        assertEquals(setOf("autumn", "halloween"), b.themeCustomizations.keys)
        assertFalse(b.themeCustomizations.getValue("autumn").shopsVisible)
        val data = b.customThemeData
        assertEquals(setOf("halloween"), data.overrides.keys)
        assertEquals(listOf("custom:1", "custom:2"), data.customThemes.map { it.id })
        val mine = data.customThemes.single { it.id == "custom:1" }
        assertEquals("My Autumn", mine.name)
        assertNull("saved from a built-in theme: no random theme", mine.randomSourceId)
        assertFalse("saved with Autumn's shops off", mine.customization.shopsVisible)
        assertEquals("saved from a random theme", "random:77", data.customThemes.single { it.id == "custom:2" }.randomSourceId)
        // Written again by this release and read back: the same backup.
        val again = (parseAppBackup(b.toJsonString()) as BackupParseResult.Ok).backup
        assertEquals(b.settings, again.settings)
        assertEquals(b.themeCustomizations, again.themeCustomizations)
        assertEquals(b.customThemeData, again.customThemeData)
        assertEquals(b.customThemeData.customThemes.map { it.randomSourceId }, again.customThemeData.customThemes.map { it.randomSourceId })
    }

    @Test
    fun `the saved-theme store and the shared theme the 6_0 wrote read as the backup's`() {
        val b = backup()
        val store = customThemeDataFromJsonString(resource("store-saved-by-v6.0.json"))
        assertEquals(b.customThemeData, store)
        assertEquals(b.customThemeData.customThemes.map { it.name to it.randomSourceId }, store.customThemes.map { it.name to it.randomSourceId })
        assertEquals(b.customThemeData.customThemes.map { it.customization }, store.customThemes.map { it.customization })
        assertEquals(b.customThemeData.overrides.getValue("halloween").customization, store.overrides.getValue("halloween").customization)
        val shared = parseThemeShare(resource("theme-shared-by-v6.0.json"))
        assertTrue("$shared", shared is ThemeParseResult.Ok)
        val share = (shared as ThemeParseResult.Ok).share
        assertEquals("autumn", share.sourceThemeId)
        assertEquals("Autumn as I like it", share.name)
        assertNull(share.randomSourceId)
        assertEquals(b.themeCustomizations.getValue("autumn"), share.customization)
    }

    @Test
    fun `the scene's file reads as written`() {
        assertEquals(-1_517_386_253 to 37.418_640_136_718_75, SceneState.parse(resourceFile("scene-state-written-by-v6.1.txt")))
    }
}
