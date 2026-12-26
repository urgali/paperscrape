package com.paperscrape.livewallpaper.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.paperscrape.livewallpaper.engine.CustomThemeData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **A place's name and the three API keys read cut as their fields cut them** (decision 162), from the store and from a
 * backup: past [AppBackup.MAX_TEXT_SETTING_CHARS] characters at that many, never between the two halves of a surrogate pair
 * (the one function [keptText] the setters use), and a text within the ceiling the same. A backup without one leaves the
 * phone's.
 */
class TextSettingsCutWhenReadTest {

    private class Store : DataStore<Preferences> {
        val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> get() = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    private val ceiling = AppBackup.MAX_TEXT_SETTING_CHARS

    /** The four texts, by their store key and their backup field, and how each reads. */
    private val texts: List<Triple<String, String, (AppBackup.BackupSettings) -> String>> = listOf(
        Triple("custom_location_label", "customLocationLabel") { s -> s.customLocationLabel },
        Triple("live_weather_api_key", "liveWeatherApiKey") { s -> s.liveWeatherApiKey },
        Triple("weatherapi_com_api_key", "weatherApiComApiKey") { s -> s.weatherApiComApiKey },
        Triple("open_weather_api_key", "openWeatherApiKey") { s -> s.openWeatherApiKey },
    )

    private fun storeTexts(s: WallpaperSettings): List<String> =
        listOf(s.customLocationLabel, s.liveWeatherApiKey, s.weatherApiComApiKey, s.openWeatherApiKey)

    private fun storeRead(text: String): List<String> = runBlocking {
        val store = Store()
        store.state.value = emptyPreferences().toMutablePreferences().apply {
            for ((key, _, _) in texts) this[stringPreferencesKey(key)] = text
        }
        val prefs = WallpaperPrefs(store, savedLookFor = { null })
        val flow = prefs.settingsFlow.first()
        assertEquals("settingsFlow and readSettings", flow, checkNotNull(prefs.readSettings()))
        storeTexts(flow)
    }

    /** What each text reads as, written [text] and read over [phone]. */
    private fun backupRead(text: String, phone: WallpaperSettings): List<String> {
        val json = JSONObject(AppBackup.from(WallpaperSettings(), CustomThemeData.EMPTY, "5.16", 0L).toJsonString())
        for ((_, field, _) in texts) json.getJSONObject("settings").put(field, text)
        val parsed = parseAppBackup(json.toString(), phone)
        assertTrue("$parsed", parsed is BackupParseResult.Ok)
        val s = (parsed as BackupParseResult.Ok).backup.settings
        return texts.map { (_, _, read) -> read(s) }
    }

    /** (written, read) pairs: past the ceiling, across a pair at it, at it, and short. */
    private val cases = listOf(
        "x".repeat(ceiling + 500) to "x".repeat(ceiling),
        "z".repeat(ceiling + 1) to "z".repeat(ceiling),
        "y".repeat(ceiling - 1) + "🎃" to "y".repeat(ceiling - 1),
        "w".repeat(ceiling - 2) + "🎃" to "w".repeat(ceiling - 2) + "🎃",
        "v".repeat(ceiling) to "v".repeat(ceiling),
        "Roma" to "Roma",
    )

    @Test
    fun `a stored place name or key past the ceiling reads cut as its field cuts it`() {
        for ((written, read) in cases) assertEquals("${written.length} characters", List(4) { read }, storeRead(written))
    }

    @Test
    fun `a backup's place name or key past the ceiling reads cut as its field cuts it, not as the phone's`() {
        val phone = WallpaperSettings(
            customLocationLabel = "Florence",
            liveWeatherApiKey = "phone-key",
            weatherApiComApiKey = "phone-key",
            openWeatherApiKey = "phone-key",
        )
        for ((written, read) in cases) assertEquals("${written.length} characters", List(4) { read }, backupRead(written, phone))
    }

    @Test
    fun `a backup without a place name or a key leaves the phone's as they are`() {
        val phone = WallpaperSettings(
            customLocationLabel = "Florence",
            liveWeatherApiKey = "live-key",
            weatherApiComApiKey = "weatherapi-key",
            openWeatherApiKey = "openweather-key",
        )
        val json = JSONObject(AppBackup.from(WallpaperSettings(), CustomThemeData.EMPTY, "5.16", 0L).toJsonString())
        for ((_, field, _) in texts) json.getJSONObject("settings").remove(field)
        val parsed = parseAppBackup(json.toString(), phone)
        assertTrue("$parsed", parsed is BackupParseResult.Ok)
        val s = (parsed as BackupParseResult.Ok).backup.settings
        assertEquals(storeTexts(phone), texts.map { (_, _, read) -> read(s) })
    }
}
