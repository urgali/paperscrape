package com.paperscrape.livewallpaper.weather

import com.paperscrape.livewallpaper.location.DeviceLocationFix
import com.paperscrape.livewallpaper.location.LocationSource
import com.paperscrape.livewallpaper.prefs.WallpaperSettings

/**
 * The weather asked once an hour **while the wallpaper is hidden** too (`DESIGN_NOTES.md` §12, decision 99: every
 * hour while hidden too, with the last position known and no new permission), so the
 * scene has this hour's weather the moment the screen comes on instead of asking for it then. Its rules, with no Android in
 * them; the job is [HiddenWeatherJobService], the answers kept [HeldWeatherStore].
 *
 * - **The last position known, no request**: the place the user wrote (*Custom*), or the phone's position the wallpaper
 *   saved at its last fix (`resolved_gps_*`); no location is asked, no radio started; the phone's position only while the
 *   phone still lets PaperScrape use it.
 * - **It does not ask** ([skip]) when Live Weather is off or the scene is at a fixed hour, when the selected provider has no
 *   key, when PaperScrape is not the wallpaper, without a position (or with the phone's permission taken away), and when the
 *   weather held is less than [FRESH_MILLIS] old for the same place, provider and key (the wallpaper's own answers count
 *   too).
 * - **The showing takes the answer held** ([takenFor]) when it is less than [TAKEN_MILLIS] old, for the same place (two
 *   decimals, as on the wire), provider and key, and asks nothing; its hourly timer counts from that answer. An answer
 *   another key brought is never taken: a new key is asked with ([HeldWeather.isFor]).
 */
object HiddenWeather {

    /** The job's id in the phone's scheduler (the update check is 1515, its one-off run 1516). */
    const val JOB_ID = 1517

    /** The job's period. */
    const val PERIOD_MILLIS = 60L * 60_000L

    /** An answer held this young is not asked again by the job. */
    const val FRESH_MILLIS = 55L * 60_000L

    /** An answer held this young is the showing's, which asks nothing. */
    const val TAKEN_MILLIS = 60L * 60_000L

    /** Why a run of the job asks nothing; [ASKS] when it asks. */
    enum class Outcome { ASKS, SETTINGS_UNREAD, OFF_OR_FIXED_HOUR, NO_KEY, NOT_THE_WALLPAPER, NO_POSITION, PERMISSION_TAKEN, FRESH }

    /** One run's decision: what it does and, when it asks, for where. */
    class Decision(val outcome: Outcome, val fix: DeviceLocationFix? = null)

    /**
     * What a run of the job does with [settings] (null: not read), whether PaperScrape [isTheWallpaper], whether the phone
     * [mayUsePhonePosition] for the source the settings choose, the answer [held] and the wall clock [nowMillis].
     */
    fun skip(
        settings: WallpaperSettings?,
        isTheWallpaper: Boolean,
        mayUsePhonePosition: Boolean,
        held: HeldWeather?,
        nowMillis: Long,
    ): Decision {
        if (settings == null) return Decision(Outcome.SETTINGS_UNREAD)
        if (!LiveWeatherSchedule.runs(settings.liveWeatherEnabled, settings.syncWithRealTime)) return Decision(Outcome.OFF_OR_FIXED_HOUR)
        val provider = settings.weatherProvider
        if (!LiveWeatherSchedule.wouldFetch(true, provider, settings.apiKeyForWeatherProvider)) return Decision(Outcome.NO_KEY)
        if (!isTheWallpaper) return Decision(Outcome.NOT_THE_WALLPAPER)
        val fix = when (LocationSource.of(settings)) {
            LocationSource.CUSTOM -> DeviceLocationFix(settings.customLocationLatitude.toDouble(), settings.customLocationLongitude.toDouble())
            LocationSource.NONE -> null
            else -> {
                if (!mayUsePhonePosition) return Decision(Outcome.PERMISSION_TAKEN)
                val lat = settings.resolvedGpsLatitude
                val lon = settings.resolvedGpsLongitude
                if (lat != null && lon != null) DeviceLocationFix(lat.toDouble(), lon.toDouble()) else null
            }
        } ?: return Decision(Outcome.NO_POSITION)
        if (held != null && held.isFor(provider, settings.apiKeyForWeatherProvider, fix.latitude, fix.longitude) && nowMillis - held.observation.observedAtMillis in 0 until FRESH_MILLIS) {
            return Decision(Outcome.FRESH)
        }
        return Decision(Outcome.ASKS, fix)
    }

    /**
     * The answer [held] as the showing's, about to ask [provider] with [apiKey] for ([latitude], [longitude]) at [nowMillis]:
     * a success when it is under [TAKEN_MILLIS] old for that place, provider and key, else null (the showing asks).
     */
    fun takenFor(
        held: HeldWeather?,
        provider: WeatherProviderId,
        apiKey: String,
        latitude: Double,
        longitude: Double,
        nowMillis: Long,
    ): WeatherFetchResult.Success? {
        if (held == null || !held.isFor(provider, apiKey, latitude, longitude)) return null
        val age = nowMillis - held.observation.observedAtMillis
        if (age !in 0 until TAKEN_MILLIS) return null
        return WeatherFetchResult.Success(held.observation)
    }
}

/**
 * A provider's answer kept ([HeldWeatherStore]): the provider, the mark of the key it was asked with ([keyMark]), the place
 * as it goes on the wire, the observation.
 */
class HeldWeather(
    val provider: WeatherProviderId,
    val keyMark: Int,
    val latitude: Double,
    val longitude: Double,
    val observation: WeatherObservation,
) {
    /**
     * Whether it answers [provider] asked with [apiKey] for ([lat], [lon]), the place compared at two decimals, as the request
     * sends it.
     */
    fun isFor(provider: WeatherProviderId, apiKey: String, lat: Double, lon: Double): Boolean =
        this.provider == provider && keyMark == keyMark(apiKey) &&
            WeatherRequest.coarse(lat) == latitude && WeatherRequest.coarse(lon) == longitude

    companion object {
        /** What the store keeps of a key to tell it from another: its hash, never the key (an empty key's where none is set). */
        fun keyMark(apiKey: String): Int = apiKey.hashCode()
    }
}
