package com.paperscrape.livewallpaper.weather

/**
 * What a provider says the sky is doing, in this app's own vocabulary rather than any provider's.
 *
 * This is the normalisation boundary: Open-Meteo's WMO integers, WeatherAPI.com's numeric
 * condition codes and OpenWeather's condition ids all arrive here, and nothing downstream ever sees
 * any of them. Every measurement
 * is nullable because "the provider did not report this" and "the provider reported zero" are
 * different facts and the mapping in [WeatherSnapshotMapper] depends on telling them apart -- a
 * provider that omits `showers` must not be read as one reporting no showers.
 */
data class WeatherObservation(
    /**
     * Degrees Celsius. Null when the provider did not report it. Nothing drawn or shown reads it: it is asked, read and
     * kept on purpose, for a later use (decision 164).
     */
    val temperatureCelsius: Double? = null,
    /** 0..100. Null when not reported. */
    val cloudCoverPercent: Int? = null,
    /**
     * Total precipitation in millimetres **an hour**, however it is made up: a provider that reports a shorter
     * period gives its amount scaled to the hour (Open-Meteo's fifteen minutes, `OpenMeteoProvider.perHourFactor`).
     * The same unit for [rainMm], [showersMm] and [snowfallCm]. Null when not reported.
     */
    val precipitationMm: Double? = null,
    /** The rain part of [precipitationMm], where the provider splits it out. */
    val rainMm: Double? = null,
    /**
     * The showers part, where the provider reports showers as a category of their own.
     *
     * Open-Meteo does; WeatherAPI.com and OpenWeather do not, and leave this null rather than zero. A
     * shower that reports `rain: 0.0` with the millimetres in `showers` draws as rain only because
     * [WeatherSnapshotMapper] reads this field, so the distinction is load-bearing.
     */
    val showersMm: Double? = null,
    /** Snowfall in centimetres an hour. Null when not reported. */
    val snowfallCm: Double? = null,
    /** The provider's own summary of conditions, normalised. */
    val condition: WeatherCondition = WeatherCondition.UNKNOWN,
    /**
     * When this observation was **received**, in epoch millis -- not when the provider says it was
     * measured.
     *
     * All three providers stamp `System.currentTimeMillis()` at parse time; none of them parses an
     * observation timestamp out of the response. The distinction matters because
     * [com.paperscrape.livewallpaper.weather.LiveWeatherSchedule.SNAPSHOT_MAX_AGE_MILLIS] expires a
     * snapshot by this field: it measures how long the app has been holding the data, which is the
     * honest question it can answer, and is a lower bound on the data's true age.
     */
    val observedAtMillis: Long,
)

/**
 * A provider's summary code, normalised.
 *
 * Deliberately coarse: it exists to say *what kind of weather* when no measurement does, and the
 * renderer only distinguishes rain, snow and thunder. Anything finer would be a distinction the
 * scene cannot draw. [UNKNOWN] is a real answer -- a provider that reports only measurements is
 * not thereby reporting clear skies.
 */
enum class WeatherCondition {
    CLEAR,
    PARTLY_CLOUDY,
    CLOUDY,
    FOG,
    DRIZZLE,
    RAIN,
    SHOWERS,
    FREEZING_RAIN,
    SLEET,
    SNOW,
    SNOW_SHOWERS,
    HAIL,
    THUNDERSTORM,
    UNKNOWN,
    ;

    /** True for the codes that mean rain is falling, showers and drizzle included. */
    val isRainy: Boolean
        get() = this == DRIZZLE || this == RAIN || this == SHOWERS || this == FREEZING_RAIN ||
            this == THUNDERSTORM

    /** True for the codes that mean frozen precipitation, sleet and hail included. */
    val isSnowy: Boolean
        get() = this == SNOW || this == SNOW_SHOWERS || this == SLEET || this == HAIL
}
