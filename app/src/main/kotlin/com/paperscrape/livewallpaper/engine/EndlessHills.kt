package com.paperscrape.livewallpaper.engine

/**
 * **The endless hills** (decision 143). Each stretch `h` of the hills -- each copy of their two screens, numbered by the
 * scroll ([GroundGeometry.scrollTileBias]) -- has a phase of its own ([phaseOf]) of the three waves of the crest
 * ([SceneSpace.hillCrestWave]), from the scene's seed ([SceneState]) and `h`. Across a stretch the crest passes smoothly from
 * its phase's wave to the next stretch's ([waveAt]: a smooth step, `3f² - 2f³`, flat at both ends of the stretch), so where
 * two stretches meet the line is continuous and so is its slope; and the crest, a blend of two waves between -1 and 1,
 * never leaves its band (`0.13 +/- 0.09 x variation` of the hill layer). No stretch comes back alike: each has a new phase.
 *
 * The lowest point such a crest can reach is known in advance ([VALLEY_WAVE_BOUND]): it decides the lake parasols' switch
 * and its line (decisions 137 and 138), the same on every stretch.
 *
 * Built once, in the frame that first shows the stretch, and kept: its skyline ([buildPath], `PaperRenderer` keeps four),
 * its humps ([Humps]); the other frames read them, and none allocates.
 */
object EndlessHills {

    /** The phase of hill stretch [h]: 0 until 2π, from the scene's seed. */
    fun phaseOf(seed: Int, h: Int): Float =
        ((SceneSalt.stretchSalt(seed, SceneSalt.LAYER_HILLS, h) ushr 1) % 62832) / 10000f

    /** The crest's wave (-1..1) at [f] (0..1) across hill stretch [h]. */
    fun waveAt(seed: Int, h: Int, f: Float): Float {
        val s = f * f * (3f - 2f * f)
        val a = SceneSpace.hillCrestWave(f, phaseOf(seed, h))
        val b = SceneSpace.hillCrestWave(f, phaseOf(seed, h + 1))
        return a + (b - a) * s
    }

    /**
     * How far down the hill layer the crest stands at [f] across hill stretch [h], at [hillsVariation]: *Hills variation*
     * (0..1) scales the amplitude, flat at 0.
     */
    fun crestFraction(seed: Int, h: Int, f: Float, hillsVariation: Float): Float {
        val amp = SceneSpace.HILL_CREST_MAX_AMPLITUDE_FRACTION * hillsVariation.coerceIn(0f, 1f)
        return SceneSpace.HILL_CREST_CENTRE_FRACTION + amp * waveAt(seed, h, f)
    }

    /**
     * The crest's height on screen above a ground object of street copy [copy] at [tileFractionX], as a fraction of the screen's
     * height. An object stands a quarter of a stretch from the hill path's left edge (the path is built from half a screen
     * left of the copy's origin, and the two scroll on one shift), hence the `+ 0.25`; the hill stretch it falls in is worked
     * out here.
     */
    fun crestYFraction(seed: Int, copy: Int, tileFractionX: Float, hillsVariation: Float): Float {
        val p = tileFractionX + 0.25f
        val whole = kotlin.math.floor(p).toInt()
        return SceneSpace.HILL_LAYER_TOP_FRACTION +
            SceneSpace.HILL_LAYER_HEIGHT_FRACTION * crestFraction(seed, copy + whole, p - whole, hillsVariation)
    }

    /**
     * The depth a tower at [depthFraction] and [tileFractionX] of street copy [copy], of size variation [scale], is *drawn* at.
     * A tower whose foot stands within [SceneSpace.TOWER_CREST_CLEARANCE_FRACTION] of the crest above it reads as set on the
     * crest, so it is drawn just far enough forward to clear it, never past [SceneSpace.TOWER_PLANTED_MAX_DEPTH]; every other
     * tower is drawn where it stands, never farther than [SceneSpace.towerDrawnMinDepth] of its size (the 2 px of its
     * decorations). Only the foot and, through the projection, the size move: the density threshold, the colour coin, the deal
     * and the height coin read the stored depth. *Hills variation* moves the crest and these towers with it.
     */
    fun towerDrawnDepth(seed: Int, copy: Int, depthFraction: Float, tileFractionX: Float, hillsVariation: Float, scale: Float): Float {
        if (depthFraction >= SceneSpace.BUILDING_TOWER_MAX_DEPTH) return depthFraction
        val crest = crestYFraction(seed, copy, tileFractionX, hillsVariation)
        val wanted = (crest + SceneSpace.TOWER_CREST_CLEARANCE_FRACTION - SceneSpace.OBJECT_BAND_TOP_Y_FRACTION) /
            (SceneSpace.OBJECT_BAND_BOTTOM_Y_FRACTION - SceneSpace.OBJECT_BAND_TOP_Y_FRACTION)
        return maxOf(depthFraction, SceneSpace.towerDrawnMinDepth(scale), minOf(wanted, SceneSpace.TOWER_PLANTED_MAX_DEPTH))
    }

    /**
     * The highest the crest's wave can be -- the lowest point on the screen -- for a phase of [phaseOf] (0 until 2π): 0.78597,
     * read at 8 192 points x 6 284 phases, a ten-thousandth added. A crest that blends two such phases never goes past it
     * (`EndlessShoreTest` holds the number).
     */
    const val VALLEY_WAVE_BOUND: Float = 0.7861f

    /**
     * Builds hill stretch [h]'s skyline: two screens wide from half a screen left of the stretch's origin, 128 samples of
     * the endless crest, [seam] of overlap at each end.
     */
    fun buildPath(path: SceneShape, seed: Int, h: Int, screenWidth: Float, top: Float, height: Float, bottom: Float, hillsVariation: Float, seam: Float) {
        path.reset()
        val width = screenWidth * 2f
        val startX = -screenWidth * 0.5f
        path.moveTo(startX - seam, bottom)
        path.lineTo(startX - seam, top + height * crestFraction(seed, h, 0f, hillsVariation))
        val samples = 128
        var lastY = top + height
        for (i in 0..samples) {
            val f = i / samples.toFloat()
            val y = top + height * crestFraction(seed, h, f, hillsVariation)
            path.lineTo(startX + f * width, y)
            lastY = y
        }
        path.lineTo(startX + width + seam, lastY)
        path.lineTo(startX + width + seam, bottom)
        path.close()
    }

    /** At most this many humps a stretch ([Humps]). */
    const val MAX_HUMPS = 8

    /**
     * The humps of a few hill stretches, kept by stretch: where each hump stands as a ground object's tile fraction of the
     * street copy the stretch begins in (the crest's `+ 0.25` undone, [crestYFraction]), how many. Plain arrays, filled when a
     * stretch is first asked for, on the drawing thread: 512 samples of the wave, nothing allocated.
     */
    class Humps {
        private val slots = 6
        private val stretch = IntArray(slots) { Int.MIN_VALUE }
        private val seedOf = IntArray(slots)
        private val x = FloatArray(slots * MAX_HUMPS)
        private val count = IntArray(slots)
        private var next = 0

        /** The slot holding stretch [h]'s humps, filled now if it was not. */
        fun slotOf(seed: Int, h: Int): Int {
            for (s in 0 until slots) if (stretch[s] == h && seedOf[s] == seed) return s
            val s = next
            next = (next + 1) % slots
            stretch[s] = h
            seedOf[s] = seed
            var n = 0
            val samples = 512
            var prev = waveAt(seed, h - 1, (samples - 1) / samples.toFloat())
            var cur = waveAt(seed, h, 0f)
            for (i in 0 until samples) {
                val following = if (i + 1 < samples) waveAt(seed, h, (i + 1) / samples.toFloat()) else waveAt(seed, h + 1, 0f)
                if (cur < prev && cur <= following && n < MAX_HUMPS) {
                    x[s * MAX_HUMPS + n] = i / samples.toFloat() - 0.25f
                    n++
                }
                prev = cur
                cur = following
            }
            count[s] = n
            return s
        }

        fun count(slot: Int): Int = count[slot]
        fun x(slot: Int, i: Int): Float = x[slot * MAX_HUMPS + i]
    }
}
