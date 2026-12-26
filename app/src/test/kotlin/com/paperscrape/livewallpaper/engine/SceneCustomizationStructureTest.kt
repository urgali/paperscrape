package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for the structural/cosmetic split: [staticStructurallyEquals] decides whether a configuration
 * change rebuilds the static objects' runtime state (`SceneObjectRenderer.customization`) or is applied
 * in place, and [carsStructurallyEquals] states which fields can change the set of cars drawn at any
 * hour (the renderer itself rebuilds its cars only on a visibility flip and counts the rest per frame).
 *
 * Only `visible`/`density`, the shops' and the public buildings' switches (`shopsVisible`,
 * `publicsVisible`), the palms' switches and, under palms, the firs can change which objects exist, so
 * everything else must compare as structurally equal.
 *
 * A false "structurally equal" would leave the scene showing objects that should have gone (a
 * visible bug), so the per-category tests below are exhaustive rather than a sample.
 */
class SceneCustomizationStructureTest {

    private val base = SceneCustomization.DEFAULT

    /** Every category, with a mutation that changes only its density. */
    private val densityMutations: List<Pair<String, (SceneCustomization) -> SceneCustomization>> = listOf(
        "houses" to { c -> c.copy(houses = c.houses.copy(density = c.houses.density / 2f + 0.1f)) },
        "buildings" to { c -> c.copy(buildings = c.buildings.copy(density = c.buildings.density / 2f + 0.1f)) },
        "cars" to { c -> c.copy(cars = c.cars.copy(density = c.cars.density / 2f + 0.1f)) },
        "parasols" to { c -> c.copy(parasols = c.parasols.copy(density = c.parasols.density / 2f + 0.1f)) },
        "people" to { c -> c.copy(people = c.people.copy(density = c.people.density / 2f + 0.1f)) },
        "trees" to { c -> c.copy(trees = c.trees.copy(density = c.trees.density / 2f + 0.1f)) },
        "snowmen" to { c -> c.copy(snowmen = c.snowmen.copy(density = c.snowmen.density / 2f + 0.1f)) },
        "gifts" to { c -> c.copy(gifts = c.gifts.copy(density = c.gifts.density / 2f + 0.1f)) },
        "penguins" to { c -> c.copy(penguins = c.penguins.copy(density = c.penguins.density / 2f + 0.1f)) },
        "bunnies" to { c -> c.copy(bunnies = c.bunnies.copy(density = c.bunnies.density / 2f + 0.1f)) },
        "easterEggs" to { c -> c.copy(easterEggs = c.easterEggs.copy(density = c.easterEggs.density / 2f + 0.1f)) },
        "pumpkins" to { c -> c.copy(pumpkins = c.pumpkins.copy(density = c.pumpkins.density / 2f + 0.1f)) },
        // The scarecrows: visibility and density only, their drawing is fixed art.
        "scarecrows" to { c -> c.copy(scarecrows = c.scarecrows.copy(density = c.scarecrows.density / 2f + 0.1f)) },
    )

    /** Every category, with a mutation that flips only its visibility. */
    private val visibilityMutations: List<Pair<String, (SceneCustomization) -> SceneCustomization>> = listOf(
        "houses" to { c -> c.copy(houses = c.houses.copy(visible = !c.houses.visible)) },
        "buildings" to { c -> c.copy(buildings = c.buildings.copy(visible = !c.buildings.visible)) },
        "cars" to { c -> c.copy(cars = c.cars.copy(visible = !c.cars.visible)) },
        "parasols" to { c -> c.copy(parasols = c.parasols.copy(visible = !c.parasols.visible)) },
        "people" to { c -> c.copy(people = c.people.copy(visible = !c.people.visible)) },
        "trees" to { c -> c.copy(trees = c.trees.copy(visible = !c.trees.visible)) },
        "snowmen" to { c -> c.copy(snowmen = c.snowmen.copy(visible = !c.snowmen.visible)) },
        "gifts" to { c -> c.copy(gifts = c.gifts.copy(visible = !c.gifts.visible)) },
        "penguins" to { c -> c.copy(penguins = c.penguins.copy(visible = !c.penguins.visible)) },
        "bunnies" to { c -> c.copy(bunnies = c.bunnies.copy(visible = !c.bunnies.visible)) },
        "easterEggs" to { c -> c.copy(easterEggs = c.easterEggs.copy(visible = !c.easterEggs.visible)) },
        "pumpkins" to { c -> c.copy(pumpkins = c.pumpkins.copy(visible = !c.pumpkins.visible)) },
        "scarecrows" to { c -> c.copy(scarecrows = c.scarecrows.copy(visible = !c.scarecrows.visible)) },
    )

    /** Colour-only mutations, which must never count as structural. */
    private val colourMutations: List<Pair<String, (SceneCustomization) -> SceneCustomization>> = listOf(
        "houses" to { c -> c.copy(houses = c.houses.copy(colorDay1 = c.houses.colorDay1 xor 0x00FFFFFF)) },
        "buildings" to { c -> c.copy(buildings = c.buildings.copy(colorNight1 = c.buildings.colorNight1 xor 0x00FFFFFF)) },
        "cars" to { c -> c.copy(cars = c.cars.copy(colorDay2 = c.cars.colorDay2 xor 0x00FFFFFF)) },
        "parasols" to { c -> c.copy(parasols = c.parasols.copy(colorNight2 = c.parasols.colorNight2 xor 0x00FFFFFF)) },
        "trees" to { c -> c.copy(trees = c.trees.copy(colorDay1 = c.trees.colorDay1 xor 0x00FFFFFF)) },
        "snowmen" to { c -> c.copy(snowmen = c.snowmen.copy(colorDay1 = c.snowmen.colorDay1 xor 0x00FFFFFF)) },
        "gifts" to { c -> c.copy(gifts = c.gifts.copy(colorDay1 = c.gifts.colorDay1 xor 0x00FFFFFF)) },
        "penguins" to { c -> c.copy(penguins = c.penguins.copy(colorDay1 = c.penguins.colorDay1 xor 0x00FFFFFF)) },
        "bunnies" to { c -> c.copy(bunnies = c.bunnies.copy(colorDay1 = c.bunnies.colorDay1 xor 0x00FFFFFF)) },
        "easterEggs" to { c -> c.copy(easterEggs = c.easterEggs.copy(colorDay1 = c.easterEggs.colorDay1 xor 0x00FFFFFF)) },
        "pumpkins" to { c -> c.copy(pumpkins = c.pumpkins.copy(colorDay1 = c.pumpkins.colorDay1 xor 0x00FFFFFF)) },
        "scarecrows" to { c -> c.copy(scarecrows = c.scarecrows.copy(colorDay1 = c.scarecrows.colorDay1 xor 0x00FFFFFF)) },
        "shops" to { c -> c.copy(shops = c.shops.copy(colorDay2 = c.shops.colorDay2 xor 0x00FFFFFF)) },
        "publics" to { c -> c.copy(publics = c.publics.copy(colorNight1 = c.publics.colorNight1 xor 0x00FFFFFF)) },
    )

    /**
     * The categories that are colours and nothing else, so neither list above can hold them: the
     * shops and the public buildings, whose standing is a switch of their own (`shopsVisible`,
     * `publicsVisible`). Their two non-colour fields exist because the storage is generic, and nothing
     * reads them -- `the shops' and the public buildings' switches and densities move nothing` holds that.
     */
    private val colourOnlyCategories = listOf("shops", "publics")

    /**
     * The categories no static list holds, so their switches and amounts rebuild nothing: the parasols stand on the
     * lake's shore ([SceneObjectRenderer.drawLakeParasols]) and are left out of the street's list and the near row's; the
     * people are dealt as they walk.
     */
    private val inNoList = setOf("parasols", "people")

    @Test
    fun `the parasols' and the people's switches and amounts rebuild no list`() {
        for ((name, mutate) in densityMutations + visibilityMutations) {
            if (name in inNoList) assertTrue("changing $name must not rebuild the lists", base.staticStructurallyEquals(mutate(base)))
        }
        // No list holds a parasol: both builders of the renderer's lists leave them out.
        val renderer = listOf("src", "app/src").map { java.io.File("$it/main/kotlin/com/paperscrape/livewallpaper/engine/SceneObjectRenderer.kt") }.first { it.exists() }.readText()
        assertEquals(2, Regex("""(?:spec|it\.source)\.type != SceneObjectType\.PARASOL && customization\.keepCandidate\(""").findAll(renderer).count())
    }

    @Test
    fun `the shops' and the public buildings' switches and densities move nothing`() {
        for (theme in ThemeCatalog.ALL) {
            val c = defaultCustomizationFor(theme.id)
            val moved = c.copy(
                shops = c.shops.copy(visible = !c.shops.visible, density = 0f),
                publics = c.publics.copy(visible = !c.publics.visible, density = 0f),
            )
            assertTrue("${theme.id}: the groups' fields are not structural", c.staticStructurallyEquals(moved))
            val layout = SceneObjectCatalog.layoutFor(theme.id, theme.accentColor).staticObjects
            assertEquals(
                "${theme.id}: the same objects stand",
                layout.filter { c.keepCandidate(it) },
                layout.filter { moved.keepCandidate(it) },
            )
        }
    }

    // --- Identity -------------------------------------------------------------------------------

    @Test
    fun `a config is structurally equal to itself`() {
        assertTrue(base.staticStructurallyEquals(base))
        assertTrue(base.carsStructurallyEquals(base))
    }

    @Test
    fun `an unrelated copy is structurally equal`() {
        val copy = base.copy()
        assertTrue(base.staticStructurallyEquals(copy))
        assertTrue(base.carsStructurallyEquals(copy))
    }

    // --- Structural changes are detected --------------------------------------------------------

    @Test
    fun `changing any static category density is structural`() {
        for ((name, mutate) in densityMutations) {
            if (name == "cars" || name in inNoList) continue
            assertFalse(
                "changing $name density must be detected as structural",
                base.staticStructurallyEquals(mutate(base)),
            )
        }
    }

    @Test
    fun `changing any static category visibility is structural`() {
        for ((name, mutate) in visibilityMutations) {
            if (name == "cars" || name in inNoList) continue
            assertFalse(
                "changing $name visibility must be detected as structural",
                base.staticStructurallyEquals(mutate(base)),
            )
        }
    }

    @Test
    fun `changing car density or visibility is structural for cars`() {
        val densityChanged = densityMutations.first { it.first == "cars" }.second(base)
        val visibilityChanged = visibilityMutations.first { it.first == "cars" }.second(base)
        assertFalse(base.carsStructurallyEquals(densityChanged))
        assertFalse(base.carsStructurallyEquals(visibilityChanged))
    }

    // --- Static objects and cars apart ----------------------------------------------------------

    @Test
    fun `changing a static category does not look structural to cars`() {
        // The car comparison reads the cars' own fields alone: a static category's change leaves the
        // set of cars drawn at every hour as it was.
        for ((name, mutate) in densityMutations + visibilityMutations) {
            if (name == "cars") continue
            assertTrue(
                "changing $name must not change the cars' structure",
                base.carsStructurallyEquals(mutate(base)),
            )
        }
    }

    @Test
    fun `changing the car config does not rebuild static objects`() {
        val densityChanged = densityMutations.first { it.first == "cars" }.second(base)
        val visibilityChanged = visibilityMutations.first { it.first == "cars" }.second(base)
        assertTrue(base.staticStructurallyEquals(densityChanged))
        assertTrue(base.staticStructurallyEquals(visibilityChanged))
    }

    // --- Cosmetic changes are not structural -----------------------------------------------------

    @Test
    fun `changing any category colour is not structural`() {
        for ((name, mutate) in colourMutations) {
            val mutated = mutate(base)
            assertTrue("changing $name colour must not rebuild static objects", base.staticStructurallyEquals(mutated))
            assertTrue("changing $name colour must not change the cars' structure", base.carsStructurallyEquals(mutated))
        }
    }

    @Test
    fun `changing seasonal palette flags is not structural`() {
        for (mutated in listOf(
            base.copy(fallColorsEnabled = !base.fallColorsEnabled),
            base.copy(winterColorsEnabled = !base.winterColorsEnabled),
            base.copy(santaEnabled = !base.santaEnabled),
        )) {
            assertTrue(base.staticStructurallyEquals(mutated))
            assertTrue(base.carsStructurallyEquals(mutated))
        }
    }

    @Test
    fun `changing the palms switch is structural for static objects and not for cars`() {
        // The switch changes which species a kept tree slot is, and that is decided once, when
        // the static runtime list is built (`palmSpeciesApplied`): left out of this comparison,
        // turning the palms off on a running wallpaper would change nothing until something else
        // rebuilt the scene.
        val mutated = base.copy(palmsEnabled = !base.palmsEnabled)
        assertFalse("the palms switch must rebuild the static objects", base.staticStructurallyEquals(mutated))
        assertTrue("the palms switch is not the cars' structure", base.carsStructurallyEquals(mutated))
        // Its other half, the palms in the trees' places on a theme that plants none: the same rule,
        // or turning palms on over Christmas would change nothing until the scene was rebuilt for
        // some other reason.
        val other = base.copy(palmsInsteadOfTrees = !base.palmsInsteadOfTrees)
        assertFalse("palms in place of trees must rebuild the static objects", base.staticStructurallyEquals(other))
        assertTrue("and is not the cars' structure", base.carsStructurallyEquals(other))
    }

    @Test
    fun `the Christmas layer is structural only while palms stand in the trees' places`() {
        // With palms in the trees' places a fir stays a tree (`palmSpeciesApplied`), and which slots
        // are firs is *Christmas firs*' -- so turning it on or off over such a scene changes which slots
        // are palms, and has to rebuild the list, or the firs would come and go only when something else
        // rebuilt it. Without those palms the fir is decided at the draw and the switch must not rebuild
        // anything: nothing changes for a scene that has no palm in a tree slot.
        for (palms in listOf(false, true)) {
            val start = base.copy(palmsInsteadOfTrees = palms)
            val lit = start.copy(christmasFirsEnabled = !start.christmasFirsEnabled)
            assertEquals("palms in place of trees $palms", !palms, start.staticStructurallyEquals(lit))
            assertEquals(!palms, lit.staticStructurallyEquals(start))
            assertTrue("the firs are not the cars' structure", start.carsStructurallyEquals(lit))
        }
    }

    @Test
    fun `changing hills variation is not structural`() {
        val mutated = base.copy(hillsVariation = base.hillsVariation / 2f + 0.25f)
        assertTrue(base.staticStructurallyEquals(mutated))
        assertTrue(base.carsStructurallyEquals(mutated))
    }

    @Test
    fun `changing sections this renderer does not draw is not structural`() {
        // Clouds, precipitation, stars, birds, mountains, the lake and the rainbow are drawn by
        // PaperRenderer: their sliders must not rebuild the scene objects' lists.
        for (mutated in listOf(
            base.copy(clouds = base.clouds.copy(density = 0.123f)),
            base.copy(stars = base.stars.copy(density = 0.123f)),
            base.copy(birds = base.birds.copy(density = 0.123f)),
            base.copy(lake = base.lake.copy(height = 0.123f)),
            base.copy(precipitation = base.precipitation.copy(intensity = 0.123f)),
            base.copy(rainbow = base.rainbow.copy(opacity = 0.123f)),
            base.copy(sky = base.sky.copy(sunCloudHeight = 0.321f)),
        )) {
            assertTrue(
                "a section drawn elsewhere must not rebuild scene objects",
                base.staticStructurallyEquals(mutated),
            )
            assertTrue(
                "a section drawn elsewhere is not the cars' structure",
                base.carsStructurallyEquals(mutated),
            )
        }
    }

    // --- Guard against future drift ----------------------------------------------------------------

    @Test
    fun `every ObjectVariantConfig field is accounted for`() {
        // A new category of SceneCustomization left out of staticStructurallyEquals would not
        // rebuild the scene when its density or its switch changes; one left out of
        // carsStructurallyEquals would make that function say falsely which fields change the
        // cars drawn. Counting the fields by reflection makes that impossible to
        // miss: this test fails until the comparison and the mutation lists above are updated.
        // The instance's fields: the companion's constants (`SCARECROWS_OFF`) are static fields of the class too.
        val configFields = SceneCustomization::class.java.declaredFields
            .filter { it.type == ObjectVariantConfig::class.java && !java.lang.reflect.Modifier.isStatic(it.modifiers) }
            .map { it.name }
        assertEquals(
            "SceneCustomization has ObjectVariantConfig fields not covered here: $configFields",
            // Thirteen categories with a switch and a density, and the shops' and the public buildings' colours.
            15,
            configFields.size,
        )
        assertEquals(
            "every category needs a density mutation, or is colours only",
            configFields.size,
            densityMutations.size + colourOnlyCategories.size,
        )
        assertEquals(
            "every category needs a visibility mutation, or is colours only",
            configFields.size,
            visibilityMutations.size + colourOnlyCategories.size,
        )
    }

    @Test
    fun `structural comparison agrees with keepCandidate and the car count`() {
        // The comparison stands in for the filters: whenever it says "equal", the scene must keep
        // the same objects -- and draw the same species in a palm slot -- or a change reaches the
        // settings and never the running wallpaper.
        //
        // Every mutation family, on every built-in, is run through both comparisons, and each
        // "equal" is checked against what the engine really keeps: `keepCandidate` plus
        // `palmSpeciesApplied` for the static objects, and for the cars `CarSelection.countFor` at
        // both ends of the day (the engine rebuilds its cars only on a visibility flip and counts the
        // rest per frame).
        val palms = "palms" to { c: SceneCustomization -> c.copy(palmsEnabled = !c.palmsEnabled) }
        val palmsForTrees = "palms in place of trees" to { c: SceneCustomization -> c.copy(palmsInsteadOfTrees = !c.palmsInsteadOfTrees) }
        val nightCars = "cars at night" to { c: SceneCustomization -> c.copy(carsNightDensity = c.carsNightDensity / 2f + 0.1f) }
        // *Christmas firs* decides which tree slots stay firs among the palms.
        val lights = "Christmas firs" to { c: SceneCustomization -> c.copy(christmasFirsEnabled = !c.christmasFirsEnabled) }
        val mutations = densityMutations + visibilityMutations + colourMutations + palms + palmsForTrees + nightCars + lights
        var equalStatic = 0
        var equalCars = 0
        // Every built-in as it ships, and with palms in its trees' places as well, where *Christmas
        // firs* is structural.
        for ((theme, start) in ThemeCatalog.ALL.flatMap { theme ->
            val shipped = defaultCustomizationFor(theme.id)
            listOf(theme to shipped, theme to shipped.copy(palmsInsteadOfTrees = true))
        }) {
            val layout = SceneObjectCatalog.layoutFor(theme.id, theme.accentColor)
            fun standing(c: SceneCustomization) =
                layout.staticObjects.filter { it.type != SceneObjectType.PARASOL && c.keepCandidate(it) }.map { c.palmSpeciesApplied(it, layout.hasPalmSlots()) }
            fun traffic(c: SceneCustomization) = Triple(
                c.cars.visible,
                CarSelection.countFor(c.cars.density, layout.cars.size),
                CarSelection.countFor(c.carsNightDensity, layout.cars.size),
            )
            for ((name, mutate) in mutations) {
                val mutated = mutate(start)
                if (start.staticStructurallyEquals(mutated)) {
                    equalStatic++
                    assertEquals("${theme.id}, $name: called equal, so the same objects must stand", standing(start), standing(mutated))
                }
                if (start.carsStructurallyEquals(mutated)) {
                    equalCars++
                    assertEquals("${theme.id}, $name: called equal, so the same traffic must run", traffic(start), traffic(mutated))
                }
            }
        }
        // Both comparisons must have said "equal" often enough for the check to mean something: the
        // colour mutations alone are fourteen per start, two starts per theme.
        val colourEquals = colourMutations.size * 2 * ThemeCatalog.ALL.size
        assertTrue("static comparisons called equal: $equalStatic", equalStatic >= colourEquals)
        assertTrue("car comparisons called equal: $equalCars", equalCars >= colourEquals)
    }
}
