package com.paperscrape.livewallpaper.weather

import com.paperscrape.livewallpaper.location.DeviceLocationFix
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
     * One request at a time in the process, from the look at the answer kept to the keeping of the new one: two that would
     * leave together -- an engine starting on screen and the hidden hour's job, due at once; the wallpaper and the picker's
     * preview -- are one, the second taking the first's answer.
     */
    private val oneAtATime = Mutex()

    /**
     * Fetches from [providerId] and translates the answer into the renderer's vocabulary -- or hands back the answer [kept],
     * asking nothing; every real answer is kept. A request the user asked for (*Update weather now*, a new key or provider)
     * passes its own moment as [keptSinceMillis], so only what came after it stands in. The answer comes with how old it is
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
        keptSinceMillis: Long,
    ): Fetched = oneAtATime.withLock {
        kept(providerId, latitude, longitude, apiKey, keptSinceMillis) ?: Fetched(ask(providerId, latitude, longitude, apiKey), 0L)
    }

    /**
     * The hidden hour's job's request, behind the same lock: [where] decides once no other request is under way, so an answer
     * that has just come counts, and gives the place to ask for, or null to ask nothing.
     */
    suspend fun fetchHidden(providerId: WeatherProviderId, apiKey: String, where: () -> DeviceLocationFix?): WeatherFetchResult? =
        oneAtATime.withLock { where()?.let { ask(providerId, it.latitude, it.longitude, apiKey) } }

    /** A real request, its answer kept. */
    private suspend fun ask(providerId: WeatherProviderId, latitude: Double, longitude: Double, apiKey: String): WeatherFetchResult {
        val result = providerFor(providerId).fetch(latitude, longitude, apiKey)
        HeldWeatherStore.keep(providerId, apiKey, latitude, longitude, result)
        return result
    }

    /**
     * The answer the hidden hour's job or an earlier showing kept, under an hour old for the same place, provider and key
     * ([HeldWeatherStore], [HiddenWeather]) and come at [sinceMillis] or after; null for none. A [sinceMillis] still to come --
     * the phone's clock was ahead and has been set back -- says nothing. Nothing is asked.
     */
    fun kept(providerId: WeatherProviderId, latitude: Double, longitude: Double, apiKey: String, sinceMillis: Long): Fetched? {
        val now = System.currentTimeMillis()
        val held = HeldWeatherStore.takenFor(providerId, apiKey, latitude, longitude, now) ?: return null
        val at = held.observation.observedAtMillis
        return if (at >= sinceMillis || sinceMillis > now) Fetched(held, now - at) else null
    }

    /** A provider's answer and, when it was the held one, how old it is ([heldAgeMillis]; 0 for a real request). */
    class Fetched(val result: WeatherFetchResult, val heldAgeMillis: Long)

    /** [WeatherSnapshotMapper] applied to a successful fetch; null for anything else. */
    fun snapshotOf(result: WeatherFetchResult): LiveWeatherSnapshot? =
        (result as? WeatherFetchResult.Success)?.let { WeatherSnapshotMapper.toSnapshot(it.observation) }
}
