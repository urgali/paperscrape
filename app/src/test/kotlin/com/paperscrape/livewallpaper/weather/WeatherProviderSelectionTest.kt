package com.paperscrape.livewallpaper.weather

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.paperscrape.livewallpaper.location.DeviceLocationKind
import com.paperscrape.livewallpaper.prefs.WallpaperPrefs
import com.paperscrape.livewallpaper.prefs.WallpaperSettings
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Choosing a provider, persisting the choice, and what changing it must not disturb.
 */
class WeatherProviderSelectionTest {

    /**
     * **Open-Meteo is the default, and this is the test that says so.**
     *
     * Three separate statements, because they can drift apart: the enum's `DEFAULT`, what a
     * default-constructed settings object resolves to, and -- the one that actually reaches a user
     * -- that the default provider needs no key, so Live Weather works on a fresh install without
     * anybody registering anywhere.
     */
    @Test
    fun `a fresh install uses the keyless provider`() {
        assertEquals(WeatherProviderId.OPEN_METEO, WeatherProviderId.DEFAULT)
        assertEquals(WeatherProviderId.OPEN_METEO, WallpaperSettings().weatherProvider)
        assertTrue(
            "the default provider must be usable without a key",
            !WeatherRepository.providerFor(WallpaperSettings().weatherProvider).requiresApiKey,
        )
        assertEquals("", WallpaperSettings().apiKeyForWeatherProvider)
    }

    /**
     * A store that holds `visual_crossing`, as older installs that had chosen Visual Crossing saved it: the id names no
     * provider of this app, so it reads as the default -- Open-Meteo, which needs no key. Such an install lands on a
     * working configuration rather than on a provider that cannot run, with no migration code.
     */
    @Test
    fun `an install that had chosen the removed provider falls back to Open-Meteo`() {
        val upgraded = WallpaperSettings(weatherProviderId = "visual_crossing")
        assertEquals(WeatherProviderId.OPEN_METEO, upgraded.weatherProvider)
        assertTrue(!WeatherRepository.providerFor(upgraded.weatherProvider).requiresApiKey)
    }

    /** Visual Crossing is reachable by no id, `visual_crossing` included. */
    @Test
    fun `the removed provider is gone from the registry`() {
        assertTrue(WeatherProviderId.entries.none { it.storageId == "visual_crossing" })
        assertTrue(WeatherProviderId.entries.none { it.displayName.contains("Visual Crossing") })
        assertEquals(3, WeatherProviderId.entries.size)
    }

    /**
     * Ids are stored as strings so that reordering the enum cannot reinterpret an existing
     * install's choice. Pinning the exact strings is what makes that promise real -- renaming one
     * would silently reset every install that had chosen it.
     */
    @Test
    fun `storage ids are stable`() {
        assertEquals("open_meteo", WeatherProviderId.OPEN_METEO.storageId)
        assertEquals("weatherapi_com", WeatherProviderId.WEATHER_API_COM.storageId)
        assertEquals("open_weather", WeatherProviderId.OPEN_WEATHER.storageId)
    }

    @Test
    fun `a stored id round-trips`() {
        for (provider in WeatherProviderId.entries) {
            assertEquals(provider, WeatherProviderId.fromStorageId(provider.storageId))
        }
    }

    /** An install written by a future version, or a corrupted value, reads as the default. */
    @Test
    fun `an unknown stored id falls back to the default rather than failing`() {
        assertEquals(WeatherProviderId.DEFAULT, WeatherProviderId.fromStorageId("some_future_provider"))
        assertEquals(WeatherProviderId.DEFAULT, WeatherProviderId.fromStorageId(null))
        assertEquals(WeatherProviderId.DEFAULT, WeatherProviderId.fromStorageId(""))
    }

    @Test
    fun `every id resolves to a provider`() {
        for (id in WeatherProviderId.entries) {
            assertEquals(id, WeatherRepository.providerFor(id).id)
        }
    }

    // -- keys are per provider ---------------------------------------------------------------------

    /**
     * Changing provider ([WallpaperPrefs.setWeatherProvider], what the *Weather & time* page calls) keeps the custom
     * location, the phone location, the Live Weather switch and every provider's key: written to a store on a scratch
     * file and read back as the app reads it, the settings after the switch are the ones before, provider aside.
     */
    @Test
    fun `switching provider disturbs no other weather setting`() {
        val dir = kotlin.io.path.createTempDirectory("weather-provider").toFile()
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val prefs = WallpaperPrefs(PreferenceDataStoreFactory.create(scope = scope) { File(dir, "prefs.preferences_pb") })
            val (before, after) = runBlocking {
                prefs.setUseCustomLocation()
                prefs.setCustomLocation(43.77925f, 11.24626f, "Florence, Italy")
                prefs.setLiveWeatherEnabled(true)
                prefs.setLiveWeatherApiKey("open-meteo-key")
                prefs.setWeatherApiComApiKey("weatherapi-com-key")
                prefs.setOpenWeatherApiKey("open-weather-key")
                prefs.setWeatherProvider(WeatherProviderId.OPEN_METEO)
                val before = prefs.settingsFlow.first()
                prefs.setWeatherProvider(WeatherProviderId.WEATHER_API_COM)
                before to prefs.settingsFlow.first()
            }

            assertEquals(WeatherProviderId.OPEN_METEO, before.weatherProvider)
            assertEquals(WeatherProviderId.WEATHER_API_COM, after.weatherProvider)
            assertTrue(after.useCustomLocation)
            assertTrue(!after.useLocationForSunTimes)
            assertEquals(43.77925f, after.customLocationLatitude)
            assertEquals(11.24626f, after.customLocationLongitude)
            assertEquals("Florence, Italy", after.customLocationLabel)
            assertTrue(after.liveWeatherEnabled)
            assertEquals("open-meteo-key", after.liveWeatherApiKey)
            assertEquals("weatherapi-com-key", after.weatherApiComApiKey)
            assertEquals("open-weather-key", after.openWeatherApiKey)
            assertEquals("every other setting as it was", before.copy(weatherProviderId = after.weatherProviderId), after)
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    /** The three choices of *Location*, each written over the other two: one source on, or none. */
    @Test
    fun `each choice of location turns the other one off`() {
        val dir = kotlin.io.path.createTempDirectory("location-choice").toFile()
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val prefs = WallpaperPrefs(PreferenceDataStoreFactory.create(scope = scope) { File(dir, "prefs.preferences_pb") })
            suspend fun read() = prefs.settingsFlow.first().let { it.useLocationForSunTimes to it.useCustomLocation }
            runBlocking {
                prefs.setUseCustomLocation()
                assertEquals("custom", false to true, read())
                prefs.setLocationOff()
                assertEquals("off after custom", false to false, read())
                prefs.setDeviceLocation(DeviceLocationKind.GPS)
                assertEquals("the phone's", true to false, read())
                prefs.setUseCustomLocation()
                assertEquals("custom after the phone's", false to true, read())
                prefs.setDeviceLocation(DeviceLocationKind.NETWORK)
                assertEquals("the phone's after custom", true to false, read())
                prefs.setLocationOff()
                assertEquals("off after the phone's", false to false, read())
            }
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    /**
     * Open-Meteo's key may be blank and still work; neither alternative's may.
     *
     * Written as "exactly one" rather than as a list, so adding a fourth keyless provider -- which
     * would quietly make the default's keylessness unremarkable -- is a deliberate edit here.
     */
    @Test
    fun `exactly one provider can run without a key, and it is the default`() {
        val keyless = WeatherProviderId.entries.filter { !WeatherRepository.providerFor(it).requiresApiKey }
        assertEquals(listOf(WeatherProviderId.OPEN_METEO), keyless)
        assertEquals(WeatherProviderId.DEFAULT, keyless.single())
    }

    /**
     * **The three-way selection**, in one test: the default resolves to Open-Meteo, and each explicit choice resolves to
     * itself and to its own key, three keys apart, so no provider is handed another's.
     */
    @Test
    fun `each explicit choice resolves to its own provider and key`() {
        val settings = WallpaperSettings(
            liveWeatherApiKey = "open-meteo-key",
            weatherApiComApiKey = "weatherapi-com-key",
            openWeatherApiKey = "open-weather-key",
        )
        assertEquals(WeatherProviderId.OPEN_METEO, settings.weatherProvider)
        assertEquals("open-meteo-key", settings.apiKeyForWeatherProvider)

        val viaWeatherApi = settings.copy(weatherProviderId = WeatherProviderId.WEATHER_API_COM.storageId)
        assertEquals(WeatherProviderId.WEATHER_API_COM, viaWeatherApi.weatherProvider)
        assertEquals("weatherapi-com-key", viaWeatherApi.apiKeyForWeatherProvider)

        val viaOpenWeather = settings.copy(weatherProviderId = WeatherProviderId.OPEN_WEATHER.storageId)
        assertEquals(WeatherProviderId.OPEN_WEATHER, viaOpenWeather.weatherProvider)
        assertEquals("open-weather-key", viaOpenWeather.apiKeyForWeatherProvider)
    }

    // -- results ------------------------------------------------------------------------------------

    @Test
    fun `only a success produces a snapshot`() {
        assertNull(WeatherRepository.snapshotOf(WeatherFetchResult.MissingApiKey))
        assertNull(
            WeatherRepository.snapshotOf(
                WeatherFetchResult.Failed(WeatherFailure.NETWORK),
            ),
        )
        val observation = WeatherObservation(
            cloudCoverPercent = 50,
            condition = WeatherCondition.PARTLY_CLOUDY,
            observedAtMillis = 1L,
        )
        assertEquals(
            0.5f,
            WeatherRepository.snapshotOf(WeatherFetchResult.Success(observation))!!.cloudCoverFraction,
            0.0001f,
        )
    }
}
