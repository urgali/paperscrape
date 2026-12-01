package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The fold's bow is worked out once, with the object ([PaperMountain.FOLD_SINES]), not at every step of every mountain
 * of every frame: each entry must be the float the drawing worked out, `sin(pi * k / FOLD_STEPS)`, bit for bit, or the
 * shaded face moves.
 */
class PaperMountainFoldTest {
    @Test
    fun `every step's bow is the sine the drawing would work out`() {
        assertEquals(PaperMountain.FOLD_STEPS + 1, PaperMountain.FOLD_SINES.size)
        for (k in 0..PaperMountain.FOLD_STEPS) {
            val t = k / PaperMountain.FOLD_STEPS.toFloat()
            assertEquals("step $k", kotlin.math.sin(Math.PI.toFloat() * t).toRawBits(), PaperMountain.FOLD_SINES[k].toRawBits())
        }
    }
}
