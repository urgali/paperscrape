package com.paperscrape.livewallpaper.engine

/**
 * **The stretches [EndlessFrontsTest] and [EndlessOverlapTest] measure, built once a test process**: the street layer of seed
 * [SEED], stretch `k` made with [SceneSalt.stretchSalt] of `k`, for the twelve built-in streets and one random theme ([themes]).
 * [EndlessStreets.layoutFor] keeps nothing, and the two classes measure the same stretches, so each is built the first time
 * either asks for it, on the asking thread, and kept with what its build said: [Built.fallback], the thread's
 * [EndlessStreets.lastFallback] right after it, and [Built.counted], how far [EndlessStreets.fallbacks] went up during it.
 */
internal object EndlessTestStretches {

    const val SEED = 777

    /** The twelve built-in streets and one random theme. */
    val themes = SceneObjectCatalog.BUILT_IN_STREETS.map { it.first } + "random:127"

    fun accentOf(id: String) = if (id.startsWith("random:")) 0xFF336699.toInt() else ThemeCatalog.byId(id).accentColor

    class Built(val objects: List<StaticSceneObject>, val fallback: Boolean, val counted: Int)

    private val built = HashMap<Pair<String, Int>, Built>()

    /** Stretch [k] of theme [id]'s street. */
    @Synchronized
    fun stretch(id: String, k: Int): Built = built.getOrPut(id to k) {
        val before = EndlessStreets.fallbacks.get()
        val l = EndlessStreets.layoutFor(id, accentOf(id), SceneSalt.stretchSalt(SEED, SceneSalt.LAYER_STREET, k))
        Built(l.staticObjects, EndlessStreets.lastFallback, EndlessStreets.fallbacks.get() - before)
    }
}
