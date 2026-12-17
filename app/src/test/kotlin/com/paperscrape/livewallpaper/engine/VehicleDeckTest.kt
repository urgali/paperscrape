package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fleet's deck (decision 123, [VehicleDeck]): ten cards, every vehicle at every amount, never two of a special one on the
 * road, the order the seed's and not the theme's.
 */
class VehicleDeckTest {

    private val specials = setOf(VehicleDeck.BUS, VehicleDeck.POLICE, VehicleDeck.TAXI, VehicleDeck.FIRE, VehicleDeck.AMBULANCE)

    @Test
    fun `the deck holds the five special vehicles once and five plain cars`() {
        for (seed in 0 until 500) {
            val order = VehicleDeck(seed, 10).orderForTests().toList()
            assertEquals(VehicleDeck.CARDS, order.size)
            for (s in specials) assertEquals("seed $seed", 1, order.count { it == s })
            assertEquals(listOf(0, 0, 1, 1, 2), order.filter { it !in specials }.sorted())
        }
    }

    @Test
    fun `with one car on the road every vehicle comes in its turn, one a pass`() {
        for (seed in 0 until 200) {
            val deck = VehicleDeck(seed, 10)
            val seen = (0 until VehicleDeck.CARDS).map { deck.deal(3) }
            assertEquals("seed $seed", deck.orderForTests().toList(), seen)
        }
    }

    @Test
    fun `a card is on the road in one slot at a time, so never two of a special vehicle`() {
        for (seed in 0 until 200) {
            val deck = VehicleDeck(seed, 10)
            val onRoad = IntArray(10) { deck.deal(it) }
            assertEquals(deck.orderForTests().sorted(), onRoad.sorted())
            // Each slot wraps in turn, many times: the road keeps ten distinct positions of the order.
            val rnd = kotlin.random.Random(seed)
            repeat(400) {
                val slot = rnd.nextInt(10)
                onRoad[slot] = deck.deal(slot)
                for (s in specials) assertTrue("seed $seed: ${onRoad.toList()}", onRoad.count { it == s } <= 1)
            }
        }
    }

    @Test
    fun `a slot that leaves gives its card back for the next deal`() {
        val deck = VehicleDeck(7, 10)
        val order = deck.orderForTests()
        val first = deck.deal(0)
        assertEquals(order[0], first)
        deck.giveBack(0)
        // The cursor moved on: the next deal is the second card, and the first comes back after the round.
        assertEquals(order[1], deck.deal(1))
        val rest = (2 until VehicleDeck.CARDS).map { deck.deal(1) }
        assertEquals(order.toList().subList(2, VehicleDeck.CARDS), rest)
        assertEquals(order[0], deck.deal(1))
    }

    @Test
    fun `the order is the seed's, not the theme's`() {
        val orders = (0 until 50).map { VehicleDeck(it, 10).orderForTests().toList() }.toSet()
        assertTrue("${orders.size} orders of 50 seeds", orders.size > 40)
        assertNotEquals(VehicleDeck(1, 10).orderForTests().toList(), VehicleDeck(2, 10).orderForTests().toList())
    }

    @Test
    fun `each card draws the vehicle it names`() {
        assertEquals(CarType.AMBULANCE, VehicleDeck.typeOf(VehicleDeck.AMBULANCE))
        assertEquals(CarType.FIRE_TRUCK, VehicleDeck.typeOf(VehicleDeck.FIRE))
        assertEquals(CarType.POLICE, VehicleDeck.typeOf(VehicleDeck.POLICE))
        assertEquals(CarType.TAXI, VehicleDeck.typeOf(VehicleDeck.TAXI))
        assertEquals(CarShell.BUS, VehicleDeck.shellOf(VehicleDeck.BUS))
        assertEquals(CarType.PLAIN, VehicleDeck.typeOf(VehicleDeck.BUS))
        assertEquals(CarShell.COMPACT, VehicleDeck.shellOf(VehicleDeck.TAXI))
        assertEquals(CarShell.SALOON, VehicleDeck.shellOf(VehicleDeck.POLICE))
        for (plain in listOf(VehicleDeck.COMPACT, VehicleDeck.SALOON, VehicleDeck.ESTATE)) {
            assertEquals(CarType.PLAIN, VehicleDeck.typeOf(plain))
        }
    }
}
