package com.paperscrape.livewallpaper.engine

import com.paperscrape.livewallpaper.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The meadow's flowers, a toggle that decays quietly when it stops reaching its theme, and a saved theme of a version that
 * had balloons.
 */
class SceneContentV27Test {

    // --- Flowers ------------------------------------------------------------------------------

    @Test
    fun `flowers are off by default and on in spring`() {
        assertFalse(
            "flowers must be opt-in like every other decoration",
            SceneCustomization.DEFAULT.flowersEnabled,
        )
        assertTrue(
            "spring without flowers is a green summer",
            defaultCustomizationFor("spring").flowersEnabled,
        )
    }

    @Test
    fun `no other theme turns flowers on`() {
        for (theme in ThemeCatalog.ALL.filter { it.id != "spring" }) {
            assertFalse(
                "${theme.id} enables flowers by default",
                defaultCustomizationFor(theme.id).flowersEnabled,
            )
        }
    }

    @Test
    fun `flowers survive a theme json round trip and default off in older payloads`() {
        val saved = defaultCustomizationFor("spring")
        assertTrue(sceneCustomizationFromJson(org.json.JSONObject(saved.toJson().toString())).flowersEnabled)

        val older = org.json.JSONObject(saved.toJson().toString())
        older.remove("flowersEnabled")
        assertFalse(
            "a theme saved before flowers existed must not acquire them",
            sceneCustomizationFromJson(older).flowersEnabled,
        )
    }

    // --- Which clump --------------------------------------------------------------------------

    @Test
    fun `the seasonal palette picks the clump and the flowers switch does not`() {
        val plain = defaultCustomizationFor("spring")
        assertEquals(
            "no seasonal palette means the meadow is in flower",
            R.drawable.ground_flowers_bloom,
            SceneObjectRenderer.groundFlowerSprite(plain),
        )
        assertEquals(
            "an autumn scene with flowers on gets the clump gone over, not midsummer blooms",
            R.drawable.ground_flowers_dry,
            SceneObjectRenderer.groundFlowerSprite(plain.copy(fallColorsEnabled = true)),
        )
        assertEquals(
            "winter takes the dry clump too: seed heads out of the snow, not a third drawing",
            R.drawable.ground_flowers_dry,
            SceneObjectRenderer.groundFlowerSprite(plain.copy(winterColorsEnabled = true)),
        )
    }

    @Test
    fun `flowersEnabled says whether, never which`() {
        // The whole point of hanging the choice on the palette: the clump has no preference, no menu
        // entry and no backup field of its own, so `flowersEnabled` has to stay a pure on/off. If
        // turning the flowers off and on again could change *which* clump is drawn, it would be a
        // second seasonal control.
        for (theme in ThemeCatalog.ALL) {
            val c = defaultCustomizationFor(theme.id)
            assertEquals(
                "${theme.id}: the switch moved the drawing",
                SceneObjectRenderer.groundFlowerSprite(c.copy(flowersEnabled = false)),
                SceneObjectRenderer.groundFlowerSprite(c.copy(flowersEnabled = true)),
            )
        }
    }

    // --- No balloons --------------------------------------------------------------------------

    @Test
    fun `a saved theme carrying a balloons block loads without one`() {
        // A theme saved with balloons carries the key. Reading has to ignore it rather than fail,
        // and nothing may come back carrying it.
        val payload = org.json.JSONObject(SceneCustomization.DEFAULT.toJson().toString())
        payload.put("balloons", org.json.JSONObject().put("visible", true).put("density", 0.9))
        val restored = sceneCustomizationFromJson(payload)
        assertFalse(restored.toJson().has("balloons"))
    }

    // --- The building hierarchy ---------------------------------------------------------------

    /**
     * **The tower over the shops, and the shops under a large house, as drawn.**
     *
     * Read off `SceneVariant.metresTall`, which declares what the pieces draw: the restaurant, a
     * single-storey pavilion, **4.78 m**, the bar its taller deal, **6.24 m** (its other draws
     * 4.53 m), against a large house's 7.60 m (its deals draw 7.17 to 10.85 m) and a tower's
     * 15.6 m. The shops are kept as they are drawn, shorter than a large house, so a redraw that
     * makes a shop out-top a house moves this test's line.
     *
     * `BuildingHeightDeclarationTest` holds each declaration to the figures the pieces draw, so the
     * hierarchy asserted here is the one the scene shows.
     */
    @Test
    fun `the tower out-tops the shops, and the shops no longer out-top the houses`() {
        val largeHouse = SceneSpace.SceneVariant.HOUSE_LARGE.metresTall
        for (shop in listOf(SceneSpace.SceneVariant.BAR, SceneSpace.SceneVariant.RESTAURANT)) {
            assertTrue(
                "$shop is a single-storey pavilion since v5.0 and is shorter than a large house",
                shop.metresTall < largeHouse,
            )
        }
        assertTrue(
            "a tower should out-top the shops in front of it",
            SceneSpace.SceneVariant.TOWER.metresTall > SceneSpace.SceneVariant.RESTAURANT.metresTall,
        )
    }
}
