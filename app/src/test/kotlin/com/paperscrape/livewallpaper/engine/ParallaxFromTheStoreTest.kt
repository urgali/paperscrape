package com.paperscrape.livewallpaper.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **A renderer's first *Parallax strength* is the store's** (decision 148, `PaperRenderer.parallaxStrength`):
 * the kept position was drifted under the stored strength, and the first strength a renderer is given rescales nothing. A
 * renderer built before the settings arrived and given the default would have the position rescaled from the default to the
 * stored strength when they came, and the scene would stand at another point at every start for anyone whose strength is
 * not the default. So where the engine builds its renderer it gives the strength only once the settings have arrived, and
 * every later change goes through the setter, which keeps the layers where they are (its lines are held by
 * `ParallaxStrengthKeepsStretchesTest`).
 */
class ParallaxFromTheStoreTest {
    private val engine = listOf(File("src/main/kotlin"), File("app/src/main/kotlin")).first { it.isDirectory }
        .resolve("com/paperscrape/livewallpaper/engine")

    /** The file's lines, each without its comment, trimmed, blank ones left out. */
    private fun code(name: String) = File(engine, name).readLines().map { it.substringBefore("//").trim() }.filter { it.isNotEmpty() }

    @Test
    fun `the engine's renderer is given the strength only once the store's settings are in`() {
        val code = code("PaperWallpaperService.kt")
        val start = code.indexOfFirst { it == "renderer = PaperRenderer(frame.width(), frame.height(), applicationContext).apply {" }
        assertTrue("the engine builds its renderer", start >= 0)
        val block = code.drop(start + 1).takeWhile { it != "}" }
        val given = block.filter { "parallaxStrength" in it }
        assertEquals("the strength given where the renderer is built: $block",
            listOf("if (settingsApplied) parallaxStrength = settings.parallaxStrength"), given)
    }
}
