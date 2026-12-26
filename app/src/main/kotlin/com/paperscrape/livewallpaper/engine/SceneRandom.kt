package com.paperscrape.livewallpaper.engine

import kotlin.random.Random

/**
 * The random source of the sky's visitors: Santa's sleigh and its gifts, the fireworks and the Headless Horseman's flights.
 * `Random.Default` in the app. A test that draws the same frames twice puts a seeded one here before it builds a renderer,
 * so the visitors fly the same way both times.
 */
internal object SceneRandom {
    @JvmField
    var source: Random = Random.Default

    /**
     * The seed of every fleet's deck ([VehicleDeck]) a renderer built from now on deals, or null for a new one each renderer
     * (the app). A test that compares frames or counts them fixes it, so the same vehicles come in the same order: a
     * seed, not a tolerance, because which vehicle is on the road decides what is drawn and allocated
     * (`FrameAllocationTest`). It is apart from [source] so a fixed deck moves none of the visitors' draws.
     */
    @JvmField
    var deckSeed: Int? = null

    /**
     * The scene's seed every renderer built from now on draws with ([SceneState]), or null for the one kept in the app's file
     * (the app). The instrumented tests fix it, as they fix [deckSeed], so the endless scene's stretches are the same at every
     * run: a seed, not a tolerance, because another seed is another scene. With it set no file is read or written.
     */
    @JvmField
    var sceneSeed: Int? = null
}
