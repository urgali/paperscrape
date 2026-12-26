package com.paperscrape.livewallpaper.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * **On the endless street the bars' tables empty in the rain and in the snow** (decisions 136, 140 and 153): the tables are in
 * use while the bar has its people and it neither rains nor snows, and on the wallpaper the bars stand in the stretches, each
 * drawn by its stretch's renderer. The scene's renderer is told the weather each frame (`PaperRenderer`) and hands it to every
 * stretch's renderer before the stretch begins its frame, so a stretch's flips -- what its bar's chairs and its shop window read
 * ([BarTerrace.Reading.chair], [BarTerrace.Reading.customer]) -- turn as a renderer drawn alone turns its own: out of use at
 * the frame the rain or the snow begins, in use again at the frame it ends.
 */
@RunWith(AndroidJUnit4::class)
class EndlessBarWeatherTest {
    @Test
    fun every_stretch_bar_empties_its_tables_in_the_rain_and_the_snow_as_a_renderer_alone_does() {
        val wrong = ArrayList<String>()
        var stretches = 0
        for (theme in listOf("autumn", "city")) {
            for (snow in listOf(false, true)) {
                val weather = if (snow) "snow" else "rain"
                // Open all day: the bar has its people at every hour, and only the weather empties its tables.
                val c = defaultCustomizationFor(theme).copy(shopHoursEnabled = false)
                val alone = StretchHours.alone(theme, c)
                val scene = StretchHours.endless(theme, c)
                try {
                    var t = 600.0
                    fun frames(falling: Boolean) {
                        for (r in listOf(alone, scene)) {
                            r.rainingNow = falling && !snow
                            r.snowingNow = falling && snow
                        }
                        repeat(FRAMES) {
                            t += STEP
                            StretchHours.frame(alone, t, NOON)
                            StretchHours.frame(scene, t, NOON)
                        }
                    }
                    for ((phase, falling) in listOf("dry" to false, weather to true, "dry again" to false)) {
                        frames(falling)
                        val own = alone.terraceForTest
                        assertEquals("$theme, $phase: the tables of the renderer alone in use", !falling, own.on)
                        val reference = listOf(own.on, StretchHours.use(own))
                        for (copy in StretchHours.shownCopies(scene)) {
                            val f = StretchHours.stretch(scene, copy).terraceForTest
                            stretches++
                            val seen = listOf(f.on, StretchHours.use(f))
                            if (seen != reference) wrong += "$theme, $weather, $phase, stretch $copy: in use and flips $seen, alone $reference"
                        }
                    }
                } finally {
                    StretchHours.retire(scene)
                }
            }
        }
        assertTrue("stretches read: $stretches", stretches >= 2 * 2 * 3 * 2)
        assertEquals("stretches whose tables did not turn with the weather as the renderer alone's", emptyList<String>(), wrong)
    }

    private companion object {
        const val FRAMES = 6
        const val STEP = 0.1
        const val NOON = 12f
    }
}
