package com.paperscrape.livewallpaper.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.paperscrape.livewallpaper.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * **Where each leafy tree's snow lands on its crown**, measured on the shipped PNGs of the three kinds (decision 126): the
 * oak, the drop and the poplar, each crown and its snow drawn on one canvas by `tools/assets/scene/build_scene.py` and blitted
 * at one origin (`TreeSpriteLayout`: `CANOPY_X`, `DROP_X`, `POPLAR_X`, with `CANOPY_Y`).
 *
 * The snow is a paper of its own cut over the crown's top, its edge cut by the scissors apart from the crown's, so it is
 * not a subset of the leaves to the pixel: it may stand proud of them by up to [OVERHANG_PX] (two units on the 3x grid), as
 * one paper laid on another does. What it may not do is lie in open sky, nor sit anywhere but on its own crown's top.
 * **It is an assertion about the artwork**, which nothing else on the phone checks: a redrawn crown or snow that no longer
 * agree would fail here rather than in a golden, where a few hundred stray pixels of snow could pass unseen.
 */
@RunWith(AndroidJUnit4::class)
class TreeArtworkAlignmentTest {

    private fun decode(resId: Int): Bitmap {
        val options = BitmapFactory.Options().apply { inScaled = false }
        return BitmapFactory.decodeResource(
            InstrumentationRegistry.getInstrumentation().targetContext.resources,
            resId,
            options,
        )
    }

    private fun opaque(bitmap: Bitmap, x: Int, y: Int): Boolean =
        x in 0 until bitmap.width && y in 0 until bitmap.height && (bitmap.getPixel(x, y) ushr 24) > 8

    /** Whether the crown has a leaf within [radius] px of ([x], [y]). */
    private fun nearLeaf(crown: Bitmap, x: Int, y: Int, radius: Int): Boolean {
        for (dy in -radius..radius) for (dx in -radius..radius) {
            if (dx * dx + dy * dy <= radius * radius && opaque(crown, x + dx, y + dy)) return true
        }
        return false
    }

    /** Snow pixels that miss the crown, when the snow is offset by [dx], [dy] sprite pixels; and how many there are. */
    private fun snowOffCrown(crown: Bitmap, snow: Bitmap, dx: Int, dy: Int): Pair<Int, Int> {
        var off = 0
        var total = 0
        for (y in 0 until snow.height) for (x in 0 until snow.width) {
            if (!opaque(snow, x, y)) continue
            total++
            if (!opaque(crown, x + dx, y + dy)) off++
        }
        return off to total
    }

    /** The three kinds: crown, snow, and the least snow a kind's cap is drawn with (the shipped caps hold 5 583, 880, 1 055). */
    private val kinds = listOf(
        Triple("oak", R.drawable.tree_canopy_oak to R.drawable.tree_canopy_oak_snowcap, 4_000),
        Triple("drop", R.drawable.tree_canopy_drop to R.drawable.tree_canopy_drop_snowcap, 600),
        Triple("poplar", R.drawable.tree_canopy_poplar to R.drawable.tree_canopy_poplar_snowcap, 700),
    )

    /** **The measurement.** At the shared origin the renderer uses, every pixel of snow is on its crown or within [OVERHANG_PX] of it. */
    @Test
    fun eachSnowLiesOnItsCrown() {
        for ((kind, pair, least) in kinds) {
            val crown = decode(pair.first)
            val snow = decode(pair.second)
            var total = 0
            var adrift = 0
            for (y in 0 until snow.height) for (x in 0 until snow.width) {
                if (!opaque(snow, x, y)) continue
                total++
                if (!nearLeaf(crown, x, y, OVERHANG_PX)) adrift++
            }
            android.util.Log.i("SNOWCAP", "$kind: $adrift of $total snow pixels farther than $OVERHANG_PX px from a leaf")
            assertTrue("$kind: expected a cap of snow to measure, got $total pixels", total >= least)
            assertEquals("$kind: the snow must lie on its crown", 0, adrift)
        }
    }

    /**
     * **The shared origin is the only place the snow fits**: displaced by any of the offsets a "correction" might pick --
     * three units (9 px) left, right or up, or two up and left -- each cap leaves its crown by a hundred pixels more than at
     * the origin. Sliding it down buries snow in leaves and spills nothing, which [eachSnowSitsOnItsCrownsTop] catches.
     */
    @Test
    fun anyDisplacementFromTheCrownsOriginPushesSnowOffIt() {
        for ((kind, pair, _) in kinds) {
            val crown = decode(pair.first)
            val snow = decode(pair.second)
            val (atOrigin, _) = snowOffCrown(crown, snow, 0, 0)
            for ((dx, dy) in listOf(9 to 0, -9 to 0, 0 to -9, -6 to -6)) {
                val (off, total) = snowOffCrown(crown, snow, dx, dy)
                android.util.Log.i("SNOWCAP", "$kind offset ($dx,$dy): $off of $total snow pixels off the crown, $atOrigin at the origin")
                assertTrue("$kind: displacing the snow by ($dx,$dy) should spill it, spilled $off against $atOrigin", off >= atOrigin + 100)
            }
        }
    }

    /** Each snow starts where its crown starts: its top row within [OVERHANG_PX] of the crown's, and on leaves within as many rows. */
    @Test
    fun eachSnowSitsOnItsCrownsTop() {
        for ((kind, pair, _) in kinds) {
            val crown = decode(pair.first)
            val snow = decode(pair.second)
            val crownTop = (0 until crown.height).first { y -> (0 until crown.width).any { opaque(crown, it, y) } }
            val snowTop = (0 until snow.height).first { y -> (0 until snow.width).any { opaque(snow, it, y) } }
            assertTrue("$kind: the snow's top ($snowTop) is not the crown's ($crownTop)", abs(snowTop - crownTop) <= OVERHANG_PX)
            // The drop's top is a point a pixel or two wide: the snow lies on the crown within the top [OVERHANG_PX] rows.
            val onTheTop = (crownTop until crownTop + OVERHANG_PX).sumOf { y -> (0 until snow.width).count { opaque(snow, it, y) && opaque(crown, it, y) } }
            assertTrue("$kind: no snow lies on the crown's top", onTheTop > 0)
        }
    }

    /** The offsets the renderer and the preview both read for the oak, asserted to be the same one. */
    @Test
    fun bothCallersUseTheCrownsOrigin() {
        assertEquals(TreeSpriteLayout.CANOPY_X, TreeSpriteLayout.SNOWCAP_X, 0f)
        assertEquals(TreeSpriteLayout.CANOPY_Y, TreeSpriteLayout.SNOWCAP_Y, 0f)
    }

    private companion object {
        /** Two units on the 3x grid: how far a snow cut apart from its crown may stand proud of the leaves. */
        const val OVERHANG_PX = 6
    }
}
