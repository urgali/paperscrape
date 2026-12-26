package com.paperscrape.livewallpaper.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.paperscrape.livewallpaper.engine.CustomThemeData
import com.paperscrape.livewallpaper.location.DeviceLocationKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The device's location kind reads as the page writes it** (decision 162), from the store and from a backup: the page
 * writes `network` or `gps`, and an id it never writes -- `wifi`, `GPS` in capitals, ` gps` with a space -- reads as
 * `network`, as the store reads it. A backup written again, and the store a restore writes, carry `network`; `network` and
 * `gps` read the same, and a backup without the key reads as the phone's.
 */
class DeviceLocationKindReadAsThePageWritesTest {

    private class Store : DataStore<Preferences> {
        val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> get() = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    private val kind = stringPreferencesKey("device_location_kind")

    /** Ids the page never writes, the two it writes among them in capitals or with a space. */
    private val unknown = listOf("wifi", "GPS", " gps", "gps ", "Network", "NETWORK", "", "x")

    private fun storeRead(stored: String?): WallpaperSettings = runBlocking {
        val store = Store()
        if (stored != null) store.state.value = emptyPreferences().toMutablePreferences().apply { this[kind] = stored }
        val prefs = WallpaperPrefs(store, savedLookFor = { null })
        val flow = prefs.settingsFlow.first()
        assertEquals("settingsFlow and readSettings", flow, checkNotNull(prefs.readSettings()))
        flow
    }

    @Test
    fun `a stored id the page never writes reads as network, network and gps as written`() {
        for (id in unknown) assertEquals("\"$id\"", DeviceLocationKind.NETWORK, storeRead(id).deviceLocationKind)
        assertEquals(DeviceLocationKind.GPS, storeRead("gps").deviceLocationKind)
        assertEquals(DeviceLocationKind.NETWORK, storeRead("network").deviceLocationKind)
        assertEquals("absent", DeviceLocationKind.NETWORK, storeRead(null).deviceLocationKind)
    }

    // ---- a backup ----

    /** The phone a restore lands on: GPS chosen. */
    private val phone = WallpaperSettings(deviceLocationKind = DeviceLocationKind.GPS)

    private fun backupWith(edit: (JSONObject) -> Unit): String {
        val json = JSONObject(AppBackup.from(WallpaperSettings(), CustomThemeData.EMPTY, "3.6", 0L).toJsonString())
        edit(json.getJSONObject("settings"))
        return json.toString()
    }

    private fun imported(raw: String): AppBackup {
        val parsed = parseAppBackup(raw, phone)
        assertTrue("$parsed", parsed is BackupParseResult.Ok)
        return (parsed as BackupParseResult.Ok).backup
    }

    private fun writtenAgain(b: AppBackup): String =
        JSONObject(b.toJsonString()).getJSONObject("settings").getString("deviceLocationKind")

    /** What a restore of [b] writes in the store's own entry. */
    private fun restored(b: AppBackup): String? = runBlocking {
        val store = Store()
        WallpaperPrefs(store, savedLookFor = { null }).replaceAll(b.settings, emptyMap())
        store.state.value[kind]
    }

    @Test
    fun `a backup's id the page never writes reads as network, and is written again and restored so`() {
        for (id in unknown) {
            val b = imported(backupWith { it.put("deviceLocationKind", id) })
            assertEquals("\"$id\"", "network", b.settings.deviceLocationKind)
            assertEquals("\"$id\" written again", "network", writtenAgain(b))
            assertEquals("\"$id\" restored", "network", restored(b))
        }
        for (known in listOf("gps", "network")) {
            val b = imported(backupWith { it.put("deviceLocationKind", known) })
            assertEquals(known, b.settings.deviceLocationKind)
            assertEquals("$known written again", known, writtenAgain(b))
            assertEquals("$known restored", known, restored(b))
        }
        assertEquals("absent: the phone's", "gps", imported(backupWith { it.remove("deviceLocationKind") }).settings.deviceLocationKind)
    }
}
