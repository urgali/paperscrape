package com.paperscrape.livewallpaper.engine

import com.paperscrape.livewallpaper.R

/** [CarShell.framesRes] of a body whose frames are shapes the renderer draws (the bus: a drawing would pass the textures' ceiling). */
internal const val NO_FRAMES_DRAWING = 0

/**
 * The civilian bodies the street carries -- three cars and the bus -- and everything that differs between them, read off
 * [VehicleShapeTable], which `tools/assets/vehicles/build_cars.py` writes from the drawings it draws (decisions 121 to 123).
 *
 * ### Why there are three cars and a bus
 *
 * The road reads better with variety than with one model repeated, so the deck's plain cards wear the three cars and one
 * card is the bus ([VehicleDeck.shellOf], decision 123). A slot's own body ([forCar]) is drawn only while it holds no card.
 *
 * ### What they share, and why that is the point
 *
 * **One local unit is the same on-screen pixel on all four.** Their metres come from [SceneSpace.CAR_UNIT_METRES] times
 * their own [unitsTall], so [SceneSpace.CAR_BASE_SCALE] is a single number for the family and a unit never means two sizes.
 * The cars stand [unitsTall] 46.6, the bus 61 (the size table's rows, decision 123).
 *
 * They also share the whole vertical layout of the cabin -- the belt the door is redrawn from, the sill the seated people
 * stand on and their size, 90 % of a pedestrian (decision 122) -- and therefore both seat positions. Only the plan changes:
 * length, roof line, wheelbase, where the glass begins and ends. A seated person is consequently the same size in every
 * car and in the bus.
 *
 * Ground contact is [SceneObjectRenderer.VEHICLE_GROUND_Y_UNITS] for all of them and the lamps are the *same four sprites*
 * on every body -- see [lampFrontXUnits].
 *
 * ### Two papers, glass behind, and the pane is not the sprite
 *
 * A car is a cut-out of two papers -- a white cabin over a light grey slab, each over its under-paper, one tinted mask --
 * with the panes cut through both, a sheet of glass **behind** them, cream frames round the panes and paper bumpers at the
 * ends, and two whole discs glued **in front** for the wheels. The glass sprite is bigger than the pane it fills, grown
 * past every edge of the hole so no seam opens between the papers: [glassSpriteXUnits] is where the sprite is *blitted*
 * and [paneXUnits] / [paneWidthUnits] the cabin's two panes, the hole a seated person is seen through.
 */
internal enum class CarShell(
    val bodyRes: Int,
    val glassRes: Int,
    /**
     * The snow lying on this body's roof under the winter palette (decision 116): fixed art in the roof snow's three
     * tones, cut to the roof, blitted at [snowXUnits], [snowYUnits].
     */
    val snowRes: Int,
    /** The cream frames round this body's panes, fixed art, blitted at [framesXUnits], [framesYUnits] over the people. */
    val framesRes: Int,
) {
    /** The compact: 92 units, the shortest, a hatch tail. */
    COMPACT(R.drawable.car_body_compact, R.drawable.car_window_compact, R.drawable.car_body_compact_snow, R.drawable.car_frames_compact),

    /** The saloon: 108 units, three boxes, the family's reference length. */
    SALOON(R.drawable.car_body_saloon, R.drawable.car_window_saloon, R.drawable.car_body_saloon_snow, R.drawable.car_frames_saloon),

    /**
     * The estate: 124 units, and the length is the requirement rather than a side effect -- at the saloon's 108 it would
     * not be visibly the longer car it is supposed to be (`VehiclePedestrianScaleTest` keeps it at least 10 % longer). Its
     * glass spans three panes; [paneWidthUnits] spans the cabin's two, the load bay's own window is not cabin glazing.
     */
    ESTATE(R.drawable.car_body_estate, R.drawable.car_window_estate, R.drawable.car_body_estate_snow, R.drawable.car_frames_estate),

    /** The bus (decision 123): 210 units, 61 tall, a driver and five passengers. */
    BUS(R.drawable.bus_body, R.drawable.bus_window, R.drawable.bus_body_snow, NO_FRAMES_DRAWING);

    /** Blit origin of the body sprite: its SVG viewBox minimum, in local scene units. */
    val bodyXUnits: Float get() = VehicleShapeTable.BODY_X_UNITS[ordinal]
    val bodyYUnits: Float get() = VehicleShapeTable.BODY_Y_UNITS[ordinal]

    /** Roof to wheel contact. Drives this body's metres through [SceneSpace.CAR_UNIT_METRES]. */
    val unitsTall: Float get() = VehicleShapeTable.UNITS_TALL[ordinal]

    /** Nose to tail of the painted shell, the dimension two vehicles' lengths are compared by. */
    val lengthUnits: Float get() = VehicleShapeTable.LENGTH_UNITS[ordinal]

    /** Blit origin of the glass sprite: its SVG viewBox minimum, **not** a pane's own edge. */
    val glassSpriteXUnits: Float get() = VehicleShapeTable.GLASS_X_UNITS[ordinal]
    val glassSpriteYUnits: Float get() = VehicleShapeTable.GLASS_Y_UNITS[ordinal]

    /** The cabin's two panes, front and side, the hole a seated person is seen through: left edge and width. The tests' measure. */
    val paneXUnits: Float get() = paneMinX(0)
    val paneWidthUnits: Float get() = paneMaxX(1) - paneMinX(0)

    /** How far this body's seats sit from the family's ([SceneObjectRenderer.CAR_HEAD_X_UNITS]), in local units. */
    val seatOffsetXUnits: Float get() = VehicleShapeTable.SEAT_OFFSET_X_UNITS[ordinal]
    val wheelFrontXUnits: Float get() = VehicleShapeTable.WHEEL_FRONT_X_UNITS[ordinal]
    val wheelRearXUnits: Float get() = VehicleShapeTable.WHEEL_REAR_X_UNITS[ordinal]

    /** The middle of the roof's flat run, and its top: a light bar or a taxi sign stands there. */
    val roofCentreXUnits: Float get() = VehicleShapeTable.ROOF_CENTRE_X_UNITS[ordinal]
    val roofYUnits: Float get() = VehicleShapeTable.ROOF_Y_UNITS[ordinal]

    /** The belt: the body's paper from here to the seated people's sill is drawn again over their shoulders. */
    val beltYUnits: Float get() = VehicleShapeTable.BELT_Y_UNITS[ordinal]

    /** Where the police stripe and the taxi's chequer stand along the doors. */
    val liveryYUnits: Float get() = VehicleShapeTable.LIVERY_Y_UNITS[ordinal]

    /** The nose and the tail, where the paper bumpers stand. */
    val noseXUnits: Float get() = VehicleShapeTable.NOSE_X_UNITS[ordinal]
    val tailXUnits: Float get() = VehicleShapeTable.TAIL_X_UNITS[ordinal]

    /**
     * Where the two shared lamp lenses land. Each body bakes no housing of its own: `car_lamp_front`/`car_lamp_rear` are
     * blitted there -- one pair of sprites for every body and the fire engine.
     */
    val lampFrontXUnits: Float get() = VehicleShapeTable.LAMP_FRONT_X_UNITS[ordinal]
    val lampFrontYUnits: Float get() = VehicleShapeTable.LAMP_FRONT_Y_UNITS[ordinal]
    val lampRearXUnits: Float get() = VehicleShapeTable.LAMP_REAR_X_UNITS[ordinal]
    val lampRearYUnits: Float get() = VehicleShapeTable.LAMP_REAR_Y_UNITS[ordinal]

    /** Blit origin of [snowRes]. */
    val snowXUnits: Float get() = VehicleShapeTable.SNOW_X_UNITS[ordinal]
    val snowYUnits: Float get() = VehicleShapeTable.SNOW_Y_UNITS[ordinal]

    /** Blit origin of [framesRes]. */
    val framesXUnits: Float get() = VehicleShapeTable.FRAMES_X_UNITS[ordinal]
    val framesYUnits: Float get() = VehicleShapeTable.FRAMES_Y_UNITS[ordinal]

    /** The panes, each an outline of (x, y) pairs: framed in cream by [framesRes], the bus's by the renderer. */
    val panes: Array<FloatArray> get() = VehicleShapeTable.PANES[ordinal]

    /** This body's real-world height, from the one metre-per-unit the family shares. The tests' measure. */
    val metresTall: Float get() = SceneSpace.CAR_UNIT_METRES * unitsTall

    /** The ground shadow's half-length: it is the vehicle's own footprint, not a shared 40. */
    val shadowHalfLengthUnits: Float get() = lengthUnits * 0.42f

    private fun paneMinX(i: Int): Float {
        val p = VehicleShapeTable.PANES[ordinal][i]
        var m = Float.MAX_VALUE
        for (k in p.indices step 2) m = minOf(m, p[k])
        return m
    }

    private fun paneMaxX(i: Int): Float {
        val p = VehicleShapeTable.PANES[ordinal][i]
        var m = -Float.MAX_VALUE
        for (k in p.indices step 2) m = maxOf(m, p[k])
        return m
    }

    companion object {

        /**
         * The body of a slot's own vehicle -- **a pure function of the vehicle's own identity**,
         * and that is the whole requirement. The renderer keeps it on the slot's runtime and draws
         * it only while the slot holds no card; a slot on the road holds one, and wears the card's
         * body ([VehicleDeck.shellOf], decision 123). The tests read it as the slots' own deal.
         *
         * A car must not change model while it crosses the screen, while the home screen is
         * swiped, or when another car enters or leaves the frame. The way to fail that is to
         * index a rotation by position in a list the visibility pass rebuilds (`i % visibleCount`
         * over a per-frame filter changes as the filter does). So the body comes from
         * [CarObject.laneYFraction] and [CarObject.startDelaySeconds], the two fields that are
         * fixed when the candidate is generated and never touched again, and `CarRuntime`
         * resolves it **once**, at construction, so nothing per-frame can reach it at all.
         *
         * ### Why a table, and what the arithmetic allows
         *
         * A plain multiply-and-modulo would deal the bodies out as a strict A/B/C cycle down a
         * lane's queue, and a hash does no better: **the two fields carry exactly ten distinct
         * values between them**, and a hash cannot make ten items land three-three-and-a-bit. A
         * lane is one of two constants and a start delay is one of
         * [SceneObjectCatalog.CAR_SLOTS_PER_LANE] points on an arithmetic progression, both fixed
         * for every theme the app ships, so a hash does not sample a distribution -- it deals one
         * fixed hand (a 32-bit avalanche modulo three deals **five saloons, three estates and two
         * compacts**).
         *
         * So the choice is a **table**, because with ten slots the distribution is not a matter of
         * mixing quality but of arithmetic: three of each car and the bus (decision 123) is the most
         * even deal that exists, and the only way to get it is to write it down. [DEAL] is that deal.
         *
         * ### Why the bus takes the first slot of the near lane
         *
         * Because the liveried types do not rotate. A taxi is always a [COMPACT] and a police car
         * always a [SALOON], so among slots that carry one of each the compact and the saloon
         * arrive with a body already spoken for; the slot the bus takes would be the estate's fourth,
         * so the three cars stay roughly equal across the slots. A special vehicle in that slot
         * keeps its own body here.
         *
         * ### Why the order inside the table is not a cycle
         *
         * A balanced deal laid out as A/B/C repeating would be balanced and would read as a
         * pattern. [DEAL] is ordered so that **no lane repeats a
         * body in consecutive queue positions**, **each lane carries all three bodies**, and **the
         * two lanes never hold the same body at the same queue position**. Those three properties
         * are asserted in `VehicleShellRotationTest` rather than trusted to the eye.
         */
        fun forCar(spec: CarObject): CarShell = when (spec.type) {
            CarType.TAXI -> COMPACT
            CarType.POLICE -> SALOON
            // The fire engine has its own body and never reads this; SALOON is returned only so
            // the function is total.
            CarType.FIRE_TRUCK -> SALOON
            // The ambulance is drawn from shapes and never reads a body either: a random theme can store one
            // ([RandomSceneGenerator.generateLayout]), and its slot on the road drives the deck's card.
            CarType.AMBULANCE -> ESTATE
            CarType.PLAIN -> DEAL[SceneObjectCatalog.candidateIndexOf(spec)]
        }

        /**
         * The deal, indexed by [SceneObjectCatalog.candidateIndexOf].
         *
         * Read as two lanes of five: the near lane is bus, saloon, estate, compact, saloon and
         * the far lane compact, estate, saloon, estate, compact. The bus, three estates, three
         * saloons, three compacts.
         */
        private val DEAL = arrayOf(
            BUS, COMPACT, //    queue slot 0: near, far
            SALOON, ESTATE, //  queue slot 1
            ESTATE, SALOON, //  queue slot 2
            COMPACT, ESTATE, // queue slot 3
            SALOON, COMPACT, // queue slot 4
        )
    }
}
