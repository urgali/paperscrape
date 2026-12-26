package com.paperscrape.livewallpaper.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith

/**
 * **A stretch scrolled off the screen and back shows its doorways and tables where the clock says** (decision 154): the
 * stretches kept in the ring off the screen ([EndlessStreet.keptOffScreen]) move their doorways and their bar's tables on with
 * every frame, as the ones on the screen do. Two endless streets of one theme and seed are drawn through the same moments: one
 * keeps stretch -1 on the screen, the other scrolls it off for half a minute, from 19:58:58 to 19:59:28, across 19:59:00,
 * when the people of every shop, school and tower begin to walk out, the minute before they close at 20:00, and back. Back
 * on the screen, it is the stretch that stayed: nobody walks out late, the glass is as lit, the tables went out of use at
 * the same moment. The stretches kept off the screen take the scene's rain and snow too (decision 153): a stretch away when
 * the rain or the snow begins comes back with its bar's tables emptied when it began, not when it came back.
 */
@RunWith(AndroidJUnit4::class)
class EndlessOffScreenDoorwaysTest {
    @Test
    fun a_stretch_scrolled_off_and_back_has_its_doorways_and_tables_where_the_clock_says() {
        val wrong = ArrayList<String>()
        val unchanged = ArrayList<String>()
        for (theme in listOf("autumn", "city")) {
            val c = defaultCustomizationFor(theme).copy(
                shopHoursEnabled = true, shopOpenHour = OPEN, shopCloseHour = CLOSE,
                towerHoursEnabled = true, towerOpenHour = OPEN, towerCloseHour = CLOSE,
                publicHoursEnabled = true, publicOpenHour = OPEN, publicCloseHour = CLOSE,
            )
            val stays = StretchHours.endless(theme, c)
            val leaves = StretchHours.endless(theme, c)
            try {
                var f = 0
                // Both show stretches -1 and 0.
                while (f < AWAY_FROM) {
                    StretchHours.frame(stays, time(f), hour(f))
                    StretchHours.frame(leaves, time(f), hour(f))
                    f++
                }
                val kept = StretchHours.stretch(leaves, -1)
                val before = StretchHours.hours(StretchHours.stretch(stays, -1), time(f - 1))
                // The second shows 0 and 1: stretch -1 is off its screen, kept in the ring.
                while (f < BACK_AT) {
                    StretchHours.frame(stays, time(f), hour(f))
                    StretchHours.frame(leaves, time(f), hour(f), bias = -1)
                    f++
                }
                assertEquals("$theme: the stretches the second street shows while -1 is away", listOf(0, 1), StretchHours.shownCopies(leaves))
                if (StretchHours.hours(StretchHours.stretch(stays, -1), time(f - 1)) == before) unchanged += theme
                // Both show -1 and 0 again.
                while (f < BACK_AT + BACK_FRAMES) {
                    StretchHours.frame(stays, time(f), hour(f))
                    StretchHours.frame(leaves, time(f), hour(f))
                    assertSame("$theme: stretch -1 is the one kept in the ring", kept, StretchHours.stretch(leaves, -1))
                    val a = StretchHours.hours(StretchHours.stretch(stays, -1), time(f))
                    val b = StretchHours.hours(kept, time(f))
                    if (a != b) wrong += "$theme, ${f - BACK_AT} frames after its return: ${StretchHours.firstDifference(a, b)}"
                    f++
                }
            } finally {
                StretchHours.retire(stays, leaves)
            }
        }
        assertEquals("themes where nothing closed while the stretch was away", emptyList<String>(), unchanged)
        assertEquals("a stretch back on the screen whose doorways or tables are not the stretch's that stayed (stayed | came back)", emptyList<String>(), wrong)
    }

    @Test
    fun a_stretch_away_when_the_rain_or_the_snow_begins_comes_back_with_its_tables_emptied_when_it_began() {
        val wrong = ArrayList<String>()
        for (theme in listOf("autumn", "city")) {
            for (snow in listOf(false, true)) {
                val weather = if (snow) "snow" else "rain"
                // Open all day: the bar has its people at every hour, and only the weather empties its tables.
                val c = defaultCustomizationFor(theme).copy(shopHoursEnabled = false)
                val stays = StretchHours.endless(theme, c)
                val leaves = StretchHours.endless(theme, c)
                try {
                    var f = 0
                    while (f < WEATHER_BACK_AT + BACK_FRAMES) {
                        // Stretch -1 off the second street's screen from AWAY_FROM to WEATHER_BACK_AT; the weather from FALLS_AT.
                        for (r in listOf(stays, leaves)) {
                            r.rainingNow = f >= FALLS_AT && !snow
                            r.snowingNow = f >= FALLS_AT && snow
                        }
                        StretchHours.frame(stays, time(f), NOON)
                        StretchHours.frame(leaves, time(f), NOON, bias = if (f in AWAY_FROM until WEATHER_BACK_AT) -1 else 0)
                        if (f >= WEATHER_BACK_AT) {
                            val a = StretchHours.stretch(stays, -1).terraceForTest
                            val b = StretchHours.stretch(leaves, -1).terraceForTest
                            val stayed = listOf(a.on, StretchHours.use(a))
                            val back = listOf(b.on, StretchHours.use(b))
                            if (stayed != back) wrong += "$theme, $weather, ${f - WEATHER_BACK_AT} frames after its return: in use and flips $stayed | $back"
                        }
                        f++
                    }
                    val a = StretchHours.stretch(stays, -1).terraceForTest
                    assertEquals("$theme, $weather: the tables of the stretch that stayed in use", false, a.on)
                    assertEquals("$theme, $weather: and out of use since the weather began", time(FALLS_AT), a.since, 0.0)
                } finally {
                    StretchHours.retire(stays, leaves)
                }
            }
        }
        assertEquals("a stretch back on the screen whose tables are not the stretch's that stayed (stayed | came back)", emptyList<String>(), wrong)
    }

    private companion object {
        const val OPEN = 9f
        const val CLOSE = 20f

        /** 19:58:56: the people are in, and walk out from 19:59:00, frame 40. */
        const val START_HOUR = 19.0 + 58.0 / 60.0 + 56.0 / 3600.0
        const val STEP = 0.1
        const val AWAY_FROM = 20
        const val BACK_AT = 320
        const val BACK_FRAMES = 10

        /** The weather begins at frame [FALLS_AT], while stretch -1 is away; it comes back at [WEATHER_BACK_AT]. */
        const val FALLS_AT = 40
        const val WEATHER_BACK_AT = 60
        const val NOON = 12f

        /** The scene's seconds and its hour at frame [f]: the clock going on, never a jump ([WindowWalk.HOUR_JUMP]). */
        fun time(f: Int): Double = 1_000.0 + f * STEP
        fun hour(f: Int): Float = (START_HOUR + f * STEP / 3600.0).toFloat()
    }
}
