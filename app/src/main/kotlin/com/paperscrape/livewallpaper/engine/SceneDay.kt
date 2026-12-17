package com.paperscrape.livewallpaper.engine

/**
 * **The scene's day** (decision 139: nothing fixed by the theme): a count the wallpaper keeps in its store,
 * which grows by one at the first time the screen shows the wallpaper on a new local date -- never while it is seen
 * (`PaperWallpaperService` turns it as the engine becomes visible, before its first frame) -- and from which every seed
 * that was the theme's alone is drawn again:
 *
 * - **the sky and the far** ([skySalt]): the clouds, the birds, the rain and the snow, the falling leaves, the
 *   mountains, the distant villages, the lake and the stars ([PaperRenderer.seedFor], [StarSky.onDay]);
 * - **the street and the people** ([streetSalt]): who stands in the places among the houses and below the road, the
 *   people on the pavement, their clothes, hair, skin and umbrellas, who is at the windows, the seasonal decorations;
 *   the gallery card too;
 * - **which of the theme's thirty streets** ([street]): one a day, the same back after thirty days;
 * - **a random theme's street** ([monthSalt]): made again on the first day of each month, at the first time the screen
 *   shows the wallpaper in a new calendar month (decision 139), from a
 *   second count, the scene's month, which grows by one then.
 *
 * The hills take no salt: their crest is the theme's alone, the same every day, and changes only as the screen scrolls
 * (`SceneSpace.hillCrestPhase`, decision 139). Every salt is 0 on day 0 and month 0, and the street's plan is
 * `ShopPlanTable`'s there; what stands in the places is the dice's and the vehicles the deck's on day 0 as on every day, and the hills
 * and the towers on their crest are the new hills' from the first day too; a store without the count (a new
 * install, an update from a version without it) reads day 0 until its first new date. Nothing here reads a clock: the service
 * hands in today's date as a day number ([turn]), as it does the moon's phase.
 */
object SceneDay {

    /** How many streets each built-in theme has ready, one a day ([street]). */
    const val STREETS = 30

    /** Which of the theme's [STREETS] streets day [day] shows: 0 is the one `ShopPlanTable` holds. */
    fun street(day: Int): Int = Math.floorMod(day, STREETS)

    /**
     * The salt the sky's and the far's seeds take on day [day], `xor`ed into them: 0 on day 0, a well-spread word on
     * every other (a golden-ratio step and a mix, so day 1 and day 2 do not differ in one bit).
     */
    fun skySalt(day: Int): Int = if (day == 0) 0 else mix(day * GOLDEN + SKY)

    /**
     * The salt street number [street] of a built-in theme (0 until [STREETS]) is generated with: 0 for street 0, whose
     * plan is `ShopPlanTable` to the bit; for the others, the salt of the candidate
     * [ShopPlanDays.CANDIDATES] names. The streets were prepared in advance: of the candidates, the first 29 whose twelve
     * streets keep every rule street 0 keeps (`ShopFrontVisibilityTest`), for each of the seven buildings in every place
     * with each house at the tallest shape the dice may give it (`StorefrontFrontVisibilityTest`).
     */
    fun planSalt(street: Int): Int = if (street == 0) 0 else candidateSalt(ShopPlanDays.CANDIDATES[street - 1])

    /** The salt of candidate street [candidate] (1 and up), which `ShopFrontVisibilityTest` tries against the rules. */
    fun candidateSalt(candidate: Int): Int = mix(candidate * GOLDEN + PLAN)

    /**
     * The salt a random theme's street is made with in the scene's month [month]: 0 in month 0, the street it was born with
     * ([RandomSceneGenerator.generateLayout]), another word than the day's salts in every other.
     */
    fun monthSalt(month: Int): Int = if (month == 0) 0 else mix(month * GOLDEN + MONTH)

    /**
     * The calendar month of the date numbered [epochDay] (days since 1970-01-01), as `year * 12 + month - 1`: the
     * proleptic Gregorian calendar's, worked out in integers (the days-to-civil method), so nothing here reads a clock.
     */
    fun monthOf(epochDay: Long): Int {
        val z = epochDay + 719468
        val era = Math.floorDiv(z, 146097L)
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val month = if (mp < 10) mp + 3 else mp - 9
        val year = yoe + era * 400 + if (month <= 2) 1 else 0
        return (year * 12 + month - 1).toInt()
    }

    /** The salt the street's and the people's seeds take on day [day]: 0 on day 0, another word than [skySalt]'s. */
    fun streetSalt(day: Int): Int = if (day == 0) 0 else mix(day * GOLDEN + STREET)

    /**
     * The day count after the wallpaper is shown on the date numbered [today] (days since 1970-01-01, local), the count
     * being [day] when it was last turned on the date [turnedOn]: one more on a new date, the same on the same one. A
     * store that never turned ([turnedOn] null) starts its count where it is, on [today]. A date earlier than the last
     * (the phone's clock set back) is a new date too: the count never goes back, so no street comes back early by a
     * change of the clock. The month count [month] grows by one with a turn whose date is in another calendar month than
     * the last turn's ([monthOf]), a month set back by the clock included.
     */
    fun turn(day: Int, turnedOn: Long?, today: Long, month: Int = 0): Turn = when {
        turnedOn == null -> Turn(day, today, month)
        turnedOn == today -> Turn(day, today, month)
        else -> Turn(day + 1, today, if (monthOf(today) != monthOf(turnedOn)) month + 1 else month)
    }

    /** A day count, the date it was turned on, and the month count. */
    data class Turn(val day: Int, val date: Long, val month: Int = 0)

    private const val GOLDEN = -0x61c88647
    private const val SKY = 0x5C1E5
    private const val STREET = 0x57EE7
    private const val PLAN = 0x91A5
    private const val MONTH = 0x30E7

    private fun mix(v: Int): Int {
        var h = v
        h = h xor (h ushr 16)
        h *= -0x7a143595
        h = h xor (h ushr 13)
        h *= -0x3d4d51cb
        h = h xor (h ushr 16)
        return if (h == 0) 1 else h
    }
}
