package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What each building declares it is tall, against what it actually draws.
 *
 * ### What is checked, and why it is a range
 *
 * `SceneSpace.SceneVariant` states a real height in metres and a drawn height in local units, and
 * every test that reasons about the scene's proportions divides one by the other. A building is a
 * stack of pieces dealt per instance, so "what it draws" is a range, not one number: a small house
 * with a storey is taller than one without, and a large house with a turret is taller than one
 * with a gable. That variation is the point of the drawing -- on the screen two buildings share an
 * outline only where a size runs out of shapes (decision 60) -- so a test demanding one number
 * would be demanding one outline.
 *
 * What is held is this: **`spriteUnitsTall` is the family's reference extent, and the deals have
 * to sit around it rather than somewhere else.** A family whose every deal is half its
 * declaration is not varying around it; it is a different building wearing another building's
 * declaration, and every proportion drawn from that declaration -- a person beside it, a car in
 * front of it -- is wrong by the same factor.
 *
 * ### What that measures, on the set the app draws
 *
 * Drawn extent is the top edge of the highest part in a deal, its pieces stacked from the ground
 * line, over every deal a family can produce; snow, porch lamps and window occupants are excluded,
 * because a drift is weather and a lamp or a person is not building. Times the family's own
 * `spriteUnitsTall / unitsTall`, which is what the renderer scales by.
 *
 * | family | declares | draws | as metres |
 * |---|---|---|---|
 * | `HOUSE_SMALL` | 110 u = 5.76 m | 96.2 – 135.4 u | 5.04 – 7.09 m |
 * | `HOUSE_LARGE` | 145 u = 7.60 m | 136.9 – 207.0 u | 7.17 – 10.85 m |
 * | `TOWER` | 182 u = 15.60 m | 169.4 – 250.1 u | 14.52 – 21.44 m |
 * | `RESTAURANT` | **56 u = 4.78 m** | 56.0 u | 4.78 m |
 * | `SCHOOL` | **72 u = 6.15 m** | 74.0 u | 6.32 m |
 * | `BAR` | **74.5 u = 6.24 m** | 54.1 – 74.5 u | 4.53 – 6.24 m |
 *
 * ### The two shop rows above
 *
 * The restaurant and the bar declare what they draw: the restaurant its one deal, 56 units, and
 * the bar its taller deal, 74.5 units.
 *
 * Three numbers describe a shop's height -- the variant's `metresTall` and `spriteUnitsTall`, and
 * the family's own `unitsTall` -- and they move together, by one factor: the renderer's
 * `metresTall / unitsTall` is the only quantity a blit's size depends on, and it is **0.085417 m
 * per piece unit**, the metre every family is drawn at. `all six families draw at the common
 * metre` pins that, and `correcting the two shops moved no pixel of either` pins each shop's value
 * by hand.
 *
 * So all six families vary around their declaration, which is what makes the declaration usable
 * by everything that divides by it.
 *
 * **The table also shows the shops shorter than the large house, and they stay so**: the shops
 * are kept as they are drawn. `SceneContentV27Test` holds that hierarchy, and the tower over the
 * shops.
 */
class BuildingHeightDeclarationTest {

    private fun family(variant: SceneSpace.SceneVariant) = NeighbourhoodTable.FAMILIES.getValue(variant)

    /**
     * Every deal a family can produce, as the drawn extent above the ground line in the variant's
     * own units.
     *
     * Enumerated rather than sampled: the deals are a product of the slots' options and repeat
     * counts, and every family's product is small enough to walk (4, 6, 6, 1, 1 and 2 of them; the
     * tower's six are its three heights, each under one of its two crowns).
     */
    private fun drawnExtents(variant: SceneSpace.SceneVariant): List<Float> {
        val f = family(variant)
        val scale = variant.spriteUnitsTall / f.unitsTall
        var deals = listOf<List<Pair<BuildingPiece, Int>>>(emptyList())
        for (slot in f.slots) {
            val next = mutableListOf<List<Pair<BuildingPiece, Int>>>()
            for (prefix in deals) {
                // A slot with heights draws one of them by its own coin, not its dealt option
                // (the towers' bodies, decision 47), so its heights are the alternatives drawn.
                for (option in slot.heights.ifEmpty { slot.options }) {
                    for (repeats in slot.repeatMin..slot.repeatMax) {
                        next += prefix + (option to repeats)
                    }
                }
            }
            deals = next
        }
        return deals.map { deal ->
            var foot = 0f
            var top = 0f
            for ((piece, repeats) in deal) {
                repeat(repeats) {
                    for (part in piece.parts) {
                        // `y` is the sprite's top edge; snow, lamps and occupants are not building.
                        if (part.role != PartRole.SNOW && part.role != PartRole.LAMP &&
                            part.role != PartRole.OCCUPANTS
                        ) {
                            top = maxOf(top, -(foot + part.y))
                        }
                    }
                    foot -= piece.height
                }
            }
            top * scale
        }
    }

    @Test
    fun `every family varies around what it declares`() {
        // The houses' bounds are wide because their slots add and drop a storey. **The
        // tower varies like the large house**: a short body, the middle one and a tall one
        // (decision 47), each with the tall hall where its people stand (decision 51), under either
        // of its two crowns, so 0.93 to 1.37 of the 15.6 m it declares. The three bodies share one
        // declaration and one scale every piece is drawn at (`correcting the tower moved no
        // pixel`). **The two shops are in this list too**, each held around its own declaration.
        // The restaurant has one deal and hits its declaration exactly; the bar declares its
        // taller deal, so its shorter one sits at 0.73; the school has one deal and sits 2.8 %
        // over, which is its turret cornice rounded out to the sprite grid.
        val bounds = mapOf(
            SceneSpace.SceneVariant.HOUSE_SMALL to (0.85f to 1.25f),
            SceneSpace.SceneVariant.HOUSE_LARGE to (0.90f to 1.45f),
            SceneSpace.SceneVariant.TOWER to (0.90f to 1.40f),
            SceneSpace.SceneVariant.RESTAURANT to (1.00f to 1.00f),
            // The school has one deal and draws 74 piece units against the 72 it declares -- its
            // turret cornice tops out at -73.5 and the sprite grid rounds it to -74 -- which is
            // 1.03. The ceiling is 1.05 so the deal has room to be re-cut without this needing an
            // edit, and the floor is 1.00 because a figure that stopped reaching its own
            // declaration would be a different building.
            SceneSpace.SceneVariant.SCHOOL to (1.00f to 1.05f),
            SceneSpace.SceneVariant.BAR to (0.70f to 1.00f),
        )
        for ((variant, range) in bounds) {
            val ratios = drawnExtents(variant).map { it / variant.spriteUnitsTall }
            val (low, high) = range
            assertTrue(
                "$variant draws ${ratios.min()}..${ratios.max()} of its declaration, wanted $low..$high",
                ratios.min() >= low && ratios.max() <= high,
            )
        }
    }

    /**
     * What the two shops draw, to the unit.
     *
     * These three figures are the *drawing*, held where they are: 56, 54.09 and 74.50, equal to or
     * under a declaration that matches them.
     */
    @Test
    fun `the shops draw what they draw, and it did not move`() {
        val restaurant = drawnExtents(SceneSpace.SceneVariant.RESTAURANT)
        assertEquals("the restaurant has one deal", 1, restaurant.size)
        assertEquals(
            "the restaurant draws 56 units and declares 56",
            56f, restaurant.single(), 0.01f,
        )
        val bar = drawnExtents(SceneSpace.SceneVariant.BAR)
        assertEquals("the bar has two figures", 2, bar.size)
        assertEquals("the bar's shorter figure", 54.09f, bar.min(), 0.01f)
        assertEquals("the bar's taller figure", 74.50f, bar.max(), 0.01f)
    }

    /**
     * **Each shop's declaration moves only with the numbers that keep its blits' size.**
     *
     * The renderer multiplies a piece unit by `SceneVariant.baseScale * (spriteUnitsTall /
     * unitsTall)`, and `baseScale` is `metresTall * pixelsPerMetre / spriteUnitsTall`, so the whole
     * product reduces to **`metresTall * pixelsPerMetre / unitsTall`** -- `spriteUnitsTall`
     * cancels. The two metres per piece unit are written here by hand rather than derived, because
     * a derivation from the table would pass however the table moves: 8.2 m over 96 units and
     * 7.7 m over 90.146 units, the common metre the shops' pieces are drawn at.
     *
     * It is the same guard `correcting the tower moved no pixel` gives the tower.
     */
    @Test
    fun `correcting the two shops moved no pixel of either`() {
        val shipped = mapOf(
            SceneSpace.SceneVariant.RESTAURANT to 8.2f / 96.0f,
            SceneSpace.SceneVariant.BAR to 7.7f / 90.146f,
        )
        for ((variant, metresPerPieceUnit) in shipped) {
            assertEquals(
                "$variant's metres per piece unit, which is what a blit is scaled by",
                metresPerPieceUnit,
                variant.metresTall / family(variant).unitsTall,
                0.0000005f,
            )
        }
        // And the other half of the product, so that a pair of compensating edits cannot pass:
        // the family's own ratio is what turns a piece unit into a variant unit.
        assertEquals(
            "the restaurant's variant units per piece unit",
            96f / 96.0f,
            SceneSpace.SceneVariant.RESTAURANT.spriteUnitsTall /
                family(SceneSpace.SceneVariant.RESTAURANT).unitsTall,
            0.000001f,
        )
        assertEquals(
            "the bar's variant units per piece unit",
            92f / 90.146f,
            SceneSpace.SceneVariant.BAR.spriteUnitsTall / family(SceneSpace.SceneVariant.BAR).unitsTall,
            0.000001f,
        )
    }

    /**
     * The tower is drawn at 3.857 px per unit at the reference line.
     *
     * The scale a variant is drawn at is `metres * pixelsPerMetre / spriteUnitsTall`: the tower's
     * 15.6 m over 182 units at `PIXELS_PER_METRE_AT_REFERENCE` gives 3.857 px per unit. An edit
     * that moves one of the two numbers without the other fails here.
     */
    @Test
    fun `correcting the tower moved no pixel`() {
        assertEquals(
            "the tower's pixels-per-unit",
            3.857142f,
            SceneSpace.SceneVariant.TOWER.metresTall * SceneSpace.PIXELS_PER_METRE_AT_REFERENCE /
                SceneSpace.SceneVariant.TOWER.spriteUnitsTall,
            0.0001f,
        )
    }

    /**
     * Every family draws at the one metre the scene measures everything else in.
     *
     * This is what makes the table above readable at all: `unitsTall` is derived from the drawing's
     * own metre (`8.2 m / 96 u = 0.08542`), so a piece unit is the same length in all six
     * families and a door drawn 20 units tall is 1.71 m whichever building it is in. A family that
     * drifted off it would put its windows and doors out of scale with its own people, which is a
     * different and worse fault than being a short building.
     *
     * **The expression is `metresTall / unitsTall` and nothing else.** Written as `metresTall /
     * spriteUnitsTall * spriteUnitsTall / unitsTall` it would read as the scene's scale times the
     * family's, and so as though it constrained `spriteUnitsTall`, which it does not: the factor
     * cancels, and this method passes whatever `spriteUnitsTall` holds.
     *
     * What guards `spriteUnitsTall` is elsewhere and is named here so nobody looks for it in this
     * method: the tower by `correcting the tower moved no pixel`, the two shops by
     * `correcting the two shops moved no pixel of either` and by `every family varies around what
     * it declares`, and every variant's own scale by `SceneSpaceTest`.
     */
    @Test
    fun `all six families draw at the common metre`() {
        // The school's 6.15 m over 72 piece units is 0.085417 to six figures -- 8.2 m over 96
        // units, the metre every family here is derived from, and the one `correcting the two
        // shops moved no pixel of either` pins the restaurant to by hand. It matters for the school
        // in particular because a child at one of its windows is scaled in piece units: a family
        // off the common metre would put its people out of scale with the street outside it.
        for (variant in listOf(
            SceneSpace.SceneVariant.HOUSE_SMALL, SceneSpace.SceneVariant.HOUSE_LARGE,
            SceneSpace.SceneVariant.TOWER, SceneSpace.SceneVariant.RESTAURANT,
            SceneSpace.SceneVariant.BAR, SceneSpace.SceneVariant.SCHOOL,
        )) {
            val metrePerPieceUnit = variant.metresTall / family(variant).unitsTall
            assertEquals("$variant metres per piece unit", 0.085417f, metrePerPieceUnit, 0.00005f)
        }
    }
}
