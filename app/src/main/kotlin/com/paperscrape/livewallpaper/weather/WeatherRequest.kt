package com.paperscrape.livewallpaper.weather

import java.net.URLEncoder
import kotlin.math.round

/**
 * The two things every provider URL has to get right: the key, and how much of the user it carries.
 *
 * All three providers build their URLs through it. Both are values that belong to the user, and
 * pasted into a URL as literals they say too much (a GPS fix at full precision) or break the
 * request (a key holding `&`): one answer here, not one per provider.
 */
internal object WeatherRequest {

    /**
     * Coordinates as they go on the wire: two decimals, about 1.1 km at the equator.
     *
     * A Network fix is already coarse -- cell towers and Wi-Fi, which the manifest describes as
     * "accurate to a neighbourhood" -- and the settings screen shows positions rounded. A GPS
     * fix (the mode a user can pick explicitly) is not: unrounded, a request would carry it at full
     * float precision, several decimal places past anything the answer depends on, sent hourly, to
     * a third party.
     *
     * Nothing is lost by rounding. Open-Meteo resolves to a grid of 2 to 11 km and the other two
     * are no finer, so two decimals is already well inside one cell -- the same forecast comes
     * back. What changes is only how precisely a request describes where its sender was standing.
     */
    fun coordinate(value: Double): String {
        val rounded = coarse(value)
        // Kotlin renders -0.0 as "-0.0"; a coordinate has no signed zero and some parsers dislike
        // it. Everything else formats the way the providers' own docs write it.
        return if (rounded == 0.0) "0.0" else rounded.toString()
    }

    /**
     * A coordinate rounded the way it goes on the wire: two decimals. Shared with the place-name
     * lookup (`LocationLabelResolver`), which sends the platform geocoder the same coarse position
     * the weather requests do, and with the place an answer is held for (`HeldWeatherStore`).
     */
    fun coarse(value: Double): Double = round(value * 100.0) / 100.0

    /**
     * An API key as a query-parameter value.
     *
     * Keys are typed by the user and pasted from a provider's dashboard. No provider promises an
     * alphanumeric alphabet, and a key holding `&`, `#`, `+` or a stray space pasted unencoded would
     * silently become *different* query parameters -- the request would go out without a usable key
     * and come back as a rejection the user could not explain, with the tail of their key sitting in
     * the server's logs as a parameter name. `+` is the one that bites quietly: it decodes as a space.
     */
    fun key(value: String): String = URLEncoder.encode(value, "UTF-8")
}
