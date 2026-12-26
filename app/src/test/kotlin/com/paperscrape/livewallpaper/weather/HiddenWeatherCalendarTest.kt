package com.paperscrape.livewallpaper.weather

import com.paperscrape.livewallpaper.prefs.WallpaperSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The hidden hour's job is kept in the calendar only while Live Weather is on at the real time and PaperScrape is the
 * wallpaper** (decision 163), its rules held on the JVM: which outcomes of a run take the job out, when the settings want
 * it, and that a run takes it out exactly when one of the two is untrue, whatever the provider's key, the position, the
 * phone's permission and the answer held.
 */
class HiddenWeatherCalendarTest {

    private val now = 1_800_000_000_000L
    private val on = WallpaperSettings(liveWeatherEnabled = true, syncWithRealTime = true, useCustomLocation = true,
        customLocationLatitude = 43.77f, customLocationLongitude = 11.25f)

    /** An answer of Open-Meteo for the written place, ten minutes old: fresh for the job. */
    private val freshForThePlace = HeldWeather(WeatherProviderId.OPEN_METEO, HeldWeather.keyMark(""), WeatherRequest.coarse(43.77),
        WeatherRequest.coarse(11.25), WeatherObservation(observedAtMillis = now - 10L * 60_000L))

    @Test
    fun `only Live Weather off or at a fixed hour and another wallpaper take the job out`() {
        val out = setOf(HiddenWeather.Outcome.OFF_OR_FIXED_HOUR, HiddenWeather.Outcome.NOT_THE_WALLPAPER)
        for (outcome in HiddenWeather.Outcome.entries) {
            assertEquals("$outcome", outcome in out, HiddenWeather.cancelsTheJob(outcome))
        }
        assertTrue(HiddenWeather.cancelsTheJob(HiddenWeather.Outcome.OFF_OR_FIXED_HOUR))
        assertTrue(HiddenWeather.cancelsTheJob(HiddenWeather.Outcome.NOT_THE_WALLPAPER))
        assertFalse("settings not read are a passing failure", HiddenWeather.cancelsTheJob(HiddenWeather.Outcome.SETTINGS_UNREAD))
        assertFalse("a key missing keeps the job", HiddenWeather.cancelsTheJob(HiddenWeather.Outcome.NO_KEY))
        assertFalse("no position keeps the job", HiddenWeather.cancelsTheJob(HiddenWeather.Outcome.NO_POSITION))
        assertFalse("the permission taken keeps the job", HiddenWeather.cancelsTheJob(HiddenWeather.Outcome.PERMISSION_TAKEN))
        assertFalse("an answer still fresh keeps the job", HiddenWeather.cancelsTheJob(HiddenWeather.Outcome.FRESH))
        assertFalse("a rejected key keeps the job", HiddenWeather.cancelsTheJob(HiddenWeather.Outcome.KEY_REJECTED))
        assertFalse("a run that asks keeps the job", HiddenWeather.cancelsTheJob(HiddenWeather.Outcome.ASKS))
    }

    @Test
    fun `the settings want the job with Live Weather on at the real time`() {
        assertTrue(HiddenWeather.wanted(on))
        assertFalse("Live Weather off", HiddenWeather.wanted(on.copy(liveWeatherEnabled = false)))
        assertFalse("a fixed hour", HiddenWeather.wanted(on.copy(syncWithRealTime = false)))
        assertFalse(HiddenWeather.wanted(on.copy(liveWeatherEnabled = false, syncWithRealTime = false)))
        assertFalse("the factory's settings", HiddenWeather.wanted(WallpaperSettings()))
        assertTrue("whatever the place, the provider and its key", HiddenWeather.wanted(WallpaperSettings(liveWeatherEnabled = true,
            weatherProviderId = WeatherProviderId.OPEN_WEATHER.storageId)))
    }

    /**
     * Every combination of the switch, the hour, the provider and its key, the source of the position, the phone's
     * permission, the answer held, a key rejected before and the wallpaper: the run takes the job out exactly when Live Weather is off or at a fixed
     * hour or PaperScrape is not the wallpaper, read off the combination itself, and every outcome but the unread settings'
     * comes up.
     */
    @Test
    fun `a run takes the job out exactly when Live Weather is not running or PaperScrape is not the wallpaper`() {
        val phone = on.copy(useCustomLocation = false, useLocationForSunTimes = true)
        val kinds = listOf(
            on,
            on.copy(weatherProviderId = WeatherProviderId.OPEN_WEATHER.storageId),
            on.copy(weatherProviderId = WeatherProviderId.OPEN_WEATHER.storageId, openWeatherApiKey = "a key"),
            phone,
            phone.copy(resolvedGpsLatitude = 45.1f, resolvedGpsLongitude = 9.2f),
            on.copy(useCustomLocation = false, useLocationForSunTimes = false),
        )
        val rejected = KeyRejection(WeatherProviderId.OPEN_WEATHER, HeldWeather.keyMark("a key"), now, inARow = 4)
        val seen = HashSet<HiddenWeather.Outcome>()
        var runs = 0
        for (kind in kinds) for (enabled in listOf(true, false)) for (realTime in listOf(true, false)) {
            val settings = kind.copy(liveWeatherEnabled = enabled, syncWithRealTime = realTime)
            for (wallpaper in listOf(true, false)) for (mayUse in listOf(true, false)) for (held in listOf(null, freshForThePlace)) for (rejection in listOf(null, rejected)) {
                val outcome = HiddenWeather.skip(settings, wallpaper, mayUse, held, rejection, now).outcome
                seen += outcome
                runs++
                assertEquals(
                    "$outcome with Live Weather $enabled, real time $realTime, the wallpaper $wallpaper",
                    !(enabled && realTime) || !wallpaper,
                    HiddenWeather.cancelsTheJob(outcome),
                )
            }
        }
        assertEquals(6 * 2 * 2 * 2 * 2 * 2 * 2, runs)
        assertEquals(HiddenWeather.Outcome.entries.toSet() - HiddenWeather.Outcome.SETTINGS_UNREAD, seen)
    }

    /** Another wallpaper is told before a provider waiting for its key, so that run takes the job out too. */
    @Test
    fun `another wallpaper with a provider waiting for its key takes the job out`() {
        val noKey = on.copy(weatherProviderId = WeatherProviderId.OPEN_WEATHER.storageId)
        assertEquals(HiddenWeather.Outcome.NOT_THE_WALLPAPER, HiddenWeather.skip(noKey, false, true, null, null, now).outcome)
        assertEquals(HiddenWeather.Outcome.NO_KEY, HiddenWeather.skip(noKey, true, true, null, null, now).outcome)
        assertFalse("settings not read keep the job", HiddenWeather.cancelsTheJob(HiddenWeather.skip(null, false, true, null, null, now).outcome))
    }
}
