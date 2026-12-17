package com.paperscrape.livewallpaper.engine

import android.graphics.Paint

/**
 * **The headlights' light**: a short cone of warm light from each moving vehicle's front lamp down to the road ahead,
 * drawn by the code (no drawing of its own) from [SceneObjectRenderer]'s lamps, in the vehicle's own frame -- its units,
 * its art facing left, so "ahead" is towards negative x, and the vehicle's `scale(dir, 1)` turns the cone with it. It
 * comes and goes with the lit lamps ([SceneObjectRenderer.litVehicleAlpha]): nothing by day, and nothing on a parked car,
 * whose lamps are drawn with a night glow of 0 (decision 124). No switch of its own: it is the lamps' light.
 *
 * Three flat papers of light, each shorter and brighter than the one under it, so the light fades towards the tip; each a
 * convex quad, which a fan on the GPU draws whole.
 */
internal class HeadlightCone {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = LIGHT }
    private val shape = SceneShape(8)

    /** The cone of the lamp whose 6 x 4 units' top-left is at ([lampX], [lampY]), at the lamps' [lit] alpha (0..255). */
    fun draw(canvas: SceneCanvas, lampX: Float, lampY: Float, lit: Int) {
        if (lit <= 0) return
        val front = lampX + 0.6f
        val top = lampY + 0.8f
        val bottom = lampY + 3.4f
        paper(canvas, front, top, bottom, 1.00f, lit * 30 / 255)
        paper(canvas, front, top, bottom, 0.66f, lit * 32 / 255)
        paper(canvas, front, top, bottom, 0.36f, lit * 40 / 255)
    }

    /** One paper of the cone, [k] of its length, at [alpha]: a convex quad from the lamp's face to the road. */
    private fun paper(canvas: SceneCanvas, front: Float, top: Float, bottom: Float, k: Float, alpha: Int) {
        paint.color = LIGHT
        paint.setAlphaWithoutAllocating(alpha)
        val tipX = front - LENGTH * k
        shape.reset()
        shape.moveTo(front, top)
        shape.lineTo(tipX, top + 2.5f * k)
        shape.lineTo(tipX, bottom + (GROUND_Y - bottom) * k)
        shape.lineTo(front, bottom)
        shape.close()
        canvas.drawShape(shape, paint)
    }

    companion object {
        /** The ground under a vehicle, in its units. */
        const val GROUND_Y = 37f

        /** How far ahead of the lamp the light reaches, in the vehicle's units: about a quarter of a car. */
        const val LENGTH = 24f

        /** The light's colour: a warm yellow-white, the lamps' amber gone pale (a paler one reads grey on the dark road). */
        const val LIGHT = 0xFFFFE6A0.toInt()
    }
}
