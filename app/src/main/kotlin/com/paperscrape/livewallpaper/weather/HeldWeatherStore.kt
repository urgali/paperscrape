package com.paperscrape.livewallpaper.weather

import android.content.Context
import androidx.core.content.edit

/**
 * The last answer of a weather provider, kept in a small file of the app's own ([FILE], schema [SCHEMA]): the provider, the
 * mark of the key it was asked with ([HeldWeather.keyMark], a hash, never the key), the place as it goes on the wire (two
 * decimals) and the observation. A file of another schema is not read: the next request asks. Every real answer is kept ([keep]: the hidden hour's job's
 * and the showing's), so between them the two ask at most about once an hour ([HiddenWeather]); beside it, until an answer
 * comes, the rejections of a key ([readRejection]). Not in the backup: it is a
 * cache, and a theme's weather never reads it. Its context is the application's, set by the wallpaper's service and by a run
 * of the job ([attach]); without one nothing is read or kept.
 */
object HeldWeatherStore {
    const val FILE = "weather_held"
    const val SCHEMA = 2

    @Volatile private var appContext: Context? = null

    fun attach(context: Context) {
        appContext = context.applicationContext
    }

    /** The answer held, or null (none, another schema, no provider this build knows, no key mark or place, no context). */
    fun read(): HeldWeather? {
        val p = appContext?.getSharedPreferences(FILE, Context.MODE_PRIVATE) ?: return null
        if (p.getInt("schema", 0) != SCHEMA) return null
        val provider = WeatherProviderId.entries.firstOrNull { it.name == p.getString("provider", null) } ?: return null
        if (!p.contains("key")) return null
        fun d(key: String): Double? = if (p.contains(key)) java.lang.Double.longBitsToDouble(p.getLong(key, 0L)) else null
        val observation = WeatherObservation(
            temperatureCelsius = d("temp"),
            cloudCoverPercent = if (p.contains("cloud")) p.getInt("cloud", 0) else null,
            precipitationMm = d("precip"),
            rainMm = d("rain"),
            showersMm = d("showers"),
            snowfallCm = d("snow"),
            condition = WeatherCondition.entries.firstOrNull { it.name == p.getString("condition", null) } ?: WeatherCondition.UNKNOWN,
            observedAtMillis = p.getLong("at", 0L),
        )
        return HeldWeather(provider, p.getInt("key", 0), d("lat") ?: return null, d("lon") ?: return null, observation)
    }

    /** The key last rejected, or null (none since the last answer, no context). */
    fun readRejection(): KeyRejection? {
        val p = appContext?.getSharedPreferences(FILE, Context.MODE_PRIVATE) ?: return null
        val provider = WeatherProviderId.entries.firstOrNull { it.name == p.getString("rejected_provider", null) } ?: return null
        return KeyRejection(provider, p.getInt("rejected_key", 0), p.getLong("rejected_at", 0L), p.getInt("rejected_times", 1))
    }

    /** One more rejection of [apiKey] by [provider], counted on from the last while the key is the same. */
    private fun keepRejection(provider: WeatherProviderId, apiKey: String) {
        val before = readRejection()?.takeIf { it.isOf(provider, apiKey) }?.inARow ?: 0
        appContext?.getSharedPreferences(FILE, Context.MODE_PRIVATE)?.edit {
            putString("rejected_provider", provider.name)
            putInt("rejected_key", HeldWeather.keyMark(apiKey))
            putLong("rejected_at", System.currentTimeMillis())
            putInt("rejected_times", before + 1)
        }
    }

    /**
     * A real answer of [provider], asked with [apiKey], for ([latitude], [longitude]): a success is kept, and a rejection of
     * the key noted beside the answer kept before it.
     */
    fun keep(provider: WeatherProviderId, apiKey: String, latitude: Double, longitude: Double, result: WeatherFetchResult) {
        if (result is WeatherFetchResult.Failed && result.reason == WeatherFailure.UNAUTHORIZED) keepRejection(provider, apiKey)
        if (result !is WeatherFetchResult.Success) return
        val p = appContext?.getSharedPreferences(FILE, Context.MODE_PRIVATE) ?: return
        val o = result.observation
        p.edit {
            clear()
            fun d(key: String, v: Double?) {
                if (v != null) putLong(key, java.lang.Double.doubleToRawLongBits(v))
            }
            putInt("schema", SCHEMA)
            putString("provider", provider.name)
            putInt("key", HeldWeather.keyMark(apiKey))
            d("lat", WeatherRequest.coarse(latitude))
            d("lon", WeatherRequest.coarse(longitude))
            d("temp", o.temperatureCelsius)
            o.cloudCoverPercent?.let { putInt("cloud", it) }
            d("precip", o.precipitationMm)
            d("rain", o.rainMm)
            d("showers", o.showersMm)
            d("snow", o.snowfallCm)
            putString("condition", o.condition.name)
            putLong("at", o.observedAtMillis)
        }
    }

    /** The answer held, taken as the showing's at [nowMillis] ([HiddenWeather.takenFor]), or null. */
    fun takenFor(provider: WeatherProviderId, apiKey: String, latitude: Double, longitude: Double, nowMillis: Long): WeatherFetchResult.Success? =
        HiddenWeather.takenFor(read(), provider, apiKey, latitude, longitude, nowMillis)
}
