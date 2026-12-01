package com.paperscrape.livewallpaper.engine

/**
 * Where a tree's parts sit, stated once for both the things that draw a tree.
 *
 * ### Why this exists
 *
 * `ThemePreviewScenes` builds its objects out of the same sprites, at the same offsets, as
 * `SceneObjectRenderer` — by hand where it has no constant to read. Its own doc says so: the
 * offsets *come from `SceneObjectRenderer`'s own draw functions -- read from its constants where it
 * has them, copied where it does not*. That duplication is deliberate and mostly harmless,
 * because the preview is a flat 320x240 data description with no perspective, no candidate system
 * and no scroll, and rendering it through the wallpaper's renderer would mean giving it all three.
 *
 * It is only harmless while the copies agree, and a copy drifts when the renderer's origin moves and
 * the preview's does not: a winter tree's snow cap drawn a few units off its crown on the card. So
 * the tree's offsets are named here and both callers read them, as the palm's are in
 * [PalmSpriteLayout]; the other shared sprites, whose literals agree on both sides, stay literals.
 *
 * ### The numbers
 *
 * Every offset is derived from the sprites' own content boxes, stated below beside each one. The
 * preview and the renderer read *these* numbers, so a redraw of the tree moves both or neither.
 */
internal object TreeSpriteLayout {

    /**
     * The trunk, blitted in the object's own space.
     *
     * Halloween's bare `tree_trunk` is 96x186 px = 32x62 u with content filling its canvas, and the leafy trees' trunk
     * is the same canvas, so the blit at (-16,-62) puts either foot on the ground line.
     */
    const val TRUNK_X = -16f
    const val TRUNK_Y = -62f

    /**
     * The lift `drawTree` applies (`canvas.translate(0f, -38f)`) before drawing the crown, so the
     * canopy and everything on it sway about the point where the leaves meet the trunk.
     *
     * The preview has no transform stack of its own, so it adds this into the offsets instead —
     * which is exactly the flattening that let the copies drift apart.
     */
    const val CANOPY_LIFT_Y = -38f

    /**
     * The oak's crown (decision 126), in the lifted space: `tree_canopy_oak`'s canvas is 303x234 px = 101x78 u from the
     * source's viewBox x 2, y 0. Blitted here and lifted by [CANOPY_LIFT_Y] its canvas spans object x -50..51 and
     * y -118..-40, the ink -48.3..51 by -114..-44.7 (`SpriteOccluderTable.TREE_CROWN`), over the trunk's limbs.
     *
     * The canvas top stays at -118, which is what keeps `SceneSpace.SceneVariant.TREE`'s declared 118 units true; the
     * tallest crown, the poplar's, reaches -116.3.
     */
    const val CANOPY_X = -50f
    const val CANOPY_Y = -80f

    /**
     * The oak's snow and the bare Halloween branches, both in the lifted space and both sharing the
     * oak's origin so they cannot slide against it.
     */
    const val SNOWCAP_X = CANOPY_X
    const val SNOWCAP_Y = CANOPY_Y
    const val DEAD_BRANCHES_X = CANOPY_X
    const val DEAD_BRANCHES_Y = CANOPY_Y

    /** The crown's offsets with the lift folded in, as the card's bare branches and the tests read them. */
    const val FLAT_CANOPY_X = CANOPY_X
    const val FLAT_CANOPY_Y = CANOPY_Y + CANOPY_LIFT_Y
    const val FLAT_SNOWCAP_X = SNOWCAP_X
    const val FLAT_SNOWCAP_Y = SNOWCAP_Y + CANOPY_LIFT_Y
    const val FLAT_DEAD_BRANCHES_X = DEAD_BRANCHES_X
    const val FLAT_DEAD_BRANCHES_Y = DEAD_BRANCHES_Y + CANOPY_LIFT_Y

    /**
     * The drop's and the poplar's crowns (decision 126): narrower canvases in the oak's frame, `tree_canopy_drop` from
     * svg x 18 and `tree_canopy_poplar` from 22 where the oak's starts at 2, so their blit origins are 16 and 20 units right
     * of [CANOPY_X]; all three hang from [CANOPY_Y], each crown's snow on its own crown's canvas.
     */
    const val DROP_X = CANOPY_X + 16f
    const val POPLAR_X = CANOPY_X + 20f
}

/**
 * Which of the three leafy trees a tree is, and how it is turned and shaded (decision 126): a pure function of its seed,
 * so a tree keeps its kind, side and tone for good. Oaks five in ten, drops three, poplars two; half of them mirrored; the
 * leaves up to 7 % lighter or darker. The firs and the palms are not dealt here.
 */
internal object TreeSpecies {
    const val OAK = 0
    const val POPLAR = 1
    const val DROP = 2

    fun of(seed: Float): Int {
        val f = frac(seed * 7.13f)
        return if (f > 0.8f) POPLAR else if (f > 0.5f) DROP else OAK
    }

    fun mirrored(seed: Float): Boolean = frac(seed * 3.71f + 0.2f) > 0.5f

    /** How much lighter (+) or darker (-) a tree's leaves are than its colour: -0.07 to 0.07. */
    fun shade(seed: Float): Float = (frac(seed * 5.37f + 0.4f) - 0.5f) * 0.14f

    /**
     * Each kind's crown measured off its drawing, in the tree's units over the ground (after the lift): its bottom edge,
     * where its leaves detach in autumn, and its half-width (the oak -114..-47 by 49, the poplar -116..-34 by 27, the drop
     * -112..-42 by 31).
     */
    val CROWN_BOTTOM_Y = floatArrayOf(-47f, -34f, -42f)
    val CROWN_HALF_WIDTH = floatArrayOf(49f, 27f, 31f)

    /** Where *Lights on the trees* hang in each kind's crown, in the lifted space: an ellipse's centre and radii. */
    val LIGHTS_CENTRE_Y = floatArrayOf(-41f, -36f, -40f)
    val LIGHTS_RADIUS_X = floatArrayOf(38f, 17f, 22f)
    val LIGHTS_RADIUS_Y = floatArrayOf(27f, 30f, 26f)

    /** How far each kind's crown sways, in degrees, and its ground shadow's half-width, in units. */
    val SWAY_DEGREES = floatArrayOf(4f, 2.5f, 4f)
    val SHADOW_HALF_WIDTH = floatArrayOf(26f, 18f, 26f)

    private fun frac(x: Float): Float = x - kotlin.math.floor(x)
}
