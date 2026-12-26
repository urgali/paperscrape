package com.paperscrape.livewallpaper.engine

/**
 * The starting colours of the towers, the shops and the public buildings of a theme that is not built in and not a copy
 * of one -- a random theme, one saved from it, an imported one -- from a die (`DESIGN_NOTES.md` §12, decision 53: random
 * colours, the die thrown again while they do not stand out, by night or by day).
 *
 * One pair a group -- Color 1 and Color 2, each by day and by night -- rolled from the theme's id and the group: **the same
 * theme on the same ground rolls the same colours every time**, so *Reset … to default* brings back the colours it started
 * with. A roll is thrown again while a wall does not stand out from the ground behind it, by night or by day
 * ([BuildingGroundContrast.margin]: ΔE 10 by night and 20 by day against the hills and, for a tower, the mountains shown).
 * After [MAX_ROLLS] rolls the closest one stays.
 *
 * **The colour**: a hue anywhere, paper's saturation (0.15 to 0.55) and value (0.55 to 0.92) by day; by night the same paper
 * at 40 % of its light, a sixth of the way towards the built-ins' night blue, so the night is the day's paper in the dark
 * (as the houses', `#F3E6D0` to `#6B5F52`). Plain arithmetic, no Android colour class, so the JVM counts it.
 *
 * **When the ground changes** ([rerolledOver]): a group whose four colours are still the die's for the ground before is
 * rolled again for the ground after; a colour the user chose is never touched. Which colours are the die's is told by
 * comparison, with no mark stored (decision 53): a colour chosen by hand equal to the die's
 * is read as the die's. The releases to 6.0 read the ground as it was stored, not as it is drawn ([groundAsItWasRead]): a pair
 * rolled by them is recognised too.
 */
internal object BuildingColourDice {
    private const val MAX_ROLLS = 64

    /** The three groups, in the order of the die's addresses. */
    const val TOWERS = 0
    const val SHOPS = 1
    const val PUBLICS = 2

    /** The row of the size table each group is gated as: a tower; the shops and the public buildings as their places. */
    fun variantOf(group: Int): SceneSpace.SceneVariant = when (group) {
        TOWERS -> SceneSpace.SceneVariant.TOWER
        SHOPS -> SceneSpace.SceneVariant.RESTAURANT
        else -> SceneSpace.SceneVariant.SCHOOL
    }

    /**
     * Group [group]'s pair (day 1, night 1, day 2, night 2) for theme [themeId] on [ground]: the first roll that clears both
     * gates, or the one that comes closest.
     */
    fun pair(themeId: String, group: Int, ground: SceneCustomization): IntArray {
        val seed = themeId.hashCode()
        val variant = variantOf(group)
        var best = IntArray(4)
        var bestMargin = Float.NEGATIVE_INFINITY
        for (roll in 0 until MAX_ROLLS) {
            val candidate = IntArray(4)
            for (k in 0 until 2) {
                val address = group * 1000 + roll * 10 + k
                val h = CandidateNoise.value(seed, address, CH_HUE)
                val s = 0.15f + 0.40f * CandidateNoise.value(seed, address, CH_SAT)
                val v = 0.55f + 0.37f * CandidateNoise.value(seed, address, CH_VAL)
                val day = hsv(h, s, v)
                candidate[k * 2] = day
                candidate[k * 2 + 1] = nightOf(day)
            }
            val margin = BuildingGroundContrast.margin(ground, variant, candidate)
            if (margin >= 1f) return candidate
            if (margin > bestMargin) { best = candidate; bestMargin = margin }
        }
        return best
    }

    /**
     * [after] with every group whose colours in [after] are still the die's on [before]'s ground rolled again on [after]'s
     * ground; the others as they are.
     */
    fun rerolledOver(before: SceneCustomization, after: SceneCustomization, themeId: String): SceneCustomization {
        var out = after
        for (group in TOWERS..PUBLICS) {
            val worn = after.groupConfig(group)
            if (!worn.pairEquals(pair(themeId, group, before)) && !worn.pairEquals(pair(themeId, group, groundAsItWasRead(before)))) continue
            val rolled = pair(themeId, group, after)
            out = out.withGroup(group, worn.copy(colorDay1 = rolled[0], colorNight1 = rolled[1], colorDay2 = rolled[2], colorNight2 = rolled[3]))
        }
        return out
    }

    /**
     * [c] with the ground the releases to 6.0 judged a roll against: the hills' and the mountains' stored colours, whatever their
     * automatic mode, and a mountain layer switched on at 0 % counted.
     */
    private fun groundAsItWasRead(c: SceneCustomization): SceneCustomization {
        fun MountainLayerConfig.asRead() = copy(density = 1f, autoMode = AutoColorMode.MANUAL)
        return c.copy(hillsAutoMode = AutoColorMode.MANUAL, mountainsFront = c.mountainsFront.asRead(), mountainsBack = c.mountainsBack.asRead())
    }

    private fun SceneCustomization.groupConfig(group: Int): ObjectVariantConfig = when (group) {
        TOWERS -> buildings
        SHOPS -> shops
        else -> publics
    }

    private fun SceneCustomization.withGroup(group: Int, config: ObjectVariantConfig): SceneCustomization = when (group) {
        TOWERS -> copy(buildings = config)
        SHOPS -> copy(shops = config)
        else -> copy(publics = config)
    }

    private fun ObjectVariantConfig.pairEquals(pair: IntArray): Boolean =
        colorDay1 == pair[0] && colorNight1 == pair[1] && colorDay2 == pair[2] && colorNight2 == pair[3]

    /** The day paper in the dark: 40 % of its light, a sixth of the way to the night blue `#1B1D26`. */
    private fun nightOf(day: Int): Int {
        val r = ((day ushr 16) and 0xFF) * 0.40f
        val g = ((day ushr 8) and 0xFF) * 0.40f
        val b = (day and 0xFF) * 0.40f
        val k = 1f / 6f
        return argb(r + (0x1B - r) * k, g + (0x1D - g) * k, b + (0x26 - b) * k)
    }

    /** [h] in turns (0..1), [s] and [v] 0..1. */
    fun hsv(h: Float, s: Float, v: Float): Int {
        val hh = (h * 6f) % 6f
        val i = hh.toInt()
        val f = hh - i
        val p = v * (1f - s)
        val q = v * (1f - s * f)
        val t = v * (1f - s * (1f - f))
        val r: Float
        val g: Float
        val b: Float
        when (i) {
            0 -> { r = v; g = t; b = p }
            1 -> { r = q; g = v; b = p }
            2 -> { r = p; g = v; b = t }
            3 -> { r = p; g = q; b = v }
            4 -> { r = t; g = p; b = v }
            else -> { r = v; g = p; b = q }
        }
        return argb(r * 255f, g * 255f, b * 255f)
    }

    private fun argb(r: Float, g: Float, b: Float): Int =
        (0xFF shl 24) or ((r + 0.5f).toInt().coerceIn(0, 255) shl 16) or ((g + 0.5f).toInt().coerceIn(0, 255) shl 8) or
            (b + 0.5f).toInt().coerceIn(0, 255)

    private const val CH_HUE = 801
    private const val CH_SAT = 802
    private const val CH_VAL = 803
}
