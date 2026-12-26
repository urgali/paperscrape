package com.paperscrape.livewallpaper.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * **What the wallpaper's lightning does, measured.**
 *
 * The golden harness can switch the strike timer off for the one scene that warms up through a
 * storm ([GoldenScene.pinLightning]); the wallpaper's own lightning keeps its frequency and its
 * look, rolled from the unseeded `Random` and off the scene clock.
 *
 * This runs the **wallpaper's configuration** — a storm with nothing pinned, which is what a phone
 * renders — for [DEFAULT_FRAMES] frames of scene clock, or as many as `-e lightningFrames` asks
 * for, and reports what the sky did:
 *
 *  - how many frames carried a flash, and therefore the strike interval in frames;
 *  - how much each flash lifted the frame's mean channel.
 *
 * Both numbers are properties of `updateLightning`/`drawLightningFlash` alone, so a run with
 * `-e lightningFrames` on two builds compares their lightning directly.
 *
 * **It is also a gate**: it fails if a storm rendered the way the wallpaper renders it produces no
 * strikes at all, which is the switch left off for everybody. The interval is `4 + U(0, 8)` s and
 * the first one `4 + U(0, 6)` s, so even the default below contains a strike whatever the `Random`
 * produces — it cannot flake in that direction.
 *
 * It asserts **nothing about the exact count**: the interval is random by design, and a count
 * pinned here would be lightning driven by the clock.
 */
@RunWith(AndroidJUnit4::class)
class LightningCadenceTest {

    private companion object {
        /**
         * 20 seconds of storm at [FLASH_FRAME_SECONDS] a frame, which holds at least one strike and
         * **cannot** hold none: the first comes within 10 s and the longest the roll defers one is
         * 12 s. A measurement of the cadence asks for more with `-e lightningFrames` (2 000 frames,
         * 500 s, are about sixty strikes).
         */
        const val DEFAULT_FRAMES = 80
    }

    @Test
    fun stormStrikesAtTheShippedCadence() {
        val frames = InstrumentationRegistry.getArguments()
            .getString("lightningFrames")?.toIntOrNull() ?: DEFAULT_FRAMES
        val bitmap = Bitmap.createBitmap(SceneGolden.WIDTH, SceneGolden.HEIGHT, Bitmap.Config.ARGB_8888)
        val target = CanvasSceneTarget()
        target.bind(Canvas(bitmap))
        val renderer = PaperRenderer(
            SceneGolden.WIDTH,
            SceneGolden.HEIGHT,
            InstrumentationRegistry.getInstrumentation().targetContext,
        )
        val scene = SharedGoldenScenes.thunderstorm()
        scene.configure(renderer)

        var clock = SceneTime(scene.sceneSeconds)
        val means = DoubleArray(frames)
        repeat(frames) { frame ->
            clock += FLASH_FRAME_SECONDS
            renderer.draw(target, scene.dayPhase, clock, FLASH_FRAME_SECONDS)
            means[frame] = meanChannelOf(bitmap)
        }
        target.unbind()
        bitmap.recycle()

        // A flash is a frame that sits well above both of its neighbours ([flashLift]).
        val strikes = mutableListOf<Int>()
        val lifts = mutableListOf<Double>()
        for (frame in 1 until frames - 1) {
            val lift = flashLift(means, frame)
            if (lift > FLASH_LIFT_THRESHOLD) {
                strikes += frame
                lifts += lift
            }
        }

        val intervals = strikes.zipWithNext { a, b -> b - a }
        android.util.Log.i(
            TAG,
            "frames=$frames delta=$FLASH_FRAME_SECONDS strikes=${strikes.size} " +
                "meanIntervalFrames=${"%.2f".format(intervals.average())} " +
                "minIntervalFrames=${intervals.minOrNull()} maxIntervalFrames=${intervals.maxOrNull()} " +
                "meanLift=${"%.2f".format(lifts.average())} " +
                "minLift=${"%.2f".format(lifts.minOrNull() ?: 0.0)} " +
                "maxLift=${"%.2f".format(lifts.maxOrNull() ?: 0.0)}",
        )
        android.util.Log.i(TAG, "strikeFrames=${strikes.joinToString(",")}")

        assertTrue(
            "a storm rendered the way the wallpaper renders it produced no lightning at all in " +
                "$frames frames. The interval is 4 + U(0, 8) s, so this is not bad luck: " +
                "something switched the strike timer off for the wallpaper.",
            strikes.isNotEmpty(),
        )
    }
}

/**
 * The scene time a frame of the two lightning tests advances by. The flash's veil is set to alpha 1 and decayed by three
 * times this in the call that draws it, so at a quarter of a second it is drawn on exactly one frame a strike.
 */
internal const val FLASH_FRAME_SECONDS = 0.25f

/**
 * The [flashLift] over which a frame carries a strike: half the lift a strike frame gives the mean channel (21.8 of 255
 * predicted, 21.9 measured), far above anything the scene itself moves the whole-frame mean by between two frames.
 */
internal const val FLASH_LIFT_THRESHOLD = 10.0

/**
 * How far frame [frame] of [means] sits above the mean of its two neighbours: the veil lives on one frame, so a strike is
 * a spike and never a step.
 */
internal fun flashLift(means: DoubleArray, frame: Int): Double = means[frame] - (means[frame - 1] + means[frame + 1]) / 2.0

/**
 * The frame's mean channel over a fixed subsample -- a full-screen veil needs no more.
 *
 * Shared with [LightningPinTest], with [FLASH_FRAME_SECONDS], [FLASH_LIFT_THRESHOLD] and [flashLift], so the two tests
 * that look for a flash look for the same thing.
 */
internal fun meanChannelOf(bitmap: Bitmap): Double {
    val row = IntArray(SceneGolden.WIDTH)
    var total = 0L
    var count = 0
    var y = 0
    while (y < SceneGolden.HEIGHT) {
        bitmap.getPixels(row, 0, SceneGolden.WIDTH, 0, y, SceneGolden.WIDTH, 1)
        var x = 0
        while (x < SceneGolden.WIDTH) {
            val pixel = row[x]
            total += ((pixel shr 16) and 0xFF) + ((pixel shr 8) and 0xFF) + (pixel and 0xFF)
            count += 3
            x += 4
        }
        y += 8
    }
    return total.toDouble() / count
}

private const val TAG = "LIGHTNINGCADENCE"
