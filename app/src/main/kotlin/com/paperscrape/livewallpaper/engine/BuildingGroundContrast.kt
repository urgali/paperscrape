package com.paperscrape.livewallpaper.engine

/**
 * How far a building's wall stands from the ground behind it, and how far it has to.
 *
 * The towers take the theme's colours, and the shops and the public buildings colours of their own (decisions 46, 48
 * and 62), on one condition: the colours must not be so close to the ground's that nothing can be made out. This is that
 * condition as a number, so it is checked rather than looked at.
 *
 * ### The measure
 *
 * **CIE76 dE**, in the scene's own Lab ([DayNightColor.toLab]), between a wall colour and each colour
 * the wall stands against: the hills -- which are also the ground in front, the scene having one
 * ground paper -- and, for a tower, which rises past the hill's crest, every mountain layer the
 * theme shows. dE because a wall is a large flat area: the project's decision 33 keeps luma for
 * hairlines, where the eye has lightness and nothing else, and dE for anything wider than a few
 * pixels, where a hue difference at the same lightness still reads (peach on green does).
 *
 * ### The gates, and the cases they come from
 *
 * - **By day, 20.** The slate pair of [SceneCustomization.DEFAULT], what a payload without a Buildings block reads, shows
 *   the two ends on Big City's hills of `#5B6270`: its second slate, `#5C6A78`, is 3.8 and vanishes; its first,
 *   `#454B57`, is 9.7 and reads only through its window grid. A theme that is not built in starts from colours chosen
 *   against its own ground (`withStartingBuildingColours`). Among the colours photographed on the scene, a brick
 *   `#B9714A` on Autumn's orange hill (12.9) melts into it, and Big City's steel `#8A96AA` (20.6) stands clear. The gate
 *   is that last one: the weakest pair the photographs show reading by itself.
 * - **By night, 10.** At night an open tower's or shop's windows are all lit -- every one, with its
 *   group's opening hours off, as every theme ships -- and the lit panes draw the building's outline
 *   whatever the wall does; shut, its glass is dark, like a house's unlit window. What the wall still has to do is stay
 *   a paper of its own. The slate pair at night, on hills of `#1B1D26`: its first, `#262A31`, is 6.3 and its body is
 *   gone between the lit rows; its second, `#303842`, is 12.5 and its edge is there. The gate sits between them.
 *
 * Measured at the two ends of the day blend, where the pairs are; between them both sides of the
 * comparison move together along their own pairs.
 */
internal object BuildingGroundContrast {

    const val DAY_GATE = 20f
    const val NIGHT_GATE = 10f

    /** CIE76 colour difference between two opaque colours. */
    fun deltaE(a: Int, b: Int): Float {
        val (l1, a1, b1) = DayNightColor.toLab(a)
        val (l2, a2, b2) = DayNightColor.toLab(b)
        return kotlin.math.sqrt((l1 - l2) * (l1 - l2) + (a1 - a2) * (a1 - a2) + (b1 - b2) * (b1 - b2))
    }

    /**
     * The ground a building of [variant] stands against in [c], at one end of the day, **as it is drawn**: the hills,
     * and for a tower every mountain layer that draws a mountain (on, above 0 %), each in its own colour or in the one worked
     * out from the other end's (*Day sets night*, *Night sets day*: [DayNightColor.resolve]). A building among the houses stands below the
     * hill's solid line with its roof below the crest, so only the hills are behind it -- in each of the
     * places alike (five on a built-in street), which is what lets any of the seven stand in any of
     * them.
     */
    fun groundBehind(c: SceneCustomization, variant: SceneSpace.SceneVariant, day: Boolean): IntArray {
        fun drawn(colorDay: Int, colorNight: Int, mode: AutoColorMode): Int =
            DayNightColor.resolve(colorDay, colorNight, mode).let { if (day) it.first else it.second }
        val hills = drawn(c.hillsColorDay, c.hillsColorNight, c.hillsAutoMode)
        if (variant != SceneSpace.SceneVariant.TOWER) return intArrayOf(hills)
        val out = ArrayList<Int>(3)
        out += hills
        for (m in arrayOf(c.mountainsFront, c.mountainsBack)) if (m.drawsAny) out += drawn(m.colorDay, m.colorNight, m.autoMode)
        return out.toIntArray()
    }

    /**
     * The smallest dE between either of the two colours a building drawn as [variant] wears in [c] and the
     * ground behind it, at one end of the day -- the number the gate is compared with. **A place among the
     * houses is the worse of its two groups**: any of the seven buildings can stand in it, so the
     * shops' colours and the public buildings' both stand against its ground.
     */
    fun worstDeltaE(c: SceneCustomization, variant: SceneSpace.SceneVariant, day: Boolean): Float {
        val pair = c.buildingColoursFor(variant)
        if (pair != null) return worstDeltaE(c, variant, day, intArrayOf(pair.colorDay1, pair.colorNight1, pair.colorDay2, pair.colorNight2))
        return when (variant) {
            SceneSpace.SceneVariant.RESTAURANT, SceneSpace.SceneVariant.SCHOOL, SceneSpace.SceneVariant.BAR ->
                minOf(worstDeltaE(c, StorefrontGroup.SHOPS, variant, day), worstDeltaE(c, StorefrontGroup.PUBLIC, variant, day))
            else -> Float.MAX_VALUE
        }
    }

    /**
     * The same for a group of the buildings among the houses standing in the place drawn as
     * [variant] -- the restaurant's, the school's or the bar's row of the size table.
     */
    fun worstDeltaE(c: SceneCustomization, group: StorefrontGroup, variant: SceneSpace.SceneVariant, day: Boolean): Float {
        val pair = c.groupColours(group)
        return worstDeltaE(c, variant, day, intArrayOf(pair.colorDay1, pair.colorNight1, pair.colorDay2, pair.colorNight2))
    }

    /** The same for a [pair] given as day 1, night 1, day 2, night 2, worn or not. */
    fun worstDeltaE(c: SceneCustomization, variant: SceneSpace.SceneVariant, day: Boolean, pair: IntArray): Float {
        val walls = if (day) intArrayOf(pair[0], pair[2]) else intArrayOf(pair[1], pair[3])
        val grounds = groundBehind(c, variant, day)
        var worst = Float.MAX_VALUE
        for (wall in walls) for (ground in grounds) worst = minOf(worst, deltaE(wall, ground))
        return worst
    }

    /**
     * How far [pair] (day 1, night 1, day 2, night 2) stands from [c]'s ground for [variant]: the
     * smaller of its day dE over [DAY_GATE] and its night dE over [NIGHT_GATE]. 1 or more clears both;
     * how a theme that is not built in chooses its starting colours (`withStartingBuildingColours`).
     */
    fun margin(c: SceneCustomization, variant: SceneSpace.SceneVariant, pair: IntArray): Float =
        minOf(worstDeltaE(c, variant, true, pair) / DAY_GATE, worstDeltaE(c, variant, false, pair) / NIGHT_GATE)

    /** Whether [variant]'s two colours in [c] clear both gates -- for a place among the houses, both groups' four. */
    fun passes(c: SceneCustomization, variant: SceneSpace.SceneVariant): Boolean =
        worstDeltaE(c, variant, day = true) >= DAY_GATE && worstDeltaE(c, variant, day = false) >= NIGHT_GATE

    /** Whether [group]'s two colours in [c] clear both gates in the place drawn as [variant]. */
    fun passes(c: SceneCustomization, group: StorefrontGroup, variant: SceneSpace.SceneVariant): Boolean =
        worstDeltaE(c, group, variant, day = true) >= DAY_GATE && worstDeltaE(c, group, variant, day = false) >= NIGHT_GATE
}
