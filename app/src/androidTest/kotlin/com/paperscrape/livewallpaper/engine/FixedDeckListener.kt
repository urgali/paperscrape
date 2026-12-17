package com.paperscrape.livewallpaper.engine

import org.junit.runner.Description
import org.junit.runner.notification.RunListener

/**
 * **The instrumented tests' fleet deals from one seed** ([SceneRandom.deckSeed]): installed for every run by the test
 * APK's manifest (`src/androidTest/AndroidManifest.xml`), before the first test.
 *
 * In the app each renderer draws a new deck (decision 123: the vehicles keep the deck, not the dice), so which
 * vehicle is on the road, and what it draws and allocates, changes from one renderer to the next. A golden, a count of
 * draw calls or of allocations (`FrameAllocationTest`) compares one frame with another: it fixes the seed rather than
 * widening a tolerance, because a different vehicle is a different picture, not a small difference of one.
 * `FixedDeckTest` holds that the listener ran.
 */
class FixedDeckListener : RunListener() {
    override fun testRunStarted(description: Description?) {
        SceneRandom.deckSeed = SEED
    }

    companion object {
        /** The seed every instrumented test's deck is dealt from. */
        const val SEED = 52_400
    }
}
