package com.paperscrape.livewallpaper.engine

import org.json.JSONObject
import java.time.MonthDay

/**
 * The user-adjustable shape of the automatic-theme calendar.
 *
 * The dates live here, as data, so the Holiday calendar screen can show and change them and the
 * settings can store them. [SeasonalThemeRules] reads them to answer which window a date is in,
 * and holds no date of its own.
 *
 * ### What the user can and cannot move
 *
 * **Only the dates.** Which windows exist, what each is called, which theme each selects and the
 * order they are checked in are all [CalendarWindow], which is code. A window cannot be added,
 * removed, renamed or re-pointed at a different theme, and the precedence is not a preference.
 *
 * ### Only the difference is stored
 *
 * The factory calendar is [DEFAULT], in code. A persisted document carries **only the windows the
 * user actually moved**, so an install that has never opened the calendar screen has no key at all
 * and resolves every date as the factory calendar does. That is what makes
 * `SeasonalCalendarIdentityTest` a meaningful check rather than a tautology: it compares the
 * factory calendar, day by day, against a table of dates written out by hand in the test.
 *
 * It also means a future release that moves a factory boundary moves it for everybody who has not
 * overridden that particular window, which is the behaviour a stored full snapshot would quietly
 * take away.
 */
data class SeasonalCalendar(
    /** Windows whose span the user has moved. Anything absent takes [CalendarWindow.factorySpan]. */
    val spans: Map<CalendarWindow, CalendarSpan> = emptyMap(),
    /** Easter's length, which is two offsets rather than a span. Absent means [EasterSpan.FACTORY]. */
    val easter: EasterSpan = EasterSpan.FACTORY,
) {

    /** The span in force for [window] — the user's, or the factory one. */
    fun spanFor(window: CalendarWindow): CalendarSpan = spans[window] ?: window.factorySpan

    /** True when nothing has been moved, i.e. this is the factory calendar. */
    val isFactory: Boolean get() = spans.isEmpty() && easter == EasterSpan.FACTORY

    fun withSpan(window: CalendarWindow, span: CalendarSpan): SeasonalCalendar {
        require(window != CalendarWindow.EASTER) { "Easter has no span; use withEaster()" }
        // An edit that lands back on the factory value stops being an override rather than being
        // stored as one that happens to agree. Otherwise "reset this window" and "drag it back
        // where it was" would leave the document in two different states with one behaviour.
        return copy(spans = if (span == window.factorySpan) spans - window else spans + (window to span))
    }

    fun withEaster(span: EasterSpan): SeasonalCalendar = copy(easter = span)

    companion object {
        /** The factory calendar: every window at its code-declared span. */
        val DEFAULT = SeasonalCalendar()
    }
}

/** Occasions sit above seasons; the two tiers overlap freely and neither overlaps itself. */
enum class CalendarTier { OCCASION, SEASON }

/**
 * A window of the calendar, in precedence order.
 *
 * **Declaration order is the precedence order** — the first match wins, occasions before seasons.
 * [SeasonalThemeRules] checks the windows in this order, so moving an entry here moves the
 * behaviour: do not reorder for tidiness.
 *
 * There are eight of them. Autumn is one continuous window, September to November (see
 * [factorySpan]), and Halloween passes over it, which is what the tiers are for: shortening
 * Halloween leaves autumn under the days it gives up.
 */
enum class CalendarWindow(
    /** Stable key for persistence. Never derived from [name] or [label], both of which may change. */
    val key: String,
    val label: String,
    val themeId: String,
    val tier: CalendarTier,
    /**
     * The span this window has unless the user moves it. Easter has none — it is computed — and
     * reading this for [EASTER] throws rather than returning a lie.
     */
    private val declaredSpan: CalendarSpan?,
) {
    EASTER("easter", "Easter", "easter", CalendarTier.OCCASION, null),
    HALLOWEEN("halloween", "Halloween", "halloween", CalendarTier.OCCASION, CalendarSpan(10, 1, 10, 31)),
    CHRISTMAS("christmas", "Christmas", "christmas", CalendarTier.OCCASION, CalendarSpan(12, 1, 12, 26)),
    NEW_YEAR("new_year", "New Year", "new_year", CalendarTier.OCCASION, CalendarSpan(12, 27, 1, 7)),

    // The seasons are a continuous ribbon: meteorological boundaries, each starting on the first of
    // its month, so every day of the year has a season under it whatever the occasions cover. An
    // occasion passes over a season rather than standing in for one: a user who shortens Halloween
    // or Christmas leaves autumn or winter under the days it gave up, never a gap.
    //
    // Winter ends on the 29th rather than the 28th because `MonthDay.of(2, 29)` exists and a leap
    // day must not fall out of the ribbon; in a common year no date can equal it, so it costs nothing.
    WINTER("winter", "Winter", "winter", CalendarTier.SEASON, CalendarSpan(12, 1, 2, 29)),
    SPRING("spring", "Spring", "spring", CalendarTier.SEASON, CalendarSpan(3, 1, 5, 31)),
    SUMMER("summer", "Summer", "beach", CalendarTier.SEASON, CalendarSpan(6, 1, 8, 31)),
    AUTUMN("autumn", "Autumn", "autumn", CalendarTier.SEASON, CalendarSpan(9, 1, 11, 30)),
    ;

    val factorySpan: CalendarSpan
        get() = declaredSpan ?: error("$key is computed and has no span")

    /** True for the one window whose dates are arithmetic rather than a span. */
    val isComputed: Boolean get() = declaredSpan == null

    companion object {
        val OCCASIONS: List<CalendarWindow> = entries.filter { it.tier == CalendarTier.OCCASION }
        val SEASONS: List<CalendarWindow> = entries.filter { it.tier == CalendarTier.SEASON }
        /** Every window the user edits as a pair of dates — i.e. all but Easter. */
        val DATED: List<CalendarWindow> = entries.filter { !it.isComputed }

        fun byKey(key: String): CalendarWindow? = entries.firstOrNull { it.key == key }
    }
}

/**
 * An inclusive month-and-day span, which may wrap across the year end (New Year, Winter).
 *
 * Year-free on purpose: the window is "the whole of October", not "October 2026". [MonthDay]
 * carries no year, so 29 February is a representable endpoint that simply never matches in a
 * common year.
 */
data class CalendarSpan(val start: MonthDay, val end: MonthDay) {

    constructor(startMonth: Int, startDay: Int, endMonth: Int, endDay: Int) :
        this(MonthDay.of(startMonth, startDay), MonthDay.of(endMonth, endDay))

    /** True when the span runs through 31 December into the new year. */
    val wraps: Boolean get() = start > end

    operator fun contains(day: MonthDay): Boolean =
        if (!wraps) day >= start && day <= end else day >= start || day <= end

    /** Inclusive length in days, counting 29 February. */
    val lengthInDays: Int get() = ALL_DAYS.count { it in this }

    companion object {
        /**
         * Every month-and-day that exists, 29 February included — 366 of them.
         *
         * Coverage is decided by walking these rather than by comparing endpoints: endpoint
         * arithmetic on wrapping spans is easy to get wrong at the year end, where it can let two
         * windows both claim 30 and 31 December, with only their order deciding between them,
         * without noticing.
         */
        val ALL_DAYS: List<MonthDay> = buildList {
            for (month in 1..12) {
                val days = java.time.Month.of(month).maxLength()
                for (day in 1..days) add(MonthDay.of(month, day))
            }
        }
    }
}

/**
 * Easter's window, as two offsets from the computed Sunday.
 *
 * The factory window is Good Friday to Easter Monday: −2 to +1. The user adjusts the two lengths,
 * never a date — there is no date to adjust, and presenting one would be a lie about a window that
 * moves by up to five weeks between years.
 */
data class EasterSpan(val daysBefore: Int, val daysAfter: Int) {

    init {
        require(daysBefore >= 0 && daysAfter >= 0) { "offsets are lengths, not signed days" }
        require(daysBefore <= MAX_BEFORE && daysAfter <= MAX_AFTER) { "Easter window out of range" }
    }

    /** True when [daysFromSunday] (negative before, positive after) falls inside the window. */
    fun covers(daysFromSunday: Long): Boolean = daysFromSunday in -daysBefore.toLong()..daysAfter.toLong()

    companion object {
        /** Good Friday through Easter Monday — the long weekend. */
        val FACTORY = EasterSpan(daysBefore = 2, daysAfter = 1)

        // Holy Week reaches back seven days; beyond that the window stops meaning Easter. The
        // limits exist so the screen has a range to offer and a stored document has something to be
        // clamped to, not because anything downstream breaks.
        const val MAX_BEFORE = 7
        const val MAX_AFTER = 7
    }
}

// --- JSON ---------------------------------------------------------------------------------
// Hand-rolled with org.json, like CustomThemeData: the shape is small, and the app carries no
// serialization dependency.

/**
 * Current schema version written by [SeasonalCalendar.toJsonString].
 *
 * Every document carries it, so that the question "what shape is this document" can be answered
 * from the document rather than by guessing from its contents. [seasonalCalendarFromJsonString]
 * knows one shape and does not read it.
 */
const val SEASONAL_CALENDAR_SCHEMA_VERSION = 1

private const val KEY_VERSION = "schemaVersion"
private const val KEY_WINDOWS = "windows"
private const val KEY_START = "start"
private const val KEY_END = "end"
private const val KEY_BEFORE = "before"
private const val KEY_AFTER = "after"

private fun monthDayOrNull(raw: String?): MonthDay? {
    if (raw.isNullOrEmpty()) return null
    val parts = raw.split('-')
    if (parts.size != 2) return null
    val month = parts[0].toIntOrNull() ?: return null
    val day = parts[1].toIntOrNull() ?: return null
    return runCatching { MonthDay.of(month, day) }.getOrNull()
}

fun SeasonalCalendar.toJsonString(): String = JSONObject().apply {
    put(KEY_VERSION, SEASONAL_CALENDAR_SCHEMA_VERSION)
    val windows = JSONObject()
    for ((window, span) in spans) {
        windows.put(
            window.key,
            JSONObject()
                .put(KEY_START, monthDayText(span.start))
                .put(KEY_END, monthDayText(span.end)),
        )
    }
    if (easter != EasterSpan.FACTORY) {
        windows.put(
            CalendarWindow.EASTER.key,
            JSONObject()
                .put(KEY_BEFORE, easter.daysBefore)
                .put(KEY_AFTER, easter.daysAfter),
        )
    }
    put(KEY_WINDOWS, windows)
}.toString()

/**
 * Reads a persisted calendar. **A document that cannot be read at all reads as the factory
 * calendar.** Inside a readable document each window stands alone: a window whose dates do not
 * parse keeps its factory span while the others keep theirs, and an out-of-range Easter offset is
 * clamped.
 *
 * An unknown window key is skipped rather than refused: a document written by a newer build that
 * has a window this one does not must still yield its other windows.
 */
fun seasonalCalendarFromJsonString(raw: String?): SeasonalCalendar {
    if (raw.isNullOrBlank()) return SeasonalCalendar.DEFAULT
    val root = runCatching { JSONObject(raw) }.getOrNull() ?: return SeasonalCalendar.DEFAULT
    val windows = root.optJSONObject(KEY_WINDOWS) ?: return SeasonalCalendar.DEFAULT

    val spans = HashMap<CalendarWindow, CalendarSpan>()
    var easter = EasterSpan.FACTORY
    for (key in windows.keys()) {
        val window = CalendarWindow.byKey(key) ?: continue
        val entry = windows.optJSONObject(key) ?: continue
        if (window.isComputed) {
            val before = entry.optInt(KEY_BEFORE, EasterSpan.FACTORY.daysBefore)
            val after = entry.optInt(KEY_AFTER, EasterSpan.FACTORY.daysAfter)
            easter = EasterSpan(before.coerceIn(0, EasterSpan.MAX_BEFORE), after.coerceIn(0, EasterSpan.MAX_AFTER))
        } else {
            // `optString(name, null)` costs a platform-type warning; the empty default reads as
            // missing just the same (`monthDayOrNull` answers null for it) and does not.
            val start = monthDayOrNull(entry.optString(KEY_START, "")) ?: continue
            val end = monthDayOrNull(entry.optString(KEY_END, "")) ?: continue
            val span = CalendarSpan(start, end)
            if (span != window.factorySpan) spans[window] = span
        }
    }
    return SeasonalCalendar(spans = spans, easter = easter)
}
