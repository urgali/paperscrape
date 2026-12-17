package com.paperscrape.livewallpaper.weather

import com.paperscrape.livewallpaper.prefs.WallpaperSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/**
 * The hidden hour's weather ([HiddenWeather], decision 99): every reason a run of the job asks nothing, the one case it asks,
 * from where, and when the showing takes the answer held instead of asking. And it reaches only the providers' own hosts,
 * which the manifest's inventory lists (`InternetInventoryTest`): the job asks through [WeatherRepository.providerFor].
 */
class HiddenWeatherTest {

    private val now = 1_800_000_000_000L
    private val on = WallpaperSettings(liveWeatherEnabled = true, syncWithRealTime = true, useCustomLocation = true,
        customLocationLatitude = 43.77f, customLocationLongitude = 11.25f)

    private fun held(
        ageMillis: Long,
        provider: WeatherProviderId = WeatherProviderId.OPEN_METEO,
        lat: Double = 43.77,
        lon: Double = 11.25,
        key: String = "",
    ) =
        HeldWeather(provider, HeldWeather.keyMark(key), WeatherRequest.coarse(lat), WeatherRequest.coarse(lon),
            WeatherObservation(observedAtMillis = now - ageMillis, source = provider))

    private fun outcome(settings: WallpaperSettings?, wallpaper: Boolean = true, mayUse: Boolean = true, held: HeldWeather? = null) =
        HiddenWeather.skip(settings, wallpaper, mayUse, held, now).outcome

    @Test
    fun `every reason not to ask`() {
        assertEquals(HiddenWeather.Outcome.SETTINGS_UNREAD, outcome(null))
        assertEquals(HiddenWeather.Outcome.OFF_OR_FIXED_HOUR, outcome(on.copy(liveWeatherEnabled = false)))
        assertEquals(HiddenWeather.Outcome.OFF_OR_FIXED_HOUR, outcome(on.copy(syncWithRealTime = false)))
        assertEquals(HiddenWeather.Outcome.NO_KEY, outcome(on.copy(weatherProviderId = WeatherProviderId.OPEN_WEATHER.storageId)))
        assertEquals(HiddenWeather.Outcome.NOT_THE_WALLPAPER, outcome(on, wallpaper = false))
        assertEquals(HiddenWeather.Outcome.NO_POSITION, outcome(on.copy(useCustomLocation = false, useLocationForSunTimes = false)))
        val phone = on.copy(useCustomLocation = false, useLocationForSunTimes = true)
        assertEquals("the phone's permission taken away", HiddenWeather.Outcome.PERMISSION_TAKEN, outcome(phone, mayUse = false))
        assertEquals("no position saved yet", HiddenWeather.Outcome.NO_POSITION, outcome(phone))
        assertEquals("an answer under 55 minutes", HiddenWeather.Outcome.FRESH, outcome(on, held = held(54L * 60_000L)))
    }

    @Test
    fun `it asks from the last position known, and again when the answer is old or another place's`() {
        val d = HiddenWeather.skip(on, true, true, null, now)
        assertEquals(HiddenWeather.Outcome.ASKS, d.outcome)
        assertEquals(43.77, d.fix!!.latitude, 1e-4)
        val phone = on.copy(useCustomLocation = false, useLocationForSunTimes = true, resolvedGpsLatitude = 45.1f, resolvedGpsLongitude = 9.2f)
        assertEquals(45.1, HiddenWeather.skip(phone, true, true, null, now).fix!!.latitude, 1e-4)
        assertEquals(HiddenWeather.Outcome.ASKS, outcome(on, held = held(56L * 60_000L)))
        assertEquals(HiddenWeather.Outcome.ASKS, outcome(on, held = held(10L * 60_000L, lat = 44.0)))
        assertEquals(HiddenWeather.Outcome.ASKS, outcome(on, held = held(10L * 60_000L, provider = WeatherProviderId.WEATHER_API_COM)))
    }

    @Test
    fun `the showing takes an answer under an hour old for the same place and provider`() {
        assertNotNull(HiddenWeather.takenFor(held(59L * 60_000L), WeatherProviderId.OPEN_METEO, "", 43.7712, 11.2498, now))
        assertNull(HiddenWeather.takenFor(held(61L * 60_000L), WeatherProviderId.OPEN_METEO, "", 43.77, 11.25, now))
        assertNull(HiddenWeather.takenFor(held(5L * 60_000L), WeatherProviderId.OPEN_METEO, "", 43.80, 11.25, now))
        assertNull(HiddenWeather.takenFor(held(5L * 60_000L), WeatherProviderId.OPEN_WEATHER, "", 43.77, 11.25, now))
        assertNull("an answer from the future is not taken", HiddenWeather.takenFor(held(-60_000L), WeatherProviderId.OPEN_METEO, "", 43.77, 11.25, now))
        assertNull(HiddenWeather.takenFor(null, WeatherProviderId.OPEN_METEO, "", 43.77, 11.25, now))
    }

    /**
     * **An answer held is the key's it was asked with**: with another key (a new one written in, one key for another), the job
     * asks and the showing takes nothing, so a new key is tried at once and a wrong one is not hidden behind the old one's
     * answer for up to an hour.
     */
    @Test
    fun `an answer another key brought is neither fresh nor taken`() {
        val weatherApi = on.copy(weatherProviderId = WeatherProviderId.WEATHER_API_COM.storageId, weatherApiComApiKey = "test-key-new")
        val oldKey = held(10L * 60_000L, provider = WeatherProviderId.WEATHER_API_COM, key = "test-key-old")
        val sameKey = held(10L * 60_000L, provider = WeatherProviderId.WEATHER_API_COM, key = "test-key-new")
        assertEquals(HiddenWeather.Outcome.ASKS, outcome(weatherApi, held = oldKey))
        assertEquals(HiddenWeather.Outcome.FRESH, outcome(weatherApi, held = sameKey))
        assertNull(HiddenWeather.takenFor(oldKey, WeatherProviderId.WEATHER_API_COM, "test-key-new", 43.77, 11.25, now))
        assertNotNull(HiddenWeather.takenFor(sameKey, WeatherProviderId.WEATHER_API_COM, "test-key-new", 43.77, 11.25, now))
    }

    /** The job asks the provider itself, as the wallpaper does: no host of its own. */
    @Test
    fun `the job asks through the providers, no host of its own`() {
        var dir: File? = File(".").absoluteFile
        var f: File? = null
        while (dir != null && f == null) {
            File(dir, "app/src/main/kotlin/com/paperscrape/livewallpaper/weather/HiddenWeatherJobService.kt").takeIf { it.isFile }?.let { f = it }
            dir = dir.parentFile
        }
        val source = f!!.readText()
        assertEquals(false, source.contains("http"))
        assertEquals(true, source.lines().any { it.trim().startsWith("val result = WeatherRepository.providerFor(settings.weatherProvider).fetch(") })
    }

    /**
     * A job the phone stops is not an error: the run's cancellation is thrown on, caught before every other exception, so the
     * log does not say "job: error" for it and the job is not finished; and the service's scope ends with the service.
     */
    @Test
    fun `a stopped job is not logged as an error and the scope ends with the service`() {
        var dir: File? = File(".").absoluteFile
        var f: File? = null
        while (dir != null && f == null) {
            File(dir, "app/src/main/kotlin/com/paperscrape/livewallpaper/weather/HiddenWeatherJobService.kt").takeIf { it.isFile }?.let { f = it }
            dir = dir.parentFile
        }
        val lines = f!!.readLines().map { it.substringBefore("//").trim() }
        val stopped = lines.indexOf("} catch (stopped: CancellationException) {")
        val other = lines.indexOf("} catch (e: Exception) {")
        assertEquals(true, stopped in 0 until other)
        assertEquals("throw stopped", lines.subList(stopped + 1, other).first { it.isNotEmpty() })
        val launch = lines.indexOf("run = scope.launch {")
        val finished = lines.indexOf("jobFinished(params, false)")
        assertEquals(true, launch in 0 until stopped && other < finished)
        assertEquals(false, lines.subList(launch, finished).any { it.contains("runCatching") })
        val destroy = lines.indexOf("override fun onDestroy() {")
        assertEquals(true, destroy >= 0)
        assertEquals("scope.cancel()", lines[destroy + 1])
    }

    /**
     * **A run that fails waits for the next hour** (decision 99): the job finishes every run without asking the phone to try
     * again on its back-off (30 s, then doubling), so a weather service that is down is asked at most once a period by the
     * job; and nothing sets a back-off of its own.
     */
    @Test
    fun `a failed run waits for the next hour, never the phone's back-off`() {
        var dir: File? = File(".").absoluteFile
        var f: File? = null
        while (dir != null && f == null) {
            File(dir, "app/src/main/kotlin/com/paperscrape/livewallpaper/weather/HiddenWeatherJobService.kt").takeIf { it.isFile }?.let { f = it }
            dir = dir.parentFile
        }
        val lines = f!!.readLines().map { it.substringBefore("//").trim() }.filterNot { it.startsWith("*") || it.startsWith("/*") }
        val finishes = lines.filter { it.contains("jobFinished(") }
        assertEquals(listOf("jobFinished(params, false)"), finishes)
        assertEquals(false, lines.any { it.contains("setBackoffCriteria") })
        assertEquals(true, lines.contains("suspend fun runOnce(context: Context) {"))
    }

    /**
     * **A run the phone stops waits for the next hour too** (decision 99): `onStopJob` answers that the job is not to be
     * tried again, so a request cut by a network gone or by the phone's sleep is not asked again on the phone's back-off.
     */
    @Test
    fun `a run the phone stops waits for the next hour too`() {
        var dir: File? = File(".").absoluteFile
        var f: File? = null
        while (dir != null && f == null) {
            File(dir, "app/src/main/kotlin/com/paperscrape/livewallpaper/weather/HiddenWeatherJobService.kt").takeIf { it.isFile }?.let { f = it }
            dir = dir.parentFile
        }
        val lines = f!!.readLines().map { it.substringBefore("//").trim() }.filterNot { it.startsWith("*") || it.startsWith("/*") }
        val stop = lines.indexOf("override fun onStopJob(params: JobParameters): Boolean {")
        assertEquals(true, stop >= 0)
        val end = (stop + 1 until lines.size).first { lines[it] == "}" }
        val returns = lines.subList(stop + 1, end).filter { it.startsWith("return") }
        assertEquals(listOf("return false"), returns)
        assertEquals(true, lines.subList(stop + 1, end).contains("run?.cancel()"))
    }
}
