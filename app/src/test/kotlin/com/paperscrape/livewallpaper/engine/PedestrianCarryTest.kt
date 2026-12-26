package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The umbrella appears and disappears out of sight, and in the rain everyone who can hold one does.
 *
 * The interesting one is the first. The cars have a rule -- membership changes only while nothing
 * of the thing is on screen -- and [CarSelection.offScreen]'s own doc says in as many words that it
 * forgives a pedestrian. An object appearing *in the hand of a figure already walking* is the case
 * that rule is for, so [PedestrianCarry.nextCarrying] applies it to the walkers; these tests are
 * what say it is the same rule rather than an approximation.
 *
 * The other half, who carries, is small, and deliberately so: there is no share, and in the rain
 * everybody who has a carry pose to be drawn in is carrying. `PedestrianCarryPopulationTest`
 * checks the rule on the streets the app actually builds and `PedestrianUmbrellaSceneTest` checks
 * that it reaches the pixels.
 */
class PedestrianCarryTest {

    // ---------------------------------------------------------------- who carries, and when

    @Test
    fun `nobody carries anything when it is not raining`() {
        for (canHold in listOf(true, false)) {
            assertFalse(
                "an umbrella in a clear sky is the defect, not the feature",
                PedestrianCarry.wantsUmbrella(raining = false, canHold = canHold),
            )
        }
    }

    /** **The rule, in one assertion**: rain, a pose to hold it in, and that is all. */
    @Test
    fun `everyone who can hold one carries it in the rain`() {
        assertTrue(
            "in the rain every walker who can hold an umbrella holds one",
            PedestrianCarry.wantsUmbrella(raining = true, canHold = true),
        )
    }

    /**
     * **`canHold` is the artwork's length and nothing else**: [PedestrianCarry.canHold] reads
     * `PeopleLayerTable.CARRY`'s own length, so a family drawn with a carry pose can hold an umbrella
     * without the rule being touched.
     *
     * What it pins is the same property from the other side: **every family the walk table has, the
     * carry table has**. There is no family the scene can put on the pavement that the
     * rain has no pose for, and a redraw that adds a fifth family without its carry pose fails here
     * rather than at an index out of bounds in a rainy frame on a device.
     */
    @Test
    fun `canHold is the artwork's own limit, not a rule about age`() {
        assertEquals(
            "a carry pose is shipped for every walking family: man, woman, boy, girl",
            PeopleLayerTable.WALK.size, PeopleLayerTable.CARRY.size,
        )
        assertEquals("which is four", 4, PeopleLayerTable.CARRY.size)
        assertTrue("the man has a pose", PedestrianCarry.canHold(0))
        assertTrue("the woman has a pose", PedestrianCarry.canHold(1))
        assertTrue("the boy has a pose", PedestrianCarry.canHold(2))
        assertTrue("and so does the girl", PedestrianCarry.canHold(3))
        assertFalse(
            "and a family the artwork does not have still cannot be drawn holding one",
            PedestrianCarry.canHold(PeopleLayerTable.CARRY.size),
        )
    }

    /**
     * A walker with no pose carries nothing however hard it is raining -- the other direction of
     * the rule, and the one that keeps `CARRY[kindIndex]` in bounds.
     */
    @Test
    fun `a walker with no carry pose never carries, in any weather`() {
        for (raining in listOf(true, false)) {
            assertFalse(
                "there is no pose to draw this walker holding one",
                PedestrianCarry.wantsUmbrella(raining = raining, canHold = false),
            )
        }
    }

    // ---------------------------------------------------------------- the off-screen rule
    //
    // That the rule can fire at all -- each walker has stretches of its loop with no copy on screen,
    // so an umbrella does go up -- is `PedestrianTileWrapTest`'s, through the draw pass's own cull
    // helpers.

    @Test
    fun `a walker with a copy on screen never changes what it is carrying`() {
        for (current in listOf(false, true)) {
            for (wanted in listOf(false, true)) {
                assertEquals(
                    "an umbrella may not open or close in front of the viewer",
                    current,
                    PedestrianCarry.nextCarrying(current = current, wanted = wanted, onScreen = true),
                )
            }
        }
    }

    @Test
    fun `a walker with nothing on screen takes up what the weather asks for`() {
        assertTrue(PedestrianCarry.nextCarrying(current = false, wanted = true, onScreen = false))
        assertFalse(PedestrianCarry.nextCarrying(current = true, wanted = false, onScreen = false))
        assertTrue(PedestrianCarry.nextCarrying(current = true, wanted = true, onScreen = false))
        assertFalse(PedestrianCarry.nextCarrying(current = false, wanted = false, onScreen = false))
    }

    // ---------------------------------------------------------------- the canopy's colour

    @Test
    fun `the palette uses every colour it declares`() {
        val used = (0..1000).map { PedestrianCarry.canopyColour(it / 1000f) }.toSet()
        assertEquals(
            "a colour nobody can be given is a colour that should not be declared",
            PedestrianCarry.PALETTE.toSet(), used,
        )
    }
}
