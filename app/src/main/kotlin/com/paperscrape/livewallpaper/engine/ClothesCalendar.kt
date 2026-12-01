package com.paperscrape.livewallpaper.engine

import org.json.JSONObject
import java.time.MonthDay

/**
 * The clothes calendar (decision 130): two spans of the year, one for winter clothes and one for summer clothes. While it
 * is on, it dresses the people on the days its spans cover; on a day neither covers, the *Winter clothes* switch decides.
 * One calendar for every theme. The two spans may not share a day: the page refuses to save a pair that does
 * ([overlaps]). Off out of the box, with spans that cover the whole year between them.
 *
 * Pure: the date comes from the wallpaper service, which reads the clock ([dressedFor]).
 */
data class ClothesCalendar(
    val enabled: Boolean = false,
    val winter: CalendarSpan = DEFAULT_WINTER,
    val summer: CalendarSpan = DEFAULT_SUMMER,
) {
    /** Whether the two spans share a day. */
    fun overlaps(): Boolean = overlapping(winter, summer)

    /** The clothes the calendar puts on [day]: true winter, false summer, null where it says nothing (off, or neither span). */
    fun clothesOn(day: MonthDay): Boolean? = when {
        !enabled -> null
        day in winter -> true
        day in summer -> false
        else -> null
    }

    companion object {
        /** Winter clothes from 1 November to 31 March, summer clothes from 1 April to 31 October: the whole year. */
        val DEFAULT_WINTER = CalendarSpan(11, 1, 3, 31)
        val DEFAULT_SUMMER = CalendarSpan(4, 1, 10, 31)
        val DEFAULT = ClothesCalendar()

        /** Whether [a] and [b] share a day of the year (29 February counted). */
        fun overlapping(a: CalendarSpan, b: CalendarSpan): Boolean = CalendarSpan.ALL_DAYS.any { it in a && it in b }
    }
}

/**
 * [customization] dressed for [day] by [calendar]: its *Winter clothes* where the calendar says nothing, the calendar's
 * clothes where it covers the day. The wallpaper service asks this with the clock's date, so the renderer is handed the
 * clothes and never reads a clock.
 */
fun dressedFor(customization: SceneCustomization, calendar: ClothesCalendar, day: MonthDay): SceneCustomization {
    val worn = calendar.clothesOn(day) ?: customization.winterClothes
    return if (worn == customization.winterClothes) customization else customization.copy(winterClothes = worn)
}

/** The calendar as a backup carries it. */
fun ClothesCalendar.toJson(): JSONObject = JSONObject().apply {
    put("enabled", enabled)
    put("winterFrom", monthDayText(winter.start)); put("winterTo", monthDayText(winter.end))
    put("summerFrom", monthDayText(summer.start)); put("summerTo", monthDayText(summer.end))
}

/** A backup's calendar; a missing or unreadable part reads as the factory's, and a pair that overlaps as the factory pair. */
fun clothesCalendarFromJson(json: JSONObject?): ClothesCalendar {
    if (json == null) return ClothesCalendar.DEFAULT
    val read = ClothesCalendar(
        enabled = json.optBoolean("enabled", false),
        winter = spanOf(json.optString("winterFrom"), json.optString("winterTo")) ?: ClothesCalendar.DEFAULT_WINTER,
        summer = spanOf(json.optString("summerFrom"), json.optString("summerTo")) ?: ClothesCalendar.DEFAULT_SUMMER,
    )
    return if (read.overlaps()) read.copy(winter = ClothesCalendar.DEFAULT_WINTER, summer = ClothesCalendar.DEFAULT_SUMMER) else read
}

/** A month and day as the store keeps it: `MM-DD`. */
fun monthDayText(day: MonthDay): String = String.format(java.util.Locale.ROOT, "%02d-%02d", day.monthValue, day.dayOfMonth)

/** A span from two `MM-DD` texts, or null where either is not a date. */
fun spanOf(from: String?, to: String?): CalendarSpan? {
    val a = monthDayOf(from) ?: return null
    val b = monthDayOf(to) ?: return null
    return CalendarSpan(a, b)
}

private fun monthDayOf(text: String?): MonthDay? =
    runCatching { MonthDay.of(text!!.substring(0, 2).toInt(), text.substring(3, 5).toInt()) }.getOrNull()
