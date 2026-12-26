package com.paperscrape.livewallpaper.ui

import com.paperscrape.livewallpaper.engine.RandomSceneGenerator
import com.paperscrape.livewallpaper.engine.SceneObjectCatalog
import com.paperscrape.livewallpaper.engine.SceneObjectLayout

/**
 * The streets random themes are born with, built by hand on the JVM for the settings' tests: a born street can lack a
 * category, which no street the catalogue lays does ([SceneObjectCatalog.withEveryCategory] adds what it lacks), so the
 * settings' rule for a street with none of something stays as the guard and is held on these.
 */
internal object RandomStreets {

    /**
     * The street `random:<n>` was born with: its own objects, the trees decision 97 gives it through
     * [SceneObjectCatalog.withTrees], and its seasonal decorations' candidates. Built with no accent colour; null where
     * the JVM cannot build it (a second car's colour is Android's HSV).
     */
    fun born(n: Int): SceneObjectLayout? = runCatching {
        val id = "random:$n"
        val born = SceneObjectCatalog.withTrees(RandomSceneGenerator.generateLayout(id, 0), id)
        born.copy(staticObjects = born.staticObjects + SceneObjectCatalog.seasonalDecorationCandidates(id))
    }.getOrNull()

    /** The first random theme up to `random:2000` whose street is [wanted], with its street; [what] names it in a failure. */
    fun first(what: String, wanted: (SceneObjectLayout) -> Boolean): Pair<String, SceneObjectLayout> {
        for (n in 1..2000) {
            val street = born(n) ?: continue
            if (wanted(street)) return "random:$n" to street
        }
        throw AssertionError("no random theme up to random:2000 $what")
    }
}
