package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

/**
 * **What a frame writes is a renderer's own**: the wallpaper and a preview draw on two threads at once, so the shared objects
 * the frame reads from hold no state of their own -- the bar's chairs ([BarTerrace.Reading]), the lake's visitors
 * ([LakeParasols.Visitor]) and the falling gifts' bow (the sleigh's own shape) are each renderer's, and the bar's upper
 * pieces, worked out once, are kept in a map safe on two threads.
 */
class EffectScratchPerRendererTest {

    @Test
    fun `the bar, the lake's parasols and the falling gifts keep no state of their own`() {
        for (shared in listOf(BarTerrace::class.java, LakeParasols::class.java, FallingGiftDrawer::class.java)) {
            val held = shared.declaredFields.filter { Modifier.isStatic(it.modifiers) }
                .filter { !Modifier.isFinal(it.modifiers) || it.type == SceneShape::class.java }
                .map { it.name }
            assertEquals("${shared.simpleName}: fields written by a frame", emptyList<String>(), held)
        }
    }

    /**
     * **Nothing else is held in them**: besides numbers and strings, only the tables they read and one map safe on two
     * threads. A scratch put back in one of them (an array, a path, a map) fails here until it is a renderer's.
     */
    @Test
    fun `the shared objects hold only constants, the tables they read and a map safe on two threads`() {
        val tables = mapOf(
            BarTerrace::class.java to setOf("upperPieces"),
            LakeParasols::class.java to setOf("SLOTS", "CLOTHS"),
            FallingGiftDrawer::class.java to setOf("PAPERS", "RIBBONS"),
        )
        for ((shared, names) in tables) {
            val other = shared.declaredFields.filter { Modifier.isStatic(it.modifiers) }
                .filter { !it.type.isPrimitive && it.type != String::class.java && it.type != shared }
                .map { it.name }.filter { it !in names }
            assertEquals("${shared.simpleName}: objects held besides its tables", emptyList<String>(), other)
        }
        val memo = BarTerrace::class.java.getDeclaredField("upperPieces").type
        assertTrue("the bar's map is ${memo.simpleName}", java.util.concurrent.ConcurrentMap::class.java.isAssignableFrom(memo))
    }

    @Test
    fun `two readers of the bar keep their own answers`() {
        val flips = BarTerrace.Flips()
        flips.update(true, 0.0, cut = false)
        val a = BarTerrace.Reading()
        val b = BarTerrace.Reading()
        var t = 0.0
        var compared = 0
        while (t < 3600.0 && compared < 20) {
            t += 7.0
            if (a.chair(t, 3, 0, 0f, 10f, flips) == BarTerrace.NOBODY) continue
            val x = a.x
            val who = a.who
            for (seed in 0 until 40) b.chair(t + seed, seed, 1, 30f, 10f, flips)
            assertEquals(x, a.x)
            assertEquals(who, a.who)
            compared++
        }
        assertEquals(20, compared)
    }
}
