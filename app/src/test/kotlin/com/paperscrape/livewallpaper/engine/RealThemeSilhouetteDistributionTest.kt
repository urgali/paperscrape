package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The silhouettes each **shipped theme's** own street deals its buildings, and its vehicles, on its own seed.
 *
 * ### Why per theme, next to [RealThemeDistributionTest]
 *
 * The same argument as that class, for the buildings and the vehicles: a sweep over synthetic
 * seeds asserted on the aggregate passes while one shipped theme clumps, so this asserts **per
 * theme id, on the theme's own street** ([SceneObjectCatalog.layoutFor], the layout a save keeps).
 * On the wallpaper the dice rolls each house's shape and each tower's crown (decision 60): that
 * variety is `BuildingDiceTest`'s. What it keeps out:
 *
 *  - a theme dealing two or three of the house catalogue's silhouettes over its whole width;
 *  - a house silhouette dealt by no theme at any density -- unreachability rather than clumping,
 *    which `stableFraction`'s `Float` quantisation causes when a choice is read off it (see
 *    [SilhouetteDeal] for the ulp arithmetic);
 *  - a theme showing only one of the skyline's two crowns;
 *  - a theme carrying only some of the four vehicle types.
 *
 * ### The metric is the whole street
 *
 * The object tile is two screen widths (`tileWidth = screenWidth * 2`), so a count of what stands
 * on one screen at zero scroll answers a different question. Every assertion here is over the kept
 * set, the street's whole width.
 *
 * ### What is asserted, and what deliberately is not
 *
 * Not "every theme shows the whole catalogue": a theme that keeps five house slots cannot carry
 * ten drawings. The bar is the **arithmetic maximum** -- as many distinct
 * silhouettes as the theme has slots, capped by the catalogue -- which is the strongest claim that
 * is true, and it is what makes the count a gate rather than a threshold somebody chose.
 *
 * And **not a change to how many**: [keptHouseCounts] pins each theme's surviving slot count as a
 * literal, because the deal decides *which* silhouettes a theme shows and density alone decides
 * *how many* (decision 38). A change that widened a category's density would
 * satisfy every variety assertion below and still be the wrong change.
 */
class RealThemeSilhouetteDistributionTest {

    private val themes = ThemeCatalog.ALL

    /**
     * What a candidate is drawn as: its family and the pieces the composer stacks for it.
     *
     * Read off the [NeighbourhoodComposer.Deal] the renderer itself builds, not recomputed from
     * [SilhouetteDeal]'s catalogue -- so this measures the picture rather than restating the
     * arithmetic under test, and a deal that recorded an index the composer then ignored would
     * fail here instead of passing.
     */
    private fun silhouetteOf(spec: StaticSceneObject): String {
        val variant = SceneObjectRenderer.variantFor(spec)
        val family = NeighbourhoodTable.FAMILIES.getValue(variant)
        val deal = NeighbourhoodComposer.Deal()
        NeighbourhoodComposer.deal(family, spec, deal)
        return variant.name + ":" + (0 until deal.size).joinToString("+") { i ->
            deal[i].piece.parts.first().res.toString()
        }
    }

    private fun kept(themeId: String, type: SceneObjectType): List<StaticSceneObject> {
        val c = defaultCustomizationFor(themeId)
        return SceneObjectCatalog.layoutFor(themeId, ThemeCatalog.byId(themeId).accentColor)
            .staticObjects.filter { it.type == type && c.keepCandidate(it) }
    }

    /**
     * How many house slots each theme keeps at its own default density.
     *
     * Pinned as literals so variety cannot be bought by standing more houses on the street.
     * `city` keeps 3 because it is the one theme that lowers the Houses density, to 0.3. The density
     * threshold reads a real fraction (`DensityResolutionTest`): of autumn's houses the one on the
     * step 0.65 cuts through falls above the cut, so autumn keeps 4; no theme stands a house the
     * grid would not stand.
     */
    private val keptHouseCounts = mapOf(
        "sunset" to 8, "autumn" to 4, "winter" to 7, "desert" to 7,
        "christmas" to 6, "new_year" to 5, "beach" to 9, "city" to 3,
        "tundra" to 6, "easter" to 9, "halloween" to 7, "spring" to 9,
    )

    // ------------------------------------------------------- houses

    @Test
    fun `the density slider still decides how many houses each theme stands on the street`() {
        for (theme in themes) {
            assertEquals(
                "${theme.id} keeps a different number of house slots than it shipped with",
                keptHouseCounts.getValue(theme.id),
                kept(theme.id, SceneObjectType.HOUSE).size,
            )
        }
    }

    @Test
    fun `every built-in theme shows as many distinct house silhouettes as it has slots`() {
        for (theme in themes) {
            val houses = kept(theme.id, SceneObjectType.HOUSE)
            val distinct = houses.map { silhouetteOf(it) }.toSet()
            assertEquals(
                "${theme.id} repeats a house silhouette while another is unused -- " +
                    "${houses.size} slots, ${distinct.size} distinct: $distinct",
                minOf(houses.size, SilhouetteDeal.HOUSES.size),
                distinct.size,
            )
        }
    }

    /**
     * Every house drawing is dealt.
     *
     * A roof choice and a storey count read off the same sixteen-valued number would leave some
     * silhouettes -- two storeys under a turret, two under a mansard, one under a mansard, the small
     * house's storey-plus-mansard -- dealt by no theme at any density. The union over the twelve
     * shipped ids holds that the deal reaches every one.
     */
    @Test
    fun `every house silhouette in the catalogue is drawn by some shipped theme`() {
        val union = themes.flatMap { theme ->
            kept(theme.id, SceneObjectType.HOUSE).map { silhouetteOf(it) }
        }.toSet()
        assertEquals(
            "house silhouettes that no shipped theme draws: " +
                "${SilhouetteDeal.HOUSES.size - union.size} of ${SilhouetteDeal.HOUSES.size}",
            SilhouetteDeal.HOUSES.size,
            union.size,
        )
    }

    @Test
    fun `every built-in theme stands both house sizes on its street`() {
        for (theme in themes) {
            val families = kept(theme.id, SceneObjectType.HOUSE)
                .map { SceneObjectRenderer.variantFor(it) }.toSet()
            assertEquals(
                "${theme.id} has only one size of house on its whole scrollable width -- $families",
                setOf(SceneSpace.SceneVariant.HOUSE_SMALL, SceneSpace.SceneVariant.HOUSE_LARGE),
                families,
            )
        }
    }

    // ------------------------------------------------------- the skyline

    /**
     * Both tower crowns on every theme's skyline, with no exception.
     *
     * The deal gives the tower slots a permutation of ranks, so every theme is *dealt* both crowns
     * in near-equal shares. What a theme then *shows* is what its density keeps, and the two are
     * independent by design: the stability contract in [SilhouetteDeal] forbids counting what has
     * already been drawn, because a deal that corrected itself would change a survivor's
     * silhouette when a slider moved.
     *
     * **Christmas holds it through its defaults, not through the deal**: on its seed a 65 %
     * building density drops exactly the tower slots dealt a spire, leaving domes only, so its
     * density is 67 %, which keeps one spire more and nothing else. A change to the deal itself
     * re-deals other themes' towers. The set is asserted empty, so a layout change that clumps a
     * theme fails here by name.
     */
    @Test
    fun `every built-in theme shows both tower crowns`() {
        val singleCrown = sortedSetOf<String>()
        for (theme in themes) {
            val towers = kept(theme.id, SceneObjectType.SKYSCRAPER)
                .filter { SceneObjectRenderer.variantFor(it) == SceneSpace.SceneVariant.TOWER }
            assertTrue("${theme.id} keeps fewer than two towers, so this is vacuous", towers.size >= 2)
            if (towers.map { silhouetteOf(it) }.toSet().size < SilhouetteDeal.TOWERS.size) {
                singleCrown += theme.id
            }
        }
        assertEquals(
            "these themes show one crown on every tower they keep",
            sortedSetOf<String>(), singleCrown,
        )
    }

    /**
     * Christmas's 67 % building density adds one tower to it and moves nothing else anywhere; the
     * places among the houses stand no tower (decision 60).
     *
     * Pinned as counts because "the density keeps one more slot" holds only if it is exactly one,
     * and exactly a tower. A nudge past the next threshold (0.6719, a dome) would satisfy the crown
     * test above and still be a different skyline.
     */
    @Test
    fun `christmas keeps its towers at 67 percent and every theme the towers it has`() {
        val keptTowers = mapOf(
            "sunset" to 3, "autumn" to 5, "winter" to 3, "desert" to 5,
            "christmas" to 3, "new_year" to 4, "beach" to 4, "city" to 5,
            "tundra" to 4, "easter" to 3, "halloween" to 3, "spring" to 3,
        )
        for (theme in themes) {
            val towers = kept(theme.id, SceneObjectType.SKYSCRAPER)
                .filter { SceneObjectRenderer.variantFor(it) == SceneSpace.SceneVariant.TOWER }
            assertEquals("${theme.id} keeps a different number of towers", keptTowers.getValue(theme.id), towers.size)
        }
    }

    /**
     * The corner bar is one building per theme, so its two frontages cannot both stand on one
     * street -- the pool is a single slot and the catalogue has two entries.
     *
     * What is assertable, and what the rotation term in [SilhouetteDeal.indexFor] exists for, is
     * that the choice still varies **across** themes: a rank over one slot is always 0, so a deal
     * without the rotation would have put the same frontage on all twelve.
     */
    @Test
    fun `both bar frontages are used across the twelve themes`() {
        val fronts = themes.mapNotNull { theme ->
            kept(theme.id, SceneObjectType.SKYSCRAPER)
                .firstOrNull { SceneObjectRenderer.variantFor(it) == SceneSpace.SceneVariant.BAR }
                ?.let { silhouetteOf(it) }
        }.toSet()
        assertEquals("one bar frontage is never used: $fronts", SilhouetteDeal.BARS.size, fronts.size)
    }

    // ------------------------------------------------------- the road

    /**
     * The layout's own types, under the deck: what a car on the road draws is its card's
     * ([VehicleDeck], `VehicleDeckTest`), which deals the ambulance too; the layout never carries one.
     */
    @Test
    fun `every built-in theme carries all four vehicle types`() {
        for (theme in themes) {
            val c = defaultCustomizationFor(theme.id)
            val cars = SceneObjectCatalog.layoutFor(theme.id, theme.accentColor).cars
            val types = c.keptCars(cars, theme.id.hashCode()).map { it.type }.toSet()
            assertEquals(
                "${theme.id} never shows one of the four vehicle types -- $types",
                CarType.entries.toSet() - CarType.AMBULANCE,
                types,
            )
        }
    }

    @Test
    fun `the declared vehicle weights are dealt exactly, not approximated`() {
        // 70/10/10/10 over ten slots is seven plain and one of each special. Asserted as a count
        // rather than as a distribution, because the deal is exact, not a roll.
        for (theme in themes) {
            val counts = SceneObjectCatalog.layoutFor(theme.id, theme.accentColor).cars
                .groupingBy { it.type }.eachCount()
            assertEquals("${theme.id} plain cars", 7, counts[CarType.PLAIN])
            assertEquals("${theme.id} patrol cars", 1, counts[CarType.POLICE])
            assertEquals("${theme.id} taxis", 1, counts[CarType.TAXI])
            assertEquals("${theme.id} fire engines", 1, counts[CarType.FIRE_TRUCK])
        }
    }

    @Test
    fun `every built-in theme carries all three civilian bodies`() {
        // The shell deal is a fixed table indexed by candidate slot, not seeded. Asserted because
        // a property nobody checks is a property that can be lost.
        // The bus takes the near lane's first slot when a plain car is dealt there (a special vehicle keeps its own body,
        // and that street has no bus).
        val cars = setOf(CarShell.COMPACT, CarShell.SALOON, CarShell.ESTATE)
        var buses = 0
        for (theme in themes) {
            val plain = SceneObjectCatalog.layoutFor(theme.id, theme.accentColor).cars.filter { it.type == CarType.PLAIN }
            val shells = plain.map { CarShell.forCar(it) }.toSet()
            assertTrue("${theme.id} is missing a civilian body -- $shells", shells.containsAll(cars))
            val firstSlot = plain.any { SceneObjectCatalog.candidateIndexOf(it) == 0 }
            assertEquals("${theme.id}: the bus exactly where a plain car holds the first slot -- $shells", firstSlot, CarShell.BUS in shells)
            if (CarShell.BUS in shells) buses++
        }
        assertTrue("no built-in street carries the bus", buses > 0)
    }

    // ------------------------------------------------------- stability

    /**
     * The deal is recorded on the layout, which is what makes it a function of `(seed, slot)`.
     *
     * This carries decision 38 -- density decides how many, never which -- and
     * states it structurally, the only way a JVM test can: `layoutFor` takes no customization, so
     * a silhouette recorded there **cannot** be a function of the density, of which slots
     * survived, or of anything else read later -- and [StaticSceneObject] is an immutable data
     * class, so nothing downstream can amend it. A deal computed anywhere further along would
     * leave these candidates at [StaticSceneObject.UNDEALT] and fail here.
     *
     * Reading the same layout at several densities and checking the survivors kept their
     * silhouettes would be a tautology for the same reason, a gate no mutation can fail; what is
     * asserted is the cause, which a generator that deals nothing does fail.
     */
    @Test
    fun `every building candidate of a built-in theme carries a deal recorded at generation`() {
        for (theme in themes) {
            val layout = SceneObjectCatalog.layoutFor(theme.id, theme.accentColor)
            for (type in listOf(SceneObjectType.HOUSE, SceneObjectType.SKYSCRAPER)) {
                val undealt = layout.staticObjects
                    .filter { it.type == type && it.silhouette == StaticSceneObject.UNDEALT }
                assertTrue(
                    "${theme.id} has ${undealt.size} $type candidates with no recorded deal, " +
                        "so their drawing is decided somewhere other than the generator",
                    undealt.isEmpty(),
                )
            }
            // And nothing else is dealt: a parasol or a tree has no catalogue, and a deal recorded
            // on one would be a number nobody reads.
            val strayed = layout.staticObjects.filter {
                it.type != SceneObjectType.HOUSE && it.type != SceneObjectType.SKYSCRAPER &&
                    it.silhouette != StaticSceneObject.UNDEALT
            }
            assertTrue("${theme.id} recorded a deal on ${strayed.map { it.type }}", strayed.isEmpty())
        }
    }

    /**
     * A layout nobody dealt is drawn from its position.
     *
     * This path is what lets a custom theme saved without a deal load as the street it was saved
     * as, and it is the path the flat preview draws on. Asserted by
     * hashing the same candidate both ways: with no deal recorded the silhouette must be the one
     * `stableFraction` picks, and it must not silently become catalogue entry 0.
     */
    @Test
    fun `an undealt candidate is still drawn from its position`() {
        for (x in 0 until 40) {
            val spec = StaticSceneObject(
                SceneObjectType.HOUSE, depthFraction = 0.33f, tileFractionX = x / 40f,
            )
            assertEquals(StaticSceneObject.UNDEALT, spec.silhouette)
            val variant = SceneObjectRenderer.variantFor(spec)
            val family = NeighbourhoodTable.FAMILIES.getValue(variant)
            val dealt = NeighbourhoodComposer.Deal()
            val hashed = NeighbourhoodComposer.Deal()
            NeighbourhoodComposer.deal(family, spec, dealt)
            NeighbourhoodComposer.deal(family, spec.tileFractionX, spec.depthFraction, hashed)
            assertEquals("x=${x / 40f} piece count", hashed.size, dealt.size)
            assertEquals("x=${x / 40f} window count", hashed.windowCount, dealt.windowCount)
            for (i in 0 until hashed.size) {
                assertEquals("x=${x / 40f} piece $i", hashed[i].piece, dealt[i].piece)
                assertEquals("x=${x / 40f} baseY $i", hashed[i].baseY, dealt[i].baseY, 0f)
            }
        }
    }
}
