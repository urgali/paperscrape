package com.paperscrape.livewallpaper.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A car count change never touches a car that is on screen.
 *
 * `CarSelectionTest` pins the pure half -- membership may only flip outside the drawn span of
 * the loop. This is the end-to-end half, on rendered pixels through the real renderer: dragging
 * the density down leaves the very next frame identical (nothing vanishes from the middle of the
 * road), the traffic then drains as cars finish their pass, and dragging it back up pops nothing
 * in -- the returning cars drive in from the edges.
 *
 * The scene is the traffic golden's own -- `sunset` at midday, warmed the [SharedGoldenScenes.TRAFFIC_WARM_UP_FRAMES]
 * that put four vehicles on the road -- with its trees, houses, parasols and buildings off ([VehiclePresence.carsOnly]):
 * the near row below the road (decisions 96 and 105) reaches over the road's lower edge and the near lane, and
 * [VehiclePresence] reads it as vehicles standing still. The cars are counted as the runs clear of what the same copy shows
 * over its road band with its cars off ([standing]).
 *
 * A frame whose pixels are read is drawn on the bitmap, every other on [SceneGolden.BlankTarget], which draws nothing and
 * leaves the renderer as the bitmap would: the scene is at [GoldenScene.day], whose sky is opaque over the whole frame, so a
 * read frame's pixels are its own.
 */
class CarCountOffScreenApplyTest {

    private class LiveScene {
        val bitmap: Bitmap = Bitmap.createBitmap(SceneGolden.WIDTH, SceneGolden.HEIGHT, Bitmap.Config.ARGB_8888)
        private val target = CanvasSceneTarget()
        val renderer = PaperRenderer(
            SceneGolden.WIDTH,
            SceneGolden.HEIGHT,
            InstrumentationRegistry.getInstrumentation().targetContext,
        )
        private val scene = VehiclePresence.carsOnly(SharedGoldenScenes.trafficDay())
        private var clock = SceneTime(scene.sceneSeconds)

        init {
            scene.configure(renderer)
            target.bind(Canvas(bitmap))
            repeat(scene.warmUpFrames - 1) { frame(1f / 30f, SceneGolden.BlankTarget) }
            frame(1f / 30f)
        }

        /** One frame [deltaSeconds] on: on the bitmap, or on [on]. */
        fun frame(deltaSeconds: Float, on: SceneCanvas = target) {
            clock += deltaSeconds
            renderer.draw(on, scene.dayPhase, clock, deltaSeconds)
        }

        /** [count] frames of a 30th of a second, none of them read: the last on the bitmap when [lastOnBitmap]. */
        fun advance(count: Int, lastOnBitmap: Boolean = false) {
            repeat(count) { frame(1f / 30f, if (lastOnBitmap && it == count - 1) target else SceneGolden.BlankTarget) }
        }

        /** [count] frames of a 30th of a second, every tenth on the bitmap and handed to [read]. */
        fun advanceReadingEveryTenth(count: Int, read: (Bitmap) -> Unit) {
            repeat(count) {
                if (it % 10 == 0) {
                    frame(1f / 30f)
                    read(bitmap)
                } else {
                    frame(1f / 30f, SceneGolden.BlankTarget)
                }
            }
        }

        fun snapshot(): Bitmap = bitmap.copy(Bitmap.Config.ARGB_8888, false)

        fun setCarDensity(density: Float) {
            renderer.sceneCustomization = renderer.sceneCustomization.let {
                it.copy(cars = it.cars.copy(density = density))
            }
        }
    }

    /** One full loop at the far lane's slower speed, in 30 fps frames, plus a little slack --
     * long enough for every retired car to finish its pass and leave the screen. The far speed
     * is the near one scaled by the two lanes' perspective ratio (see [SceneSpace.CAR_SPEED_FAR]);
     * a whole loop is 1.6 of progress. */
    private val drainFrames: Int = run {
        val farSpeed = SceneSpace.CAR_SPEED_FAR
        (SceneObjectCatalog.CAR_LOOP_SPAN / farSpeed * 30f * 1.2f).toInt()
    }

    /**
     * The road band's runs with no car on it: what stands over the band, not a vehicle. Both densities at 0 % with *Keep the
     * road* on, so the road is drawn, empty (decision 104); with the cars off and the switch off there would be no road.
     */
    private val standing: List<IntRange> by lazy {
        val bitmap = SceneGolden.render(
            GoldenScene(
                name = "traffic-day-no-cars",
                dayPhase = GoldenScene.day(),
                customise = { VehiclePresence.carsOnly(it).copy(cars = it.cars.copy(density = 0f), carsNightDensity = 0f, keepRoad = true) },
            ),
        )
        VehiclePresence.measure(bitmap).runs.also { bitmap.recycle() }
    }

    /** The runs of the road band in [bitmap] clear of everything [standing]: vehicles, and none that the near row puts there. */
    private fun vehicles(bitmap: android.graphics.Bitmap): List<IntRange> = VehiclePresence.measure(bitmap).runs.filter { run ->
        standing.none { it.first <= run.last && it.last >= run.first }
    }

    @Test
    fun loweringTheCountRemovesNoCarFromTheScreen() {
        val scene = LiveScene()
        val before = scene.snapshot()

        scene.setCarDensity(0f)
        scene.frame(0f) // the frame the slider commit lands on: same clock, new target
        val after = scene.snapshot()

        val fraction = SceneGolden.differingFraction(before, after)
        assertEquals(
            "the frame after a density change differs from the one before it -- a car was " +
                "added or removed on screen",
            0.0, fraction, 0.0,
        )
        before.recycle()
        after.recycle()
    }

    @Test
    fun theTrafficDrainsToNoCarAsPassesComplete() {
        val scene = LiveScene()
        scene.setCarDensity(0f)
        scene.advance(drainFrames)

        // Across one further full loop no frame read shows a car: at 0 % none drives (decision 104); the road stays, the
        // night's density above 0 (`SceneObjectRenderer.drawsRoad`).
        var maxRuns = 0
        scene.advanceReadingEveryTenth(drainFrames) { maxRuns = maxOf(maxRuns, vehicles(it).size) }
        assertEquals("a car on screen after draining to 0 %", 0, maxRuns)
    }

    @Test
    fun raisingTheCountPopsNoCarIntoTheRoad() {
        val scene = LiveScene()
        scene.setCarDensity(0f)
        scene.advance(drainFrames, lastOnBitmap = true)

        val before = scene.snapshot()
        scene.setCarDensity(1f)
        scene.frame(0f)
        val after = scene.snapshot()
        assertEquals(
            "raising the density changed the frame it landed on -- a car materialised on screen",
            0.0, SceneGolden.differingFraction(before, after), 0.0,
        )
        before.recycle()
        after.recycle()

        // And the traffic comes back: the golden scene shows four vehicles at full density.
        scene.advance(drainFrames)
        var maxRuns = 0
        scene.advanceReadingEveryTenth(drainFrames) { maxRuns = maxOf(maxRuns, vehicles(it).size) }
        assertTrue("the traffic did not return after raising the count (max $maxRuns vehicles)", maxRuns >= 3)
    }
}
