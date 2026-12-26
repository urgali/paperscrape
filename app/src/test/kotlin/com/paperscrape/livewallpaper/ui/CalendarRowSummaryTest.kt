package com.paperscrape.livewallpaper.ui

import com.paperscrape.livewallpaper.engine.CalendarSpan
import com.paperscrape.livewallpaper.engine.CalendarWindow
import com.paperscrape.livewallpaper.engine.EasterSpan
import com.paperscrape.livewallpaper.engine.SeasonalCalendar
import com.paperscrape.livewallpaper.engine.coverage
import com.paperscrape.livewallpaper.engine.refusedBySettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * The line under *Holiday calendar*: the days a move leaves with no season, counted in words that agree (decision 158),
 * and with no such day the windows moved, one in the singular, more in the plural.
 */
class CalendarRowSummaryTest {
    @Test
    fun `one day with no season is one day, two are two days`() {
        // Spring from 2 March leaves 1 March uncovered; from 3 March, 1 and 2 March.
        val one = SeasonalCalendar.DEFAULT.withSpan(CalendarWindow.SPRING, CalendarSpan(3, 2, 5, 31))
        assertEquals("1 changed - 1 day with no season under them", calendarRowSummary(one))
        val two = SeasonalCalendar.DEFAULT.withSpan(CalendarWindow.SPRING, CalendarSpan(3, 3, 5, 31))
        assertEquals("1 changed - 2 days with no season under them", calendarRowSummary(two))
    }

    @Test
    fun `with no gap the line counts the windows moved`() {
        assertEquals("${CalendarWindow.entries.size} windows, all on their default dates", calendarRowSummary(SeasonalCalendar.DEFAULT))

        // Halloween from 15 October: autumn stays under the days it gives up.
        val one = SeasonalCalendar.DEFAULT.withSpan(CalendarWindow.HALLOWEEN, CalendarSpan(10, 15, 10, 31))
        // Winter to 14 March and spring from 15 March: two seasons moved, every day still under one of them.
        val two = SeasonalCalendar.DEFAULT
            .withSpan(CalendarWindow.WINTER, CalendarSpan(12, 1, 3, 14))
            .withSpan(CalendarWindow.SPRING, CalendarSpan(3, 15, 5, 31))
        // Easter's length is a window moved too.
        val three = two.withEaster(EasterSpan(daysBefore = 3, daysAfter = 1))
        for (calendar in listOf(one, two, three)) {
            assertEquals("no day without a season: $calendar", emptyList<Any>(), calendar.coverage().uncoveredDays)
            assertFalse("a calendar the page can write: $calendar", calendar.refusedBySettings)
        }

        assertEquals("1 window moved from its default dates", calendarRowSummary(one))
        assertEquals("2 windows moved from their default dates", calendarRowSummary(two))
        assertEquals("3 windows moved from their default dates", calendarRowSummary(three))
    }
}
