package com.paperscrape.livewallpaper.engine

/**
 * Where every part of the cars and the bus stands, in the vehicle's units (nose at -x, the road at y 37), written by
 * `tools/assets/vehicles/build_cars.py` from the drawings it draws (decisions 121 to 123): do not edit by hand, run the
 * generator. Each array holds one value a body, in [CarShell]'s order -- the compact, the saloon, the estate, the bus.
 */
internal object VehicleShapeTable {
    /** The share of a pedestrian a seated person is drawn at (decision 122). */
    const val SEATED_SHARE = 0.9f

    /** How much lower than a full-size occupant's the seated people's sill is, in units. */
    const val SILL_DROP_UNITS = 3.5f

    /** The wheels' radius, in units. */
    const val WHEEL_RADIUS_UNITS = 9.0f

    /** The body sprite's blit origin: its SVG viewBox minimum. */
    val BODY_X_UNITS = floatArrayOf(-48.0f, -56.0f, -64.0f, -106.0f)
    val BODY_Y_UNITS = floatArrayOf(-10.0f, -10.0f, -10.0f, -25.0f)
    /** The glass sprite's blit origin. */
    val GLASS_X_UNITS = floatArrayOf(-32.0f, -34.0f, -33.0f, -106.0f)
    val GLASS_Y_UNITS = floatArrayOf(-8.0f, -8.0f, -8.0f, -19.0f)
    /** The roof snow's blit origin. */
    val SNOW_X_UNITS = floatArrayOf(-20.0f, -22.0f, -21.0f, -100.0f)
    val SNOW_Y_UNITS = floatArrayOf(-16.0f, -16.0f, -16.0f, -30.0f)
    /** The panes' cream frames' blit origin. */
    val FRAMES_X_UNITS = floatArrayOf(-33.0f, -35.0f, -34.0f, 0.0f)
    val FRAMES_Y_UNITS = floatArrayOf(-9.0f, -9.0f, -9.0f, 0.0f)
    /** Roof to wheel contact. */
    val UNITS_TALL = floatArrayOf(46.6f, 46.6f, 46.6f, 61.0f)
    /** Where the body's ink ends below: the floor a wheelless car stands on. */
    val INK_BOTTOM_Y_UNITS = floatArrayOf(31.67f, 31.67f, 31.33f, 31.67f)
    /** Nose to tail. */
    val LENGTH_UNITS = floatArrayOf(92.0f, 108.0f, 124.0f, 210.0f)
    /** The nose and the tail, where the paper bumpers stand. */
    val NOSE_X_UNITS = floatArrayOf(-47.0f, -55.0f, -63.0f, -105.0f)
    val TAIL_X_UNITS = floatArrayOf(45.0f, 53.0f, 61.0f, 105.0f)
    /** The wheels' centres. */
    val WHEEL_FRONT_X_UNITS = floatArrayOf(-30.0f, -37.0f, -41.0f, -74.0f)
    val WHEEL_REAR_X_UNITS = floatArrayOf(30.0f, 37.0f, 40.0f, 70.0f)
    /** How far this cabin's seats sit from the family's. */
    val SEAT_OFFSET_X_UNITS = floatArrayOf(2.0f, 0.0f, 1.0f, 0.0f)
    /** The belt: the door is redrawn from here down over the seated shoulders. */
    val BELT_Y_UNITS = floatArrayOf(12.9f, 12.9f, 12.9f, 12.9f)
    /** Where the police stripe and the taxi's chequer stand. */
    val LIVERY_Y_UNITS = floatArrayOf(14.9f, 14.9f, 14.9f, 14.9f)
    /** The roof's top, where the light bar and the sign stand. */
    val ROOF_Y_UNITS = floatArrayOf(-9.6f, -9.6f, -9.6f, -24.0f)
    /** The middle of the roof's flat run. */
    val ROOF_CENTRE_X_UNITS = floatArrayOf(6.2f, 4.2f, 18.96f, 2.25f)
    /** Where the two shared lamp lenses land. */
    val LAMP_FRONT_X_UNITS = floatArrayOf(-47.8f, -55.8f, -63.8f, -105.8f)
    val LAMP_FRONT_Y_UNITS = floatArrayOf(15.9f, 15.9f, 15.9f, 15.9f)
    val LAMP_REAR_X_UNITS = floatArrayOf(42.0f, 50.0f, 58.0f, 102.0f)
    val LAMP_REAR_Y_UNITS = floatArrayOf(14.4f, 14.4f, 14.4f, 14.9f)
    /** The paper bumpers' top and bottom. */
    val BUMPER_TOP_Y_UNITS = floatArrayOf(23.5f, 23.5f, 23.5f, 23.5f)
    val BUMPER_BOTTOM_Y_UNITS = floatArrayOf(28.5f, 28.5f, 28.5f, 28.5f)

    /** Each body's panes, every pane its outline (x, y pairs): the holes the cream frames go round. */
    val PANES: Array<Array<FloatArray>> = arrayOf(
        arrayOf(floatArrayOf(-29.18f, 12.9f, -13.18f, -6.0f, 3.0f, -6.0f, 3.0f, 12.9f), floatArrayOf(6.0f, -6.0f, 23.18f, -6.0f, 32.17f, 11.4f, 32.17f, 12.9f, 6.0f, 12.9f)),
        arrayOf(floatArrayOf(-31.18f, 12.9f, -15.18f, -6.0f, 1.0f, -6.0f, 1.0f, 12.9f), floatArrayOf(4.0f, -6.0f, 21.18f, -6.0f, 29.18f, 12.9f, 4.0f, 12.9f)),
        arrayOf(floatArrayOf(-30.18f, 12.9f, -14.18f, -6.0f, 2.0f, -6.0f, 2.0f, 12.9f), floatArrayOf(5.0f, -6.0f, 25.78f, -6.0f, 25.78f, 12.9f, 5.0f, 12.9f), floatArrayOf(28.78f, -6.0f, 49.0f, -6.0f, 54.0f, 8.9f, 54.0f, 12.9f, 28.78f, 12.9f)),
        arrayOf(floatArrayOf(-103.5f, 12.9f, -98.0f, -17.0f, -80.0f, -17.0f, -80.0f, 12.9f), floatArrayOf(-72.0f, -6.0f, -46.0f, -6.0f, -46.0f, 12.9f, -72.0f, 12.9f), floatArrayOf(-40.0f, -6.0f, -14.0f, -6.0f, -14.0f, 12.9f, -40.0f, 12.9f), floatArrayOf(-8.0f, -6.0f, 18.0f, -6.0f, 18.0f, 12.9f, -8.0f, 12.9f), floatArrayOf(24.0f, -6.0f, 50.0f, -6.0f, 50.0f, 12.9f, 24.0f, 12.9f), floatArrayOf(56.0f, -6.0f, 82.0f, -6.0f, 82.0f, 12.9f, 56.0f, 12.9f)),
    )
}
