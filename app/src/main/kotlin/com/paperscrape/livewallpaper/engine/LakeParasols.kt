package com.paperscrape.livewallpaper.engine

/**
 * **The parasols on the lake's shore** (`DESIGN_NOTES.md` §12, decision 137): where they stand, who is under them and when,
 * worked out from the scene's time and the hills; [SceneObjectRenderer.drawLakeParasols] draws them, after the lake and
 * before the hills.
 *
 * **Where.** The lake has no near shore of its own: its water runs on under the hills, and wherever the water stands above
 * the crest the crest is the shore. A group of parasols stands at every hump of each stretch of the endless crest
 * ([EndlessHills.Humps], decisions 137 and 143), their feet on the crest's own line ([EndlessHills.crestYFraction] at each
 * parasol's x). Where the water does not reach [WATER_ABOVE_METRES] above the high point the group goes down the crest's
 * right-hand slope to the first spot where it does, down to the valley after it; a parasol of the group with no water behind
 * it is not drawn. Whether the lake has a shore at all ([shore]) is its height and the hills' variation against the lowest
 * point any stretch's crest can reach, the same for every stretch and theme. They scroll with the hills and stand at the
 * lake's own scale
 * ([SceneSpace.LAKE_PIXELS_PER_METRE], 12.6 px a metre on the BV6600): a person 22 px, a parasol 28 px.
 *
 * **What.** Striped beach parasols in the parasols' two colours; under each, fixed by its seed, a deckchair, or in four in
 * ten a towel ([towelSpot]); with somebody on it or nobody, and now and then a second person standing beside the deckchair.
 * Everybody in a swimsuit (`PeopleLayerTable.SWIM_SEAT`, `SWIM_LIE`, `SWIM_WALK`). The deckchairs and the towels stay when
 * nobody is there, by night and in the rain too.
 *
 * **Who.** Each parasol has its own clock ([visit]): somebody there 4 to 10 minutes, then nobody 2 to 5, who comes next dealt
 * again (40 / 40 / 10 / 10 % of the four families). They come up from behind the dune and go back down the same way, uncovered
 * a little at a time by the hills drawn after: nobody appears. Nobody by night, in the rain or the snow, or in winter clothes.
 *
 * Nothing here allocates: [visit] writes its answer into fields, read by the one render thread right after.
 */
object LakeParasols {
    const val CH_SIT = 551
    const val CH_EMPTY = 552
    const val CH_PHASE = 553
    const val CH_WHO = 554
    const val CH_TOWEL = 555
    const val CH_STAND = 556
    const val CH_SIDE = 557
    const val CH_SPOT = 558
    const val CH_FACE = 559

    /** How many parasols a group has at 100 %: five, along the crest from its middle ([SLOTS]). */
    const val MOST = 5

    /** Along the crest from a group's middle, metres, for the five parasols in the order an amount adds them. */
    val SLOTS = floatArrayOf(-2.2f, 2.4f, -6.4f, 6.6f, 0.2f)

    /** The towels' and the deckchairs' cloths. */
    val CLOTHS = intArrayOf(0xFFE4623E.toInt(), 0xFF4E9FB5.toInt(), 0xFFF7CE64.toInt(), 0xFF5FA85A.toInt(), 0xFFF4F1EA.toInt())

    /** The pole's white and the deckchair's wood. */
    const val POLE_COLOUR = 0xFFF4F1EA.toInt()
    const val WOOD_COLOUR = 0xFF8C6A42.toInt()

    /** How much water a spot of the crest needs above it to be a shore: a parasol's height and a little more. */
    const val WATER_ABOVE_METRES = 2.6f

    /** The share of the tiles in which a parasol has a towel instead of a deckchair. */
    const val TOWEL_SHARE = 0.4f

    /** The lake's band at full height, as a share of the screen: `PaperRenderer.updateLakeBandY` lays it out by this. */
    const val LAKE_BAND_MAX_HEIGHT_FRACTION = 0.16f

    /** A metre of the lake as a share of the screen's height, the same on every screen ([SceneSpace.sceneScale]). */
    const val METRE_FRACTION = SceneSpace.LAKE_PIXELS_PER_METRE / SceneSpace.REFERENCE_SCREEN_HEIGHT_PX

    /** Up from behind the dune: [WALK_ALONG_METRES] along the crest while the feet rise [WALK_RISE_METRES], in [WALK_SECONDS]. */
    const val WALK_SECONDS = 2.6
    const val WALK_ALONG_METRES = 2.5f
    const val WALK_RISE_METRES = 1.9f

    const val STAY_MIN_SECONDS = 240.0
    const val STAY_SPREAD_SECONDS = 360.0
    const val EMPTY_MIN_SECONDS = 120.0
    const val EMPTY_SPREAD_SECONDS = 180.0

    /** Of the times somebody is on a deckchair, the share with a second person standing beside it. */
    const val STANDING_SHARE = 0.35f

    /** Why *Show Parasols* has nothing to stand on, or that it has ([shore]). */
    enum class Shore { SHORE, NO_LAKE, TOO_LOW }

    /** The top of the lake's water, as a share of the screen's height, at the lake's [height] (`PaperRenderer.updateLakeBandY`). */
    fun lakeTopFraction(height: Float): Float =
        SceneSpace.GROUND_SOLID_TOP_Y_FRACTION - LAKE_BAND_MAX_HEIGHT_FRACTION * height.coerceIn(0f, 1f)

    /**
     * The lowest point any stretch's crest can reach, as a share of the screen's height, under [hillsVariation]: the endless
     * crest's known bound ([EndlessHills.VALLEY_WAVE_BOUND]), the same for every stretch and every theme.
     */
    fun valleyFraction(hillsVariation: Float): Float =
        SceneSpace.HILL_LAYER_TOP_FRACTION + SceneSpace.HILL_LAYER_HEIGHT_FRACTION *
            (SceneSpace.HILL_CREST_CENTRE_FRACTION + SceneSpace.HILL_CREST_MAX_AMPLITUDE_FRACTION * hillsVariation.coerceIn(0f, 1f) * EndlessHills.VALLEY_WAVE_BOUND)

    /**
     * Whether the lake has a shore for the parasols: off (or at 0 %), [Shore.NO_LAKE]; its water not [WATER_ABOVE_METRES] above
     * the lowest point any stretch's crest can reach ([valleyFraction]), [Shore.TOO_LOW] -- there it stands above no spot of any
     * crest; else [Shore.SHORE], where some stretches have shore and others may have none. The settings screen says it under
     * *Show Parasols*, the gallery card and the wallpaper draw none without it.
     */
    fun shore(lake: LakeConfig, hillsVariation: Float): Shore = when {
        !lake.drawsWater -> Shore.NO_LAKE
        lakeTopFraction(lake.height) > valleyFraction(hillsVariation) - WATER_ABOVE_METRES * METRE_FRACTION -> Shore.TOO_LOW
        else -> Shore.SHORE
    }

    /**
     * Where the group of the hump at [high] of street copy [h]'s crest stands (scene seed [seed]), as a tile fraction of that
     * copy, or NaN where it has no shore: the high point if the water's top [lakeTop] stands [WATER_ABOVE_METRES] above it, else
     * down the crest's right-hand slope, every half metre ([m] pixels a metre, [tileWidth] the copy's width in pixels), to the
     * first spot where it does, never past the valley after it. Pure arithmetic: nothing allocated.
     */
    fun groupX(seed: Int, h: Int, high: Float, lakeTop: Float, screenH: Float, tileWidth: Float, m: Float, hillsVariation: Float): Float {
        val water = WATER_ABOVE_METRES * m
        var lastY = Float.NaN
        var d = 0f
        while (d <= tileWidth * 0.5f) {
            val x = high + d / tileWidth
            val y = screenH * EndlessHills.crestYFraction(seed, h, x, hillsVariation) + 1f
            if (lakeTop <= y - water) return x
            if (y < lastY) return Float.NaN
            lastY = y
            d += 0.5f * m
        }
        return Float.NaN
    }

    /**
     * The number of the group at hump [hump] of street copy [h] (scene seed [seed]), which seeds its parasols' cloths, spots and
     * people (`number * 17 + k`): [GROUP_STRETCHES] consecutive stretches' groups all have numbers of their own, the scene's seed
     * choosing where the count starts.
     */
    fun groupNumber(seed: Int, h: Int, hump: Int): Int =
        Math.floorMod(h + (seed and (GROUP_STRETCHES - 1)), GROUP_STRETCHES) * EndlessHills.MAX_HUMPS + hump

    /** How many consecutive stretches' groups have numbers all their own ([groupNumber]). */
    const val GROUP_STRETCHES = 2048

    /** How many parasols a group has at the amount [density]: five at 100 %, none under 10 %. */
    fun count(density: Float): Int = (MOST * density.coerceIn(0f, 1f) + 0.5f).toInt().coerceIn(0, MOST)

    /** Whether the parasol [seed] has a towel under it, else a deckchair: fixed. */
    fun towelSpot(seed: Int): Boolean = CandidateNoise.value(seed, seed * 131 + 7, CH_SPOT) < TOWEL_SHARE

    /** Which way the parasol [seed]'s deckchair or towel faces, and whoever is on it: fixed. */
    fun spotFacesLeft(seed: Int): Boolean = CandidateNoise.value(seed, seed * 131 + 7, CH_FACE) < 0.5f

    /** Where the deckchair or the towel of the parasol [seed] is, in metres from its pole. */
    fun spotMetres(seed: Int): Float = if (towelSpot(seed)) 0.3f else if (spotFacesLeft(seed)) 0.9f else 0.6f

    /** The parasol [seed]'s cloth, of [CLOTHS]: fixed. */
    fun cloth(seed: Int): Int =
        CLOTHS[(CandidateNoise.value(seed, seed * 131 + 7, CH_TOWEL) * CLOTHS.size).toInt().coerceIn(0, CLOTHS.size - 1)]

    /**
     * One renderer's reader of who is under a parasol ([visit]) and its answer: each renderer keeps its own, since two engines
     * (the wallpaper and a preview) draw on two threads at once.
     */
    class Visitor {
        @JvmField var kind = 0
        @JvmField var address = 0

        /** Walking up ([WALK_SECONDS]) or down: how far along, 0 behind the dune to 1 at the spot; 1 while there. */
        @JvmField var along = 1f

        /** Walking: towards the screen's right. */
        @JvmField var goingRight = false

        /** Which side of the spot they come up from and go back to: -1 left, 1 right. */
        @JvmField var side = 1

        /** There, on a deckchair, with a second person standing beside it. */
        @JvmField var withFriend = false

        /**
         * Who is under the parasol [seed] at [t]: false for nobody; else the family [kind], the figure's [address], and whether
         * they are walking ([along] under 1, [goingRight], [side]) or there ([withFriend]). Their own clock: a stay of
         * [STAY_MIN_SECONDS] plus up to [STAY_SPREAD_SECONDS], a gap of [EMPTY_MIN_SECONDS] plus up to [EMPTY_SPREAD_SECONDS],
         * at a phase of the parasol's; the walk up is the stay's first [WALK_SECONDS], the walk down its last.
         */
        fun visit(t: Double, seed: Int): Boolean {
            val home = seed * 131 + 7
            val stay = STAY_MIN_SECONDS + STAY_SPREAD_SECONDS * CandidateNoise.value(seed, home, CH_SIT)
            val empty = EMPTY_MIN_SECONDS + EMPTY_SPREAD_SECONDS * CandidateNoise.value(seed, home, CH_EMPTY)
            val cycle = stay + empty
            val shifted = t + cycle * CandidateNoise.value(seed, home, CH_PHASE)
            val round = kotlin.math.floor(shifted / cycle).toInt()
            val u = shifted - round * cycle
            if (u >= stay) return false
            val who = CandidateNoise.value(seed, home * 7 + round, CH_WHO)
            kind = when {
                who < 0.4f -> 0
                who < 0.8f -> 1
                who < 0.9f -> 2
                else -> 3
            }
            address = home * 977 + round
            side = if (CandidateNoise.value(seed, address, CH_SIDE) < 0.5f) -1 else 1
            withFriend = !towelSpot(seed) && CandidateNoise.value(seed, address, CH_STAND) < STANDING_SHARE
            if (u < WALK_SECONDS) {
                along = (u / WALK_SECONDS).toFloat()
                goingRight = side < 0
            } else if (u > stay - WALK_SECONDS) {
                along = ((stay - u) / WALK_SECONDS).toFloat()
                goingRight = side > 0
            } else {
                along = 1f
            }
            return true
        }
    }
}
