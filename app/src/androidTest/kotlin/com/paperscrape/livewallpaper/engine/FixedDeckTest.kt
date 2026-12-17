package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The listener the test APK's manifest names ran before the tests ([FixedDeckListener]): without it every golden with a
 * road would draw another deck each run, and fail by chance.
 */
class FixedDeckTest {
    @Test
    fun everyInstrumentedRunDealsTheFleetFromTheFixedSeed() {
        assertEquals(FixedDeckListener.SEED, SceneRandom.deckSeed)
        assertEquals(FixedDeckListener.SEED, VehicleDeck.newSeed())
    }
}
