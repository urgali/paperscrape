package com.paperscrape.livewallpaper.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Measures how many `Shader` objects the `Canvas` backend needs, against how many gradients the
 * renderer asks it for.
 *
 * **Why this is a measurement and not an assertion about the cache.** [GradientRequestRecorder]
 * wraps the real backend and records the *full argument tuple* of every gradient entry point the
 * real [PaperRenderer] calls, over a run of animated frames, in the key [GradientShaderCache] files
 * it under. It would record exactly the same numbers with or without the cache present, because it
 * sits above it. That is what makes it evidence rather than a restatement: the gap between `total`
 * and `distinct` is a property of the renderer's call pattern, measured, and it is the size of the
 * waste a backend that built a `LinearGradient` or a `RadialGradient` on every call would have,
 * regardless of what the cache then does about it.
 *
 * The assertions say only that the same few gradients are asked for again and again across frames.
 *
 * **Why the frames animate.** `deltaSeconds` is a real 1/30 s and scene time advances, so objects
 * move between frames and the renderer does genuine per-frame work. What deliberately does *not*
 * move is the day phase: [SolarDaySchedule.sceneHour] quantises the clock to the minute,
 * so a running wallpaper holds one `DayPhase` for ~1800 consecutive frames at 30 fps. Fixing it
 * here reproduces the inside of one such minute, which is where the wallpaper spends all of its
 * time.
 */
@RunWith(AndroidJUnit4::class)
class CanvasGradientAllocationTest {

    /**
     * Records every gradient request, in the key [GradientShaderCache] files it under, and passes it
     * straight through to the real backend.
     *
     * Every other operation is the backend's own (`by delegate`), so the frame that gets drawn is the
     * frame the renderer would have drawn on its own. A fading glow is one radial gradient of its
     * colour at full alpha, its alpha put on the paint ([CanvasSceneTarget.drawFadingGlow]), and is
     * recorded so.
     */
    private class GradientRequestRecorder(private val delegate: CanvasSceneTarget) : SceneCanvas by delegate {

        val requests = ArrayList<String>()

        override fun drawVerticalGradientShape(
            shape: SceneShape,
            gradientTopY: Float,
            gradientBottomY: Float,
            topColor: Int,
            bottomColor: Int,
            alpha: Int,
        ) {
            requests += "linear:$gradientTopY:$gradientBottomY:$topColor:$bottomColor"
            delegate.drawVerticalGradientShape(
                shape, gradientTopY, gradientBottomY, topColor, bottomColor, alpha,
            )
        }

        override fun drawVerticalGradientRect(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            topColor: Int,
            bottomColor: Int,
        ) {
            requests += "linear:$top:$bottom:$topColor:$bottomColor"
            delegate.drawVerticalGradientRect(left, top, right, bottom, topColor, bottomColor)
        }

        override fun drawRadialGlow(cx: Float, cy: Float, radius: Float, color: Int, centerAlpha: Int) {
            requests += "radial:$radius:$color:$centerAlpha"
            delegate.drawRadialGlow(cx, cy, radius, color, centerAlpha)
        }

        override fun drawFadingGlow(cx: Float, cy: Float, radius: Float, color: Int, centerAlpha: Int) {
            requests += "radial:$radius:$color:255"
            delegate.drawFadingGlow(cx, cy, radius, color, centerAlpha)
        }
    }

    /** What [recordFrames] saw: every gradient asked for, in order, and how many `Shader`s the backend's cache built. */
    private class Recorded(val requests: List<String>, val built: Int)

    /**
     * Draws [frames] animated frames of [scene] through the real backend and returns what the
     * renderer asked for and what the backend built.
     */
    private fun recordFrames(scene: GoldenScene, frames: Int): Recorded {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val target = CanvasSceneTarget()
        target.bind(Canvas(bitmap))
        val recorder = GradientRequestRecorder(target)
        val renderer = PaperRenderer(
            WIDTH, HEIGHT, InstrumentationRegistry.getInstrumentation().targetContext,
        )
        scene.configure(renderer)
        // The wallpaper's normal state is scrolling. Deliberately on here: a moving scene is the
        // one that could plausibly need a new gradient every frame, and measuring it is what
        // shows that it does not.
        renderer.scrollSpeed = 0.15f
        var sceneSeconds = SceneTime(0.0)
        repeat(frames) {
            sceneSeconds += FRAME_DELTA
            renderer.draw(recorder, scene.dayPhase, sceneSeconds, FRAME_DELTA)
        }
        target.unbind()
        bitmap.recycle()
        return Recorded(recorder.requests, target.gradientCache.built)
    }

    /**
     * **The measurement.** Over 60 animated frames -- two seconds of wallpaper -- the renderer asks
     * for the same handful of gradients again and again.
     *
     * Bounded rather than pinned to an exact count: this test is about the *ratio* being large and
     * structural, and an equality would make it a tripwire for any scene change rather than evidence
     * about allocation. The measured figures are logged.
     */
    @Test
    fun gradientRequestsRepeatAcrossFrames() {
        val frames = 60
        val requests = recordFrames(SharedGoldenScenes.day(), frames).requests
        val distinct = requests.toSet()

        Log.i(
            TAG,
            "canvas gradients over $frames frames: " +
                "total=${requests.size} distinct=${distinct.size} " +
                "perFrame=${requests.size.toFloat() / frames}",
        )
        distinct.sorted().forEach { Log.i(TAG, "  distinct gradient: $it") }

        assertTrue("expected the renderer to ask for gradients at all", requests.size >= 3 * frames)
        assertTrue(
            "expected a small fixed set of gradients across a minute, got ${distinct.size}",
            distinct.size <= 6,
        )
        // The point of the whole test: almost every request is for something already built.
        assertTrue(
            "expected the vast majority of requests to be repeats",
            distinct.size * 20 < requests.size,
        )
    }

    /**
     * What the cache does with the pattern above: one instance per distinct gradient, handed back
     * on every repeat.
     *
     * Identity, not equality -- `LinearGradient` has no `equals`, and the claim being made is
     * specifically that no second object was constructed.
     */
    @Test
    fun cacheServesRepeatsFromOneInstance() {
        val cache = GradientShaderCache()
        val first = cache.linear(0f, 100f, 0xFF102030.toInt(), 0xFF405060.toInt())
        val again = cache.linear(0f, 100f, 0xFF102030.toInt(), 0xFF405060.toInt())
        assertSame("identical arguments must reuse the instance", first, again)

        val other = cache.linear(0f, 100f, 0xFF102030.toInt(), 0xFF405061.toInt())
        assertTrue("a different colour must not reuse the instance", first !== other)

        val glow = cache.radial(30f, 0xFFFFCC00.toInt(), 120)
        val glowAgain = cache.radial(30f, 0xFFFFCC00.toInt(), 120)
        assertSame("identical arguments must reuse the instance", glow, glowAgain)
        // "A radial is never served from the linear table" needs no assertion: `radial` returns a
        // RadialGradient and `linear` a LinearGradient, so the compiler already refuses the case.
    }

    /** The canvas moved under the paper draws what the paper's own shader moved by as much would: the same pixels at every shift of a tile. */
    @Test
    fun thePaperMovedByTheCanvasIsThePaperMovedInItsShader() {
        val w = 500
        val h = 260
        val scale = PaperGrain.TILE_SCALE.toFloat()
        fun frame(draw: (Canvas) -> Unit): IntArray {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(0xFF7FA0C0.toInt())
            draw(Canvas(bitmap))
            return IntArray(w * h).also { bitmap.getPixels(it, 0, w, 0, 0, w, h) }
        }
        val still = frame { it.drawRect(0f, 0f, w.toFloat(), h.toFloat(), PaperGrain.canvasPaint()) }
        for (shift in listOf(0f, -1f, -17f, -64.25f, -120.5f, -203.9f)) {
            val moved = frame { canvas ->
                canvas.translate(shift, 0f)
                canvas.drawRect(-shift, 0f, w - shift, h.toFloat(), PaperGrain.canvasPaint())
            }
            val inShader = frame { canvas ->
                val paint = PaperGrain.canvasPaint()
                paint.shader.setLocalMatrix(android.graphics.Matrix().apply { setScale(scale, scale); postTranslate(shift, 0f) })
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
            }
            assertEquals("pixels apart at $shift", 0, moved.indices.count { moved[it] != inShader[it] })
            if (shift != 0f) assertTrue("the paper did not move at $shift", moved.indices.count { moved[it] != still[it] } > w * h / 4)
        }
    }

    /** A glow that moves every frame -- the moon hopping while it laughs, the sun where the sky scrolls -- keeps its shader. */
    @Test
    fun aGlowThatMovesBuildsOneShader() {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val target = CanvasSceneTarget()
        target.bind(Canvas(bitmap))
        repeat(60) { target.drawRadialGlow(40f + it * 0.7f, 90f - it * 0.3f, 30f, 0xFFFFCC00.toInt(), 120) }
        assertEquals("shaders built for one glow in 60 places", 1, target.gradientCache.built)
        repeat(60) { target.drawFadingGlow(40f + it * 0.7f, 90f - it * 0.3f, 30f, 0xFFFFCC00.toInt(), 4 * it) }
        assertEquals("and for the same glow fading as it moves", 2, target.gradientCache.built)
        target.unbind()
        bitmap.recycle()
    }

    /** The glow drawn where it is asked for: the pixels of a gradient built around that very place, a level apart at most. */
    @Test
    fun aGlowIsDrawnAroundItsPlace() {
        val side = 160
        fun frame(draw: (Canvas) -> Unit): IntArray {
            val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(0xFF203050.toInt())
            draw(Canvas(bitmap))
            return IntArray(side * side).also { bitmap.getPixels(it, 0, side, 0, 0, side, side) }
        }
        val colour = 0xFFFFCC00.toInt()
        for ((cx, cy) in listOf(80f to 80f, 61.3f to 97.8f)) {
            val drawn = frame { canvas ->
                val target = CanvasSceneTarget()
                target.bind(canvas)
                target.drawRadialGlow(cx, cy, 50f, colour, 200)
                target.unbind()
            }
            val around = frame { canvas ->
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                paint.shader = android.graphics.RadialGradient(
                    cx, cy, 50f, (colour and 0xFFFFFF) or (200 shl 24), colour and 0xFFFFFF, android.graphics.Shader.TileMode.CLAMP,
                )
                canvas.drawCircle(cx, cy, 50f, paint)
            }
            var worst = 0
            for (i in drawn.indices) for (s in listOf(0, 8, 16)) worst = maxOf(worst, kotlin.math.abs((drawn[i] shr s and 0xFF) - (around[i] shr s and 0xFF)))
            assertTrue("at $cx,$cy: $worst levels apart", worst <= 1)
        }
    }

    /**
     * The cache under the real renderer: after the frames above, the number of objects it built is
     * the number of *distinct* gradients, not the number of requests -- which
     * [gradientRequestsRepeatAcrossFrames] holds to be a twentieth of them at most.
     */
    @Test
    fun rendererDrivesTheCacheToOneObjectPerDistinctGradient() {
        val recorded = recordFrames(SharedGoldenScenes.day(), 60)
        val distinct = recorded.requests.toSet().size
        Log.i(
            TAG,
            "with cache: requests=${recorded.requests.size} distinct=$distinct shadersBuilt=${recorded.built}",
        )
        assertEquals(
            "the cache must build exactly one Shader per distinct gradient",
            distinct,
            recorded.built,
        )
    }

    private companion object {
        const val WIDTH = SceneGolden.WIDTH
        const val HEIGHT = SceneGolden.HEIGHT

        /** One frame at the render loop's own 30 fps cadence. */
        const val FRAME_DELTA = 1f / 30f

        /** Logcat tag, so the measured figures survive the run. */
        const val TAG = "CanvasGradientAllocation"
    }
}
