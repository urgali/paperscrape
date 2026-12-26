package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A tree's autumn leaves fall from a strip [TreeSpecies.CROWN_HALF_WIDTH] either side of its trunk (`recordLeafSource`),
 * so that strip is no wider than the crown is drawn: between the ink's nearer and farther side, read off the shipped
 * drawings ([SpriteOccluderTable.TREE_CROWN], which `SpriteOccluderTableFreshnessTest` measures again from the PNGs). The
 * poplar's 27 reached four units past its ink (23.3) and gave each poplar a leaf more (decision 156).
 */
class CrownLeafStripTest {
    @Test
    fun `each kind's leaves fall from no wider than its crown is drawn`() {
        // The table's order: the oak, the drop, the poplar.
        val ink = mapOf(
            TreeSpecies.OAK to SpriteOccluderTable.TREE_CROWN[0],
            TreeSpecies.DROP to SpriteOccluderTable.TREE_CROWN[1],
            TreeSpecies.POPLAR to SpriteOccluderTable.TREE_CROWN[2],
        )
        for ((kind, box) in ink) {
            val nearer = minOf(-box.contentLeft, box.contentRight)
            val farther = maxOf(-box.contentLeft, box.contentRight)
            val half = TreeSpecies.CROWN_HALF_WIDTH[kind]
            assertTrue("kind $kind: the strip's $half against the ink's $nearer..$farther", half >= nearer - 0.5f && half <= farther + 0.5f)
        }
    }
}
