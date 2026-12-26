package com.paperscrape.livewallpaper.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.paperscrape.livewallpaper.engine.CustomThemeData
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * **A device fix is saved with the moment the phone took it, and nothing else** (decision 166): `resolved_gps_lat`,
 * `resolved_gps_lon` and `device_fix_taken_at` (decision 112), with `refresh_asked_at` when *Update location now* found
 * it, and no `device_fix_at`. **A `device_fix_at` a store written before holds is not read and not touched**: two stores
 * apart only by it read the same settings, and it stays where it was, with its value, through a position saved, *Update
 * location now*, *Update weather now*, a setting changed (the fixed hour: a setter writes its own key alone) and a backup
 * restored. Nothing removes it.
 */
class DeviceFixAtNotWrittenTest {

    private val minute = 60_000L
    private val hour = 60 * minute
    private val oldSaveTime = 1_700_000_000_000L
    private val deviceFixAt = longPreferencesKey("device_fix_at")
    private val takenAt = longPreferencesKey("device_fix_taken_at")
    private val askedAt = longPreferencesKey("refresh_asked_at")

    private lateinit var dir: File
    private lateinit var scope: CoroutineScope

    @Before
    fun open() {
        dir = kotlin.io.path.createTempDirectory("fix-at").toFile()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    }

    @After
    fun close() {
        scope.cancel()
        dir.deleteRecursively()
    }

    private fun store(name: String): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = scope) { File(dir, "$name.preferences_pb") }

    private suspend fun names(store: DataStore<Preferences>): Set<String> =
        store.data.first().asMap().keys.map { it.name }.toSet()

    @Test
    fun `a fix saved writes the position and when the phone took it, and no device_fix_at`() = runBlocking {
        val store = store("engine")
        val before = System.currentTimeMillis()
        WallpaperPrefs(store).setResolvedGpsLocation(45.46f, 9.19f, ageMillis = 3 * hour)
        val after = System.currentTimeMillis()
        assertEquals("the keys a fix writes", setOf("resolved_gps_lat", "resolved_gps_lon", "device_fix_taken_at"), names(store))
        val raw = store.data.first()
        assertNull("no save time", raw[deviceFixAt])
        assertEquals(45.46f, raw[floatPreferencesKey("resolved_gps_lat")]!!, 0f)
        assertEquals(9.19f, raw[floatPreferencesKey("resolved_gps_lon")]!!, 0f)
        assertTrue("taken three hours before it was saved", raw[takenAt]!! in (before - 3 * hour)..(after - 3 * hour))
    }

    @Test
    fun `Update location now writes its position, when the phone took it and the ask, and no device_fix_at`() = runBlocking {
        val store = store("found-now")
        val prefs = WallpaperPrefs(store)
        prefs.setDevicePositionFoundNow(41.90f, 12.50f, ageMillis = 20_000L)
        val written = setOf("resolved_gps_lat", "resolved_gps_lon", "device_fix_taken_at", "refresh_asked_at")
        assertEquals("the keys Update location now writes", written, names(store))
        val raw = store.data.first()
        assertNull("no save time", raw[deviceFixAt])
        assertEquals("taken 20 s before the ask, in one edit", raw[askedAt]!! - 20_000L, raw[takenAt])
        // Update weather now: the ask alone, no save time either.
        prefs.askRefreshNow()
        assertEquals("Update weather now adds no key", written, names(store))
    }

    @Test
    fun `a device_fix_at a store holds from before is not read, and stays as it was through every write`() = runBlocking {
        // Two stores written before, apart only by the save time: position, GPS chosen.
        suspend fun plant(store: DataStore<Preferences>, withSaveTime: Boolean) {
            store.edit {
                it[floatPreferencesKey("resolved_gps_lat")] = 41.90f
                it[floatPreferencesKey("resolved_gps_lon")] = 12.50f
                if (withSaveTime) it[deviceFixAt] = oldSaveTime
                it[booleanPreferencesKey("use_location")] = true
                it[stringPreferencesKey("device_location_kind")] = "gps"
            }
        }
        val old = store("old")
        plant(old, withSaveTime = true)
        val without = store("without")
        plant(without, withSaveTime = false)
        val prefs = WallpaperPrefs(old)
        val read = prefs.settingsFlow.first()
        assertEquals("not read: the settings of the store without it", WallpaperPrefs(without).settingsFlow.first(), read)
        assertEquals("the position", 41.90f, read.resolvedGpsLatitude!!, 0f)
        assertEquals("with no age", 0L, read.deviceFixTakenAtMillis)

        suspend fun kept(after: String) = assertEquals("device_fix_at $after", oldSaveTime, old.data.first()[deviceFixAt])
        kept("after the reading")
        prefs.setResolvedGpsLocation(45.46f, 9.19f, ageMillis = 2 * minute)
        kept("after a new fix")
        assertTrue("the new fix brings its age", prefs.settingsFlow.first().deviceFixTakenAtMillis > 0L)
        prefs.setDevicePositionFoundNow(45.07f, 7.69f, ageMillis = 0L)
        kept("after Update location now")
        prefs.askRefreshNow()
        kept("after Update weather now")
        prefs.setFixedHour(7.5f)
        kept("after a setting")
        val settings = prefs.settingsFlow.first()
        prefs.replaceAll(AppBackup.from(settings.copy(themeId = "winter"), CustomThemeData.EMPTY, "9.9", 0L).settings, emptyMap())
        assertEquals("the restore landed", "winter", prefs.settingsFlow.first().themeId)
        kept("after a restore")
    }
}
