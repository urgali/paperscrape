package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **A house in front of a place takes only the shapes that keep the fronts behind it uncovered at 60 %** (decision 141).
 * The dice gives every house a shape of its size ([BuildingDice]);
 * one in front of a place only among those [SceneObjectCatalog.houseShapeMasks] allows it, so the 40 % rule holds for
 * each of the seven buildings in each place of every built-in street on each of its thirty days, whatever the houses roll.
 *
 * Held here by the catalogue's own measure ([SceneObjectCatalog.allowedCovers], every house at the tallest shape it may
 * take; a front no lower shape can clear by that measure is held to its houses' lowest); `StorefrontFrontVisibilityTest`
 * holds the 40 % by each tree's own crown, with the trees and with the palms.
 */
class HouseShapeGateTest {

    private val themes = listOf(
        "sunset", "autumn", "winter", "desert", "christmas", "new_year",
        "beach", "city", "tundra", "easter", "halloween", "spring",
    )

    /**
     * The gate's promise, front by front, by its own measure (each tree's crown as drawn, the *Palms* switch's swap too):
     * with every house at the tallest shape it may take, each front is covered at most 40 %, or no more than with every
     * house in front of a place at its lowest shape -- a front the houses cannot clear, left as it is, which
     * [StorefrontFrontVisibilityTest] measures with each tree's own crown.
     */
    @Test
    fun `on every built-in street of every day, no front is covered past 40 per cent whatever its houses roll`() {
        var restricted = 0
        var needed = 0
        var leftAsIs = 0
        val failures = ArrayList<String>()
        for (day in 0 until SceneDay.STREETS) for (themeId in themes) {
            val objects = SceneObjectCatalog.layoutFor(themeId, 0xFF8899AA.toInt(), day).staticObjects
            val masks = SceneObjectCatalog.houseShapeMasks(objects)
            restricted += masks.size
            for ((house, mask) in masks) assertTrue("d$day $themeId: a house with no shape left at x=${house.tileFractionX}", mask != 0)
            val lowest = lowestShapes(objects)
            // And on the street with every tree a palm and every palm a tree, measured on its own: the masks must hold there too.
            val swapped = objects.map {
                when (it.type) {
                    SceneObjectType.TREE -> it.copy(type = SceneObjectType.PALM_TREE)
                    SceneObjectType.PALM_TREE -> it.copy(type = SceneObjectType.TREE)
                    else -> it
                }
            }
            for ((street, label) in listOf(objects to "", swapped to " swapped")) {
                val allowed = SceneObjectCatalog.allowedCovers(street, masks.mapKeys { (o, _) -> street[objects.indexOf(o)] }, ::fronts)
                val floor = SceneObjectCatalog.allowedCovers(street, lowest.mapKeys { (o, _) -> street[objects.indexOf(o)] }, ::fronts)
                assertEquals(allowed.size, floor.size)
                for (k in allowed.indices) {
                    if (allowed[k] > 0.40f && allowed[k] > floor[k] + 1e-4f) failures += "d$day $themeId$label #$k ${"%.1f".format(allowed[k] * 100)}%"
                    if (label.isEmpty() && floor[k] > 0.40f) leftAsIs++
                }
            }
            if (SceneObjectCatalog.worstAllowedCover(objects, emptyMap()) > 0.40f) needed++
        }
        println(
            "HOUSE_SHAPES $restricted houses keep fewer shapes; on $needed streets of ${SceneDay.STREETS * themes.size} every shape " +
                "would cover a front past 40 %; $leftAsIs fronts past it by the gate's measure with every house at its lowest",
        )
        assertTrue("fronts covered past 40 % with a house that could go lower: $failures", failures.isEmpty())
        assertTrue("the gate keeps every shape everywhere: this test saw nothing to hold", restricted > 0 && needed > 0)
    }

    /**
     * The fronts measured here, written out apart from the gate's: each of the seven buildings ([Storefront.ALL]) in
     * [place], as tall as its family declares and as it draws, as wide as its ink, at the place's metre and the
     * reference viewport (1080 x 2340, the plan's).
     */
    private fun fronts(place: StaticSceneObject): List<FloatArray> {
        val refW = 1080f
        val refH = 2340f
        val s = SceneObjectRenderer.effectiveScaleFor(place, refH)
        val g = refH * SceneSpace.groundYFraction(place.depthFraction)
        val x = place.tileFractionX * refW * 2f
        val v = SceneObjectRenderer.variantFor(place)
        val metre = v.spriteUnitsTall / NeighbourhoodTable.FAMILIES.getValue(v).unitsTall
        val out = ArrayList<FloatArray>()
        for (b in Storefront.values()) {
            val half = b.halfWidthUnits * metre * s
            out += floatArrayOf(x - half, g - b.family.unitsTall * metre * s, x + half, g)
            out += floatArrayOf(x - half, g - b.inkTallUnits * metre * s, x + half, g)
        }
        return out
    }

    /** Each house in front of a place, small or large, at its lowest shape alone (its family's height, snow and lamps left out). */
    private fun lowestShapes(objects: List<StaticSceneObject>): Map<StaticSceneObject, Int> {
        val places = objects.filter { SceneObjectCatalog.isShop(it) }
        val out = HashMap<StaticSceneObject, Int>()
        val deal = NeighbourhoodComposer.Deal()
        for (o in objects) {
            val v = SceneObjectRenderer.variantFor(o)
            if (o.type != SceneObjectType.HOUSE || (v != SceneSpace.SceneVariant.HOUSE_SMALL && v != SceneSpace.SceneVariant.HOUSE_LARGE)) continue
            if (places.none { it.depthFraction < o.depthFraction }) continue
            val family = NeighbourhoodTable.FAMILIES.getValue(v)
            val shapes = SilhouetteDeal.HOUSES.indices.filter { SilhouetteDeal.HOUSES[it].variant == v }
            val talls = shapes.map { shape ->
                NeighbourhoodComposer.deal(family, o.copy(silhouette = shape), deal)
                var top = 0f
                for (d in 0 until deal.size) for (part in deal[d].piece.parts) {
                    if (part.res == 0 || part.role == PartRole.SNOW || part.role == PartRole.LAMP || part.role == PartRole.OCCUPANTS) continue
                    top = maxOf(top, -(deal[d].baseY + part.y))
                }
                maxOf(v.spriteUnitsTall, top * v.spriteUnitsTall / family.unitsTall)
            }
            val least = talls.min()
            var mask = 0
            for (k in talls.indices) if (talls[k] <= least + 1e-4f) mask = mask or (1 shl k)
            out[o] = mask
        }
        return out
    }

    /**
     * **On made-up streets too**: one place of a built-in street and one house in front of it, small or large, at three
     * depths and 400 positions along the tile, alone and with a tree in front at five positions -- the house that alone
     * decides a front, the hospital's among them, and a crown that makes a drawn height the worse front, which no built-in
     * street has. Each front, measured here apart from the gate, stays covered at most as far as the gate lowers houses
     * for (39 %, a point under the rule), with the house at the tallest shape it may take, or no more than at its lowest.
     */
    @Test
    fun `one house in front of one place keeps every front of the seven clear wherever it stands`() {
        val street = SceneObjectCatalog.layoutFor("autumn", 0xFF8899AA.toInt(), 0).staticObjects
        val place = street.filter { SceneObjectCatalog.isShop(it) }.minBy { it.depthFraction }
        val tree = street.first { it.type == SceneObjectType.TREE }
        val houses = listOf(SceneSpace.SceneVariant.HOUSE_SMALL, SceneSpace.SceneVariant.HOUSE_LARGE).map { v ->
            street.first { it.type == SceneObjectType.HOUSE && SceneObjectRenderer.variantFor(it) == v }
        }
        val trees = listOf<StaticSceneObject?>(null) + (0 until 5).map { j ->
            tree.copy(tileFractionX = (place.tileFractionX + (j - 2) / 200f).mod(1f), depthFraction = place.depthFraction + 0.01f)
        }
        var restricted = 0
        val failures = ArrayList<String>()
        for (house in houses) for (dz in listOf(0.02f, 0.08f, 0.2f)) for (k in 0 until 400) for (t in trees) {
            val h = house.copy(tileFractionX = (place.tileFractionX + (k - 200) / 4000f).mod(1f), depthFraction = place.depthFraction + dz)
            val objects = listOfNotNull(place, h, t)
            val masks = SceneObjectCatalog.houseShapeMasks(objects)
            if (masks.isNotEmpty()) restricted++
            val allowed = SceneObjectCatalog.allowedCovers(objects, masks, ::fronts)
            val floor = SceneObjectCatalog.allowedCovers(objects, lowestShapes(objects), ::fronts)
            for (j in allowed.indices) {
                if (allowed[j] > 0.39f + 1e-4f && allowed[j] > floor[j] + 1e-4f) {
                    failures += "${SceneObjectRenderer.variantFor(h)} dz=$dz k=$k tree=${t?.tileFractionX} front #$j ${"%.1f".format(allowed[j] * 100)}%"
                }
            }
        }
        assertTrue("fronts covered past 39 % with a house that could go lower: ${failures.size}, ${failures.take(12)}", failures.isEmpty())
        assertTrue("no made-up street kept the house to fewer shapes", restricted > 0)
    }

    /**
     * **The gate measures a tree as tall as its snow**: the drop's and the poplar's snow caps stand a unit or so above
     * their crowns and the bare branches, a strip no built-in street puts over a front. A made-up front exactly on that
     * strip, with the tree in front of a place, each kind turned both ways: the gate's measure covers it whole. Written
     * out here from the drawings' ink ([SpriteOccluderTable.TREE_CROWN]), apart from the gate.
     */
    @Test
    fun `the gate measures each tree up to the top of its snow cap`() {
        val street = SceneObjectCatalog.layoutFor("autumn", 0xFF8899AA.toInt(), 0).staticObjects
        val place = street.filter { SceneObjectCatalog.isShop(it) }.minBy { it.depthFraction }
        val tree0 = street.first { it.type == SceneObjectType.TREE }
        val table = SpriteOccluderTable.TREE_CROWN
        val seen = HashSet<String>()
        var strips = 0
        for (k in 0 until 1000) {
            val tree = tree0.copy(tileFractionX = k / 1000f, depthFraction = place.depthFraction + 0.05f)
            val seed = SceneObjectRenderer.idleSeedOf(tree)
            val species = TreeSpecies.of(seed)
            val turned = TreeSpecies.mirrored(seed)
            if (!seen.add("$species $turned")) continue
            val crown = when (species) {
                TreeSpecies.POPLAR -> 2
                TreeSpecies.DROP -> 1
                else -> 0
            }
            val s = SceneObjectRenderer.effectiveScaleFor(tree, 2340f)
            val g = 2340f * SceneSpace.groundYFraction(tree.depthFraction)
            val x = tree.tileFractionX * 1080f * 2f
            // A drawing's box as the occluder model reads it: centred on its ink, cut to the widest row and the tallest column.
            fun box(i: Int): FloatArray {
                val b = table[i]
                val sign = if (turned && i != 3) -1f else 1f
                val cx = sign * (b.contentLeft + b.contentRight) / 2f
                val cy = (b.contentTop + b.contentBottom) / 2f
                val hw = (b.contentRight - b.contentLeft) * b.rowMax / 2f
                val hh = (b.contentBottom - b.contentTop) * b.columnMax / 2f
                return floatArrayOf(x + (cx - hw) * s, g + (cy - hh) * s, x + (cx + hw) * s, g + (cy + hh) * s)
            }
            val cap = box(crown + 4)
            val below = minOf(box(crown)[1], box(3)[1])
            if (cap[1] >= below - 0.5f) continue
            strips++
            val strip = floatArrayOf(cap[0] + 0.5f, cap[1] + 0.1f, cap[2] - 0.5f, below - 0.1f)
            val cover = SceneObjectCatalog.allowedCovers(listOf(place, tree), emptyMap()) { listOf(strip) }[0]
            assertTrue("kind $species turned $turned: the strip only its snow cap reaches is covered ${"%.2f".format(cover)}", cover > 0.99f)
        }
        assertEquals("the three kinds, each turned both ways", 6, seen.size)
        assertTrue("no tree's snow cap stands above its crown: this test saw nothing to hold", strips >= 2)
    }

    /** A house behind every place, or a street with no place, keeps all its shapes: the dice is free there. */
    @Test
    fun `a house no place stands behind keeps every shape`() {
        val objects = SceneObjectCatalog.layoutFor("autumn", 0xFF8899AA.toInt(), 0).staticObjects
        val masks = SceneObjectCatalog.houseShapeMasks(objects)
        val deepestPlace = objects.filter { SceneObjectCatalog.isShop(it) }.minOf { it.depthFraction }
        for (house in masks.keys) assertTrue("x=${house.tileFractionX}", house.depthFraction > deepestPlace)
        assertEquals(emptyMap<StaticSceneObject, Int>(), SceneObjectCatalog.houseShapeMasks(objects.filter { !SceneObjectCatalog.isShop(it) }))
    }
}
