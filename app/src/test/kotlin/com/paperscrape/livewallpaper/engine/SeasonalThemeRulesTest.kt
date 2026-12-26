package com.paperscrape.livewallpaper.engine

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Unit tests for [SeasonalThemeRules].
 *
 * Two distinct concerns are covered separately on purpose:
 *
 *  - the Computus (Easter date) implementation, checked against published Easter Sunday dates;
 *  - what the window lookup answers: the label beside the theme, on the factory calendar and on a user's.
 *
 * Testing Computus only through [SeasonalThemeRules.themeForDate] would hide an off-by-one,
 * because the Easter window runs from Good Friday to Easter Monday and a day's error could still match.
 * The windows' boundaries are `SeasonalCalendarTest`'s.
 */
class SeasonalThemeRulesTest {

    // --- Computus ---------------------------------------------------------------------------

    /**
     * Published Gregorian Easter Sunday dates. Chosen to span the full possible range
     * (22 March to 25 April), several centuries, and both the earliest and latest cases
     * available in a reasonable window.
     */
    private val knownEasterSundays = mapOf(
        1900 to LocalDate.of(1900, 4, 15),
        1918 to LocalDate.of(1918, 3, 31),
        1943 to LocalDate.of(1943, 4, 25), // latest possible date
        1961 to LocalDate.of(1961, 4, 2),
        1980 to LocalDate.of(1980, 4, 6),
        1999 to LocalDate.of(1999, 4, 4),
        2000 to LocalDate.of(2000, 4, 23),
        2005 to LocalDate.of(2005, 3, 27),
        2008 to LocalDate.of(2008, 3, 23), // near-earliest date
        2011 to LocalDate.of(2011, 4, 24),
        2016 to LocalDate.of(2016, 3, 27),
        2018 to LocalDate.of(2018, 4, 1),
        2019 to LocalDate.of(2019, 4, 21),
        2020 to LocalDate.of(2020, 4, 12),
        2021 to LocalDate.of(2021, 4, 4),
        2022 to LocalDate.of(2022, 4, 17),
        2023 to LocalDate.of(2023, 4, 9),
        2024 to LocalDate.of(2024, 3, 31),
        2025 to LocalDate.of(2025, 4, 20),
        2026 to LocalDate.of(2026, 4, 5),
        2027 to LocalDate.of(2027, 3, 28),
        2028 to LocalDate.of(2028, 4, 16),
        2029 to LocalDate.of(2029, 4, 1),
        2030 to LocalDate.of(2030, 4, 21),
        2038 to LocalDate.of(2038, 4, 25), // latest possible date again
        2049 to LocalDate.of(2049, 4, 18),
        2050 to LocalDate.of(2050, 4, 10),
        2100 to LocalDate.of(2100, 3, 28),
    )


    @Test
    fun `computus matches published Easter Sunday dates`() {
        for ((year, expected) in knownEasterSundays) {
            assertEquals(
                "Easter Sunday wrong for $year",
                expected,
                SeasonalThemeRules.computeEasterSunday(year),
            )
        }
    }

    @Test
    fun `computus always lands on a Sunday`() {
        for (year in 1900..2200) {
            val easter = SeasonalThemeRules.computeEasterSunday(year)
            assertEquals(
                "Easter $year fell on ${easter.dayOfWeek}",
                java.time.DayOfWeek.SUNDAY,
                easter.dayOfWeek,
            )
        }
    }

    @Test
    fun `computus always lands between 22 March and 25 April`() {
        for (year in 1900..2200) {
            val easter = SeasonalThemeRules.computeEasterSunday(year)
            val earliest = LocalDate.of(year, 3, 22)
            val latest = LocalDate.of(year, 4, 25)
            assertEquals(
                "Easter $year ($easter) outside the canonical range",
                true,
                !easter.isBefore(earliest) && !easter.isAfter(latest),
            )
        }
    }

    // --- Window matching --------------------------------------------------------------------

    /**
     * The label the settings screen shows is the label of the window that picks the theme, read on the calendar it is
     * handed: every day of a year on the factory calendar, a day in a gap a user opened (no window, no label), and a day a
     * shortened Halloween gives back to autumn.
     */
    @Test
    fun `the label is the window's that picks the theme, on the calendar handed in`() {
        var date = LocalDate.of(2026, 1, 1)
        while (date.year == 2026) {
            assertEquals("$date", SeasonalThemeRules.windowForDate(date)!!.label, SeasonalThemeRules.labelForDate(date))
            date = date.plusDays(1)
        }
        val gapped = SeasonalCalendar.DEFAULT.withSpan(CalendarWindow.SPRING, CalendarSpan(3, 10, 5, 31))
        assertNull("no window on 5 March of a gapped calendar", SeasonalThemeRules.labelForDate(LocalDate.of(2027, 3, 5), gapped))
        assertEquals(
            CalendarWindow.SPRING.label,
            SeasonalThemeRules.labelForDate(LocalDate.of(2027, 3, 10), gapped),
        )
        val shortened = SeasonalCalendar.DEFAULT.withSpan(CalendarWindow.HALLOWEEN, CalendarSpan(10, 20, 10, 31))
        assertEquals(
            "3 October with Halloween from the 20th",
            CalendarWindow.AUTUMN.label,
            SeasonalThemeRules.labelForDate(LocalDate.of(2027, 10, 3), shortened),
        )
        assertNotEquals(CalendarWindow.AUTUMN.label, CalendarWindow.HALLOWEEN.label)
    }

    @Test
    fun `rules never throw for any date across many years`() {
        // Leap days and the year-wrapping windows, all in one sweep.
        var date = LocalDate.of(2020, 1, 1)
        val end = LocalDate.of(2035, 12, 31)
        while (!date.isAfter(end)) {
            SeasonalThemeRules.themeForDate(date)
            SeasonalThemeRules.labelForDate(date)
            date = date.plusDays(1)
        }
    }
}
