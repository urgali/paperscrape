package com.paperscrape.livewallpaper.engine

import android.content.Context

/**
 * **A test that draws one vehicle of a given kind gets that vehicle from the deck.** On the road every slot drives the
 * card the fleet's deck deals it ([VehicleDeck], decision 123), not the type its [CarObject] names, and the instrumented
 * run deals from one seed ([FixedDeckListener]). So a layout of one car would draw the deck's first card, whatever the car
 * says. [around] builds the renderer under a seed whose first card is that car's own -- its type, and for a plain car its
 * body ([CarShell.forCar]) -- and puts the run's seed back after. [stoppedCarRenderer] draws one such car, standing.
 */
internal object OneCarDeck {

    /** The card that draws [car] as its spec says: its type, and a plain car's body. */
    fun cardFor(car: CarObject): Int = when (car.type) {
        CarType.POLICE -> VehicleDeck.POLICE
        CarType.TAXI -> VehicleDeck.TAXI
        CarType.FIRE_TRUCK -> VehicleDeck.FIRE
        CarType.AMBULANCE -> VehicleDeck.AMBULANCE
        CarType.PLAIN -> when (CarShell.forCar(car)) {
            CarShell.COMPACT -> VehicleDeck.COMPACT
            CarShell.SALOON -> VehicleDeck.SALOON
            CarShell.ESTATE -> VehicleDeck.ESTATE
            CarShell.BUS -> VehicleDeck.BUS
        }
    }

    /** The first seed whose deck deals [card] first: what a slot alone on the road drives. */
    fun seedDealing(card: Int): Int = (1..1_000_000).first { VehicleDeck(it, 1).orderForTests()[0] == card }

    /** [build] with the deck dealing the one car of [layout] as itself; a layout of more cars or none as the run deals it. */
    fun <T> around(layout: SceneObjectLayout, build: () -> T): T {
        val car = layout.cars.singleOrNull() ?: return build()
        val before = SceneRandom.deckSeed
        SceneRandom.deckSeed = seedDealing(cardFor(car))
        try {
            return build()
        } finally {
            SceneRandom.deckSeed = before
        }
    }

    /**
     * The renderer of one [type] car standing still in [lane] on an otherwise empty Sunset street, its cars shown at full
     * density and its people off, the deck dealing that car as itself ([around]).
     */
    fun stoppedCarRenderer(type: CarType, context: Context, lane: Float = SceneSpace.ROAD_LANE_NEAR_Y_FRACTION): SceneObjectRenderer {
        val defaults = defaultCustomizationFor(THEME_ID)
        val customization = defaults.copy(
            cars = defaults.cars.copy(visible = true, density = 1f),
            people = defaults.people.copy(visible = false),
        )
        val layout = SceneObjectLayout(
            staticObjects = emptyList(),
            cars = listOf(
                CarObject(
                    laneYFraction = lane,
                    speedFraction = 0f,
                    startDelaySeconds = -0.5f,
                    color = 0xFFB4513C.toInt(),
                    reverse = true,
                    type = type,
                ),
            ),
        )
        return around(layout) { SceneObjectRenderer(layout, customization, context, THEME_ID) }
    }

    private const val THEME_ID = "sunset"
}
