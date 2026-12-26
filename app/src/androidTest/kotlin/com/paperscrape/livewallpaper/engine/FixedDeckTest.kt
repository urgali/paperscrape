package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The listener the test APK's manifest names ran before the tests ([FixedDeckListener]): without it every golden with a
 * road would draw another deck each run, and every golden another scene, and fail by chance.
 */
class FixedDeckTest {
    @Test
    fun everyInstrumentedRunDealsTheFleetFromTheFixedSeed() {
        assertEquals(FixedDeckListener.SEED, SceneRandom.deckSeed)
        assertEquals(FixedDeckListener.SEED, VehicleDeck.newSeed())
    }

    @Test
    fun everyInstrumentedRunDrawsTheSceneOfTheFixedSeed() {
        assertEquals(FixedDeckListener.SCENE_SEED, SceneRandom.sceneSeed)
        SceneState.load(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext)
        assertEquals(FixedDeckListener.SCENE_SEED, SceneState.seed)
    }

    @Test
    fun aTestStartsAtTheScenesStartWhereverTheOneBeforeLeftIt() {
        assertEquals("this test's own start", 0.0, SceneState.position, 0.0)
        SceneState.save(5.9)
        FixedDeckListener().testStarted(null)
        assertEquals(0.0, SceneState.position, 0.0)
        assertEquals(FixedDeckListener.SCENE_SEED, SceneState.seed)
    }
}
