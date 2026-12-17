package com.paperscrape.livewallpaper.engine

import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The village on the mountain at night ([DistantVillage]): **every house's windows warm**, the church's in four churches
 * in five, as its seed says. Drawn on the Canvas path, where each window is one shape; a window
 * lit is a shape in [DistantVillage.WARM_WINDOW] over its glass (at full night the light's alpha is 255, so the paint's colour
 * is the light itself).
 *
 * The expected count is worked out house by house: a house one window wide or two by its width, the church two windows or
 * none by its seed's coin. Over many villages, so the seeds whose coin would have left a house dark are among them: the
 * test says how many such houses it met. The light starts where its alpha leaves 0: no warm shape at all by day nor at a
 * night of 0.3, every one of them, faint, at 0.35.
 */
@RunWith(AndroidJUnit4::class)
class DistantVillageNightLightsTest {

    private class Recorder : SceneCanvas {
        var warm = 0
        /** Shapes in the warm light's colour at any alpha, a transparent one included. */
        var warmAnyAlpha = 0
        var shapes = 0
        override fun save() = Unit
        override fun restore() = Unit
        override fun translate(dx: Float, dy: Float) = Unit
        override fun scale(sx: Float, sy: Float) = Unit
        override fun rotate(degrees: Float) = Unit
        override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) = count(paint)
        override fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) = Unit
        override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) = Unit
        override fun drawOval(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) = Unit
        override fun drawWedge(cx: Float, cy: Float, radius: Float, startAngle: Float, sweepAngle: Float, paint: Paint) = Unit
        override fun drawShape(shape: SceneShape, paint: Paint) = count(paint)
        override fun drawVerticalGradientShape(shape: SceneShape, gradientTopY: Float, gradientBottomY: Float, topColor: Int, bottomColor: Int, alpha: Int) = Unit
        override fun drawVerticalGradientRect(left: Float, top: Float, right: Float, bottom: Float, topColor: Int, bottomColor: Int) = Unit
        override fun drawRadialGlow(cx: Float, cy: Float, radius: Float, color: Int, centerAlpha: Int) = Unit
        override fun drawSprite(resId: Int, source: SpriteSource, left: Float, top: Float, tintColor: Int, alpha: Int, additive: Boolean) = Unit
        override fun drawSpriteClipped(
            resId: Int, source: SpriteSource, left: Float, top: Float, tintColor: Int, alpha: Int, additive: Boolean,
            clipLeft: Float, clipTop: Float, clipRight: Float, clipBottom: Float,
        ) = Unit
        override fun drawDisc(resId: Int, source: SpriteSource, cx: Float, cy: Float, radius: Float, colour: Int, alpha: Int) = Unit

        private fun count(paint: Paint) {
            shapes++
            if (paint.color == DistantVillage.WARM_WINDOW) warm++
            if (paint.color and 0xFFFFFF == DistantVillage.WARM_WINDOW and 0xFFFFFF) warmAnyAlpha++
        }
    }

    private val unit = 14f
    private val px = 1f

    /** The warm windows [v] draws for [seed] at [night], laid out with [n] houses on a mountain 600 px wide. */
    private fun warmWindows(v: DistantVillage, sprites: SpriteBlitter, seed: Int, n: Int, night: Float): Recorder {
        v.layout(360f, 900f, 600f, 300f, seed, n, unit, px)
        val rec = Recorder()
        v.draw(
            rec, sprites, seed, unit, px, 0xFF6A7F96.toInt(), night, DistantVillage.NO_SNOW, false,
            DistantHousesConfig(visible = true, density = 1f), SceneCustomization.DEFAULT.houses,
        )
        return rec
    }

    @Test
    fun at_night_every_house_is_lit_and_the_church_four_times_in_five() {
        val sprites = SpriteBlitter(InstrumentationRegistry.getInstrumentation().targetContext)
        val v = DistantVillage()
        var housesTheCoinWouldDarken = 0
        var churches = 0
        var churchesLit = 0
        for (n in DistantVillage.FEWEST..DistantVillage.MOST) {
            for (seed in 0 until 400) {
                val rec = warmWindows(v, sprites, seed, n, 1f)
                val church = DistantVillage.churchOf(n)
                var expected = 0
                for (k in 0 until n) {
                    if (k == church) {
                        churches++
                        if (DistantVillage.hash(seed, k, 7) < 0.8f) { expected += 2; churchesLit++ }
                    } else {
                        expected += if (v.widthOf(k) > unit * 0.78f) 2 else 1
                        if (DistantVillage.hash(seed, k, 7) >= 0.8f) housesTheCoinWouldDarken++
                    }
                }
                assertEquals("village of $n houses, seed $seed: warm windows at night", expected, rec.warm)
                // By day, and up to the night of 0.3 where the light's alpha is still 0, no warm window is drawn at all.
                for (dusk in floatArrayOf(0f, 0.3f)) {
                    assertEquals("village of $n houses, seed $seed: warm shapes at $dusk", 0, warmWindows(v, sprites, seed, n, dusk).warmAnyAlpha)
                }
                // Just past 0.3 the same windows light, faintly: the light comes in where its alpha starts.
                val faint = warmWindows(v, sprites, seed, n, 0.35f)
                assertEquals("village of $n houses, seed $seed: warm shapes at 0.35", expected, faint.warmAnyAlpha)
            }
        }
        // Houses whose seed's coin, were it read for a house as it is for the church, would leave them dark are among the
        // villages counted: the test holds the houses to their rule where the church's would differ.
        assertTrue("houses the coin would darken: $housesTheCoinWouldDarken", housesTheCoinWouldDarken > 100)
        val share = churchesLit.toFloat() / churches
        assertTrue("churches lit: $churchesLit of $churches ($share)", share in 0.75f..0.85f && churchesLit < churches)
    }
}
