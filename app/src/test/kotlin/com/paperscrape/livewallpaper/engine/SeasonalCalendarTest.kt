package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * The automatic-theme calendar: every boundary, both sides.
 *
 * **Boundaries are the whole point of this file.** A calendar can only be wrong in two ways — a
 * window that starts or ends a day out, and two windows that both claim a date — and both are
 * invisible except on the day they happen. Every window below is therefore checked on its first
 * day, its last day, and the day either side of it.
 *
 * No two occasions claim one date: Christmas runs to 26 December and New Year starts on the 27th,
 * so no ordering of the windows carries their precedence.
 */
class SeasonalCalendarTest {

    // --- Every window's two ends -------------------------------------------------------------

    @Test
    fun `every window changes on the day after its last`() {
        val boundaries = listOf(
            Triple(LocalDate.of(2026, 1, 7), "new_year", "winter"),
            // Winter ends in February. 2026 is a common year, so its last day is the 28th;
            // `SeasonalCalendarIdentityTest` covers the 29th.
            Triple(LocalDate.of(2026, 2, 28), "winter", "spring"),
            Triple(LocalDate.of(2026, 5, 31), "spring", "beach"),
            Triple(LocalDate.of(2026, 8, 31), "beach", "autumn"),
            // Autumn runs straight through September to November and Halloween passes over it,
            // so the boundaries seen in October are Halloween's.
            Triple(LocalDate.of(2026, 9, 30), "autumn", "halloween"),
            Triple(LocalDate.of(2026, 10, 31), "halloween", "autumn"),
            Triple(LocalDate.of(2026, 11, 30), "autumn", "christmas"),
            Triple(LocalDate.of(2026, 12, 26), "christmas", "new_year"),
        )
        for ((last, before, after) in boundaries) {
            assertEquals("$last should still be $before", before, SeasonalThemeRules.themeForDate(last))
            assertEquals(
                "${last.plusDays(1)} should have become $after",
                after, SeasonalThemeRules.themeForDate(last.plusDays(1)),
            )
        }
    }

    // --- Easter, which moves ------------------------------------------------------------------

    @Test
    fun `easter runs good friday to easter monday and no further`() {
        for (year in 2024..2032) {
            val sunday = SeasonalThemeRules.computeEasterSunday(year)
            assertEquals("Good Friday $year", "easter", SeasonalThemeRules.themeForDate(sunday.minusDays(2)))
            assertEquals("Holy Saturday $year", "easter", SeasonalThemeRules.themeForDate(sunday.minusDays(1)))
            assertEquals("Easter Sunday $year", "easter", SeasonalThemeRules.themeForDate(sunday))
            assertEquals("Easter Monday $year", "easter", SeasonalThemeRules.themeForDate(sunday.plusDays(1)))
            assertTrue(
                "Maundy Thursday $year should not be Easter",
                SeasonalThemeRules.themeForDate(sunday.minusDays(3)) != "easter",
            )
            assertTrue(
                "the Tuesday after Easter $year should not be Easter",
                SeasonalThemeRules.themeForDate(sunday.plusDays(2)) != "easter",
            )
        }
    }

    @Test
    fun `easter falls back to the surrounding season on either side`() {
        // Easter is always in late March or April, so the day before Good Friday and the day after
        // Easter Monday are spring -- which is the point of the seasons being a full partition.
        for (year in 2024..2032) {
            val sunday = SeasonalThemeRules.computeEasterSunday(year)
            assertEquals("spring", SeasonalThemeRules.themeForDate(sunday.minusDays(3)))
            assertEquals("spring", SeasonalThemeRules.themeForDate(sunday.plusDays(2)))
        }
    }

    // --- Precedence ---------------------------------------------------------------------------

    @Test
    fun `easter outranks the season it lands in`() {
        val sunday = SeasonalThemeRules.computeEasterSunday(2026)
        assertEquals("spring", SeasonalThemeRules.themeForDate(sunday.minusDays(5)))
        assertEquals("easter", SeasonalThemeRules.themeForDate(sunday))
    }
}
