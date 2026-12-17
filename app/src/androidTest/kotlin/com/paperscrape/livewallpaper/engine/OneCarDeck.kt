package com.paperscrape.livewallpaper.engine

/**
 * **A test that draws one vehicle of a given kind gets that vehicle from the deck.** On the road every slot drives the
 * card the fleet's deck deals it ([VehicleDeck], decision 123), not the type its [CarObject] names, and the instrumented
 * run deals from one seed ([FixedDeckListener]). So a layout of one car would draw the deck's first card, whatever the car
 * says. [around] builds the renderer under a seed whose first card is that car's own -- its type, and for a plain car its
 * body ([CarShell.forCar]) -- and puts the run's seed back after.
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
}
