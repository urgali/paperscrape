package com.paperscrape.livewallpaper.engine

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation

/**
 * The `android.graphics.Canvas` backend: every [SceneCanvas] operation maps to the one Canvas call
 * that draws it.
 *
 * It stays in the project for two jobs the GPU backend cannot do:
 *
 *  - the settings screen's live preview draws onto a Compose `Canvas`, where there is no EGL surface
 *    and no GL context to draw into;
 *  - it is the fallback when GL is given up on -- EGL never initialised, or a working context
 *    failed past [GlLifecyclePolicy.MAX_CONTEXT_REBUILDS] rebuilds -- so a device that cannot give
 *    the wallpaper a GL context still gets a wallpaper rather than a black screen.
 *
 * The instance is reused across frames and re-pointed at each frame's canvas with [bind], so no
 * per-frame allocation is introduced by the indirection.
 */
class CanvasSceneTarget : SceneCanvas {

    private var canvas: Canvas? = null

    /** The gradients' paint, owned here because the gradient entry points carry their stops as arguments. */
    private val gradientPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /**
     * The gradients themselves, reused across calls and across frames.
     *
     * Owned per target rather than globally so it needs no synchronisation; see
     * [GradientShaderCache] for why the hit rate is what it is. Exposed rather than private so
     * `CanvasGradientAllocationTest` can read [GradientShaderCache.built] and check the claim
     * against what the real renderer asks for.
     */
    internal val gradientCache = GradientShaderCache()
    private val spritePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** [drawDisc]'s fill: built once, its colour and alpha rewritten for each disc. */
    private val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val wedgePath = Path()
    private val scratchRect = RectF()

    fun bind(canvas: Canvas) {
        this.canvas = canvas
    }

    fun unbind() {
        canvas = null
    }

    private fun require(): Canvas = canvas ?: error("CanvasSceneTarget used before bind()")

    override fun save() {
        require().save()
    }

    override fun restore() {
        require().restore()
    }

    override fun translate(dx: Float, dy: Float) {
        require().translate(dx, dy)
    }

    override fun scale(sx: Float, sy: Float) {
        require().scale(sx, sy)
    }

    override fun rotate(degrees: Float) {
        require().rotate(degrees)
    }

    override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {
        require().drawRect(left, top, right, bottom, paint)
    }

    override fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) {
        require().drawLine(startX, startY, stopX, stopY, paint)
    }

    override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) {
        require().drawCircle(cx, cy, radius, paint)
    }

    override fun drawOval(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {
        require().drawOval(left, top, right, bottom, paint)
    }

    override fun drawWedge(
        cx: Float,
        cy: Float,
        radius: Float,
        startAngle: Float,
        sweepAngle: Float,
        paint: Paint,
    ) {
        scratchRect.set(cx - radius, cy - radius, cx + radius, cy + radius)
        wedgePath.rewind() // rewind, not reset: keeps the native storage between wedges
        wedgePath.moveTo(cx, cy)
        wedgePath.arcTo(scratchRect, startAngle, sweepAngle, false)
        wedgePath.close()
        require().drawPath(wedgePath, paint)
    }

    override fun drawShape(shape: SceneShape, paint: Paint) {
        require().drawPath(shape.asPath(), paint)
    }

    override fun drawVerticalGradientShape(
        shape: SceneShape,
        gradientTopY: Float,
        gradientBottomY: Float,
        topColor: Int,
        bottomColor: Int,
        alpha: Int,
    ) {
        gradientPaint.shader = gradientCache.linear(gradientTopY, gradientBottomY, topColor, bottomColor)
        gradientPaint.setAlphaWithoutAllocating(alpha)
        require().drawPath(shape.asPath(), gradientPaint)
        gradientPaint.shader = null
        gradientPaint.setAlphaWithoutAllocating(255)
    }

    override fun drawVerticalGradientRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        topColor: Int,
        bottomColor: Int,
    ) {
        gradientPaint.shader = gradientCache.linear(top, bottom, topColor, bottomColor)
        require().drawRect(left, top, right, bottom, gradientPaint)
        gradientPaint.shader = null
    }

    override fun drawRadialGlow(cx: Float, cy: Float, radius: Float, color: Int, centerAlpha: Int) {
        gradientPaint.shader = gradientCache.radial(radius, color, centerAlpha)
        drawGlowDisc(cx, cy, radius)
        gradientPaint.shader = null
    }

    override fun drawFadingGlow(cx: Float, cy: Float, radius: Float, color: Int, centerAlpha: Int) {
        gradientPaint.shader = gradientCache.radial(radius, color, 255)
        gradientPaint.setAlphaWithoutAllocating(centerAlpha)
        drawGlowDisc(cx, cy, radius)
        gradientPaint.setAlphaWithoutAllocating(255)
        gradientPaint.shader = null
    }

    /** The glow's disc: its shader is centred on the origin and the canvas brings it to its place, so a glow that moves keeps it. */
    private fun drawGlowDisc(cx: Float, cy: Float, radius: Float) {
        require().withTranslation(cx, cy) { drawCircle(0f, 0f, radius, gradientPaint) }
    }

    /**
     * The circle itself, with an antialiased fill in [colour] at [alpha]: the pixels a `drawCircle` with such a paint
     * draws, the same circle a fill paint gives the snow, the point stars and the bulbs drawn as circles. The
     * GPU backend's quad is the lighter way for a batch; a Canvas has none, and keeps the exact circle.
     */
    override fun drawDisc(
        resId: Int,
        source: SpriteSource,
        cx: Float,
        cy: Float,
        radius: Float,
        colour: Int,
        alpha: Int,
    ) {
        discPaint.setColourWithAlpha(colour, alpha)
        require().drawCircle(cx, cy, radius, discPaint)
    }

    override fun drawSprite(
        resId: Int,
        source: SpriteSource,
        left: Float,
        top: Float,
        tintColor: Int,
        alpha: Int,
        additive: Boolean,
    ) {
        if (alpha <= 0) return
        // White is the MULTIPLY identity, so an untinted sprite skips the filter entirely rather
        // than paying for a no-op one.
        spritePaint.colorFilter = if (tintColor == WHITE) null else TintFilterCache.get(tintColor)
        spritePaint.setAlphaWithoutAllocating(alpha)
        // `PorterDuff.Mode.ADD` sums the alpha as well as the colour. Summing alpha would be wrong
        // over a transparent destination -- but **this scene has none**: the sky is painted opaque
        // under everything, so the destination alpha is already 1 and the sum saturates where it
        // stands. That is the same thing the GL backend does, where a contribution with zero alpha
        // under `GL_ONE, GL_ONE_MINUS_SRC_ALPHA` is simply added.
        if (additive) spritePaint.xfermode = ADD
        // Every frame, unavoidably: a Canvas blit needs the pixels themselves. This backend never
        // reports the sprite as uploaded, because it holds no durable copy to justify releasing it.
        require().drawBitmap(source.bitmapFor(resId), left, top, spritePaint)
        if (additive) spritePaint.xfermode = null
    }

    /**
     * The one blit, inside its box: the canvas's clip intersected with it for this `drawBitmap` alone
     * and put back after it (`withClip`, inline: a `save`, a `clipRect` and a `restoreToCount`, nothing
     * allocated). `clipRect` on a software canvas cuts at whole device pixels -- the GPU backend's cut is
     * multisampled -- and that sub-pixel difference at the cut edge is all that separates the two (see
     * [SceneCanvas.drawSpriteClipped]).
     */
    override fun drawSpriteClipped(
        resId: Int,
        source: SpriteSource,
        left: Float,
        top: Float,
        tintColor: Int,
        alpha: Int,
        additive: Boolean,
        clipLeft: Float,
        clipTop: Float,
        clipRight: Float,
        clipBottom: Float,
    ) {
        if (alpha <= 0 || clipLeft >= clipRight || clipTop >= clipBottom) return
        require().withClip(clipLeft, clipTop, clipRight, clipBottom) {
            drawSprite(resId, source, left, top, tintColor, alpha, additive)
        }
    }

    private companion object {
        const val WHITE = 0xFFFFFFFF.toInt()

        /** Allocated once, not per blit: this is the per-sprite path. */
        val ADD = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
}
