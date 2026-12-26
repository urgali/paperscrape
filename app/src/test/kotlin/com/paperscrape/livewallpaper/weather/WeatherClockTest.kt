package com.paperscrape.livewallpaper.weather

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The clock the weather schedule runs on ([LiveWeatherSchedule.isAttemptDue]).
 *
 * The elapsed reading is monotonic: compared against a wall-clock stamp, a device clock moved
 * backwards makes the difference negative, and `negative >= delay` is false for every delay -- the
 * loop would decide a fetch is never due, and Live Weather would stop refreshing until the wall
 * clock caught back up. The rule that consumes the reading is here, where it can be stated.
 */
class WeatherClockTest {

    private val hour = 60L * 60L * 1000L

    @Test
    fun `nothing is due before the delay has passed`() {
        assertFalse(LiveWeatherSchedule.isAttemptDue(0L, hour))
        assertFalse(LiveWeatherSchedule.isAttemptDue(hour - 1L, hour))
    }

    @Test
    fun `it is due exactly at the delay and after it`() {
        assertTrue(LiveWeatherSchedule.isAttemptDue(hour, hour))
        assertTrue(LiveWeatherSchedule.isAttemptDue(hour * 5, hour))
    }

    @Test
    fun `a negative elapsed reading is due rather than never`() {
        // Nothing produces a negative difference on the monotonic clock; one that came anyway is
        // due, never "never due again".
        assertTrue(LiveWeatherSchedule.isAttemptDue(-1L, hour))
        assertTrue(LiveWeatherSchedule.isAttemptDue(Long.MIN_VALUE / 4, hour))
    }
}
