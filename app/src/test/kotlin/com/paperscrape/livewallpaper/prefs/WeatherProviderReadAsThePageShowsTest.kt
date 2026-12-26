package com.paperscrape.livewallpaper.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.paperscrape.livewallpaper.engine.CustomThemeData
import com.paperscrape.livewallpaper.weather.WeatherProviderId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The weather provider reads as the page shows it** (decision 162), from the store and from a backup: an id no choice of
 * the page writes -- `visual_crossing`, a service the app does not talk to, among them -- reads as Open-Meteo's, the
 * provider the page already showed, and a backup written again carries `open_meteo`. The three ids the page writes read the same.
 */
class WeatherProviderReadAsThePageShowsTest {

    private class Store : DataStore<Preferences> {
        val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> get() = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    private val provider = stringPreferencesKey("weather_provider")

    /**
     * Ids no choice of the page writes, the other two providers' among them written in capitals or with a space: each reads
     * as Open-Meteo's, not as the provider it resembles.
     */
    private val unknown =
        listOf("visual_crossing", "", "OPEN_METEO", "open_meteo ", "x", "OPEN_WEATHER", " weatherapi_com", "Open_Weather")

    private fun storeRead(stored: String?): WallpaperSettings = runBlocking {
        val store = Store()
        if (stored != null) store.state.value = emptyPreferences().toMutablePreferences().apply { this[provider] = stored }
        val prefs = WallpaperPrefs(store, savedLookFor = { null })
        val flow = prefs.settingsFlow.first()
        assertEquals("settingsFlow and readSettings", flow, checkNotNull(prefs.readSettings()))
        flow
    }

    @Test
    fun `a stored id no choice writes reads as Open-Meteo's, a known one as written`() {
        for (id in unknown) {
            val s = storeRead(id)
            assertEquals("\"$id\"", "open_meteo", s.weatherProviderId)
            assertEquals("\"$id\", the page", WeatherProviderId.OPEN_METEO, s.weatherProvider)
        }
        for (known in WeatherProviderId.entries) assertEquals(known.storageId, storeRead(known.storageId).weatherProviderId)
        assertEquals("absent", "open_meteo", storeRead(null).weatherProviderId)
    }

    // ---- a backup ----

    /** The phone a restore lands on: OpenWeather chosen. */
    private val phone = WallpaperSettings(weatherProviderId = "open_weather")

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

    @Test
    fun `a backup's id no choice writes reads as Open-Meteo's, and is written again so`() {
        for (id in unknown) {
            val b = imported(backupWith { it.put("weatherProviderId", id) })
            assertEquals("\"$id\"", "open_meteo", b.settings.weatherProviderId)
            assertEquals("\"$id\" written again", "open_meteo", JSONObject(b.toJsonString()).getJSONObject("settings").getString("weatherProviderId"))
        }
        for (known in WeatherProviderId.entries) {
            val b = imported(backupWith { it.put("weatherProviderId", known.storageId) })
            assertEquals(known.storageId, b.settings.weatherProviderId)
        }
        assertEquals("absent: the phone's", "open_weather", imported(backupWith { it.remove("weatherProviderId") }).settings.weatherProviderId)
    }
}
