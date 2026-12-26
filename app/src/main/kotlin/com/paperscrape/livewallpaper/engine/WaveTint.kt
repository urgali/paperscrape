package com.paperscrape.livewallpaper.engine

/**
 * Where a crest's two papers sit in luma, given the water under them (decision 125).
 *
 * A crest is two tintable masks laid over the mirror: a **body**, the low wavelet, and the **foam**, the cap on its crest.
 * Neither carries a colour of its own -- both are derived per frame from the surface they lie on, the way the lake's
 * waterline and the rain are, because the water is a mirror of the sky and any fixed pair of colours is wrong at some
 * hour of some theme.
 *
 * Everything here is pure arithmetic on luma so that `WaveContrastTest` can sweep it over every theme, every five minutes
 * of the clock and all three weathers that draw crests, and measure the same numbers the renderer draws.
 *
 * ### Paper lighter than the water
 *
 * The papers are always lighter than the water they lie on (decision 125): the body [LIGHTER_BODY_MIN_GAP] or the day's
 * or night's gap above the surface, whichever is more, the foam the foam's gap above the surface and never less than
 * [FOAM_OVER_BODY] above the body. A paper carried toward black on a light sea reads as a rock or a fin, not as a wave.
 *
 * ### Where there is no white left
 *
 * Where the foam would pass [WHITE_CEILING] -- the palest water, Tundra's ice at dawn -- the papers cannot both be lighter,
 * and they take the cheaper carry instead ([fallbackBodyLuma]): from a surface of luma `l`, reaching `l - gap` costs
 * `gap / l` of the way to black and reaching `l + gap` costs `gap / (255 - l)` of the way to white; and where even the foam
 * above the surface does not exist ([inverted]) the papers invert -- the foam goes dark and the body darker still -- which
 * keeps both gaps and their order.
 */
internal object WaveTint {

    /** The least a lighter body stands above the water, in luma. */
    const val LIGHTER_BODY_MIN_GAP = 30f

    /** The least the foam stands above the body, in luma. */
    const val FOAM_OVER_BODY = 22f

    /** The lightest a lighter foam goes; past it the papers take the cheaper carry ([fallbackBodyLuma]). */
    const val WHITE_CEILING = 250f

    /** Whether both papers fit lighter than a surface of luma [surfaceLuma]. */
    fun lighterFits(surfaceLuma: Float, bodyGap: Float, foamGap: Float): Boolean =
        lighterFoam(surfaceLuma, bodyGap, foamGap) <= WHITE_CEILING

    private fun lighterBody(surfaceLuma: Float, bodyGap: Float): Float = surfaceLuma + maxOf(bodyGap, LIGHTER_BODY_MIN_GAP)

    private fun lighterFoam(surfaceLuma: Float, bodyGap: Float, foamGap: Float): Float =
        maxOf(surfaceLuma + foamGap, lighterBody(surfaceLuma, bodyGap) + FOAM_OVER_BODY)

    fun bodyLuma(surfaceLuma: Float, bodyGap: Float, foamGap: Float): Float =
        if (lighterFits(surfaceLuma, bodyGap, foamGap)) lighterBody(surfaceLuma, bodyGap)
        else fallbackBodyLuma(surfaceLuma, bodyGap, foamGap)

    fun foamLuma(surfaceLuma: Float, bodyGap: Float, foamGap: Float): Float =
        if (lighterFits(surfaceLuma, bodyGap, foamGap)) lighterFoam(surfaceLuma, bodyGap, foamGap)
        else fallbackFoamLuma(surfaceLuma, bodyGap, foamGap)

    /** Whether the body's cheaper carry from a surface of luma [surfaceLuma] is toward black. */
    fun bodyTowardBlack(surfaceLuma: Float, bodyGap: Float): Boolean =
        bodyGap / surfaceLuma.coerceAtLeast(1f) <= bodyGap / (255f - surfaceLuma).coerceAtLeast(1f)

    /**
     * Whether the papers are inverted: the surface is so pale that foam [foamGap] above it does
     * not exist, so the foam goes dark and the body darker still (Tundra's ice-water at dawn).
     */
    fun inverted(surfaceLuma: Float, foamGap: Float): Boolean = surfaceLuma + foamGap > 255f

    /** The body where the lighter papers do not fit: the cheaper carry, inverted on the palest water. */
    fun fallbackBodyLuma(surfaceLuma: Float, bodyGap: Float, foamGap: Float): Float {
        if (inverted(surfaceLuma, foamGap)) return (surfaceLuma - foamGap - bodyGap).coerceAtLeast(0f)
        if (!bodyTowardBlack(surfaceLuma, bodyGap)) {
            val body = surfaceLuma + bodyGap
            // the foam has to fit above the body; if white runs out, the body goes dark instead
            if (body + foamGap <= 255f) return body
        }
        return (surfaceLuma - bodyGap).coerceAtLeast(0f)
    }

    /** The foam where the lighter papers do not fit: above the surface and the body, or inverted. */
    fun fallbackFoamLuma(surfaceLuma: Float, bodyGap: Float, foamGap: Float): Float {
        if (inverted(surfaceLuma, foamGap)) return surfaceLuma - foamGap
        val body = fallbackBodyLuma(surfaceLuma, bodyGap, foamGap)
        return kotlin.math.max(surfaceLuma + foamGap, body + foamGap).coerceAtMost(255f)
    }

    /**
     * The gap actually aimed for at [dayBlend], between the night target and the day one.
     *
     * **The derived gate is a floor, not a target, and this is where the two stop being the same
     * number.** `WaveContrastTest` derives the gate halfway between a measured floor (the luma the
     * mirror's own gradient already varies by under one wave) and a measured signal (the gaps of a
     * frame judged to read as a wave). Halfway is the least that can be told apart from the
     * gradient, not the level judged to read as a wave: by day, low sun, rain and storm the gate is
     * enough, and at night waves at the gate are discreet -- visible, but weaker than a moving sea
     * should be.
     *
     * So the night target is **the signal itself** -- the other end of the derivation, the gap
     * judged to read as a wave -- and the day target stays at the gate. Both ends are measured
     * numbers; this picks which end the renderer aims at when. The crossfade is [dayBlend], the same value the scene's
     * colours, the car count and the pedestrian count already cross-fade on, so the sea firms up
     * over the length of dusk instead of stepping between two frames.
     *
     * The floor still holds everywhere: the target is never below the gate at any [dayBlend],
     * because the gate is one end of the interpolation.
     */
    fun gapAt(dayBlend: Float, dayGap: Float, nightGap: Float): Float {
        val d = dayBlend.coerceIn(0f, 1f)
        return nightGap + (dayGap - nightGap) * d
    }

    /**
     * `colour` carried toward black or white until its luma reaches `target`, by [SceneColour.blendArgb], which is
     * `ColorUtils.blendARGB` cast for cast (`SceneColourBlendTest`).
     */
    fun carryTo(colour: Int, colourLuma: Float, target: Float): Int {
        if (target <= colourLuma) {
            val t = if (colourLuma <= 0f) 1f else ((colourLuma - target) / colourLuma).coerceIn(0f, 1f)
            return SceneColour.blendArgb(colour, 0xFF000000.toInt(), t)
        }
        val t = if (colourLuma >= 255f) 0f else ((target - colourLuma) / (255f - colourLuma)).coerceIn(0f, 1f)
        return SceneColour.blendArgb(colour, 0xFFFFFFFF.toInt(), t)
    }
}
