package com.paperscrape.livewallpaper.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * **A house or a tower holds the rosters it is drawn with, and no other**: the dice draws each house and tower as one of its
 * alternatives, one per silhouette of its family, each with its own roster, windows and, for a tower, doorway; the runtime
 * they belong to is never drawn itself, so it is given none -- no roster worked out as the list is built, on every stretch, and
 * no doorway moved on at every frame for nobody. On a theme's own street drawn alone, after its list is built again by a
 * settings change, and on every stretch the endless street shows.
 */
@RunWith(AndroidJUnit4::class)
class DrawnRostersOnlyTest {
    @Test
    fun a_house_or_a_tower_drawn_as_one_of_its_alternatives_holds_no_roster_of_its_own() {
        val wrong = ArrayList<String>()
        val without = ArrayList<String>()
        for (theme in listOf("autumn", "city", "beach")) {
            val c = defaultCustomizationFor(theme)
            val alone = StretchHours.alone(theme, c)
            val scene = StretchHours.endless(theme, c)
            try {
                fun read(what: String, r: SceneObjectRenderer) {
                    val (drawnAsAlternatives, holding) = r.alternativesForTest()
                    if (drawnAsAlternatives == 0) without += what
                    if (holding != 0) wrong += "$what: $holding of its $drawnAsAlternatives houses and towers drawn as an alternative hold a roster"
                }
                StretchHours.frame(alone, 600.0, 12f)
                StretchHours.frame(scene, 600.0, 12f)
                read("$theme street", alone)
                for (copy in StretchHours.shownCopies(scene)) read("$theme stretch $copy", StretchHours.stretch(scene, copy))
                alone.customization = c.copy(trees = c.trees.copy(visible = !c.trees.visible))
                StretchHours.frame(alone, 600.1, 12f)
                read("$theme street built again", alone)
            } finally {
                StretchHours.retire(scene)
            }
        }
        assertEquals("streets with no house or tower drawn as an alternative", emptyList<String>(), without)
        assertEquals("rosters held by runtimes never drawn", emptyList<String>(), wrong)
    }
}
