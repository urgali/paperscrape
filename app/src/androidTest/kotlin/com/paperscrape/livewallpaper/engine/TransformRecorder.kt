package com.paperscrape.livewallpaper.engine

import android.graphics.Matrix
import android.graphics.Paint

/**
 * A [SceneCanvas] that rasterises nothing: a recorder extends it, through [TransformRecorder] or [MatrixTransformRecorder],
 * and overrides only the drawing it records. A sprite cut to a box (a person walking out of a window) comes to [drawSprite]
 * as the blit it is.
 */
internal abstract class NothingDrawnCanvas : SceneCanvas {
    override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) = Unit
    override fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) = Unit
    override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) = Unit
    override fun drawDisc(resId: Int, source: SpriteSource, cx: Float, cy: Float, radius: Float, colour: Int, alpha: Int) = Unit
    override fun drawOval(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) = Unit
    override fun drawWedge(cx: Float, cy: Float, radius: Float, startAngle: Float, sweepAngle: Float, paint: Paint) = Unit
    override fun drawShape(shape: SceneShape, paint: Paint) = Unit
    override fun drawVerticalGradientShape(
        shape: SceneShape,
        gradientTopY: Float,
        gradientBottomY: Float,
        topColor: Int,
        bottomColor: Int,
        alpha: Int,
    ) = Unit
    override fun drawVerticalGradientRect(left: Float, top: Float, right: Float, bottom: Float, topColor: Int, bottomColor: Int) = Unit
    override fun drawRadialGlow(cx: Float, cy: Float, radius: Float, color: Int, centerAlpha: Int) = Unit
    override fun drawSprite(resId: Int, source: SpriteSource, left: Float, top: Float, tintColor: Int, alpha: Int, additive: Boolean) = Unit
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
    ) = drawSprite(resId, source, left, top, tintColor, alpha, additive)
}

/**
 * Keeps the transform the renderer builds, the way a backend does, as six floats [m]: `a, b, c, d, tx, ty`, a point (x, y)
 * of the canvas landing at (a x + c y + tx, b x + d y + ty) on the screen.
 */
internal abstract class TransformRecorder : NothingDrawnCanvas() {
    /** The transform in force: `a, b, c, d, tx, ty`. */
    protected var m = floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f)
        private set
    private val stack = ArrayDeque<FloatArray>()

    override fun save() { stack.addLast(m.copyOf()) }
    override fun restore() { m = stack.removeLast() }
    override fun translate(dx: Float, dy: Float) {
        m[4] += m[0] * dx + m[2] * dy
        m[5] += m[1] * dx + m[3] * dy
    }
    override fun scale(sx: Float, sy: Float) {
        m[0] *= sx; m[1] *= sx; m[2] *= sy; m[3] *= sy
    }
    override fun rotate(degrees: Float) {
        val r = Math.toRadians(degrees.toDouble())
        val cs = kotlin.math.cos(r).toFloat(); val sn = kotlin.math.sin(r).toFloat()
        val a = m[0] * cs + m[2] * sn; val b = m[1] * cs + m[3] * sn
        val c = -m[0] * sn + m[2] * cs; val d = -m[1] * sn + m[3] * cs
        m[0] = a; m[1] = b; m[2] = c; m[3] = d
    }
}

/**
 * Keeps the transform the renderer builds, the way a backend does, as an `android.graphics.Matrix` ([matrix]): for a recorder
 * that maps a box onto the screen or inverts the transform.
 */
internal abstract class MatrixTransformRecorder : NothingDrawnCanvas() {
    /** The transform in force. */
    protected var matrix = Matrix()
        private set
    private val stack = ArrayDeque<Matrix>()

    override fun save() { stack.addLast(Matrix(matrix)) }
    override fun restore() { matrix = stack.removeLast() }
    override fun translate(dx: Float, dy: Float) { matrix.preTranslate(dx, dy) }
    override fun scale(sx: Float, sy: Float) { matrix.preScale(sx, sy) }
    override fun rotate(degrees: Float) { matrix.preRotate(degrees) }
}
