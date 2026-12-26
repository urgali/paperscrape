package com.paperscrape.livewallpaper.engine

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * That the traffic goldens actually contain traffic.
 *
 * ### Why a golden alone is not enough
 *
 * `SceneGoldenTest.trafficDay` compares `traffic-day.png` pixel by pixel, which pins the frame —
 * but it would pin an empty road just as happily. A comparison against a committed file cannot
 * tell you *what is in* the file.
 *
 * So this suite asserts the property the golden is supposed to have, independently of the golden:
 * [VehiclePresence] reads the finished frame and counts how much of the road band is not tarmac.
 * It shares no arithmetic with the renderer, so it cannot agree with a bug by inheriting it.
 *
 * ### What is checked
 *
 * The near row below the road (decision 96) reaches over the road's lower edge and into the near lane,
 * and [VehiclePresence] reads that as a vehicle standing still, so the vehicles are counted on a copy of
 * the traffic scenes with the trees, houses, places and parasols off ([VehiclePresence.carsOnly]) -- the
 * same warm-up, the same cars -- and against that copy with its cars off too. `traffic-day` and
 * `traffic-night` hold at least three vehicle runs and less than 85 % uniform tarmac, and `traffic-day`
 * both lanes occupied and neither with the cars off;
 * `day`, without a warm-up, holds no run its car-less copy does not. Every reading is logged under `TRAFFIC`.
 */
@RunWith(AndroidJUnit4::class)
class TrafficGoldenTest {

    private fun measure(scene: GoldenScene): VehiclePresence.Result {
        val bitmap = SceneGolden.render(scene)
        val result = VehiclePresence.measure(bitmap)
        bitmap.recycle()
        Log.i(TAG, "${scene.name}: $result")
        return result
    }

    /** [scene] with its cars turned off: no road is painted, and what covers the road band then is not a vehicle. */
    private fun withoutCars(scene: GoldenScene) = GoldenScene(
        name = "${scene.name}-no-cars",
        dayPhase = scene.dayPhase,
        sceneSeconds = scene.sceneSeconds,
        themeId = scene.themeId,
        weather = scene.weather,
        customise = { scene.customise(it).let { c -> c.copy(cars = c.cars.copy(visible = false)) } },
    )

    /**
     * The runs of [scene]'s road band clear of everything the same scene shows there with its cars off: the near row below
     * the road (decision 96) reaches over the road's lower edge here and there -- a tree's crown, a turret's roof -- and
     * [VehiclePresence] reads that as a vehicle standing still.
     */
    private fun vehicles(scene: GoldenScene, result: VehiclePresence.Result): List<IntRange> = clearOf(result, measure(withoutCars(scene)).runs)

    private fun clearOf(result: VehiclePresence.Result, standing: List<IntRange>): List<IntRange> =
        result.runs.filter { run -> standing.none { it.first <= run.last && it.last >= run.first } }

    // -- the vehicles are really there ------------------------------------------------------------

    /**
     * Both lanes, so a regression confined to one of them cannot hide; and neither reads occupied with the cars off, so
     * what fills them is a vehicle and not the near row reaching over the road.
     */
    @Test
    fun trafficDayHasVehiclesOnTheRoadOnBothLanes() {
        val scene = VehiclePresence.carsOnly(SharedGoldenScenes.trafficDay())
        val empty = SceneGolden.render(withoutCars(scene))
        val standing = VehiclePresence.measure(empty).runs
        val emptyLanes = VehiclePresence.occupiedLanes(empty)
        empty.recycle()
        val bitmap = SceneGolden.render(scene)
        val result = VehiclePresence.measure(bitmap)
        val lanes = VehiclePresence.occupiedLanes(bitmap)
        bitmap.recycle()
        Log.i(TAG, "traffic-day occupied lanes: $lanes, with its cars off: $emptyLanes")
        assertTrue("the far lane reads occupied with the cars off", !emptyLanes.first)
        assertTrue("the near lane reads occupied with the cars off", !emptyLanes.second)
        assertTrue("the far lane has no vehicle", lanes.first)
        assertTrue("the near lane has no vehicle", lanes.second)
        val vehicles = clearOf(result, standing)
        assertTrue(
            "expected several vehicles on the road, found ${vehicles.size} (${result.runs.size} runs)",
            vehicles.size >= 3,
        )
        assertTrue(
            "the road band is ${"%.1f".format(result.tarmacFraction * 100)}% uniform tarmac, " +
                "which is what an empty road looks like",
            result.tarmacFraction < 0.85,
        )
    }

    @Test
    fun trafficNightHasVehiclesOnTheRoad() {
        val scene = VehiclePresence.carsOnly(SharedGoldenScenes.trafficNight())
        val result = measure(scene)
        val vehicles = vehicles(scene, result)
        assertTrue("expected several vehicles, found ${vehicles.size} (${result.runs.size} runs)", vehicles.size >= 3)
        assertTrue(
            "the road band is ${"%.1f".format(result.tarmacFraction * 100)}% uniform tarmac, " +
                "which is what an empty road looks like",
            result.tarmacFraction < 0.85,
        )
    }

    /**
     * **The empty road of the other scenes.** The golden scenes without a warm-up have an empty
     * road, and that is not a criticism of them — it is why the traffic scenes are scenes of their
     * own rather than an existing one reused.
     */
    @Test
    fun theScenesWithoutWarmUpStillHaveAnEmptyRoad() {
        // Decisions 96 and 105: the near row's tree crowns below the road reach over its lower edge
        // here and there, so the road band of `day` is read against the same scene with no car on the road kept empty (both
        // densities at 0 %, *Keep the road* on, decision 104): the same tarmac under the same crowns, so what covers the band
        // in both is not a vehicle, and beyond it `day` adds nothing.
        val day = measure(SharedGoldenScenes.day())
        val noCars = measure(
            GoldenScene(
                name = "day-no-cars",
                dayPhase = GoldenScene.day(),
                customise = { it.copy(cars = it.cars.copy(density = 0f), carsNightDensity = 0f, keepRoad = true) },
            ),
        )
        assertEquals("day should have no vehicles at all", noCars.runs, day.runs)
        assertTrue(
            "an empty road is tarmac and its dashes: ${day.nonTarmacFraction} not tarmac, ${noCars.nonTarmacFraction} with the cars off",
            day.nonTarmacFraction < noCars.nonTarmacFraction + 0.05,
        )
    }

    private companion object {
        const val TAG = "TRAFFIC"
    }
}
