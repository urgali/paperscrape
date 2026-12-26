package com.paperscrape.livewallpaper.engine

import android.content.ContextWrapper
import android.graphics.Paint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * **The parked cars end on a surface not yet sized** (decision 124). `PaperRenderer.drawHillLayers` writes the street's
 * ground as `tileWidth = screenWidth * 2` and the shift wrapped by that period: on a surface 0 wide the period is 0 and the
 * shift NaN (`x % 0`). `SceneObjectRenderer.drawParkedCars` walks each car's copies a tile at a time until one has passed
 * the right edge, which with a period of 0 or NaN no copy would ever pass; so it draws no parked car while the period is not
 * above 0, as `drawPeople` draws no walker. On a sized surface it draws both, the compact and the saloon.
 *
 * The renderer cannot be built on the JVM (its paints are set up in the constructor, and the framework's `Paint` is not
 * mocked here), so the test makes one without its constructor and gives it the five fields the parked cars read: the
 * street, the settings, the two cars' colours, the sprites and the fill paint, a paint whose colour setter does nothing.
 * Each walk runs on a thread of its own with a time limit: a walk that does not end fails the test instead of hanging it.
 */
class ParkedCarsUnsizedSurfaceTest {

    /** Does nothing to colours, so the cars' bumpers and shadows can be drawn on the JVM. */
    private class QuietPaint : Paint() {
        override fun setColor(color: Int) = Unit
    }

    /**
     * Counts the copies drawn: each parked car is one `save` at the top of the canvas's stack, and the first `scale` after it
     * tells which car: the compact is mirrored (a negative x scale), the saloon is not.
     */
    private class CountingCanvas : SceneCanvas {
        @Volatile var cars = 0
        @Volatile var compacts = 0
        @Volatile var saloons = 0
        private var depth = 0
        private var carScaleDue = false
        override fun save() { if (depth == 0) { cars++; carScaleDue = true }; depth++ }
        override fun restore() { depth-- }
        override fun translate(dx: Float, dy: Float) = Unit
        override fun scale(sx: Float, sy: Float) {
            if (!carScaleDue) return
            carScaleDue = false
            if (sx < 0f) compacts++ else saloons++
        }
        override fun rotate(degrees: Float) = Unit
        override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) = Unit
        override fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) = Unit
        override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) = Unit
        override fun drawOval(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) = Unit
        override fun drawWedge(cx: Float, cy: Float, radius: Float, startAngle: Float, sweepAngle: Float, paint: Paint) = Unit
        override fun drawShape(shape: SceneShape, paint: Paint) = Unit
        override fun drawVerticalGradientShape(shape: SceneShape, gradientTopY: Float, gradientBottomY: Float, topColor: Int, bottomColor: Int, alpha: Int) = Unit
        override fun drawVerticalGradientRect(left: Float, top: Float, right: Float, bottom: Float, topColor: Int, bottomColor: Int) = Unit
        override fun drawRadialGlow(cx: Float, cy: Float, radius: Float, color: Int, centerAlpha: Int) = Unit
        override fun drawSprite(resId: Int, source: SpriteSource, left: Float, top: Float, tintColor: Int, alpha: Int, additive: Boolean) = Unit
        override fun drawSpriteClipped(
            resId: Int, source: SpriteSource, left: Float, top: Float, tintColor: Int, alpha: Int, additive: Boolean,
            clipLeft: Float, clipTop: Float, clipRight: Float, clipBottom: Float,
        ) = Unit
        override fun drawDisc(resId: Int, source: SpriteSource, cx: Float, cy: Float, radius: Float, colour: Int, alpha: Int) = Unit
    }

    /** Autumn's street and settings, whose parked cars stand (`SceneChoicesRulesTest`). */
    private fun renderer(): SceneObjectRenderer {
        val layout = SceneObjectCatalog.layoutFor("autumn", ThemeCatalog.byId("autumn").accentColor)
        val customization = defaultCustomizationFor("autumn")
        assertTrue("autumn's parked cars stand", SceneObjectRenderer.parkedCarsDrawn(layout, customization))
        val unsafeField = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = unsafeField.get(null)
        val r = unsafe.javaClass.getMethod("allocateInstance", Class::class.java)
            .invoke(unsafe, SceneObjectRenderer::class.java) as SceneObjectRenderer
        // The two cars' colours as the renderer deals them: the street's second and third plain cars, else the one before.
        val plain = layout.cars.filter { it.type == CarType.PLAIN }
        val colours = Array(SceneObjectRenderer.PARKED_TILE_X.size) { plain.getOrNull(it + 1) ?: plain.getOrNull(it) }
        set(r, "layout", layout)
        set(r, "customization", customization)
        set(r, "parkedColourSpecs", colours)
        set(r, "sprites", SpriteBlitter(ContextWrapper(null)))
        set(r, "fillPaint", QuietPaint())
        return r
    }

    private fun set(r: SceneObjectRenderer, name: String, value: Any) {
        SceneObjectRenderer::class.java.getDeclaredField(name).apply { isAccessible = true }.set(r, value)
    }

    /**
     * `drawParkedCars` on [geom] and a screen [w] by [h], on a daemon thread given [LIMIT_MS]: the canvas that counted the
     * copies it drew, or a failure naming [what] when the walk has not ended by then.
     */
    private fun parkedCarsDrawn(what: String, geom: GroundGeometry, w: Float, h: Float): CountingCanvas {
        val r = renderer()
        val canvas = CountingCanvas()
        val draw = SceneObjectRenderer::class.java.getDeclaredMethod(
            "drawParkedCars", SceneCanvas::class.java, GroundGeometry::class.java,
            Float::class.javaPrimitiveType, Float::class.javaPrimitiveType, Float::class.javaPrimitiveType,
        ).apply { isAccessible = true }
        var thrown: Throwable? = null
        val walk = Thread {
            try {
                draw.invoke(r, canvas, geom, w, h, 1f)
            } catch (t: Throwable) {
                thrown = t
            }
        }
        walk.isDaemon = true
        walk.start()
        walk.join(LIMIT_MS)
        if (walk.isAlive) fail("$what: the parked cars' walk has not ended after $LIMIT_MS ms (${canvas.cars} copies drawn)")
        thrown?.let { throw AssertionError("$what: drawParkedCars threw", it) }
        return canvas
    }

    @Test
    fun `a frame on a surface 0 wide draws no parked car and ends`() {
        // What drawHillLayers writes on a surface 0 wide: the period 0 and the shift NaN, the screen 0 by 0.
        val unsized = GroundGeometry(shiftXWrapped = Float.NaN, tileWidth = 0f)
        assertEquals("no parked car on a surface 0 wide", 0, parkedCarsDrawn("surface 0 wide", unsized, 0f, 0f).cars)
    }

    @Test
    fun `the street with no period draws no parked car and ends`() {
        // PaperRenderer's ground before its first drawHillLayers, on a sized screen.
        val placeholder = GroundGeometry(shiftXWrapped = 0f, tileWidth = 0f)
        assertEquals("no parked car with no period", 0, parkedCarsDrawn("no period", placeholder, 720f, 1440f).cars)
    }

    @Test
    fun `a street whose period is NaN draws no parked car and ends`() {
        // A period that is not a number: `tileWidth <= 0f` lets it through, and its copies would never pass the right edge.
        val noNumber = GroundGeometry(shiftXWrapped = Float.NaN, tileWidth = Float.NaN)
        assertEquals("no parked car with a period NaN", 0, parkedCarsDrawn("period NaN", noNumber, 720f, 1440f).cars)
    }

    @Test
    fun `on a sized surface the two parked cars are drawn`() {
        val sized = GroundGeometry(shiftXWrapped = -300f, tileWidth = 1440f)
        val drawn = parkedCarsDrawn("sized surface", sized, 720f, 1440f)
        assertTrue("the compact drawn on a sized surface, a copy at least: ${drawn.compacts}", drawn.compacts >= 1)
        assertTrue("the saloon drawn on a sized surface, a copy at least: ${drawn.saloons}", drawn.saloons >= 1)
        assertEquals("every copy is the compact or the saloon", drawn.cars, drawn.compacts + drawn.saloons)
        assertFalse("a handful of copies, not a walk across the period: ${drawn.cars}", drawn.cars > 8)
    }

    private companion object {
        const val LIMIT_MS = 10_000L
    }
}
