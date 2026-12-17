package com.paperscrape.livewallpaper.weather

/**
 * The single door between the wallpaper engine and whichever weather service is selected.
 *
 * The pipeline is `provider -> normalised WeatherObservation -> repository -> scene`. The engine
 * reads which provider is selected, and its key, from settings and hands both in; this is the only
 * step that turns that id into a provider object. Providers know nothing about
 * preferences, scheduling or the renderer; the engine knows nothing about endpoints or response
 * shapes.
 *
 * **No silent fallback between providers.** If the selected provider fails, the result says so and
 * the selection stands. Quietly answering with a different service would make "which provider am I
 * using" unanswerable, and the existing behaviour on failure -- keep the last good snapshot, and
 * otherwise let the theme's own weather run -- is already the right one.
 */
object WeatherRepository {

    private val providers: Map<WeatherProviderId, WeatherProvider> = mapOf(
        WeatherProviderId.OPEN_METEO to OpenMeteoProvider,
        WeatherProviderId.WEATHER_API_COM to WeatherApiComProvider,
        WeatherProviderId.OPEN_WEATHER to OpenWeatherProvider,
    )

    fun providerFor(id: WeatherProviderId): WeatherProvider = providers.getValue(id)

    /**
     * Fetches from [providerId] and translates the answer into the renderer's vocabulary -- or, with [mayTakeHeld], hands
     * back the answer the hidden hour's job or an earlier showing kept, under an hour old for the same place, provider and
     * key ([HeldWeatherStore]), asking nothing; every real answer is kept. A request the user asked for (*Update weather now*,
     * a new key or provider) passes [mayTakeHeld] false and asks. The answer comes with how old it is
     * ([Fetched.heldAgeMillis], 0 for a real request), so each caller counts its own.
     *
     * Returns the full [WeatherFetchResult] rather than a nullable snapshot so the caller can tell
     * "no key configured" from "the network dropped" -- one is a state for the settings screen to
     * explain and the other is a transient the loop should simply try again after.
     */
    suspend fun fetchCurrentConditions(
        providerId: WeatherProviderId,
        latitude: Double,
        longitude: Double,
        apiKey: String,
        mayTakeHeld: Boolean,
    ): Fetched {
        // The hidden hour's answer, when under an hour old for this place, provider and key: nothing is asked ([HiddenWeather]).
        if (mayTakeHeld) {
            val now = System.currentTimeMillis()
            HeldWeatherStore.takenFor(providerId, apiKey, latitude, longitude, now)?.let { return Fetched(it, now - it.observation.observedAtMillis) }
        }
        val result = providerFor(providerId).fetch(latitude, longitude, apiKey)
        HeldWeatherStore.keep(providerId, apiKey, latitude, longitude, result)
        return Fetched(result, 0L)
    }

    /** A provider's answer and, when it was the held one, how old it is ([heldAgeMillis]; 0 for a real request). */
    class Fetched(val result: WeatherFetchResult, val heldAgeMillis: Long)

    /** [WeatherSnapshotMapper] applied to a successful fetch; null for anything else. */
    fun snapshotOf(result: WeatherFetchResult): LiveWeatherSnapshot? =
        (result as? WeatherFetchResult.Success)?.let { WeatherSnapshotMapper.toSnapshot(it.observation) }
}
