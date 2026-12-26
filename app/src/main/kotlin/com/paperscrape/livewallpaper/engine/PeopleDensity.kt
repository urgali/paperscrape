package com.paperscrape.livewallpaper.engine

/**
 * How populated a day/night category is right now, given the two densities and the time of day.
 *
 * Pure and separate from the renderer because both halves of it are worth pinning: the crossfade,
 * and the rule for a store that holds one density, the daytime one.
 *
 * Written for the pedestrians and named for them; the cars' two densities go through the same two
 * functions (see `CarSelection.densityAt`). One model, two users,
 * on purpose — the rules below are statements about *a* day/night density pair, and duplicating
 * them per category would let two copies of "a crossfade, not a threshold" drift apart.
 */
object PeopleDensity {

    /**
     * The density in force at [dayBlend], linearly between the two.
     *
     * A crossfade rather than a switch at some threshold: `dayBlend` is the same 0..1 the sky, the
     * hills and every object colour already blend with, so the population changes over the length
     * of dusk exactly as the light does. A threshold would empty the street between two frames,
     * which reads as a bug however correct the two endpoints are.
     */
    fun at(dayDensity: Float, nightDensity: Float, dayBlend: Float): Float {
        val blend = dayBlend.coerceIn(0f, 1f)
        val day = dayDensity.coerceIn(0f, 1f)
        val night = nightDensity.coerceIn(0f, 1f)
        return night + (day - night) * blend
    }

    /**
     * The night density of a store that holds only the daytime one.
     *
     * [stored] is null when the preference has never been written, as in an install that never
     * wrote the night density. Falling back to the daytime density draws such a store as it was set
     * up -- the same number of pedestrians at every hour, one slider governing both. Any other
     * default would silently change what an existing user had set up.
     */
    fun resolveNightDensity(stored: Float?, dayDensity: Float): Float = stored ?: dayDensity
}
