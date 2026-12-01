package com.paperscrape.livewallpaper.engine

/**
 * A round mountain of paper (decision 127), drawn the same by the wallpaper ([PaperRenderer]) and the gallery card:
 * a parabolic arch, the curve and size the village reads ([DistantHouses.surfaceY]), in two flat tones -- the whole arch a
 * paper lighter than the layer's colour ([LIT_SHARE] toward white), the face right of a gently bowed fold from the peak
 * to the base in the layer's own colour, the lit face on the left, the light's side, as the sun, the moon and the cloud --
 * over the paper's shadow, the same arch [SHADOW_SHARE] toward black moved right and down, as the sun and the moon have
 * theirs. Three convex papers in flat colours, each a fan from its first point on the GPU (the arch and its shadow from
 * the left foot, the face from the fold's foot, which sees the whole of it) and a path on the Canvas: no gradient asked for,
 * nothing allocated, [paint] the caller's scratch.
 */
object PaperMountain {
    const val LIT_SHARE = 0.11f
    const val SHADOW_SHARE = 0.22f
    const val FOLD_AT = -0.38f
    const val FOLD_BOW = 0.08f
    const val FOLD_STEPS = 12
    const val ARCH_STEPS = 32

    /** The fold's bow at each of its steps, `sin(pi * k / FOLD_STEPS)`: the same floats the drawing would work out each frame. */
    internal val FOLD_SINES = FloatArray(FOLD_STEPS + 1) { k -> kotlin.math.sin(Math.PI.toFloat() * (k / FOLD_STEPS.toFloat())) }

    /**
     * Draws the mountain at [cx] on [baseY], [width] wide and [height] tall, in [colour], its shadow [shadowOffset] off,
     * with [paint] (a fill; its colour is set here).
     */
    fun draw(canvas: SceneCanvas, shape: SceneShape, paint: android.graphics.Paint, cx: Float, baseY: Float, width: Float, height: Float, colour: Int, shadowOffset: Float) {
        val half = width / 2f
        arch(shape, cx + shadowOffset, baseY + shadowOffset * 0.6f, half, height)
        val shadow = SceneColour.blendArgb(colour, 0xFF000000.toInt(), SHADOW_SHARE)
        paint.color = shadow
        canvas.drawShape(shape, paint)
        arch(shape, cx, baseY, half, height)
        val lit = SceneColour.blendArgb(colour, 0xFFFFFFFF.toInt(), LIT_SHARE)
        paint.color = lit
        canvas.drawShape(shape, paint)
        // The shaded face: from the fold's foot up the bowed fold to the peak, then down the arch's right half.
        shape.reset()
        shape.moveTo(cx + FOLD_AT * half, baseY)
        for (k in 1..FOLD_STEPS) {
            val t = k / FOLD_STEPS.toFloat()
            val x = cx + half * (FOLD_AT * (1f - t)) - half * FOLD_BOW * FOLD_SINES[k]
            val u = (x - cx) / half
            shape.lineTo(x, maxOf(baseY - height * t, baseY - height * (1f - u * u)))
        }
        for (k in 1..ARCH_STEPS / 2) {
            val u = k / (ARCH_STEPS / 2f)
            shape.lineTo(cx + u * half, baseY - height * (1f - u * u))
        }
        shape.close()
        paint.color = colour
        canvas.drawShape(shape, paint)
    }

    /** The arch as a height field over [baseY] into [shape], [ARCH_STEPS] across. */
    fun arch(shape: SceneShape, cx: Float, baseY: Float, half: Float, height: Float) {
        shape.reset()
        shape.moveTo(cx - half, baseY)
        for (k in 1 until ARCH_STEPS) {
            val u = -1f + 2f * k / ARCH_STEPS
            shape.lineTo(cx + u * half, baseY - height * (1f - u * u))
        }
        shape.lineTo(cx + half, baseY)
        shape.close()
    }
}
