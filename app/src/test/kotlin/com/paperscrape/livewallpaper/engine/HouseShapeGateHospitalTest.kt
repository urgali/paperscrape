package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The gate of the houses' shapes (decision 141) measures the hospital's front too**, and **each front as tall as it is
 * drawn**: the hospital is as wide as the school and lower, so a house low in front of a place covers a larger share of the
 * hospital's front than of any of the other six's. Here one small house a quarter of the street nearer than the place, a
 * little to either side of it, is held to the shapes that keep all seven fronts at most 39 % covered: its tallest shape
 * covers the hospital's front past 39 % (39.0 to 39.5 % across the positions) and no other building's, so a gate that
 * measured only the six the plan places with ([Storefront.PLANNED]) would let it through.
 */
class HouseShapeGateHospitalTest {

    @Test
    fun `a small house low in front of a place keeps the hospital's front clear`() {
        val street = SceneObjectCatalog.layoutFor("autumn", 0xFF8899AA.toInt()).staticObjects
        val place = street.filter { SceneObjectCatalog.isShop(it) }.minBy { it.depthFraction }
        val small = street.first { it.type == SceneObjectType.HOUSE && SceneObjectRenderer.variantFor(it) == SceneSpace.SceneVariant.HOUSE_SMALL }
        val sizes = SilhouetteDeal.HOUSES.count { it.variant == SceneSpace.SceneVariant.HOUSE_SMALL }
        var hospitalOnly = 0
        for ((dz, k) in listOf(0.24f to 352, 0.265f to 356, 0.285f to 360, 0.3f to 364)) for (side in listOf(-1, 1)) {
            val house = small.copy(tileFractionX = (place.tileFractionX + side * k / 8000f).mod(1f), depthFraction = place.depthFraction + dz)
            val objects = listOf(place, house)
            val masks = SceneObjectCatalog.houseShapeMasks(objects)
            val allowed = SceneObjectCatalog.allowedCovers(objects, masks, ::houseGateFronts)
            assertTrue("dz=$dz x=${side * k}: a front past 39 %: ${allowed.max()}", allowed.all { it <= 0.39f + 1e-4f })
            // What makes the case: some shape covers the hospital's front past 39 % and none of the six's.
            for (shape in 0 until sizes) {
                val one = mapOf(house to (1 shl shape))
                val hospital = SceneObjectCatalog.allowedCovers(objects, one) { houseGateFronts(it, arrayOf(Storefront.HOSPITAL)) }.max()
                val six = SceneObjectCatalog.allowedCovers(objects, one) { houseGateFronts(it, Storefront.PLANNED) }.max()
                if (hospital > 0.39f + 1e-4f && six <= 0.39f) hospitalOnly++
            }
        }
        assertTrue("no position here has a shape past 39 % on the hospital's front alone: the test holds nothing", hospitalOnly >= 8)
    }
}
