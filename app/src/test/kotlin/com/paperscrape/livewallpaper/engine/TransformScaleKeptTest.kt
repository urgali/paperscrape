package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

/**
 * [SceneTransform.uniformScale] keeps its last answer while the matrix's linear part stays: after every operation the kept
 * answer must be the one worked out afresh from the matrix, to the bit -- through saves and restores, scales, turns by
 * degrees and by a kept cosine and sine, translations and resets, in long random runs.
 */
class TransformScaleKeptTest {

    private fun fresh(t: SceneTransform): Float {
        val determinant = t.a * t.d - t.b * t.c
        return kotlin.math.sqrt(if (determinant < 0f) -determinant else determinant)
    }

    @Test
    fun `the kept scale is always the matrix's own`() {
        for (seed in 0 until 40) {
            val rnd = Random(seed)
            val t = SceneTransform()
            for (step in 0 until 2_000) {
                when (rnd.nextInt(8)) {
                    0 -> t.save()
                    1 -> t.restore()
                    2 -> t.translate(rnd.nextFloat() * 400f - 200f, rnd.nextFloat() * 400f - 200f)
                    3 -> t.scale(0.2f + rnd.nextFloat() * 2f, if (rnd.nextBoolean()) 0.2f + rnd.nextFloat() * 2f else -(0.2f + rnd.nextFloat()))
                    4 -> t.rotate(rnd.nextFloat() * 720f - 360f)
                    5 -> { val deg = rnd.nextFloat() * 360f; t.rotateBy(SceneTransform.cosOf(deg), SceneTransform.sinOf(deg)) }
                    6 -> if (rnd.nextInt(50) == 0) t.reset()
                    else -> t.uniformScale()
                }
                assertEquals("seed $seed, step $step", fresh(t).toRawBits(), t.uniformScale().toRawBits())
            }
        }
    }
}
