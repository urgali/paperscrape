package com.paperscrape.livewallpaper.weather

import com.paperscrape.livewallpaper.location.DeviceLocationFix
import com.paperscrape.livewallpaper.location.LocationSource
import com.paperscrape.livewallpaper.prefs.WallpaperSettings

/**
 * The weather asked once an hour **while the wallpaper is hidden** too (decision 99: every hour while hidden too, with the
 * last position known and no new permission), so the scene has this hour's weather the moment the screen comes on instead
 * of asking for it then. Its rules, with no Android in them; the job is [HiddenWeatherJobService], the answers kept
 * [HeldWeatherStore].
 *
 * - **The last position known, no request**: the place the user wrote (*Custom*), or the phone's position the wallpaper
 *   saved at its last fix (`resolved_gps_*`); no location is asked, no radio started; the phone's position only while the
 *   phone still lets PaperScrape use it.
 * - **It does not ask** ([skip]) when Live Weather is off or the scene is at a fixed hour, when PaperScrape is not the
 *   wallpaper, when the selected provider has no key, without a position (or with the phone's permission taken away),
 *   when the weather held is less than [FRESH_MILLIS] old for the same place, provider and key (the wallpaper's own answers
 *   count too), and **while a key rejected again and again waits** ([rejectedWaitMillis]): the first rejection is tried
 *   again at the next hour, a key just made starting to work a little later; then after 2, 4, 8 and 16 hours, then once a day.
 * - **The job is kept in the calendar only while Live Weather is on at the real time ([wanted]) and PaperScrape is the
 *   wallpaper** (decision 163): put in each time the wallpaper's service starts, it is taken out by a run that finds either
 *   untrue ([cancelsTheJob]) and by the wallpaper's engine when the user turns Live Weather off or picks a fixed hour, and
 *   put back by the engine when it hides after a showing or the screen goes off ([HiddenWeatherJobService]); every other
 *   reason not to ask keeps it for its next hour.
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
    enum class Outcome { ASKS, SETTINGS_UNREAD, OFF_OR_FIXED_HOUR, NO_KEY, NOT_THE_WALLPAPER, NO_POSITION, PERMISSION_TAKEN, FRESH, KEY_REJECTED }

    /** One run's decision: what it does and, when it asks, for where. */
    class Decision(val outcome: Outcome, val fix: DeviceLocationFix? = null)

    /** Whether [settings] want the job: Live Weather on at the real time ([LiveWeatherSchedule.runs]). */
    fun wanted(settings: WallpaperSettings): Boolean = LiveWeatherSchedule.runs(settings.liveWeatherEnabled, settings.syncWithRealTime)

    /**
     * Whether a run that ends with [outcome] takes the job out of the calendar (decision 163): Live Weather off or at a fixed
     * hour, PaperScrape not the wallpaper. Settings not read are a passing failure; a key, a position or a permission missing,
     * an answer still fresh and a rejected key waiting, keep the job for its next hour.
     */
    fun cancelsTheJob(outcome: Outcome): Boolean = when (outcome) {
        Outcome.OFF_OR_FIXED_HOUR, Outcome.NOT_THE_WALLPAPER -> true
        Outcome.ASKS, Outcome.SETTINGS_UNREAD, Outcome.NO_KEY, Outcome.NO_POSITION, Outcome.PERMISSION_TAKEN, Outcome.FRESH, Outcome.KEY_REJECTED -> false
    }

    /**
     * What a run of the job does with [settings] (null: not read), whether PaperScrape [isTheWallpaper], whether the phone
     * [mayUsePhonePosition] for the source the settings choose, the answer [held], the last [rejection] of a key and the wall
     * clock [nowMillis]. Another
     * wallpaper is told before a missing key: with another wallpaper set, the run takes the job out whatever the key.
     */
    fun skip(
        settings: WallpaperSettings?,
        isTheWallpaper: Boolean,
        mayUsePhonePosition: Boolean,
        held: HeldWeather?,
        rejection: KeyRejection?,
        nowMillis: Long,
    ): Decision {
        if (settings == null) return Decision(Outcome.SETTINGS_UNREAD)
        if (!wanted(settings)) return Decision(Outcome.OFF_OR_FIXED_HOUR)
        if (!isTheWallpaper) return Decision(Outcome.NOT_THE_WALLPAPER)
        val provider = settings.weatherProvider
        if (!LiveWeatherSchedule.wouldFetch(true, provider, settings.apiKeyForWeatherProvider)) return Decision(Outcome.NO_KEY)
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
        if (rejection != null && rejection.isOf(provider, settings.apiKeyForWeatherProvider) &&
            nowMillis - rejection.atMillis in 0 until rejectedWaitMillis(rejection.inARow)
        ) {
            return Decision(Outcome.KEY_REJECTED)
        }
        return Decision(Outcome.ASKS, fix)
    }

    /**
     * How long after the last of [inARow] rejections of a key, the wallpaper's own counted, the job leaves it alone: not at
     * all after the first, then 2 hours, doubling, at most a day -- each less the five minutes an hourly run may come early.
     */
    fun rejectedWaitMillis(inARow: Int): Long =
        if (inARow <= 1) 0L else (PERIOD_MILLIS shl (inARow - 1).coerceAtMost(5)).coerceAtMost(24 * PERIOD_MILLIS) - (PERIOD_MILLIS - FRESH_MILLIS)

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

/** A key [provider] rejected ([WeatherFailure.UNAUTHORIZED]), by its mark, when last and how many times in a row. */
class KeyRejection(val provider: WeatherProviderId, val keyMark: Int, val atMillis: Long, val inARow: Int) {
    fun isOf(provider: WeatherProviderId, apiKey: String): Boolean = this.provider == provider && keyMark == HeldWeather.keyMark(apiKey)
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
