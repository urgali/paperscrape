package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.MonthDay
import java.time.temporal.ChronoUnit

/**
 * **The factory calendar answers, day by day, what the table v5.0 shipped answers**, but on 1 March.
 *
 * The dates live in [SeasonalCalendar], and its four seasons cover all 366 days, where the v5.0 table's
 * five season windows covered 296. This file makes "the same days, the same themes" a measurement
 * rather than a claim: it writes the **v5.0 table** out independently, below, and walks both calendars
 * day by day over fifteen years.
 *
 * There is exactly one permitted difference, and it is stated as a constant rather than tolerated
 * as a range: **1 March**. The v5.0 table's winter runs 8 January to 1 March and its spring from the 2nd;
 * the factory calendar's meteorological boundary puts spring on the 1st. Every other day of every year agrees.
 *
 * ### Why the table is written out here instead of being imported
 *
 * The app holds no such table, only [SeasonalCalendar], and a test that compared the calendar with itself
 * would pass for any calendar. The literals below are the v5.0 source's and are **not** to be updated when
 * the factory calendar changes: a release that moves a boundary fails here, and the new difference is
 * argued in the release, not absorbed.
 */
class SeasonalCalendarIdentityTest {

    // --- The v5.0 table, written out ------------------------------------------------------------

    private fun betweenV50(date: LocalDate, from: MonthDay, to: MonthDay): Boolean {
        val md = MonthDay.from(date)
        return if (from <= to) md >= from && md <= to else md >= from || md <= to
    }

    /** Exactly the five `seasons` entries of the v5.0 table, autumn twice included. */
    private val v50Seasons = listOf(
        "winter" to (MonthDay.of(1, 8) to MonthDay.of(3, 1)),
        "spring" to (MonthDay.of(3, 2) to MonthDay.of(5, 31)),
        "beach" to (MonthDay.of(6, 1) to MonthDay.of(8, 31)),
        "autumn" to (MonthDay.of(9, 1) to MonthDay.of(9, 30)),
        "autumn" to (MonthDay.of(11, 1) to MonthDay.of(11, 30)),
    )

    private val v50Occasions = listOf(
        "halloween" to (MonthDay.of(10, 1) to MonthDay.of(10, 31)),
        "christmas" to (MonthDay.of(12, 1) to MonthDay.of(12, 26)),
        "new_year" to (MonthDay.of(12, 27) to MonthDay.of(1, 7)),
    )

    private fun v50ThemeFor(date: LocalDate): String? {
        val fromEaster = ChronoUnit.DAYS.between(SeasonalThemeRules.computeEasterSunday(date.year), date)
        if (fromEaster in -2..1) return "easter"
        v50Occasions.firstOrNull { betweenV50(date, it.second.first, it.second.second) }?.let { return it.first }
        return v50Seasons.firstOrNull { betweenV50(date, it.second.first, it.second.second) }?.first
    }

    // --- The gate ------------------------------------------------------------------------------

    @Test
    fun `the factory calendar answers exactly what v5_0 answered, except on the first of march`() {
        val differences = ArrayList<Triple<LocalDate, String?, String?>>()
        for (year in 2026..2040) {
            var date = LocalDate.of(year, 1, 1)
            while (date.year == year) {
                val was = v50ThemeFor(date)
                val now = SeasonalThemeRules.themeForDate(date, SeasonalCalendar.DEFAULT)
                if (was != now) differences += Triple(date, was, now)
                date = date.plusDays(1)
            }
        }
        val unexpected = differences.filterNot { it.first.monthValue == 3 && it.first.dayOfMonth == 1 }
        assertTrue(
            "the rewrite moved days other than 1 March: " +
                unexpected.take(10).joinToString { "${it.first} ${it.second}->${it.third}" },
            unexpected.isEmpty(),
        )
        // And the permitted one really is there, in every year, and really is that change.
        assertEquals("1 March should differ in all fifteen years", 15, differences.size)
        for ((date, was, now) in differences) {
            assertEquals("$date was", "winter", was)
            assertEquals("$date is", "spring", now)
        }
    }

    // --- The ribbon ----------------------------------------------------------------------------

    @Test
    fun `the four seasons cover every day of the year exactly once`() {
        val coverage = SeasonalCalendar.DEFAULT.coverage()
        assertTrue("uncovered: ${coverage.uncoveredRuns}", coverage.uncoveredDays.isEmpty())
        for (season in CalendarWindow.SEASONS) {
            assertEquals("$season shares a day with", emptyList<CalendarWindow>(), SeasonalCalendar.DEFAULT.conflictsFor(season, SeasonalCalendar.DEFAULT.spanFor(season)))
        }
        assertEquals("29 February included", 366, CalendarSpan.ALL_DAYS.size)
    }
}
