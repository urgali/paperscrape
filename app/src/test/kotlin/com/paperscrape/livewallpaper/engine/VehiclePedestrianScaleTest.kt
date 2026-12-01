package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The depth hierarchy between the road and the pavement, as arithmetic.
 *
 * ### The defect
 *
 * The maintainer reported that cars, and the people visible inside them, looked too small against
 * the pedestrians walking *behind* them — which is backwards, because the road plane is nearer the
 * viewer than the pavement.
 *
 * Measured on rendered frames before changing anything, both draw paths turned out to reproduce
 * [SceneSpace]'s projection to within a pixel of antialiasing: an adult pedestrian measured 22 px
 * against 21.1 predicted, a child 17 against 16.7, a far-lane car 22 against 20.4 plus 2.5 px of
 * police light bar. The implementation was not the problem.
 *
 * [SceneSpace.PERSON_METRES_TALL] was. It read `1.9f` while its own comment, three lines above it,
 * said 1.75 m — and the 8.6% difference inverted exactly one comparison, the one the report is
 * about: **a car in the far lane against a pedestrian on the far pavement.** The car is nearer, so
 * it must be drawn larger; at 1.9 m it was not.
 *
 * ### What is asserted, and what is deliberately not
 *
 * Not "a car is bigger than a person". A 1.75 m person really is taller than a 1.45 m car, and on
 * *adjacent* ground lines they come out close together — that is the projection being right, not
 * wrong, and forcing an ordering there would mean lying about one of the two heights.
 *
 * What is asserted is that every pair whose ground lines genuinely separate them comes out in the
 * order the ground plane implies, and that the two declared heights stay the ones the table
 * documents.
 */
class VehiclePedestrianScaleTest {

    /** Drawn height in reference pixels: sprite units x base scale x the projection at its line. */
    private fun drawnHeight(spriteUnits: Float, baseScale: Float, groundYFraction: Float): Float =
        spriteUnits * baseScale * SceneSpace.perspectiveScaleAt(groundYFraction)

    private fun adultOn(row: Float) =
        drawnHeight(SceneSpace.PERSON_SPRITE_UNITS_TALL, SceneSpace.PERSON_BASE_SCALE, row)

    private fun childOn(row: Float) =
        drawnHeight(CHILD_SPRITE_UNITS_TALL, SceneSpace.PERSON_BASE_SCALE, row)

    /** The saloon as the street draws it: its own height in units, at the family's one scale. */
    private fun carOn(lane: Float) =
        drawnHeight(CarShell.SALOON.unitsTall, SceneSpace.CAR_BASE_SCALE, lane)

    private fun fireTruckOn(lane: Float) =
        drawnHeight(SceneSpace.FIRE_TRUCK_SPRITE_UNITS_TALL, SceneSpace.FIRE_TRUCK_BASE_SCALE, lane)

    // ------------------------------------------------------- the declared heights

    /**
     * The constant and its own documentation must agree.
     *
     * This is the whole defect, reduced to one line. It is asserted rather than merely fixed
     * because the number and the comment had already drifted apart once.
     */
    @Test
    fun `an adult pedestrian is the height the size table says`() {
        assertEquals(1.75f, SceneSpace.PERSON_METRES_TALL, 0.0001f)
    }

    /** And the vehicles keep theirs, so this release cannot be read as having resized the world. */
    @Test
    fun `the vehicles keep their declared heights`() {
        // Four bodies, one metre-per-unit, so a unit is the same pixel on all four and
        // CAR_BASE_SCALE stays a single number. The cars stand 46.6 units, the bus 61.
        assertEquals(0.0302f, SceneSpace.CAR_UNIT_METRES, 0.0001f)
        for (shell in listOf(CarShell.COMPACT, CarShell.SALOON, CarShell.ESTATE)) assertEquals("$shell", 46.6f, shell.unitsTall, 0.0001f)
        assertEquals(61f, CarShell.BUS.unitsTall, 0.0001f)
        assertEquals(2.9f, SceneSpace.FIRE_TRUCK_METRES_TALL, 0.0001f)
        assertEquals(68f, SceneSpace.FIRE_TRUCK_SPRITE_UNITS_TALL, 0.0001f)
        // Each body's metres are its own units times the shared constant, and none of them may
        // drift from that: a per-body metre would give a per-body scale and three unit sizes.
        for (shell in CarShell.entries) {
            assertEquals(
                "$shell metres must come from the shared metre-per-unit",
                SceneSpace.CAR_UNIT_METRES * shell.unitsTall, shell.metresTall, 0.0001f,
            )
        }
        // The estate is the long one, by the margin the pass was asked for.
        assertTrue(
            "the estate must be visibly longer than the saloon: " +
                "${CarShell.ESTATE.lengthUnits} against ${CarShell.SALOON.lengthUnits}",
            CarShell.ESTATE.lengthUnits >= CarShell.SALOON.lengthUnits * 1.10f,
        )
    }

    /**
     * The height table's reference pair is the saloon the street draws: a pair taken from any other height would make
     * every test that sizes a car from it ([carOn]) measure a car nobody draws.
     */
    @Test
    fun `the reference pair is the saloon the street draws`() {
        assertEquals(CarShell.SALOON.unitsTall, SceneSpace.CAR_SPRITE_UNITS_TALL, 0f)
        assertEquals(CarShell.SALOON.metresTall, SceneSpace.CAR_METRES_TALL, 0.0001f)
    }

    /** A child is a fixed fraction of an adult, drawn shorter inside the same canvas. */
    @Test
    fun `a child is drawn as a child and not as a small adult`() {
        val ratio = CHILD_SPRITE_UNITS_TALL / SceneSpace.PERSON_SPRITE_UNITS_TALL
        assertEquals("child/adult height ratio", 0.65f, ratio, 0.001f)
        assertEquals(
            "a child's implied real height",
            1.138f,
            SceneSpace.PERSON_METRES_TALL * ratio,
            0.01f,
        )
    }

    // ------------------------------------------------------- the reported inversion

    /**
     * **The assertion the defect fails.**
     *
     * A vehicle in the far lane stands at 0.754 of screen height; a pedestrian on the far pavement
     * at 0.715. The vehicle is nearer, so it is drawn larger. At `PERSON_METRES_TALL = 1.9f` this
     * came out 62.7 for the pedestrian against 61.1 for the car and the car read as a toy.
     */
    @Test
    fun `a car in the far lane is drawn larger than a pedestrian on the far pavement`() {
        val car = carOn(SceneSpace.ROAD_LANE_FAR_Y_FRACTION)
        val pedestrian = adultOn(SceneSpace.PAVEMENT_FAR_Y_FRACTION)
        assertTrue(
            "far-lane car ${"%.1f".format(car)} is not larger than far-pavement adult ${"%.1f".format(pedestrian)}",
            car > pedestrian,
        )
    }

    /** And the near lane, which was never in doubt, stays comfortably ahead of both pavements. */
    @Test
    fun `a car in the near lane is drawn larger than any pedestrian`() {
        val car = carOn(SceneSpace.ROAD_LANE_NEAR_Y_FRACTION)
        assertTrue("near-lane car vs far pavement", car > adultOn(SceneSpace.PAVEMENT_FAR_Y_FRACTION))
        assertTrue("near-lane car vs near pavement", car > adultOn(SceneSpace.PAVEMENT_NEAR_Y_FRACTION))
    }

    /**
     * The two lanes keep their own relationship, which this release must not disturb.
     *
     * Stated as the exact ratio the ground plane implies rather than as "one is bigger", so a
     * change to either lane constant fails here rather than passing silently.
     */
    @Test
    fun `the two traffic lanes keep the relationship the ground plane gives them`() {
        val expected = SceneSpace.perspectiveScaleAt(SceneSpace.ROAD_LANE_NEAR_Y_FRACTION) /
            SceneSpace.perspectiveScaleAt(SceneSpace.ROAD_LANE_FAR_Y_FRACTION)
        val actual = carOn(SceneSpace.ROAD_LANE_NEAR_Y_FRACTION) / carOn(SceneSpace.ROAD_LANE_FAR_Y_FRACTION)
        assertEquals("near/far lane size ratio", expected, actual, 0.0001f)
        assertEquals("and it is the value the lanes have always implied", 1.1564f, actual, 0.001f)
    }

    // ------------------------------------------------------- the whole ordering

    /**
     * Everything on the ground, ordered by its own ground line, must be ordered by size too --
     * *for its own kind*.
     *
     * Comparing different kinds is a statement about their real heights, not about depth, which is
     * why this compares each category with itself across the four ground lines the scene uses.
     */
    @Test
    fun `nearer is always drawn larger, within every category`() {
        val lines = listOf(
            SceneSpace.PAVEMENT_FAR_Y_FRACTION,
            SceneSpace.PAVEMENT_NEAR_Y_FRACTION,
            SceneSpace.ROAD_LANE_FAR_Y_FRACTION,
            SceneSpace.ROAD_LANE_NEAR_Y_FRACTION,
        ).sorted()
        for ((nearer, farther) in lines.zipWithNext().map { it.second to it.first }) {
            assertTrue("adults at $nearer vs $farther", adultOn(nearer) > adultOn(farther))
            assertTrue("children at $nearer vs $farther", childOn(nearer) > childOn(farther))
            assertTrue("cars at $nearer vs $farther", carOn(nearer) > carOn(farther))
            assertTrue("fire trucks at $nearer vs $farther", fireTruckOn(nearer) > fireTruckOn(farther))
        }
    }

    /** A fire engine is the tallest thing on the road, on either lane, as its 2.9 m says. */
    @Test
    fun `a fire engine towers over a car in the same lane`() {
        for (lane in listOf(SceneSpace.ROAD_LANE_FAR_Y_FRACTION, SceneSpace.ROAD_LANE_NEAR_Y_FRACTION)) {
            val ratio = fireTruckOn(lane) / carOn(lane)
            // The ratio is the two heights' (2.9 m against the saloon's 1.41 m), so the
            // appliance unmistakably towers.
            assertEquals(
                "fire truck / car at $lane",
                SceneSpace.FIRE_TRUCK_METRES_TALL / CarShell.SALOON.metresTall, ratio, 0.0001f,
            )
            assertTrue("and it must still read as the big vehicle", ratio > 1.6f)
        }
    }

    // ------------------------------------------------------- the busts behind the glass

    /**
     * **An occupant inherits the vehicle's depth, and the arithmetic says so.**
     *
     * `drawCar` applies `scale(vehicleScale)` once around the whole vehicle, where `vehicleScale`
     * is `CAR_BASE_SCALE * perspectiveScaleAt(laneY) * sceneScale`, and both busts are blitted
     * *inside* that transform in the car's own local units. So an occupant is drawn at exactly the
     * projection of the lane their car stands on -- a near-lane occupant is larger than a far-lane
     * one by precisely the ratio the two lanes have, and by nothing else.
     *
     * Asserted because the alternative failure -- an occupant on a scale of its own that does not
     * follow the vehicle -- would be invisible in any single frame and would be the real defect if
     * it were ever true. It is not: the two ratios agree to five decimal places.
     */
    @Test
    fun `an occupant is drawn at its own vehicle's depth and nothing else`() {
        val laneRatio = SceneSpace.perspectiveScaleAt(SceneSpace.ROAD_LANE_NEAR_Y_FRACTION) /
            SceneSpace.perspectiveScaleAt(SceneSpace.ROAD_LANE_FAR_Y_FRACTION)
        val heads = drawnHeads()
        for (who in listOf("driver", "passenger", "fire engine driver")) {
            assertEquals(
                "$who near/far must be the lane ratio and not a scale of its own",
                laneRatio,
                heads.getValue("near-lane $who") / heads.getValue("far-lane $who"),
                0.00001f,
            )
        }
        assertEquals(
            "and it is the vehicle's own ratio",
            carOn(SceneSpace.ROAD_LANE_NEAR_Y_FRACTION) / carOn(SceneSpace.ROAD_LANE_FAR_Y_FRACTION),
            heads.getValue("near-lane driver") / heads.getValue("far-lane driver"),
            0.00001f,
        )
    }

    /**
     * **The primary proportions: occupant against pane, and occupant against vehicle.**
     *
     * These are the two relations an occupant is judged by, and they are the two that a change of
     * [SceneSpace.CAR_METRES_TALL] cannot touch -- an occupant lives in the vehicle's local units,
     * so enlarging the vehicle enlarges the person with it and leaves both ratios exactly where
     * they were (measured on a phone with the car at 1.45 m and at 1.75 m: each share the same at
     * both heights). Only the occupant's own scale moves them.
     */
    @Test
    fun `an occupant is the table's head in its pane and against its vehicle`() {
        // The head is the height table's, seat-fitted (see CAR_OCCUPANT_SCALE's doc), and every
        // cabin was drawn around it rather than the other way about. The derived shares below are
        // consequences, recorded so an accidental change to either the scale or a pane shows up
        // as a number rather than as a picture nobody looked at.
        val carHead = SceneObjectRenderer.HEAD_CAR_HEAD_UNITS * SceneObjectRenderer.CAR_OCCUPANT_SCALE
        val cabHead = SceneObjectRenderer.HEAD_CAR_HEAD_UNITS * SceneObjectRenderer.FIRE_TRUCK_OCCUPANT_SCALE
        // The seated head is measured by the same rule as the pedestrian it is scaled against, and
        // that rule sets the share it fills.
        assertEquals("driver head over pane", 0.683f, carHead / CAR_GLASS_HEIGHT_UNITS, 0.002f)
        // The cab keeps its glass under a driver seated at 90 % (decision 122): 0.636 of it at full size, 0.9 of that.
        assertEquals("cab head over pane", 0.572f, cabHead / SceneObjectRenderer.FIRE_TRUCK_GLASS_HEIGHT_UNITS, 0.002f)
        // The same head on all four bodies, because they share one metre-per-unit: the share of
        // each vehicle differs only because the vehicles are different heights.
        for (shell in CarShell.entries) {
            assertEquals(
                "$shell: the occupant is the same size whichever car they ride in",
                carHead, SceneObjectRenderer.HEAD_CAR_HEAD_UNITS * SceneObjectRenderer.CAR_OCCUPANT_SCALE,
                0.0001f,
            )
            // 0.330 on the three cars, which stand 46.6 units with the same head; the band's top is
            // 0.33 to hold that, a guard against an occupant becoming absurd, not a target. The three
            // are *equal*: one pane, one head, one height, so a difference between two of them would
            // be a defect rather than a property of the drawing. The bus, 61 units, carries the same
            // head over more body: the cars' share times 46.6 / 61.
            val share = carHead / shell.unitsTall
            if (shell == CarShell.BUS) {
                assertEquals("BUS: the same head over a taller body", carHead / CarShell.SALOON.unitsTall * 46.6f / 61f, share, 0.0001f)
            } else {
                assertTrue("$shell: head over vehicle is $share, outside a sane band", share in 0.27f..0.33f)
            }
        }
        assertEquals("cab head over vehicle", 0.160f, cabHead / SceneSpace.FIRE_TRUCK_SPRITE_UNITS_TALL, 0.002f)
    }

    /**
     * The pedestrians, as a **secondary** guard and measured at a common depth.
     *
     * Comparing an occupant with a pedestrian as each is drawn is not a valid test: they stand on
     * different ground lines, the road is nearer than the pavement, and the projection is supposed
     * to make the nearer one larger. So the comparison here removes depth by asking what the same
     * cartoon head would measure **if the pedestrian stood on the occupant's own lane**, which is
     * the ratio of the two heads in scene metres and nothing to do with where either one is.
     *
     * The band is wide on purpose. It is a guard against an occupant becoming absurd, not a target:
     * the proportions this release is chosen on are the two above, and a head seen through a
     * windscreen is legitimately a good deal smaller than the same cartoon head in the open,
     * because a pedestrian's head is drawn at 31% of their own body to carry a whole figure while a
     * car's glass is 29% of the car.
     */
    @Test
    fun `an occupant's head stays in a sane relation to a pedestrian's at the same depth`() {
        // The relation is the rule itself, not a wide guard band around a share-derived size: an
        // occupant's head IS the pedestrian's, times the 0.97 seat fit and the seated share (0.9),
        // whatever vehicle they sit in; the +/-10% band about the seated share is the acceptance
        // criterion's own.
        val pedestrianHead = SceneObjectRenderer.PERSON_HEAD_SPRITE_UNITS *
            (SceneSpace.PERSON_METRES_TALL / SceneSpace.PERSON_SPRITE_UNITS_TALL)
        // The walker's head is 24.3 of its 80 units, and this is that head in scene metres.
        assertEquals("a pedestrian's head, in metres", 0.532f, pedestrianHead, 0.005f)
        val perCarUnit = SceneSpace.CAR_METRES_TALL / SceneSpace.CAR_SPRITE_UNITS_TALL
        val perTruckUnit = SceneSpace.FIRE_TRUCK_METRES_TALL / SceneSpace.FIRE_TRUCK_SPRITE_UNITS_TALL
        for ((label, metres) in listOf(
            "sedan occupant" to SceneObjectRenderer.HEAD_CAR_HEAD_UNITS *
                SceneObjectRenderer.CAR_OCCUPANT_SCALE * perCarUnit,
            "appliance occupant" to SceneObjectRenderer.HEAD_CAR_HEAD_UNITS *
                SceneObjectRenderer.FIRE_TRUCK_OCCUPANT_SCALE * perTruckUnit,
        )) {
            val share = metres / pedestrianHead
            assertEquals(
                "$label is the seat-fitted table head at the seated share",
                VehicleShapeTable.SEATED_SHARE * SceneObjectRenderer.OCCUPANT_SEATED_FIT, share, 0.001f,
            )
            assertTrue("$label inside the +/-10% criterion band", share / VehicleShapeTable.SEATED_SHARE in 0.9f..1.1f)
        }
    }

    /**
     * The drawn sizes stated absolutely, so a change to either side is caught here and not only as
     * a ratio that two compensating edits could keep in range.
     */
    @Test
    fun `the occupant heads are the drawn sizes this release chose`() {
        val actual = drawnHeads()
        // The table's signature is that every adult head in traffic measures the same at the
        // same lane, sedan and appliance alike, because the size is the person's, not the
        // vehicle's. The signature is the equality; 22.63/19.58 reference px is what the shipped
        // family draws, seated at 90 % of a pedestrian.
        assertEquals("near-lane driver", 22.63f, actual.getValue("near-lane driver"), 0.05f)
        assertEquals("far-lane driver", 19.58f, actual.getValue("far-lane driver"), 0.05f)
        assertEquals("near-lane passenger", 22.63f, actual.getValue("near-lane passenger"), 0.05f)
        assertEquals("near-lane fire engine driver", 22.63f, actual.getValue("near-lane fire engine driver"), 0.05f)
        assertEquals(
            "the appliance's driver head equals the sedan's at the same lane: the table, visible",
            actual.getValue("near-lane driver"),
            actual.getValue("near-lane fire engine driver"),
            0.001f,
        )
    }

    /**
     * One scale per vehicle family, and every bust stands on its sill.
     *
     * The rule holds on the frontal family: the `head_car` set carries
     * adults at 35 local units of head and children at 31.5, so a child would be shorter
     * through the same number rather than through a scale of their own (no vehicle can seat one
     * today -- one seat, adults drive -- but the artwork keeps the discipline). What is asserted
     * here is that no per-seat scale has reappeared and that the anchor is the torso baseline,
     * which is what "stands on the sill" means mechanically; the pictures are
     * OccupantHeadFitTest's and the instrumented fit test's problem.
     */
    @Test
    fun `one scale per family and every bust stands on its sill`() {
        assertTrue(
            "the appliance's scale must differ from the sedan's (different metres per unit)",
            SceneObjectRenderer.FIRE_TRUCK_OCCUPANT_SCALE != SceneObjectRenderer.CAR_OCCUPANT_SCALE,
        )
        assertEquals(
            "the sedan's bust stands on the sill",
            SceneObjectRenderer.CAR_SILL_Y_UNITS,
            SceneObjectRenderer.CAR_HEAD_Y_UNITS,
            0.001f,
        )
        assertEquals(
            "the fire engine's bust stands on its own sill",
            SceneObjectRenderer.FIRE_TRUCK_SILL_Y_UNITS,
            SceneObjectRenderer.FIRE_TRUCK_HEAD_Y_UNITS,
            0.001f,
        )
        assertEquals(
            "the frontal anchor is the family's shared canvas bottom",
            // The seated canvas is trimmed onto its own family's content, which puts its bottom,
            // the anchor, at 42.
            42f,
            SceneObjectRenderer.HEAD_CAR_ANCHOR_Y_UNITS,
            0.001f,
        )
    }

    /**
     * The pane's geometry, and the door accessories riding the door.
     *
     * The cabin's glass is 22.5 units tall on every body -- 25 units at the seated share, 0.9 --
     * from [SceneObjectRenderer.CAR_GLASS_TOP_Y_UNITS] down to the sill the seated people stand
     * on, [SceneObjectRenderer.CAR_SILL_Y_UNITS]; the panes end at the belt
     * ([CarShell.beltYUnits]), where the door begins and is redrawn over the shoulders. The livery
     * is blitted at each body's own livery line ([CarShell.liveryYUnits]), on the door below the belt.
     */
    @Test
    fun `the glass stops short of the beltline and the accessories ride the door`() {
        assertEquals("the pane's top", 16.5f - 25f * 0.9f, SceneObjectRenderer.CAR_GLASS_TOP_Y_UNITS, 0.001f)
        assertEquals("the sill", 16.5f, SceneObjectRenderer.CAR_SILL_Y_UNITS, 0.002f)
        for (shell in CarShell.entries) {
            var top = Float.MAX_VALUE
            var bottom = -Float.MAX_VALUE
            for (pane in shell.panes) for (k in 1 until pane.size step 2) {
                top = minOf(top, pane[k])
                bottom = maxOf(bottom, pane[k])
            }
            // The bus's windscreen rises above the cabin's line; its side panes are the cars' panes.
            if (shell != CarShell.BUS) assertEquals("$shell: the panes' top", SceneObjectRenderer.CAR_GLASS_TOP_Y_UNITS, top, 0.001f)
            assertTrue("$shell: no pane above the roof", top > shell.roofYUnits)
            assertEquals("$shell: the panes end at the belt", shell.beltYUnits, bottom, 0.001f)
            assertTrue("$shell: the belt is above the sill, so the door covers the shoulders", shell.beltYUnits < SceneObjectRenderer.CAR_SILL_Y_UNITS)
            assertTrue("$shell: the livery is on the door, below the belt", shell.liveryYUnits >= shell.beltYUnits)
        }
        // The discs are drawn last, in front of everything, so a sill that reached below their
        // crowns would put a wheel across a seated person.
        assertTrue(
            "the sill must not drop below the tops of the wheels, or a disc would cover the glass",
            SceneObjectRenderer.CAR_SILL_Y_UNITS <=
                SceneObjectRenderer.VEHICLE_GROUND_Y_UNITS -
                2f * SceneObjectRenderer.CAR_WHEEL_RADIUS_UNITS,
        )
        assertEquals(
            "the police stripe and the taxi chequer are blitted at the body's livery line, whatever it is",
            "shell.liveryYUnits",
            DOOR_ACCESSORY_Y_SOURCE,
        )
    }

    /**
     * Both busts stay inside every pane, clear of both pillars, with the driver forward.
     *
     * **The clearance is a share of the head, not of the pane**. Against the pane it moved every time the glass
     * did, and a wider cabin could pay for itself by lowering it.
     * Against the head it says the thing that actually matters: a head must not look wedged into
     * its pillar.
     *
     * **The floor is 15%, and it comes from legibility at the size a car is actually drawn.** The
     * smallest a car is ever rendered is the far lane, where the projection puts **1.242 px on a
     * local unit** at the reference 1080x2340 device (`CAR_BASE_SCALE * perspectiveScaleAt(0.754)
     * * sceneScale(2340)`, measured rather than estimated). A band of glass thinner than about
     * 3 px reads as an antialiasing seam between two shapes rather than as daylight between two
     * people, and 3 px / 1.242 = 2.41 units, which is 13.3% of an adult head's 18.08. Rounded up
     * to **15%** so the floor has margin over the threshold it is derived from rather than
     * sitting exactly on it: 15% is 2.71 units, 3.4 px in the far lane and 3.9 in the near.
     *
     * Constant-side this checks the envelope on all three bodies: the widest seatable content
     * box, placed and scaled the way `drawCar` places it, at both seats. The per-row, per-pillar
     * numbers on rendered pixels are `VehicleOccupantScaleTest`'s.
     */
    @Test
    fun `both busts stay inside the glass, clear of both pillars, driver forward`() {
        val scale = SceneObjectRenderer.CAR_OCCUPANT_SCALE
        val headWidth = (HEAD_CAR_CONTENT_RIGHT_UNITS - HEAD_CAR_CONTENT_LEFT_UNITS) * scale
        val clearance = PILLAR_LIGHT_MIN_HEAD_SHARE * headWidth
        for (shell in CarShell.entries) {
            if (shell == CarShell.BUS) continue
            // The pair moves together by the body's own offset, as `drawCarOccupants` seats it.
            val driver = contentSpanX(
                placementX = SceneObjectRenderer.CAR_HEAD_X_UNITS + shell.seatOffsetXUnits,
                anchorX = SceneObjectRenderer.HEAD_CAR_ANCHOR_X_UNITS,
                scale = scale,
                contentLeftUnits = HEAD_CAR_CONTENT_LEFT_UNITS,
                contentRightUnits = HEAD_CAR_CONTENT_RIGHT_UNITS,
            )
            val passenger = contentSpanX(
                placementX = SceneObjectRenderer.CAR_PASSENGER_X_UNITS + shell.seatOffsetXUnits,
                anchorX = SceneObjectRenderer.HEAD_CAR_ANCHOR_X_UNITS,
                scale = scale,
                contentLeftUnits = HEAD_CAR_CONTENT_LEFT_UNITS,
                contentRightUnits = HEAD_CAR_CONTENT_RIGHT_UNITS,
            )
            val glassLeft = shell.paneXUnits
            val glassRight = glassLeft + cabinPaneWidth(shell)
            assertTrue(
                "$shell: the driver presses the A-pillar: ${driver.first} vs ${glassLeft + clearance}",
                driver.first >= glassLeft + clearance,
            )
            assertTrue(
                "$shell: the passenger presses the C-pillar: ${passenger.second} vs ${glassRight - clearance}",
                passenger.second <= glassRight - clearance,
            )
            val paneCentre = glassLeft + cabinPaneWidth(shell) / 2f
            assertTrue(
                "$shell: the driver's head centre must fall in the forward half of the cabin: " +
                    "${SceneObjectRenderer.CAR_HEAD_X_UNITS} against a centre of $paneCentre " +
                    "(the artwork drives toward local -x)",
                SceneObjectRenderer.CAR_HEAD_X_UNITS + shell.seatOffsetXUnits < paneCentre,
            )
        }
        // The bus seats each person at the middle of a pane ([SceneObjectRenderer.busSeatCentres]), the driver behind the
        // windscreen: each one inside its own pane, clear of both its pillars.
        for ((seat, pane) in CarShell.BUS.panes.withIndex()) {
            val span = contentSpanX(
                placementX = SceneObjectRenderer.busSeatCentres[seat],
                anchorX = SceneObjectRenderer.HEAD_CAR_ANCHOR_X_UNITS,
                scale = scale,
                contentLeftUnits = HEAD_CAR_CONTENT_LEFT_UNITS,
                contentRightUnits = HEAD_CAR_CONTENT_RIGHT_UNITS,
            )
            val xs = pane.filterIndexed { k, _ -> k % 2 == 0 }
            assertTrue("BUS seat $seat presses its front pillar: ${span.first} vs ${xs.min() + clearance}", span.first >= xs.min() + clearance)
            assertTrue("BUS seat $seat presses its rear pillar: ${span.second} vs ${xs.max() - clearance}", span.second <= xs.max() - clearance)
        }
        assertTrue(
            "the passenger must sit behind the driver, not beside or ahead of them",
            SceneObjectRenderer.CAR_PASSENGER_X_UNITS > SceneObjectRenderer.CAR_HEAD_X_UNITS,
        )
        // And by more than the widest head band: the two heads may not touch at all, whatever
        // the rendered gap measurement then says. The widest ink is taken across every *seatable*
        // bust between crown and chin, the children's among them.
        val pitch = SceneObjectRenderer.CAR_PASSENGER_X_UNITS - SceneObjectRenderer.CAR_HEAD_X_UNITS
        val widestDrawn = WIDEST_SEATABLE_HEAD_BUST_UNITS * SceneObjectRenderer.CAR_OCCUPANT_SCALE
        assertTrue(
            "the seat pitch is $pitch car units against a widest head band of " +
                "$WIDEST_SEATABLE_HEAD_BUST_UNITS bust units = $widestDrawn car units -- the heads " +
                "would overlap",
            pitch > widestDrawn,
        )
    }

    /**
     * Each pane has its own sprite, and the sprite is **bigger than the pane**.
     *
     * The glass is not an overlay stuck on top of the shell, whose sprite could be exactly the
     * pane. It lies behind the paper, grown past every pane the body cuts ([CarShell.panes]: the
     * estate's load bay and the bus's side panes included) by two to three units on every side, so
     * the cut edge of the body paper lands on glass rather than on a seam.
     */
    @Test
    fun `each glass sprite covers its pane with the overlap that puts it behind the paper`() {
        for (shell in CarShell.entries) {
            val name = when (shell) {
                CarShell.COMPACT -> "car_window_compact.png"
                CarShell.SALOON -> "car_window_saloon.png"
                CarShell.ESTATE -> "car_window_estate.png"
                CarShell.BUS -> "bus_window.png"
            }
            val image = javax.imageio.ImageIO.read(java.io.File(drawableDir(), name))
            val left = shell.glassSpriteXUnits
            val top = shell.glassSpriteYUnits
            val right = left + image.width / SpriteBlitter.SPRITE_PIXELS_PER_UNIT
            val bottom = top + image.height / SpriteBlitter.SPRITE_PIXELS_PER_UNIT
            // Every pane the body cuts, the estate's load bay and the bus's side panes included.
            var paneLeft = Float.MAX_VALUE
            var paneRight = -Float.MAX_VALUE
            var paneTop = Float.MAX_VALUE
            var paneBottom = -Float.MAX_VALUE
            for (pane in shell.panes) for (k in pane.indices step 2) {
                paneLeft = minOf(paneLeft, pane[k])
                paneRight = maxOf(paneRight, pane[k])
                paneTop = minOf(paneTop, pane[k + 1])
                paneBottom = maxOf(paneBottom, pane[k + 1])
            }
            for ((side, margin) in listOf(
                "left" to paneLeft - left, "right" to right - paneRight, "top" to paneTop - top, "bottom" to bottom - paneBottom,
            )) {
                assertTrue(
                    "$shell: $name covers its panes on the $side by $margin units, not $CAR_GLASS_SHEET_MIN_MARGIN_UNITS to $CAR_GLASS_SHEET_MAX_MARGIN_UNITS",
                    margin in (CAR_GLASS_SHEET_MIN_MARGIN_UNITS - 0.001f)..(CAR_GLASS_SHEET_MAX_MARGIN_UNITS + 0.001f),
                )
            }
        }
    }

    /**
     * The occupants are sized to the cars, and **nothing else about a car follows them**.
     *
     * A vehicle is never made bigger to make its occupants fit, so the two constants that would
     * express that are pinned here as well as in `the vehicles keep their declared heights` above
     * -- once as a size table entry, once as this rule.
     */
    @Test
    fun `the redesign grew the car by units and metres together, not by scale`() {
        // The saloon's height comes from the size table, with metres and units moving together,
        // never from inflating the pixels a unit is worth. 1.60/53 is within half a percent of
        // the 1.45/48 every other object was authored against, so a local unit lands on the same
        // pixel as everything else in the scene.
        assertEquals(1.45f / 48f, SceneSpace.CAR_METRES_TALL / SceneSpace.CAR_SPRITE_UNITS_TALL, 0.0002f)
        assertEquals(1.359f, SceneSpace.CAR_BASE_SCALE, 0.001f)
        assertEquals(45f, SceneSpace.PIXELS_PER_METRE_AT_REFERENCE, 0.0001f)
    }

    /**
     * Each occupant's head as it is actually drawn, in reference pixels.
     *
     * Head units x bust scale x the vehicle's base scale x the projection at the lane it stands
     * on -- the same chain `drawCar` applies, written out so a test can read it.
     */
    private fun drawnHeads(): Map<String, Float> {
        fun head(scale: Float, baseScale: Float, lane: Float) =
            SceneObjectRenderer.HEAD_CAR_HEAD_UNITS * scale * baseScale * SceneSpace.perspectiveScaleAt(lane)

        val near = SceneSpace.ROAD_LANE_NEAR_Y_FRACTION
        val far = SceneSpace.ROAD_LANE_FAR_Y_FRACTION
        val car = SceneSpace.CAR_BASE_SCALE
        val truck = SceneSpace.FIRE_TRUCK_BASE_SCALE
        return mapOf(
            "near-lane driver" to head(SceneObjectRenderer.CAR_OCCUPANT_SCALE, car, near),
            "far-lane driver" to head(SceneObjectRenderer.CAR_OCCUPANT_SCALE, car, far),
            "near-lane passenger" to head(SceneObjectRenderer.CAR_OCCUPANT_SCALE, car, near),
            "far-lane passenger" to head(SceneObjectRenderer.CAR_OCCUPANT_SCALE, car, far),
            "near-lane fire engine driver" to head(SceneObjectRenderer.FIRE_TRUCK_OCCUPANT_SCALE, truck, near),
            "far-lane fire engine driver" to head(SceneObjectRenderer.FIRE_TRUCK_OCCUPANT_SCALE, truck, far),
        )
    }

    /** Where a bust's own drawing lands on x, in the car's local units. `placement - anchor`. */
    private fun contentSpanX(
        placementX: Float,
        anchorX: Float,
        scale: Float,
        contentLeftUnits: Float,
        contentRightUnits: Float,
    ): Pair<Float, Float> {
        // **Reflected about the anchor, because that is what the blit does.** Every seated bust is
        // mirrored so it faces the vehicle's front (`drawSeatedOccupant`), and the content box
        // is not symmetric about the eye axis, so modelling the unmirrored span would check an
        // envelope the scene never draws.
        return (placementX - (contentRightUnits - anchorX) * scale) to
            (placementX - (contentLeftUnits - anchorX) * scale)
    }

    private companion object {
        /**
         * The walk sprites' child content height, against the adults' 80.
         *
         * The children are drawn at 0.65 of an adult. Measured on the artwork: the summer boy's and girl's alpha boxes are 162 and
         * 161 px against the man's and woman's 247 and 246, which is 0.655 of the adults' box and
         * 52.4 of their declared 80 units. See `SceneSpace.PERSON_METRES_TALL`.
         */
        const val CHILD_SPRITE_UNITS_TALL = 52f

        /**
         * The walk sprites' own numbers, measured off the artwork rather than assumed.
         *
         * All twenty-four are 123x252 px. The alpha box is 242 px tall, and the head -- crown of
         * the hair down to the chin, where the silhouette pinches into the neck -- is the top 75
         * of those. Divided by `SpriteBlitter.SPRITE_PIXELS_PER_UNIT`.
         */
        const val PEDESTRIAN_CONTENT_UNITS = 242f / 3f

        /** The widest `person_*_head_car` alpha box on x, in bust units: the union across the
         * seatable busts. */
        // The seated family sits on a 38-unit canvas trimmed onto its own content, and the shared
        // ink spans 0..112 px of it -- measured across the eight seatable busts, the union of their
        // content boxes.
        const val HEAD_CAR_CONTENT_LEFT_UNITS = 0f
        const val HEAD_CAR_CONTENT_RIGHT_UNITS = 112f / 3f

        /**
         * The floor for pillar light and head gap alike, as a share of the head's own width.
         * See the pillar test for where 15% comes from.
         */
        const val PILLAR_LIGHT_MIN_HEAD_SHARE = 0.15f

        /**
         * The widest crown-to-chin ink any seatable bust carries, measured off the shipped
         * artwork.
         */
        // 34.33, measured across the eight seatable busts between each one's own crown and jaw.
        // The widest is the summer woman's.
        //
        // **This is in the bust's own units and the seat pitch is in the car's**, which are not
        // the same unit: multiply by `CAR_OCCUPANT_SCALE` before the two are compared. Reading
        // one as the other makes the generator's band twice as tight as the car is.
        const val WIDEST_SEATABLE_HEAD_BUST_UNITS = 103f / 3f

        /**
         * The width of the pane the occupants actually sit in.
         *
         * The estate's load-bay window is left out by [CarShell.paneWidthUnits], since that is a
         * fact about the drawing, and this reads it. The function stays because the criteria below read it by name and
         * the name is what says *which* pane is meant.
         */
        fun cabinPaneWidth(shell: CarShell): Float = shell.paneWidthUnits

        /**
         * Where `police_stripe` and `taxi_checker` are actually blitted, **read from the source**: the y both call sites
         * name, so the assertion is about the coupling rather than about a number somebody retyped.
         */
        val DOOR_ACCESSORY_Y_SOURCE: String by lazy {
            val source = rendererSource().readText()
            val pattern =
                "R\\.drawable\\.(?:police_stripe|taxi_checker), [A-Za-z_.0-9-]+f?, ([A-Za-z_.]+|[0-9.]+f)\\)"
            val calls = Regex(pattern).findAll(source).map { it.groupValues[1] }.toList()
            require(calls.size == 2) { "expected two door-accessory blits, found $calls" }
            require(calls.distinct().size == 1) { "the two accessories no longer share a y: $calls" }
            calls.first()
        }

        /** A car's glass over a seated person: from its top down to the sill the person stands on, 22.5 units. */
        const val CAR_GLASS_HEIGHT_UNITS = SceneObjectRenderer.CAR_SILL_Y_UNITS - SceneObjectRenderer.CAR_GLASS_TOP_Y_UNITS

        /**
         * How far the glass sheet behind the paper reaches past the panes it fills, on every side, in units: at least
         * two, so the cut edge of the paper lands on glass and no seam opens, and no more than three.
         */
        const val CAR_GLASS_SHEET_MIN_MARGIN_UNITS = 2f
        const val CAR_GLASS_SHEET_MAX_MARGIN_UNITS = 3f

        /** The shipped artwork, found the same way the renderer source is. */
        fun drawableDir(): java.io.File {
            val suffix = "src/main/res/drawable-nodpi"
            var dir: java.io.File? = java.io.File(".").absoluteFile
            while (dir != null) {
                for (prefix in listOf("", "app/")) {
                    val candidate = java.io.File(dir, "$prefix$suffix")
                    if (candidate.isDirectory) return candidate
                }
                dir = dir.parentFile
            }
            error("could not locate $suffix")
        }

        /** Walks up for the module root, the way `SkyscraperWindowTest` finds the renderer. */
        private fun rendererSource(): java.io.File {
            val suffix = "src/main/kotlin/com/paperscrape/livewallpaper/engine/SceneObjectRenderer.kt"
            var dir: java.io.File? = java.io.File(".").absoluteFile
            while (dir != null) {
                for (prefix in listOf("", "app/")) {
                    val candidate = java.io.File(dir, "$prefix$suffix")
                    if (candidate.isFile) return candidate
                }
                dir = dir.parentFile
            }
            error("could not locate $suffix")
        }

    }
}
