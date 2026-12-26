package com.paperscrape.livewallpaper.engine

import kotlin.random.Random

/**
 * Which vehicle drives in each slot of the road: **a deck of ten cards** (`DESIGN_NOTES.md` §12, decision 123: the
 * vehicles keep the deck, not the dice) -- the bus, the
 * police car, the taxi, the fire engine, the ambulance and five plain cars (compact, saloon, estate, compact, saloon) --
 * in a cyclic order shuffled once from [seed].
 *
 * A car that has just left the screen and wraps round its loop gives its card back and takes the next card of the order
 * that is not on the road; a slot that joins the road (the slider up, the dawn) takes one, a slot that leaves gives its
 * back. So **every vehicle drives at every amount above 0 %**: with one car on the road the cards come one a pass, each in
 * its turn; with all ten every card is on the road. A card is held by one slot at a time, so there is never more than one
 * of each special vehicle. Nothing changes on screen: a card changes only at the wrap, off screen, and the membership
 * only off screen.
 *
 * The slots keep their places and their speeds (the loop's spacing); what a slot's card does not say -- its colour, who
 * sits in it -- stays the slot's. The cards are never saved: a saved theme keeps its slots.
 *
 * **Allocates nothing after construction**: the order and the holders are arrays made here, for the renderer's life.
 */
internal class VehicleDeck(seed: Int, slots: Int) {

    /** The cards in their cyclic order. */
    private val order: IntArray

    /** Whether each position of [order] is on the road. */
    private val held = BooleanArray(CARDS)

    /** The position of [order] each slot holds, -1 none. */
    private val holding = IntArray(slots) { -1 }

    /** The position the next deal looks from. */
    private var cursor = 0

    init {
        val rnd = Random(seed)
        val cards = intArrayOf(BUS, POLICE, TAXI, FIRE, AMBULANCE, COMPACT, SALOON, ESTATE, COMPACT, SALOON)
        // Fisher-Yates, from the deck's own seed.
        for (i in cards.size - 1 downTo 1) {
            val j = rnd.nextInt(i + 1)
            val t = cards[i]; cards[i] = cards[j]; cards[j] = t
        }
        order = cards
    }

    /** [slot] gives back what it held and takes the next card of the order not on the road; returns that card. */
    fun deal(slot: Int): Int {
        giveBack(slot)
        for (k in 0 until CARDS) {
            val pos = (cursor + k) % CARDS
            if (!held[pos]) {
                held[pos] = true
                holding[slot] = pos
                cursor = (pos + 1) % CARDS
                return order[pos]
            }
        }
        return SALOON // more slots than cards: never with ten slots (a saved theme holds at most ten)
    }

    /** [slot] gives its card back to the deck. */
    fun giveBack(slot: Int) {
        val pos = holding[slot]
        if (pos >= 0) held[pos] = false
        holding[slot] = -1
    }

    /** The cards in their order, for the tests. */
    internal fun orderForTests(): IntArray = order.copyOf()

    companion object {
        const val COMPACT = 0
        const val SALOON = 1
        const val ESTATE = 2
        const val BUS = 3
        const val POLICE = 4
        const val TAXI = 5
        const val FIRE = 6
        const val AMBULANCE = 7

        /** How many cards the deck holds. */
        const val CARDS = 10

        /** A card's vehicle type. */
        fun typeOf(card: Int): CarType = when (card) {
            POLICE -> CarType.POLICE
            TAXI -> CarType.TAXI
            FIRE -> CarType.FIRE_TRUCK
            AMBULANCE -> CarType.AMBULANCE
            else -> CarType.PLAIN
        }

        /**
         * A card's body. The fire engine and the ambulance have none of the car bodies (each is drawn by its own code,
         * [CarType.FIRE_TRUCK], [CarType.AMBULANCE]); the estate stands in where a body is asked of them (their shadows and
         * lamps are their own).
         */
        fun shellOf(card: Int): CarShell = when (card) {
            COMPACT, TAXI -> CarShell.COMPACT
            SALOON, POLICE -> CarShell.SALOON
            BUS -> CarShell.BUS
            else -> CarShell.ESTATE
        }

        /**
         * A new deck's seed, for a renderer: drawn, not from the theme (nothing fixed by theme), unless a test fixed it
         * ([SceneRandom.deckSeed]).
         */
        fun newSeed(): Int = SceneRandom.deckSeed ?: Random.nextInt()
    }
}
