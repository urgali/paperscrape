package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The lowest point of the endless crest is known** (`DESIGN_NOTES.md` §12, decisions 137, 138 and 143): *Show Parasols*
 * says «The lake is too low to have a shore» when the water does not stand above the lowest point any stretch's crest can
 * reach ([EndlessHills.VALLEY_WAVE_BOUND]). The bound holds -- the crest's wave, read densely over every phase
 * [EndlessHills.phaseOf] can give, never goes past it -- and the built-in themes' lakes, as they ship, keep the shore they had.
 */
class EndlessShoreTest {

    @Test
    fun `no phase of the crest goes past the known lowest point`() {
        // The wave's highest over every phase phaseOf gives (0 until 2 pi), read at 4 096 points x 3 142 phases.
        var top = -2.0
        for (p in 0 until 3142) for (i in 0 until 4096) {
            top = maxOf(top, SceneSpace.hillCrestWave(i / 4096f, p * 0.002f).toDouble())
        }
        assertTrue("$top <= ${EndlessHills.VALLEY_WAVE_BOUND}", top <= EndlessHills.VALLEY_WAVE_BOUND)
        assertTrue("the bound is the crest's own, not a loose one: $top", EndlessHills.VALLEY_WAVE_BOUND - top < 0.001)
        // And phaseOf gives no phase outside the range read.
        for (h in -5000 until 5000) {
            val p = EndlessHills.phaseOf(0x6A1B, h)
            assertTrue("$h: $p", p >= 0f && p < 6.2832f)
        }
    }

    @Test
    fun `the built-in lakes keep the shore they shipped with`() {
        val expected = mapOf("beach" to LakeParasols.Shore.SHORE, "spring" to LakeParasols.Shore.SHORE, "tundra" to LakeParasols.Shore.TOO_LOW)
        for (theme in ThemeCatalog.ALL) {
            val c = defaultCustomizationFor(theme.id)
            assertEquals(theme.id, expected[theme.id] ?: LakeParasols.Shore.NO_LAKE, LakeParasols.shore(c.lake, c.hillsVariation))
        }
    }
}
