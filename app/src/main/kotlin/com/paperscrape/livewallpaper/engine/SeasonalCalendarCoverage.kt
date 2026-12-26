package com.paperscrape.livewallpaper.engine

import java.time.MonthDay

/**
 * What a calendar looks like when you walk every day of the year through it.
 *
 * Two questions are asked of a calendar — *does anything claim this day twice* ([conflictsFor]) and *does anything
 * claim it at all* ([coverage]) — and both are answered by enumeration over [CalendarSpan.ALL_DAYS]. Endpoint
 * arithmetic on wrapping spans is the other way to answer, and it can let two windows claim one day with only list
 * order deciding between them.
 */
data class CalendarCoverage(
    /** Days no season covers. Occasions are not consulted: an occasion is not a floor. */
    val uncoveredDays: List<MonthDay>,
) {
    val hasGaps: Boolean get() = uncoveredDays.isNotEmpty()

    /** Uncovered days collapsed into contiguous runs, for a sentence a person can read. */
    val uncoveredRuns: List<ClosedRange<MonthDay>> get() = runsOf(uncoveredDays)
}

/**
 * Walks the year and reports the days no season covers.
 *
 * **Gaps are reported, not forbidden.** [SeasonalThemeRules.themeForDate] answers `null` for a day
 * no window covers and the caller falls back to the theme the user picked by hand, so a gap costs
 * the automatic setting a day rather than breaking anything. The screen lets a user make one and
 * says so; this function only says where they are.
 */
fun SeasonalCalendar.coverage(): CalendarCoverage =
    CalendarCoverage(uncoveredDays = CalendarSpan.ALL_DAYS.filter { day -> CalendarWindow.SEASONS.none { day in spanFor(it) } })

/**
 * The windows [proposed] would collide with if [window] were moved there — same tier only.
 *
 * This is the settings screen's gate: it is asked **before** an edit is committed, so the
 * overlapping state is never reachable rather than being detected and corrected afterwards.
 *
 * **Easter is exempt, deliberately**: it has no span, it is first in precedence and wins wherever it lands, and it moves
 * by up to five weeks between years — so "does Easter overlap Halloween" has no year-free answer, and a validator that
 * produced one would be inventing it. A collision resolves itself: the day comes back Easter.
 */
fun SeasonalCalendar.conflictsFor(window: CalendarWindow, proposed: CalendarSpan): List<CalendarWindow> {
    if (window.isComputed) return emptyList()
    val siblings = CalendarWindow.entries.filter {
        it != window && !it.isComputed && it.tier == window.tier
    }
    return siblings.filter { ClothesCalendar.overlapping(proposed, spanFor(it)) }
}

/**
 * Whether the settings screen would refuse this calendar: a moved window sharing a day with another of its tier, which
 * [conflictsFor] keeps any edit from reaching. A stored or imported calendar like that reads as no calendar the page could
 * write (extends decision 162); every calendar the page wrote is not refused.
 */
val SeasonalCalendar.refusedBySettings: Boolean
    get() = spans.any { (window, span) -> conflictsFor(window, span).isNotEmpty() }

/** Days a move would leave with no season under them, for the screen to warn about. */
fun SeasonalCalendar.gapsAfter(window: CalendarWindow, proposed: CalendarSpan): List<MonthDay> =
    if (window.tier != CalendarTier.SEASON) emptyList()
    else withSpan(window, proposed).coverage().uncoveredDays

/**
 * Collapses a set of days into contiguous runs, so a message can say "1–13 March" rather than
 * thirteen dates.
 *
 * **A run that crosses 31 December is reported as two**, because these are month-days with no year
 * and "adjacent" is defined by position in [CalendarSpan.ALL_DAYS]. A gap spanning the year end
 * therefore reads as "30 December–31 December, 1 January–2 January". It is wordier than it needs to
 * be and it is not wrong; joining them would mean deciding that the list wraps, which is true for a
 * span and not for a set of days.
 */
fun runsOf(days: List<MonthDay>): List<ClosedRange<MonthDay>> {
    if (days.isEmpty()) return emptyList()
    val present = days.toHashSet()
    val out = ArrayList<ClosedRange<MonthDay>>()
    var start: MonthDay? = null
    var previous: MonthDay? = null
    for (day in CalendarSpan.ALL_DAYS) {
        if (day in present) {
            if (start == null) start = day
            previous = day
        } else if (start != null) {
            out += start..previous!!
            start = null
        }
    }
    if (start != null) out += start..previous!!
    return out
}
