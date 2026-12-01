package com.paperscrape.livewallpaper.engine

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The depth hierarchy, measured on the pixels a device actually paints.
 *
 * ### Why this exists rather than a golden
 *
 * A golden compares, it does not measure. The whole people population resizing by 8.6% changes
 * about 250 pixels of a 360x800 frame, which any whole-frame tolerance above that would pass; at
 * the tolerance of zero (`SceneGolden.MAX_DIFFERING_FRACTION`) a golden fails, and still does not
 * say which figure is the wrong size. What is needed here is a measurement, not a comparison:
 * render the scene, find each figure, and check its height against what [SceneSpace] says it
 * should be.
 *
 * ### How the figures are isolated
 *
 * By **density**, never by visibility: `drawRoad` returns early when the Cars category is switched
 * off, so a `visible = false` baseline would take the tarmac away with the traffic and the
 * difference between two frames would be the road. Rendering the same scene at density 0 and at
 * density 1 and differencing gives the pixels that category paints, minus one car:
 * the bottom of the density range keeps a single car (see `CarSelection`), and by the nesting
 * property it is also in the full-density set at the identical phase, so it cancels out of the
 * diff. What is measured is therefore the other nine slots' traffic, which still puts vehicles
 * on both lanes of this frame — the assertions below check that rather than assume it.
 */
class VehicleScalePixelTest {

    private fun scene(carsDensity: Float, peopleDensity: Float) = GoldenScene(
        name = "vehicle-scale",
        dayPhase = GoldenScene.day(),
        warmUpFrames = SharedGoldenScenes.TRAFFIC_WARM_UP_FRAMES,
        customise = {
            it.copy(
                cars = it.cars.copy(visible = true, density = carsDensity),
                people = it.people.copy(visible = true, density = peopleDensity),
                peopleNightDensity = peopleDensity,
            )
        },
    )

    /** Columns where two frames disagree, as `x -> (topRow, bottomRow)`. */
    private fun columnExtents(a: Bitmap, b: Bitmap): Map<Int, Pair<Int, Int>> {
        val out = HashMap<Int, Pair<Int, Int>>()
        for (x in 0 until SceneGolden.WIDTH) {
            var top = -1
            var bottom = -1
            for (y in 0 until SceneGolden.HEIGHT) {
                val with = a.getPixel(x, y)
                val without = b.getPixel(x, y)
                if (with == without) continue
                // A vehicle's own extent, not its shadow's. See [SceneGolden.isGroundShadowOnly].
                if (SceneGolden.isGroundShadowOnly(without, with)) continue
                if (top < 0) top = y
                bottom = y
            }
            if (top >= 0) out[x] = top to bottom
        }
        return out
    }

    /** Contiguous column runs, each one object, as `(firstX, lastX, top, bottom)`. */
    private fun objects(extents: Map<Int, Pair<Int, Int>>): List<IntArray> {
        val xs = extents.keys.sorted()
        if (xs.isEmpty()) return emptyList()
        val runs = ArrayList<MutableList<Int>>()
        var current = mutableListOf(xs.first())
        for ((a, b) in xs.zipWithNext()) {
            if (b - a <= 1) current.add(b) else { runs.add(current); current = mutableListOf(b) }
        }
        runs.add(current)
        return runs.map { run ->
            intArrayOf(
                run.first(), run.last(),
                run.minOf { extents.getValue(it).first },
                run.maxOf { extents.getValue(it).second },
            )
        }
    }

    private val empty by lazy { SceneGolden.render(scene(0f, 0f)) }

    /**
     * The tallest **car** the road can put on a lane, in local units: a body plus whatever it
     * carries on its roof. Derived so that adding a body or a roof accessory moves it.
     *
     * **It is not the tallest vehicle.** The fire engine
     * is 2.9 m against a car's 1.69, it is not a [CarShell] at all -- `CarShell.forCar` returns
     * `SALOON` for it only so the function is total, and it draws from its own body at its own
     * [SceneSpace.FIRE_TRUCK_BASE_SCALE] -- so nothing in this expression can reach it. See
     * [fireEngineHeight].
     */
    private val TALLEST_CAR_UNITS: Float = maxOf(
        CarShell.COMPACT.unitsTall + SceneObjectRenderer.TAXI_SIGN_HEIGHT_UNITS,
        CarShell.SALOON.unitsTall + SceneObjectRenderer.POLICE_LIGHTBAR_HEIGHT_UNITS,
        CarShell.ESTATE.unitsTall,
    )

    /**
     * The drawn height of the fire engine on [lane], in this frame's pixels.
     *
     * Its own sprite units through its own base scale, because it shares neither with the cars:
     * `FIRE_TRUCK_SPRITE_UNITS_TALL` is 68 against the car's 56, and `FIRE_TRUCK_METRES_TALL` is
     * 2.9 against 1.69. On the far lane that is **40.8 px** where the car fleet spans 23.8..26.7,
     * so the two do not overlap and a blob's height alone says which it is.
     */
    private fun fireEngineHeight(lane: Float): Float =
        predicted(SceneSpace.FIRE_TRUCK_SPRITE_UNITS_TALL, SceneSpace.FIRE_TRUCK_BASE_SCALE, lane)

    /** Whether a blob of this height on [lane] is the fire engine rather than a car. */
    private fun isFireEngine(height: Float, lane: Float): Boolean =
        kotlin.math.abs(height - fireEngineHeight(lane)) <= 1.5f

    /** The bus's drawn height on [lane] (decision 123: 61 units in the cars' frame, the near lane's first slot only). */
    private fun busHeight(lane: Float): Float = predicted(CarShell.BUS.unitsTall, SceneSpace.CAR_BASE_SCALE, lane)

    /** Whether a blob of this height on [lane] is the bus: in the near lane, within its window. */
    private fun isBus(height: Float, lane: Float): Boolean =
        lane == SceneSpace.ROAD_LANE_NEAR_Y_FRACTION && height >= busHeight(lane) - 1.5f &&
            height <= busHeight(lane) + predicted(SceneObjectRenderer.CAR_BOUNCE_UNITS, SceneSpace.CAR_BASE_SCALE, lane) + 1.5f

    /** The predicted drawn height of one thing, in this frame's pixels. */
    private fun predicted(spriteUnits: Float, baseScale: Float, groundYFraction: Float): Float =
        spriteUnits * baseScale * SceneSpace.perspectiveScaleAt(groundYFraction) *
            SceneSpace.sceneScale(SceneGolden.HEIGHT.toFloat())

    // ------------------------------------------------------------------ vehicles

    /**
     * Every vehicle on the road is drawn at the height its lane implies.
     *
     * Objects are matched to a lane by where they stand — the bottom of a vehicle's own pixels is
     * its wheel contact, which is the lane's ground line.
     *
     * **The band is derived from the fleet rather than fixed.** A plain car has one of three bodies, all
     * [CarShell.unitsTall] 46.6 units (decision 121), and two of the types stand a roof accessory on top:
     * the tallest car is the taxi with its sign or the police car with its light bar. A pixel measurement
     * cannot tell which of them a blob is, so the band spans the fleet -- what it still catches is a vehicle
     * drawn at the *wrong lane's* scale. The fire engine and the bus (61 units, the near lane only) have
     * windows of their own.
     */
    @Test
    fun everyVehicleIsDrawnAtTheHeightItsLaneImplies() {
        val found = objects(columnExtents(SceneGolden.render(scene(1f, 0f)), empty))
        assertTrue("no vehicles were rendered to measure", found.size >= 3)

        val farGround = SceneSpace.ROAD_LANE_FAR_Y_FRACTION * SceneGolden.HEIGHT
        val nearGround = SceneSpace.ROAD_LANE_NEAR_Y_FRACTION * SceneGolden.HEIGHT
        var farSeen = 0
        var nearSeen = 0
        for (v in found) {
            val bottom = v[3].toFloat()
            val height = (v[3] - v[2] + 1).toFloat()
            val lane = when {
                kotlin.math.abs(bottom - farGround) <= 3f -> { farSeen++; SceneSpace.ROAD_LANE_FAR_Y_FRACTION }
                kotlin.math.abs(bottom - nearGround) <= 3f -> { nearSeen++; SceneSpace.ROAD_LANE_NEAR_Y_FRACTION }
                else -> continue
            }
            val shortest = predicted(
                CarShell.entries.minOf { it.unitsTall }, SceneSpace.CAR_BASE_SCALE, lane,
            )
            // The tallest car, riding at the top of its bounce (decision 121: the body up to CAR_BOUNCE_UNITS off its wheels).
            val tallest = predicted(TALLEST_CAR_UNITS + SceneObjectRenderer.CAR_BOUNCE_UNITS, SceneSpace.CAR_BASE_SCALE, lane)
            // Three windows, not one wide band. Widening the car band to swallow the fire engine
            // would have made it 23.8..42.3 on the far lane and stopped catching the wrong-lane
            // scale this test exists for; the fire engine and the bus get their own windows, tighter
            // than the cars' because there is exactly one of each.
            val inCarBand = height >= shortest - 1.5f && height <= tallest + 1.5f
            assertTrue(
                "a vehicle at x=${v[0]}..${v[1]} is ${height}px, which is neither the car fleet's " +
                    "${"%.1f".format(shortest)}..${"%.1f".format(tallest)} px, the fire engine's " +
                    "${"%.1f".format(fireEngineHeight(lane))} px nor the bus's ${"%.1f".format(busHeight(lane))} px for lane $lane",
                inCarBand || isFireEngine(height, lane) || isBus(height, lane),
            )
        }
        assertTrue("no vehicle was found on the far lane", farSeen > 0)
        assertTrue("no vehicle was found on the near lane", nearSeen > 0)
    }

    /** And they stay on the road: a wheel contact is a lane, never the pavement or the verge. */
    @Test
    fun everyVehicleStandsOnTheRoadPlane() {
        val found = objects(columnExtents(SceneGolden.render(scene(1f, 0f)), empty))
        val lanes = listOf(
            SceneSpace.ROAD_LANE_FAR_Y_FRACTION * SceneGolden.HEIGHT,
            SceneSpace.ROAD_LANE_NEAR_Y_FRACTION * SceneGolden.HEIGHT,
        )
        for (v in found) {
            val bottom = v[3].toFloat()
            assertTrue(
                "a vehicle at x=${v[0]}..${v[1]} has its wheels at $bottom, on neither lane ($lanes)",
                lanes.any { kotlin.math.abs(bottom - it) <= 3f },
            )
        }
    }

    // ------------------------------------------------------------------ pedestrians

    /** Every walking figure is drawn at the height its pavement row and its age imply. */
    @Test
    fun everyPedestrianIsDrawnAtTheHeightItsRowImplies() {
        val found = objects(columnExtents(SceneGolden.render(scene(0f, 1f)), empty))
        assertTrue("no pedestrians were rendered to measure", found.isNotEmpty())

        val population = PedestrianPopulation.build(
            "sunset".hashCode(), 1f,
            SceneSpace.PAVEMENT_NEAR_Y_FRACTION, SceneSpace.PAVEMENT_FAR_Y_FRACTION,
        )
        var matched = 0
        for (figure in found) {
            val bottom = figure[3].toFloat()
            val height = (figure[3] - figure[2] + 1).toFloat()
            // Whoever the generator put on that ground line, within a pixel of it.
            val who = population.minByOrNull {
                kotlin.math.abs(it.rowYFraction * SceneGolden.HEIGHT - bottom)
            } ?: continue
            if (kotlin.math.abs(who.rowYFraction * SceneGolden.HEIGHT - bottom) > 2f) continue
            matched++
            val units = if (who.age == PersonAge.ADULT) SceneSpace.PERSON_SPRITE_UNITS_TALL else CHILD_UNITS
            val expected = predicted(units, SceneSpace.PERSON_BASE_SCALE, who.rowYFraction)
            assertTrue(
                "a ${who.age} at x=${figure[0]}..${figure[1]} is ${height}px where its row implies " +
                    "${"%.1f".format(expected)}",
                height >= expected - 1f && height <= expected + 1.5f,
            )
        }
        assertTrue("no rendered figure could be matched to the population", matched >= 2)
    }

    // ------------------------------------------------------------------ the depth inversion

    /**
     * **The depth order, as pixels.**
     *
     * A car in the far lane stands nearer the viewer than a pedestrian on the far pavement, so a metre of it must be drawn
     * larger: pixels a metre, the shortest far-lane car's over its height in the size table ([CarShell.metresTall], 1.41 m
     * for every car, decision 123) against the tallest far-pavement adult's over [SceneSpace.PERSON_METRES_TALL]. A car is
     * lower than an adult, so the car can be the fewer pixels and still the nearer: 19 px of car against 20 of adult here,
     * 13.5 against 11.4 a metre. Drawn at one scale, the person behind reads as in front.
     *
     * The car is found by its wheel line and the pedestrian by its feet, so neither height comes from the projection this
     * test is checking; the metres are the size table's.
     */
    @Test
    fun aFarLaneCarIsDrawnLargerAMetreThanAnAdultOnTheFarPavement() {
        val vehicles = objects(columnExtents(SceneGolden.render(scene(1f, 0f)), empty))
        val people = objects(columnExtents(SceneGolden.render(scene(0f, 1f)), empty))

        val farGround = SceneSpace.ROAD_LANE_FAR_Y_FRACTION * SceneGolden.HEIGHT
        val shortestFarCar = vehicles
            .filter { kotlin.math.abs(it[3] - farGround) <= 3f }
            .minOfOrNull { it[3] - it[2] + 1 }
        assertTrue("no far-lane vehicle to measure", shortestFarCar != null)

        val pavementRows = listOf(SceneSpace.PAVEMENT_FAR_Y_FRACTION, SceneSpace.PAVEMENT_NEAR_Y_FRACTION)
            .map { it * SceneGolden.HEIGHT }
        val tallestFarPedestrian = people
            .filter { fig -> pavementRows.any { kotlin.math.abs(fig[3] - it) <= 12f } }
            .maxOfOrNull { it[3] - it[2] + 1 }
        assertTrue("no pedestrian to measure", tallestFarPedestrian != null)

        val carMetres = CarShell.entries.filter { it != CarShell.BUS }.maxOf { it.metresTall }
        assertTrue("every car is lower than an adult (the size table)", carMetres < SceneSpace.PERSON_METRES_TALL)
        val carPerMetre = shortestFarCar!! / carMetres
        val personPerMetre = tallestFarPedestrian!! / SceneSpace.PERSON_METRES_TALL
        assertTrue(
            "the shortest far-lane car is ${shortestFarCar}px (${"%.1f".format(carPerMetre)} a metre) and the tallest " +
                "pedestrian behind it ${tallestFarPedestrian}px (${"%.1f".format(personPerMetre)} a metre) -- the nearer " +
                "object is not drawn the larger",
            carPerMetre > personPerMetre,
        )
    }

    // ------------------------------------------------------------------ the busts

    /**
     * The occupants stay behind the glass (one driver per vehicle).
     *
     * Their skin is the only thing in a vehicle painted in the shipped person tones, so the busts
     * can be found by colour and checked against the window their vehicle draws — measured in that
     * vehicle's own local units through the lane's scale, so the check holds on either lane.
     *
     * **Whose roof is the whole question.** The fire engine stands 40.8 px on the far lane where a
     * car stands 25, and its driver sits inside its own cab about 17 px above a car's roofline:
     * checked against a car's roof, a correctly drawn fire engine would fail. The vehicle is
     * classified by its measured height first -- on the far lane 40.8 px against the fleet's
     * 23.8..26.7, which cannot be confused -- and then checked against the roof **it** has.
     */
    @Test
    fun theBustsStayInsideTheGlass() {
        val withCars = SceneGolden.render(scene(1f, 0f))
        val extents = columnExtents(withCars, empty)
        val skin = listOf(intArrayOf(240, 201, 166), intArrayOf(220, 169, 124), intArrayOf(169, 113, 75))

        var busts = 0
        for (vehicle in objects(extents)) {
            val height = (vehicle[3] - vehicle[2] + 1).toFloat()
            val lane = listOf(
                SceneSpace.ROAD_LANE_FAR_Y_FRACTION,
                SceneSpace.ROAD_LANE_NEAR_Y_FRACTION,
            ).minByOrNull { kotlin.math.abs(it * SceneGolden.HEIGHT - vehicle[3]) }!!
            val ground = lane * SceneGolden.HEIGHT
            // This vehicle's own roof: the fire engine's if that is what the blob measures,
            // a car's otherwise.
            val bodyUnits = if (isFireEngine(height, lane)) SceneSpace.FIRE_TRUCK_SPRITE_UNITS_TALL
            else SceneSpace.CAR_SPRITE_UNITS_TALL
            val bodyScale = if (isFireEngine(height, lane)) SceneSpace.FIRE_TRUCK_BASE_SCALE
            else SceneSpace.CAR_BASE_SCALE
            val roof = ground - predicted(bodyUnits, bodyScale, lane)
            for (x in vehicle[0]..vehicle[1]) {
                val range = extents[x] ?: continue
                for (y in range.first..range.second) {
                    val p = withCars.getPixel(x, y)
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    val isSkin = skin.any {
                        kotlin.math.abs(r - it[0]) < 20 && kotlin.math.abs(g - it[1]) < 20 && kotlin.math.abs(b - it[2]) < 20
                    }
                    if (!isSkin) continue
                    busts++
                    // A bust pixel must sit above its vehicle's wheel line and below its roof —
                    // i.e. inside the body, never floating over the road or above the vehicle.
                    assertTrue("a bust pixel at ($x,$y) is below the wheel line $ground", y < ground)
                    assertTrue(
                        "a bust pixel at ($x,$y) is above the roof ${"%.1f".format(roof)} of the " +
                            "${if (isFireEngine(height, lane)) "fire engine" else "car"} at " +
                            "x=${vehicle[0]}..${vehicle[1]} (${height}px on lane $lane)",
                        y > roof - 1f,
                    )
                }
            }
        }
        assertTrue("no occupant was found behind any windscreen", busts >= 4)
    }

    private companion object {
        // The ink a child walker occupies, ground shadow included, in its own units: the boy's
        // alpha box is 162 px and the girl's 161 on the shared 117x252 canvas at 3 px per unit,
        // so 54.00 and 53.67 units.
        //
        // A child is drawn at 0.65 of an adult, and five places hold that height: the KDoc of
        // `SceneSpace.PERSON_METRES_TALL`, `VehiclePedestrianScaleTest.CHILD_SPRITE_UNITS_TALL`,
        // `PrecipitationScaleTest.childMetres`, the generator's own constant, and this one. This
        // one is in the *sprite's own* units rather than on the 80-unit metre the other four use,
        // so it does not read like the same number, and only the instrumented suite renders a
        // figure and measures it: a redraw invalidates every number measured off the old
        // drawing, including the ones in tests.
        const val CHILD_UNITS = 54f
    }
}
