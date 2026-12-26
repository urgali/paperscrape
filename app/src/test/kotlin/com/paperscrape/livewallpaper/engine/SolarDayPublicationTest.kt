package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SolarDay], the immutable day the engine publishes in one `@Volatile` reference ([HeldSunTimes]): with no position
 * it is 6:00 to 20:00 exactly, the day a fixed hour draws with ([SolarDaySchedule.sceneDay]), and a located day carries
 * its own hours and its fix.
 */
class SolarDayPublicationTest {

    /** Florence in winter: a real day, far from the defaults. */
    private companion object {
        const val FLORENCE_SUNRISE = 7.5f
        const val FLORENCE_SUNSET = 17.0f
    }

    /**
     * With no fix the day is 6:00 to 20:00 exactly, and a located day is its own hours with a fix: the frame reads
     * the hours from the snapshot and never chooses between a held hour and a literal.
     */
    @Test
    fun theDefaultDayIsUnchanged() {
        assertEquals(6f, SolarDay.NONE.sunriseHour, 0f)
        assertEquals(20f, SolarDay.NONE.sunsetHour, 0f)
        assertTrue(!SolarDay.NONE.hasFix)

        val located = SolarDay.located(FLORENCE_SUNRISE, FLORENCE_SUNSET)
        assertTrue(located.hasFix)
        assertEquals(FLORENCE_SUNRISE, located.sunriseHour, 0f)
        assertEquals(FLORENCE_SUNSET, located.sunsetHour, 0f)
    }
}
