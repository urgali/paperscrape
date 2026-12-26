package com.paperscrape.livewallpaper.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * **A stretch a jump puts out of the ring comes back built again, its doorways and tables where the clock says** (decision
 * 154): when the screen jumps onto a stretch nobody asked for, of the slot of one the ring holds (stretch numbers a
 * multiple of [EndlessStreet.RING] apart), the one put out of the ring leaves the renderers built ahead too, where it still is, since
 * nothing moves it on there ([EndlessStreet.keptOffScreen] looks at the ring alone). It comes back built again, and at its
 * first frame its doorways take the hour's numbers and its bar's tables the hour's state.
 *
 * Two endless streets of one theme and seed, whose shops, schools and towers close at 20:00, are drawn through the same
 * moments from 19:58:56. The second shows stretch 1, built ahead; at 19:58:58 it jumps five stretches, to 5 and 6, neither
 * asked for, 5 in stretch 1's slot; it stays there across 19:59:00, when the people begin to walk out, and comes back to
 * stretch 1 at 19:59:06, within [WindowWalk.HOUR_JUMP]. The first never jumps: it shows stretch 1 from that frame on, built
 * ahead and on the screen for the first time. The two stretches 1 are then the same: the same doorways and tables, nobody
 * walking out late. And stretch 2, built ahead and never shown, stays built across the jump onto 6, of its slot: the jump
 * puts out only the renderer the ring held.
 */
@RunWith(AndroidJUnit4::class)
class EndlessJumpBackDoorwaysTest {
    @Test
    fun a_stretch_a_jump_puts_out_of_the_ring_comes_back_built_again_with_its_doorways_and_tables_where_the_clock_says() {
        val wrong = ArrayList<String>()
        val unchanged = ArrayList<String>()
        for (theme in listOf("autumn", "city")) {
            val c = defaultCustomizationFor(theme).copy(
                shopHoursEnabled = true, shopOpenHour = OPEN, shopCloseHour = CLOSE,
                towerHoursEnabled = true, towerOpenHour = OPEN, towerCloseHour = CLOSE,
                publicHoursEnabled = true, publicOpenHour = OPEN, publicCloseHour = CLOSE,
            )
            val stays = StretchHours.endless(theme, c)
            val jumps = StretchHours.endless(theme, c)
            val street = checkNotNull(jumps.endless) { "not an endless street" }
            try {
                var f = 0
                // Both show stretches -1 and 0, and ask for 1 and -2 ahead.
                while (f < AHEAD_AT) {
                    StretchHours.frame(stays, time(f), hour(f))
                    StretchHours.frame(jumps, time(f), hour(f))
                    f++
                }
                awaitBuilt(theme, stays, jumps)
                // The second shows 0 and 1: stretch 1 comes into its ring from the ones built ahead, and 2 is asked for.
                while (f < JUMP_AT) {
                    StretchHours.frame(stays, time(f), hour(f))
                    StretchHours.frame(jumps, time(f), hour(f), bias = -1)
                    f++
                }
                awaitBuilt(theme, stays, jumps)
                val kept = StretchHours.stretch(jumps, 1)
                // What a double jump starts from: the renderer shown is also the one built ahead, which nothing moves on once
                // the ring lets go of it.
                assertSame("$theme: stretch 1's renderer still built ahead before the jump", kept, street.builtAheadForTest(1))
                val before = StretchHours.hours(kept, time(f - 1))
                val ahead = street.builtAheadForTest(2)
                assertTrue("$theme: stretch 2 built ahead before the jump", ahead != null)
                val missesBefore = street.misses
                // The jump: 5 and 6, neither asked for, built on the drawing thread; 5 takes stretch 1's slot, 6 stretch 2's.
                StretchHours.frame(stays, time(f), hour(f))
                StretchHours.frame(jumps, time(f), hour(f), bias = JUMPED)
                f++
                assertEquals("$theme: the stretches shown after the jump", listOf(5, 6), StretchHours.shownCopies(jumps))
                assertEquals("$theme: stretches built on the drawing thread by the jump", missesBefore + 2, street.misses)
                assertTrue("$theme: stretch 1's renderer out of the ring after the jump", !StretchHours.inRing(jumps, kept))
                // Away across the beginning of the walks out.
                while (f < BACK_AT) {
                    StretchHours.frame(stays, time(f), hour(f))
                    StretchHours.frame(jumps, time(f), hour(f), bias = JUMPED)
                    f++
                }
                awaitBuilt(theme, stays, jumps)
                assertSame("$theme: stretch 2, built ahead and never shown, still built ahead after the jump", ahead, street.builtAheadForTest(2))
                if (street.builtAheadForTest(1) === kept) wrong += "$theme: the renderer the jump put out of the ring is still built ahead for stretch 1"
                // Nor has the builder built it again for nobody: a jump lands far away, and the slot's stretch is another.
                if (street.builtAheadForTest(1) != null) wrong += "$theme: stretch 1 built again ahead while the screen is five stretches away"
                // Both show 0 and 1: the first street's stretch 1 comes on the screen, the second's comes back.
                while (f < BACK_AT + BACK_FRAMES) {
                    StretchHours.frame(stays, time(f), hour(f), bias = -1)
                    StretchHours.frame(jumps, time(f), hour(f), bias = -1)
                    val back = StretchHours.stretch(jumps, 1)
                    if (back === kept) wrong += "$theme, ${f - BACK_AT} frames after its return: stretch 1 is the renderer the jump put out of the ring"
                    val a = StretchHours.hours(StretchHours.stretch(stays, 1), time(f))
                    val b = StretchHours.hours(back, time(f))
                    // The doorways alone: the bar's people leave at 19:59:00 on every stretch, so the tables' line changes anyway.
                    if (f == BACK_AT && doorways(a) == doorways(before)) unchanged += theme
                    if (a != b) wrong += "$theme, ${f - BACK_AT} frames after its return: ${StretchHours.firstDifference(a, b)}"
                    f++
                }
            } finally {
                StretchHours.retire(stays, jumps)
            }
        }
        assertEquals("themes whose doorways did not change while the stretch was away", emptyList<String>(), unchanged)
        assertEquals("a stretch back after a jump whose renderer, doorways or tables are not a stretch's coming on the screen (came on | came back)", emptyList<String>(), wrong)
    }

    /** A stretch a jump put out of the ring is asked for again when the screen comes back beside it, and built before it shows. */
    @Test
    fun a_stretch_put_out_by_a_jump_is_built_ahead_again_when_it_comes_next() {
        val theme = "autumn"
        val r = StretchHours.endless(theme, defaultCustomizationFor(theme))
        val street = checkNotNull(r.endless) { "not an endless street" }
        try {
            // -1 and 0, then 0 and 1, then 5 and 6 in the slots of 1 and 2, then -1 and 0 again, with 1 the next to come.
            for ((f, bias) in listOf(0, -1, JUMPED, 0).withIndex()) {
                StretchHours.frame(r, time(f), hour(f), bias = bias)
                awaitBuilt(theme, r)
            }
            assertEquals(listOf(-1, 0), StretchHours.shownCopies(r))
            assertTrue("stretch 1 not built ahead", street.builtAheadForTest(1) != null)
        } finally {
            StretchHours.retire(r)
        }
    }

    private companion object {
        const val OPEN = 9f
        const val CLOSE = 20f

        /** 19:58:56: the people are in, and walk out from 19:59:00, frame 40. */
        const val START_HOUR = 19.0 + 58.0 / 60.0 + 56.0 / 3600.0
        const val STEP = 0.1

        /** The second street shows stretch 1 from [AHEAD_AT], jumps at [JUMP_AT], and is back at [BACK_AT], 8 s later. */
        const val AHEAD_AT = 10
        const val JUMP_AT = 20
        const val BACK_AT = 100
        const val BACK_FRAMES = 10

        /** The ground's bias that shows stretches 5 and 6 ([StretchHours]). */
        const val JUMPED = -6

        /** The scene's seconds and its hour at frame [f]: the clock going on, never a jump ([WindowWalk.HOUR_JUMP]). */
        fun time(f: Int): Double = 3_000.0 + f * STEP
        fun hour(f: Int): Float = (START_HOUR + f * STEP / 3600.0).toFloat()

        /** The doorways' lines of [StretchHours.hours], the tables' line left out. */
        fun doorways(lines: List<String>): List<String> = lines.filter { it.startsWith("in ") }

        /** Every stretch the two streets asked for ahead is built, as on the phone long before the scroll reaches it. */
        fun awaitBuilt(theme: String, vararg r: SceneObjectRenderer) {
            for (x in r) assertTrue("$theme: stretches asked for ahead built in 10 s", checkNotNull(x.endless).awaitReadyForTest(10_000))
        }
    }
}
