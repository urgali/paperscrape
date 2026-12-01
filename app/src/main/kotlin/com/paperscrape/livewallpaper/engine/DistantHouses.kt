package com.paperscrape.livewallpaper.engine

/**
 * The ground the village of each mountain stands on ([DistantVillage], decision 52): each mountain's seed, and the
 * mountain's surface and steepness, the parabola of the arch [PaperMountain] draws. Pure, so the JVM
 * suite holds the rules (`DistantHousesTest`).
 */
internal object DistantHouses {
    /** Mixed into each mountain's seed, so the village's coins share nothing with the mountain's own. */
    private const val SEED_SALT = 0x512

    /**
     * The seed of the village on mountain [mountainIndex] of the layer seeded [layerSeed]: one mountain, one village, the
     * same on every frame and every device.
     */
    fun seedFor(layerSeed: Int, mountainIndex: Int): Int = (layerSeed * 31 + mountainIndex) xor SEED_SALT

    /** The mountain's surface at [along] of its half-width (-1 left foot .. 1 right foot): the arch's parabola. */
    fun surfaceY(baseY: Float, height: Float, along: Float): Float = baseY - height * (1f - along * along)

    /** How steep the surface is there, in pixels down per pixel across. */
    fun slope(height: Float, halfWidth: Float, along: Float): Float = kotlin.math.abs(2f * height * along / halfWidth)
}
