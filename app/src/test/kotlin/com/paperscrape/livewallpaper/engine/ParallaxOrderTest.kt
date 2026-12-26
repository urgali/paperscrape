package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **Farther layers slide slower.** A lake sliding faster than the hills in front of it would pass
 * its sparkles over the land before them while scrolling, and the water would read as nearer than
 * the hills.
 */
class ParallaxOrderTest {
    @Test
    fun `mountains, lake and hills slide in the order of their depth`() {
        val order = listOf(
            "back mountains" to PaperRenderer.MOUNTAINS_BACK_PARALLAX,
            "front mountains" to PaperRenderer.MOUNTAINS_FRONT_PARALLAX,
            "lake" to PaperRenderer.LAKE_PARALLAX,
            "hills" to PaperRenderer.HILL_PARALLAX,
        )
        for ((far, near) in order.zipWithNext()) {
            assertTrue("${far.first} (${far.second}) must slide slower than ${near.first} (${near.second})", far.second < near.second)
        }
    }
}
