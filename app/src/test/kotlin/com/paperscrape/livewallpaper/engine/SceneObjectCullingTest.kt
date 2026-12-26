package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for the off-screen culling predicate, [SceneObjectRenderer.isHorizontallyVisible], which
 * decides whether a copy of a static object is drawn.
 *
 * The requirement is asymmetric, and these tests are written around that asymmetry:
 *
 *  - **Never clip early.** An object with even one pixel on screen must be drawn. Getting this
 *    wrong is a visible regression — objects popping out at a screen edge.
 *  - **Skip what cannot be seen.** Getting this wrong only costs wasted draw calls.
 *
 * So the predicate is deliberately inclusive at the boundary, and the "no early clipping" tests
 * below check the exact touching case rather than approximating it.
 */
class SceneObjectCullingTest {

    /** Two half-widths for the predicate, in pixels: MAX_OBJECT_HALF_WIDTH_UNITS (96) at a scale of 1.1 and of 2.6. */
    private val smallestHalfWidth = 96f * 2f * 0.55f // 105.6
    private val largestHalfWidth = 96f * 2f * 1.30f  // 249.6

    private val screenWidths = floatArrayOf(720f, 1080f, 1440f, 2160f, 2560f, 3200f)

    // --- Basic visibility ---------------------------------------------------------------------

    @Test
    fun `object in the middle of the screen is visible`() {
        assertTrue(SceneObjectRenderer.isHorizontallyVisible(540f, largestHalfWidth, 1080f))
    }

    @Test
    fun `object far off the left is culled`() {
        assertFalse(SceneObjectRenderer.isHorizontallyVisible(-5000f, largestHalfWidth, 1080f))
    }

    @Test
    fun `object far off the right is culled`() {
        assertFalse(SceneObjectRenderer.isHorizontallyVisible(5000f, largestHalfWidth, 1080f))
    }

    // --- No early clipping --------------------------------------------------------------------

    @Test
    fun `object just touching the left edge is still drawn`() {
        val halfWidth = largestHalfWidth
        // Right edge of the object lands exactly on x = 0.
        assertTrue(SceneObjectRenderer.isHorizontallyVisible(-halfWidth, halfWidth, 1080f))
        // One unit further on screen: definitely drawn.
        assertTrue(SceneObjectRenderer.isHorizontallyVisible(-halfWidth + 1f, halfWidth, 1080f))
    }

    @Test
    fun `object just touching the right edge is still drawn`() {
        val halfWidth = largestHalfWidth
        val screenWidth = 1080f
        assertTrue(SceneObjectRenderer.isHorizontallyVisible(screenWidth + halfWidth, halfWidth, screenWidth))
        assertTrue(SceneObjectRenderer.isHorizontallyVisible(screenWidth + halfWidth - 1f, halfWidth, screenWidth))
    }

    @Test
    fun `object one unit beyond either edge is culled`() {
        val halfWidth = largestHalfWidth
        val screenWidth = 1080f
        assertFalse(SceneObjectRenderer.isHorizontallyVisible(-halfWidth - 1f, halfWidth, screenWidth))
        assertFalse(SceneObjectRenderer.isHorizontallyVisible(screenWidth + halfWidth + 1f, halfWidth, screenWidth))
    }

    @Test
    fun `visibility is continuous as an object scrolls across the screen`() {
        // Walk an object from well off the left to well off the right and assert the visible
        // range is one unbroken interval: no flicker, no gap, no early disappearance.
        val halfWidth = largestHalfWidth
        val screenWidth = 1080f
        var seenVisible = false
        var seenHiddenAfterVisible = false

        var x = -2000f
        while (x <= 3200f) {
            val visible = SceneObjectRenderer.isHorizontallyVisible(x, halfWidth, screenWidth)
            if (visible) {
                assertFalse("visibility toggled back on after ending at x=$x", seenHiddenAfterVisible)
                seenVisible = true
            } else if (seenVisible) {
                seenHiddenAfterVisible = true
            }
            x += 1f
        }
        assertTrue("object was never visible anywhere", seenVisible)
        assertTrue("object never left the screen", seenHiddenAfterVisible)
    }

    @Test
    fun `culling draws every object that could actually be seen`() {
        // The safety property: for every position and every screen size, if an object has any
        // pixel on screen then the predicate keeps it.
        for (screenWidth in screenWidths) {
            for (halfWidth in floatArrayOf(smallestHalfWidth, largestHalfWidth)) {
                var x = -3000f
                while (x <= 6000f) {
                    val actuallyOnScreen = (x + halfWidth) >= 0f && (x - halfWidth) <= screenWidth
                    if (actuallyOnScreen) {
                        assertTrue(
                            "clipped a visible object at x=$x halfWidth=$halfWidth screenWidth=$screenWidth",
                            SceneObjectRenderer.isHorizontallyVisible(x, halfWidth, screenWidth),
                        )
                    }
                    x += 7f
                }
            }
        }
    }

    // --- Degenerate inputs ----------------------------------------------------------------------

    @Test
    fun `zero half width behaves like a point test`() {
        assertTrue(SceneObjectRenderer.isHorizontallyVisible(0f, 0f, 1080f))
        assertTrue(SceneObjectRenderer.isHorizontallyVisible(1080f, 0f, 1080f))
        assertFalse(SceneObjectRenderer.isHorizontallyVisible(-1f, 0f, 1080f))
        assertFalse(SceneObjectRenderer.isHorizontallyVisible(1081f, 0f, 1080f))
    }

    @Test
    fun `an object wider than the screen is always visible while it overlaps`() {
        val halfWidth = 4000f
        assertTrue(SceneObjectRenderer.isHorizontallyVisible(540f, halfWidth, 1080f))
        assertTrue(SceneObjectRenderer.isHorizontallyVisible(-3000f, halfWidth, 1080f))
        assertFalse(SceneObjectRenderer.isHorizontallyVisible(-4001f, halfWidth, 1080f))
    }

    /**
     * [SceneObjectRenderer.MAX_OBJECT_HALF_WIDTH_UNITS] covers the widest static object, measured: each dealt building's
     * pieces off their PNGs (every part drawn, snow and lamps included) and its ground shadow, at its place's scale
     * (`spriteUnitsTall / unitsTall`, as the renderer draws them), any of the seven in a place's row; and the trees' and
     * palms' crowns ([SpriteOccluderTable]). Below the widest, an object is clipped at a screen edge.
     */
    @Test
    fun `measured object extent stays within the declared bound`() {
        val png = object : StorefrontFrontVisibilityBase() {}
        val placeFamilies = Storefront.ALL.map { it.family }.toSet()
        val unit = SpriteBlitter.SPRITE_PIXELS_PER_UNIT
        var widest = 0f
        var widestName = ""
        fun reach(name: String, units: Float) {
            if (units > widest) { widest = units; widestName = name }
        }
        for ((variant, own) in NeighbourhoodTable.FAMILIES) {
            val scale = variant.spriteUnitsTall / own.unitsTall
            val standing = if (own in placeFamilies) Storefront.ALL.map { it.name to it.family } else listOf(variant.name to own)
            for ((name, family) in standing) {
                reach("$name in the $variant row, its shadow", family.shadowHalf * scale)
                for (slot in family.slots) for (piece in slot.options + slot.heights) for (part in piece.parts) {
                    if (part.res == 0) continue
                    val (left, right) = png.inkColumns(part.res) ?: continue
                    reach("$name in the $variant row, ${png.names.getValue(part.res)}", maxOf(-(part.x + left / unit), part.x + right / unit) * scale)
                }
            }
        }
        for (crown in SpriteOccluderTable.TREE_CROWN + SpriteOccluderTable.PALM_CROWN) reach("a crown", maxOf(-crown.contentLeft, crown.contentRight))
        println("WIDEST_STATIC_OBJECT ${"%.1f".format(widest)} units: $widestName")
        assertTrue("measured nothing: $widest", widest > 50f)
        assertTrue(
            "$widestName reaches ${"%.1f".format(widest)} units, past MAX_OBJECT_HALF_WIDTH_UNITS",
            SceneObjectRenderer.MAX_OBJECT_HALF_WIDTH_UNITS >= widest,
        )
    }
}
