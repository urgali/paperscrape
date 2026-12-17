package com.paperscrape.livewallpaper.engine

/**
 * Which walkers have an umbrella up, and when that may change.
 *
 * ### The rule
 *
 * **It is raining, so every walker who can hold an umbrella is holding one.** No share, no draw, no
 * deal: [wantsUmbrella] is `raining && canHold`, and that is the whole of it.
 *
 * "Raining" is not decided here. It is decided in `PaperRenderer.updateWeatherPredicates`,
 * evaluated once at the top of the frame, which reads the live forecast when there is one and the
 * theme's own precipitation when there is not, and it arrives here through
 * `SceneObjectRenderer.rainingNow`. **Snow is not rain** there, so nothing is carried through snow.
 * `drawPrecipitation` derives the same condition from the same inputs on its own, so the two paths
 * agree -- but they are kept in step by hand, not by construction. Light rain, heavy rain and a
 * thunderstorm are all rain in `updateWeatherPredicates`.
 *
 * ### Why "everybody"
 *
 * In the rain, at a fixed weather or under Live Weather, every pedestrian who walks carries one, and a street that
 * reads as a uniform is accepted. There is no share of the walkers to deal or to roll: a share rolled per walker can
 * leave a whole street with *no* umbrella at all.
 *
 * ### The children
 *
 * Children carry too, and **what lets them is the artwork, not a rule**: the carry pose is what *raises the arm to the
 * handle*, and without it both of a child's arms hang at its sides. The pose is drawn for both child families
 * (`build_carry_sprites.child_walker`, the adults' P1 at a child's proportions), `CARRY` has four families, and
 * `SceneObjectRenderer` hangs the canopy from a grip, a crown and a canopy scale that are **per family** -- the
 * children's grips are 34.9 (boy) and 33.9 (girl) units up and their canopy is drawn at 70 %, so it is an umbrella
 * their size and not their father's. One grip point for every family, at (31.5, 24.5), would stand **59.5 units above
 * the feet**, higher than a whole child, whose head-top measures 53.7 to 58.0 against an adult's 82.0 to 83.3.
 * [canHold] reads `PeopleLayerTable.CARRY`'s own length, so a family drawn with a carry pose carries without a
 * line of this file changing.
 *
 * ### The trap the off-screen gate exists for
 *
 * "It is raining, so put the umbrellas up" cannot be read per frame: the predicate changes
 * the instant the weather does, and every pedestrian on the pavement would grow an umbrella between
 * two frames, in front of the viewer. The cars meet the same problem and answer it with
 * [CarSelection.offScreen]: **membership changes only while nothing of the thing is on screen.**
 *
 * [CarSelection.offScreen]'s own doc does not extend that answer to people, and says so out loud --
 * "a pedestrian materialising mid-pavement is forgiven; a car materialising in the middle of the
 * road is not" -- and it is right about a pedestrian appearing, which happens at the frame edge
 * anyway. It is not right about an object appearing *in the hand of a figure already walking*, and
 * that is what this is.
 *
 * So the same rule is taken over here, with the pedestrians' own geometry supplying "off screen".
 * The scene tiles every `tileWidth` -- twice the screen width -- so a walker has a stretch of
 * roughly one screen width per tile with no copy visible at all, and [nextCarrying] is allowed to
 * move only in it. The cost is the delay: a walker that is on screen when the rain starts finishes
 * its crossing bare-headed, which on the reference device is up to about 75 seconds. That is the
 * price of nothing appearing out of nothing, and it is the right way round.
 *
 * **The rule makes that stability easy to hold.** `wanted` is a function of the weather and of the walker's own
 * family and nothing else -- not a rank among the walkers present, which the People slider moving, or dusk swapping
 * the day population for the night one, would change with the weather perfectly constant -- so the **only** thing
 * that can move it is the weather changing, which is exactly the one case the gate is for.
 */
internal object PedestrianCarry {

    /** Which canopy colour a walker carries, from its own address on a channel of its own. */
    const val CH_UMBRELLA_COLOUR = 34

    /**
     * Whether this family has a carry pose to put an umbrella in, at all.
     *
     * **The whole of "who is bare-headed in the rain", in one predicate.** It is a fact about the
     * artwork -- `PeopleLayerTable.CARRY` is indexed by `kindIndex` -- and not a rule about who
     * deserves one, so it is written as the artwork's own limit.
     *
     * Reading it off [PeopleLayerTable.CARRY]'s own length rather than from a copy of the number is
     * what makes the artwork sufficient on its own: a family drawn with a carry pose is true here
     * without this being touched. **It is true of every walker the
     * shipped set draws today**, and it stays here rather than becoming `true` because the next
     * family drawn is the next family that needs a pose before it needs a rule.
     */
    fun canHold(kindIndex: Int): Boolean = kindIndex in PeopleLayerTable.CARRY.indices

    /**
     * Whether this walker would have an umbrella up right now, if it were free to change.
     *
     * [raining] is the renderer's rain predicate (`PaperRenderer.rainingNow`), which matches the
     * condition `drawPrecipitation` derives for itself -- so **snow is not rain** and nobody
     * carries anything through it. [canHold] is the artwork's limit and the only reason a walker
     * in the rain would not be carrying.
     */
    fun wantsUmbrella(raining: Boolean, canHold: Boolean): Boolean = raining && canHold

    /**
     * What a walker carries next frame, given what it carries now.
     *
     * The whole rule in one line: while any copy of it is on screen, nothing changes. [onScreen]
     * comes from the draw pass's own cull rather than from a second copy of the geometry, so the
     * moment this permits a change is exactly a moment nothing was drawn.
     */
    fun nextCarrying(current: Boolean, wanted: Boolean, onScreen: Boolean): Boolean =
        if (onScreen) current else wanted

    /**
     * The canopies, in the scene's own paint.
     *
     * Five colours: the scene's red, Santa's gift-ribbon yellow, the man's teal shirt and the
     * outline's near-black -- four the wallpaper already prints, so a street of umbrellas stays in
     * the palette the rest of the frame is drawn in -- and a leaf green of the canopies' own
     * (#6D8F4F, printed nowhere else).
     *
     * **They carry weight.** With every walker holding one, these five are the only thing between
     * the rule and a row of identical canopies.
     */
    val PALETTE = intArrayOf(
        0xFFE4623E.toInt(),
        0xFFF2C230.toInt(),
        0xFF4E9FB5.toInt(),
        0xFF2B2A33.toInt(),
        0xFF6D8F4F.toInt(),
    )

    /** The canopy colour for a walker, from [noise] in 0..1. */
    fun canopyColour(noise: Float): Int =
        PALETTE[(noise * PALETTE.size).toInt().coerceIn(0, PALETTE.size - 1)]
}
