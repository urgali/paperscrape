package com.paperscrape.livewallpaper.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * **A settings change that builds the street's list again keeps whoever walks out of a tower walking** (decisions 59 and
 * 154): a tower is drawn as one of its alternatives, the one the dice gives (`StaticRuntime.alternatives`), each with its own
 * doorway, and a list built again hands each alternative's doorway to the same silhouette of the same tower. Two renderers of
 * one street are drawn from 19:58:58 to 19:59:01.9, across 19:59:00, when the towers' people begin to walk out, the minute
 * before they close at 20:00; a second into the walks the second one's settings change twice -- *Show Trees* switched and
 * back, which builds the list again -- and from that frame on its doorways are the first one's: nobody jumps out of sight,
 * nobody is put back. On a renderer drawn alone, and on the endless street's, whose stretches build theirs again with it
 * ([EndlessStreet.onCustomization]).
 */
@RunWith(AndroidJUnit4::class)
class RebuiltListDoorwaysTest {
    @Test
    fun a_list_built_again_keeps_whoever_walks_out_of_a_tower() {
        val wrong = ArrayList<String>()
        var walking = 0
        var compared = 0
        for (theme in listOf("autumn", "city")) {
            // The towers close; the shops and the public buildings keep no hours, so the walks are the towers'.
            val c = defaultCustomizationFor(theme).copy(
                towerHoursEnabled = true, towerOpenHour = OPEN, towerCloseHour = CLOSE,
                shopHoursEnabled = false, publicHoursEnabled = false,
            )
            val switched = c.copy(trees = c.trees.copy(visible = !c.trees.visible))
            assertTrue("$theme: switching the trees builds the list again", !c.staticStructurallyEquals(switched))
            assertTrue("$theme: and keeps the hours, no cut", c.sameOpeningHours(switched))
            val alone = StretchHours.alone(theme, c) to StretchHours.alone(theme, c)
            val endless = StretchHours.endless(theme, c) to StretchHours.endless(theme, c)
            try {
                var f = 0
                while (f < CHANGE_AT) {
                    for ((kept, rebuilt) in listOf(alone, endless)) {
                        StretchHours.frame(kept, time(f), hour(f))
                        StretchHours.frame(rebuilt, time(f), hour(f))
                    }
                    f++
                }
                for ((_, rebuilt) in listOf(alone, endless)) {
                    rebuilt.customization = switched
                    rebuilt.customization = c
                }
                while (f < CHANGE_AT + AFTER_FRAMES) {
                    for ((name, pair) in listOf("alone" to alone, "endless" to endless)) {
                        val (kept, rebuilt) = pair
                        StretchHours.frame(kept, time(f), hour(f))
                        StretchHours.frame(rebuilt, time(f), hour(f))
                        val renderers = mutableListOf("$name street" to (kept to rebuilt))
                        if (kept.endless != null) for (copy in StretchHours.shownCopies(kept)) {
                            renderers += "$name stretch $copy" to (StretchHours.stretch(kept, copy) to StretchHours.stretch(rebuilt, copy))
                        }
                        for ((what, r) in renderers) {
                            val a = StretchHours.hours(r.first, time(f))
                            val b = StretchHours.hours(r.second, time(f))
                            compared++
                            if (f == CHANGE_AT) walking += StretchHours.walking(r.first)
                            if (a != b) wrong += "$theme, $what, ${f - CHANGE_AT} frames after the change: ${StretchHours.firstDifference(a, b)}"
                        }
                    }
                    f++
                }
            } finally {
                StretchHours.retire(endless.first, endless.second)
            }
        }
        assertTrue("towers' people walking out when the list was built again: $walking", walking > 0)
        assertTrue("renderers compared: $compared", compared > 0)
        assertEquals("doorways of a list built again that are not the list's kept (kept | built again)", emptyList<String>(), wrong)
    }

    private companion object {
        const val OPEN = 9f
        const val CLOSE = 20f

        /** 19:58:58: the people are in, and walk out from 19:59:00, frame 20; out of a window in 2.1 to 2.9 s. */
        const val START_HOUR = 19.0 + 58.0 / 60.0 + 58.0 / 3600.0
        const val STEP = 0.1
        const val CHANGE_AT = 30
        const val AFTER_FRAMES = 10

        fun time(f: Int): Double = 2_000.0 + f * STEP
        fun hour(f: Int): Float = (START_HOUR + f * STEP / 3600.0).toFloat()
    }
}
