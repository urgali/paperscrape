package com.paperscrape.livewallpaper.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.paperscrape.livewallpaper.R
import com.paperscrape.livewallpaper.weather.LiveWeatherSnapshot
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * **A leaping dolphin is painted behind the crest and the boat that are nearer than it**.
 *
 * The frames are real ones: **Beach at its factory settings, in a thunderstorm, on the BV6600's own 720x1440 surface**,
 * every frame of the first [SECONDS] seconds of the scene at the loop's own 30 fps, which is what gives every crest
 * (decision 125) and every boat the place it has on screen. Wherever a dolphin is in the air with a crest or a sailboat in
 * front of it -- their waterlines lower on the screen, nearer, than its belly, by less than the 16.9 px that keys at
 * three different points would disagree by, and over the animal -- that crest or boat must be painted after the dolphin.
 * `LakeLanes.visibleWaterline` keys all three kinds where their drawings meet the water; keyed by three different points,
 * the dolphin would be painted last, across the crest and across the sail. The sweep must meet both cases at least once,
 * or it proves nothing: then the scene has moved, and [SECONDS] is to be lengthened.
 *
 * `LakeLanesTest` holds the arithmetic on the JVM; this holds the renderer to it, because the order is decided inside
 * `PaperRenderer`, which the JVM cannot run. It reads the real draw sequence through a recording `SceneCanvas` -- no
 * pixels.
 */
@RunWith(AndroidJUnit4::class)
class LakeWaterlineOrderTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun aLeapingDolphinGoesBehindTheNearerCrestAndTheNearerBoat() {
        val width = 720
        val height = 1440
        val renderer = PaperRenderer(width, height, context)
        renderer.theme = ThemeCatalog.byId("beach")
        renderer.sceneCustomization = defaultCustomizationFor("beach")
        renderer.liveWeatherOverride = LiveWeatherSnapshot(
            precipitationType = PrecipitationType.RAIN,
            precipitationIntensity = 1f,
            cloudCoverFraction = 1f,
            isThunderstorm = true,
            fetchedAtMillis = 0L,
        )
        renderer.homeScreenOffset = 0f
        renderer.swipeScrollEnabled = false
        renderer.scrollSpeed = 0f
        renderer.parallaxStrength = 1f
        renderer.lightningStrikesEnabled = false
        val dayPhase = SunPositionCalculator.compute(13f)

        val scale = SceneSpace.sceneScale(height.toFloat())
        val dolphinScale = SceneSpace.DOLPHIN_BASE_SCALE * scale
        val belly = -PaperRenderer.DOLPHIN_ORIGIN_Y_UNITS * dolphinScale
        val hullDrop = PaperRenderer.SAILBOAT_HULL_WATERLINE_UNITS * SceneSpace.SAILBOAT_BASE_SCALE * scale

        var crestsSeen = 0
        var boatsSeen = 0
        val frame = Recorder()
        for (step in 0..SECONDS * 30) {
            frame.blits.clear()
            renderer.draw(frame, dayPhase, SceneTime(step / 30.0), 0f)
            for ((dIndex, dolphin) in frame.blits.withIndex()) {
                if (dolphin.res != R.drawable.dolphin_body) continue
                val dolphinWaterline = dolphin.y + belly
                for ((index, blit) in frame.blits.withIndex()) {
                    // The crest in front of the dolphin: its foot on the water nearer than the dolphin's belly, by less
                    // than the 16.9 px keys at three different points disagree by, and over the animal.
                    if (blit.res == R.drawable.wave_crest_body && abs(blit.x - dolphin.x) < 60f &&
                        blit.y > dolphinWaterline && blit.y < dolphinWaterline + (hullDrop - belly)
                    ) {
                        crestsSeen++
                        assertTrue(
                            "at ${step / 30.0} s the crest's foot (${blit.y}) is nearer than the leaping dolphin's belly " +
                                "($dolphinWaterline), so the crest must be painted after the dolphin; it was painted at $index " +
                                "and the dolphin at $dIndex",
                            index > dIndex,
                        )
                    }
                    // And the boat whose sail it crosses: the hull meets the water below the dolphin's belly.
                    if (blit.res == R.drawable.sailboat_hull && abs(blit.x - dolphin.x) < 45f &&
                        blit.y + hullDrop > dolphinWaterline && blit.y < dolphin.y
                    ) {
                        boatsSeen++
                        assertTrue(
                            "at ${step / 30.0} s the boat's hull meets the water at ${blit.y + hullDrop}, nearer than the " +
                                "dolphin's belly ($dolphinWaterline), so the boat must be painted after the dolphin; it was " +
                                "painted at $index and the dolphin at $dIndex",
                            index > dIndex,
                        )
                    }
                }
            }
        }
        assertTrue("no crest stood in front of a leaping dolphin in $SECONDS s: the scene has moved, lengthen the sweep", crestsSeen > 0)
        assertTrue("no boat stood in front of a leaping dolphin in $SECONDS s: the scene has moved, lengthen the sweep", boatsSeen > 0)
    }

    private class Blit(val res: Int, val x: Float, val y: Float)

    /** Records each sprite with the point its local origin lands on; draws nothing. */
    private class Recorder : TransformRecorder() {
        val blits = mutableListOf<Blit>()
        override fun drawSprite(resId: Int, source: SpriteSource, left: Float, top: Float, tintColor: Int, alpha: Int, additive: Boolean) {
            blits += Blit(resId, m[4], m[5])
        }
    }

    private companion object {
        /** How much of Beach in a thunderstorm the sweep walks, at 30 fps. */
        const val SECONDS = 150
    }
}
