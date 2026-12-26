package com.paperscrape.livewallpaper.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * **The first frame's stretches are asked for where the frame starts** (`EndlessStreet.warm`, decision 143): the stretches
 * the street asks of its builder when the wallpaper starts or the theme changes are the ones its first frame shows, at any
 * point of the scene, either way along it, with the swipe moved and at every *Parallax strength*. Asked for the wrong ones,
 * the first frame would build its own on the drawing thread. And no stretch is built twice, by the two threads together nor
 * by one: once the builder has done, the street has built each stretch the frame shows and the one asked for on either side
 * once, and no other.
 */
@RunWith(AndroidJUnit4::class)
class EndlessFirstStretchesTest {
    @Test
    fun the_stretches_asked_for_first_are_the_first_frames() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val noon = SunPositionCalculator.compute(hour24 = 12f)
        val wrong = ArrayList<String>()
        var cases = 0
        val keptSeed = SceneState.seed
        val keptPosition = SceneState.position
        try {
            for (position in doubleArrayOf(0.0, 0.37, 5.9, 123.25, -7.6, 40_000.5)) {
                for (strength in floatArrayOf(0.5f, 1f, 1.37f, 2f)) {
                    for (offset in floatArrayOf(0f, 0.31f, 1f)) {
                        for (theme in listOf("autumn", "sunset")) {
                            SceneState.setForTest(77, position)
                            val renderer = PaperRenderer(720, 1440, context).apply {
                                this.theme = ThemeCatalog.byId(theme)
                                sceneCustomization = defaultCustomizationFor(theme)
                                parallaxStrength = strength
                                swipeScrollEnabled = true
                                homeScreenOffset = offset
                                scrollSpeed = 0f
                            }
                            renderer.draw(SceneGolden.BlankTarget, noon, SceneTime(120.0), 1f / 30f)
                            val street = checkNotNull(renderer.endlessStreetForTest()) { "no endless street" }
                            val shown = street.shown
                            val drawn = street.copy(0) to street.copy(shown - 1)
                            val asked = street.warmedFirst to street.warmedLast
                            cases++
                            if (drawn != asked) wrong += "$theme at $position, strength $strength, offset $offset: drew $drawn, asked $asked"
                            street.awaitReadyForTest(10_000)
                            // The stretches shown, the one after, and the one before while the ring has room for both (`prepare`).
                            val askedCount = shown + 1 + (if (shown + 2 <= EndlessStreet.RING) 1 else 0)
                            if (street.built != askedCount) wrong += "$theme at $position, strength $strength, offset $offset: ${street.built} stretches built for $askedCount asked for"
                        }
                    }
                }
            }
        } finally {
            SceneState.setForTest(keptSeed, keptPosition)
        }
        assertEquals("first frames whose stretches were not the ones asked for, or built twice (of $cases)", emptyList<String>(), wrong)
    }

    /**
     * **A street left for a new theme is served no more** (`EndlessStreet.retire`, called by the renderer when the theme
     * changes): the old street's stretches asked for ahead and not built yet are never built, so the builder goes to the new
     * street's first stretches at once. Once those are ready, and a second after, the old street has built at most the one
     * stretch the builder may have been building when the theme changed.
     */
    @Test
    fun a_street_left_for_a_new_theme_is_served_no_more() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val noon = SunPositionCalculator.compute(hour24 = 12f)
        val late = ArrayList<String>()
        val keptSeed = SceneState.seed
        val keptPosition = SceneState.position
        try {
            for (position in doubleArrayOf(0.0, 5.9, 123.25)) {
                SceneState.setForTest(77, position)
                val renderer = PaperRenderer(720, 1440, context).apply {
                    theme = ThemeCatalog.byId("autumn")
                    sceneCustomization = defaultCustomizationFor("autumn")
                    scrollSpeed = 0f
                }
                renderer.draw(SceneGolden.BlankTarget, noon, SceneTime(120.0), 1f / 30f)
                val old = checkNotNull(renderer.endlessStreetForTest()) { "no endless street" }
                val builtAtChange = old.built
                renderer.theme = ThemeCatalog.byId("sunset")
                renderer.sceneCustomization = defaultCustomizationFor("sunset")
                renderer.draw(SceneGolden.BlankTarget, noon, SceneTime(120.0), 1f / 30f)
                val now = checkNotNull(renderer.endlessStreetForTest()) { "no endless street" }
                check(now !== old) { "the theme changed and the street did not" }
                now.awaitReadyForTest(10_000)
                Thread.sleep(1_000)
                if (old.built > builtAtChange + 1) late += "at $position: ${old.built - builtAtChange} of the old street's stretches built after the change"
            }
        } finally {
            SceneState.setForTest(keptSeed, keptPosition)
        }
        assertEquals("old streets still served after a change of theme", emptyList<String>(), late)
    }
}
