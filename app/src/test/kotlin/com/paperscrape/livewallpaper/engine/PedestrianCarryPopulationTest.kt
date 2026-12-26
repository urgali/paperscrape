package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * **The rule, on the streets this app actually builds.**
 *
 * [PedestrianCarryTest] checks [PedestrianCarry]'s predicates on arguments it invents. This checks
 * the rule on the twelve built-in themes' own populations, which is what is seen.
 *
 * ### Why the host, and what it cannot say
 *
 * Who carries is arithmetic over the population, so every theme at every density costs milliseconds
 * here instead of half an hour of phone. What it cannot say is whether a canopy becomes pixels:
 * that is `PedestrianUmbrellaSceneTest`, on the device, counting umbrellas against heads.
 */
class PedestrianCarryPopulationTest {

    private val themes = ThemeCatalog.ALL.map { it.id }

    /** One street: how many walkers it has, and how many of them have a pose to hold an umbrella in. */
    private class Street(val walkers: Int, val canHold: Int)

    /** The pavement the renderer builds for [themeId] at [density]. */
    private fun population(themeId: String, density: Float): List<Pedestrian> = PedestrianPopulation.build(
        seed = themeId.hashCode(),
        density = density,
        nearRowYFraction = SceneSpace.PAVEMENT_NEAR_Y_FRACTION,
        farRowYFraction = SceneSpace.PAVEMENT_FAR_Y_FRACTION,
    )

    private fun street(themeId: String, density: Float): Street {
        val population = population(themeId, density)
        return Street(population.size, population.count { PedestrianCarry.canHold(it.kindIndex) })
    }

    /**
     * **How many walkers the rule leaves bare-headed: none.** On the twelve built-in pavements at
     * their own default densities there are **94** figures and every one of them has a carry pose
     * (`canHold`), so in the rain all 94 carry an umbrella. The children are **48** of them, counted
     * apart: a change to how many children the population deals says so here.
     */
    @Test
    fun `nobody is left bare-headed, and the children are half the street`() {
        var walkers = 0
        var canHold = 0
        var children = 0
        for (themeId in themes) {
            val density = defaultCustomizationFor(themeId).people.density
            val s = street(themeId, density)
            walkers += s.walkers
            canHold += s.canHold
            children += population(themeId, density).count { it.age == PersonAge.CHILD }
        }
        assertEquals("figures on the twelve built-in pavements", 94, walkers)
        assertEquals("every one of whom has a carry pose to hold an umbrella in", 94, canHold)
        assertEquals("so nobody is left out by the artwork", 0, walkers - canHold)
        assertEquals("and the children are this many of them", 48, children)
    }
}
