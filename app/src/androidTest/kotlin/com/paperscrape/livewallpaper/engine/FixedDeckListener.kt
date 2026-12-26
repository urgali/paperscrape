package com.paperscrape.livewallpaper.engine

import org.junit.runner.Description
import org.junit.runner.notification.RunListener

/**
 * **The instrumented tests' fleet deals from one seed** ([SceneRandom.deckSeed]), **and their scene is one** ([SceneRandom.sceneSeed]:
 * the scene's seed fixed, its position 0, no state file read or written): installed for every run by the test APK's manifest
 * (`src/androidTest/AndroidManifest.xml`), before the first test.
 *
 * In the app each renderer draws a new deck (decision 123: the vehicles keep the deck, not the dice), so which
 * vehicle is on the road, and what it draws and allocates, changes from one renderer to the next. A golden, a count of
 * draw calls or of allocations (`FrameAllocationTest`) compares one frame with another: it fixes the seed rather than
 * widening a tolerance, because a different vehicle is a different picture, not a small difference of one. So is the scene's seed: every stretch of the endless
 * scene -- its street, its hills, its mountains -- is salted from it (decision 143), and a different seed is another street.
 *
 * **And every test starts at the scene's start**: the place a renderer leaves is kept in the process ([SceneState.save],
 * decision 148: the next one goes on from there), so a test that scrolls would hand the test after it another street.
 * `FixedDeckTest` holds that the listener ran.
 */
class FixedDeckListener : RunListener() {
    override fun testRunStarted(description: Description?) {
        SceneRandom.deckSeed = SEED
        SceneRandom.sceneSeed = SCENE_SEED
    }

    override fun testStarted(description: Description?) {
        SceneState.setForTest(SCENE_SEED, 0.0)
    }

    companion object {
        /** The seed every instrumented test's deck is dealt from. */
        const val SEED = 52_400

        /** The scene's seed every instrumented test draws ([SceneState]). */
        const val SCENE_SEED = 61_200
    }
}
