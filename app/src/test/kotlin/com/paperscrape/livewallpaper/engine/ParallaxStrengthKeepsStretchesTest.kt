package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **A change of *Parallax strength* moves no stretch** (decisions 143 and 145): each layer's shift is
 * `-(drift + swipe) * width * parallax * strength`, so the renderer rescales the drift by the old strength over the new one
 * ([PaperRenderer.driftKeptAcross]); the stretch under the screen's middle, and every layer's shift, stay where they were, at
 * the first start, after 30 days and after ten years at the fastest, with the swipe on and off. The first strength a renderer
 * is given is the store's and rescales nothing.
 */
class ParallaxStrengthKeepsStretchesTest {

    private val width = 720.0

    private fun shift(drift: Double, swipe: Float, strength: Float, parallax: Double) =
        -(drift + swipe) * width * parallax * strength

    @Test
    fun `no layer and no stretch moves when the strength changes`() {
        val strengths = listOf(0.5f, 0.8f, 1f, 1.37f, 2f)
        for (drift in listOf(0.0, 3.3, 30 * 86400.0 * 0.04, 3650 * 86400.0 * 0.04)) for (swipe in listOf(0f, 0.25f, 1f)) {
            for (old in strengths) for (new in strengths) {
                val kept = PaperRenderer.driftKeptAcross(drift, swipe, old, new)
                for (parallax in listOf(PaperRenderer.HILL_PARALLAX.toDouble(), 0.035, 0.08)) {
                    val before = shift(drift, swipe, old, parallax)
                    val after = shift(kept, swipe, new, parallax)
                    assertEquals("drift $drift swipe $swipe $old -> $new parallax $parallax", before, after, 1e-3 + Math.abs(before) * 1e-12)
                }
                val hills = PaperRenderer.HILL_PARALLAX.toDouble()
                assertEquals("the stretch under the middle, drift $drift $old -> $new",
                    SceneState.stretchAt(drift + swipe, hills * old), SceneState.stretchAt(kept + swipe, hills * new))
            }
        }
    }

    @Test
    fun `the renderer rescales on a change, saves the position it kept, and not on the first value`() {
        val root = listOf(File("src/main/kotlin"), File("app/src/main/kotlin")).first { it.isDirectory }
        val lines = File(root, "com/paperscrape/livewallpaper/engine/PaperRenderer.kt").readLines().map { it.substringBefore("//").trim() }
        val from = lines.indexOf("var parallaxStrength: Float = 1f")
        assertTrue(from >= 0)
        assertEquals(listOf(
            "var parallaxStrength: Float = 1f",
            "set(value) {",
            "if (parallaxStrengthGiven && value != field && field > 0f && value > 0f) {",
            "val swipe = if (swipeScrollEnabled) homeScreenOffset else 0f",
            "continuousScrollAccum = driftKeptAcross(continuousScrollAccum, swipe, field, value)",
            "keepScene()",
            "}",
            "parallaxStrengthGiven = true",
            "field = value",
            "}",
            "private var parallaxStrengthGiven = false",
        ), lines.subList(from, lines.size).filter { it.isNotEmpty() }.take(11))
    }
}
