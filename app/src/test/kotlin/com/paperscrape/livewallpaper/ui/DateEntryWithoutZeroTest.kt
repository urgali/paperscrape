package com.paperscrape.livewallpaper.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A day or a month typed without its zero, the slash typed by hand, never reddens the field on the way (decision 157): `9`
 * alone is not red, because `9/9` is a date the field takes.
 */
class DateEntryWithoutZeroTest {
    @Test
    fun `typing any real date without its zeros never reddens the field on the way`() {
        var walked = 0
        for (day in com.paperscrape.livewallpaper.engine.CalendarSpan.ALL_DAYS) {
            val target = "${day.dayOfMonth}/${day.monthValue}"
            var typed = ""
            for (character in target) {
                typed = sanitiseDateEntry(typed + character)
                assertFalse("typing $target reddened at '$typed'", isDateEntryRejected(typed))
                walked++
            }
            assertEquals("$target should land on its date", day, parseDateEntry(typed))
        }
        assertEquals("every day of the year: 366 slashes, 624 digits of days, 458 of months", 1448, walked)
    }

    @Test
    fun `a day from 4 to 9 alone is not an error, a day no month has still is`() {
        for (text in listOf("4", "5", "6", "7", "8", "9", "9/")) {
            assertFalse("'$text' should not be shown as an error", isDateEntryRejected(text))
        }
        for (text in listOf("32", "40", "00", "99", "32/", "0/")) {
            assertTrue("'$text' can never become a date", isDateEntryRejected(text))
        }
    }
}
