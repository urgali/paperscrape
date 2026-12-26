package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **A cloud is drawn once where it is, not twice**: `drawClouds` draws each cloud's two copies, the one folded into the
 * first tile ([PaperRenderer.foldIntoTile]) and the one a tile to its left. A tile is two screens wide, so at most one
 * copy is on the screen and no two share an x -- a cloud blitted twice would show heavier feathered edges than the rest
 * and a fade that runs at `1-(1-a)^2` instead of `a`.
 */
class CloudCopiesTest {

    @Test
    fun `the two copies are a tile apart and cover every position a cloud can be seen at`() {
        val screen = 720f
        val tile = screen * 2f
        val margin = 160f * 1.25f * 1.3f   // the cull margin at the largest cloud scale, and then some
        val rnd = java.util.Random(11)
        repeat(20_000) {
            val base = (rnd.nextFloat() - 0.5f) * tile * 8f
            val folded = PaperRenderer.foldIntoTile(base, tile)
            assertTrue("folded into the first tile: $folded", folded >= 0f && folded <= tile)
            val copies = listOf(folded, folded - tile)
            // Every copy is the cloud: base plus a whole number of tiles.
            for (x in copies) {
                val k = (x - base) / tile
                assertEquals("copy $x of $base is not a whole tile away", Math.round(k).toFloat(), k, 1e-3f)
            }
            // At most one copy on screen, and where the cloud should be seen there is one.
            val visible = copies.count { it >= -margin && it <= screen + margin }
            assertTrue("two copies of one cloud on screen", visible <= 1)
            val p = ((base.toDouble() % tile) + tile) % tile
            val shouldShow = p <= screen + margin || p - tile >= -margin
            assertEquals("a cloud that should be seen is missing", shouldShow, visible == 1)
        }
    }

    /** The copies above are the renderer's: its own lines, whole, comments off (the renderer needs a phone). */
    @Test
    fun `drawClouds draws the two copies above`() {
        val lines = rendererCode()
        val at = lines.indexOf("val folded = foldIntoTile(baseX, tileWidth)")
        assertTrue("drawClouds does not fold the cloud into the first tile", at >= 0)
        assertEquals(
            "the copies drawClouds draws",
            listOf("for (copy in 0..1) {", "val x = folded - copy * tileWidth"),
            lines.subList(at + 1, minOf(at + 3, lines.size)),
        )
    }

    /** `PaperRenderer.kt`'s code lines, each trimmed and without its comment, the blank ones left out. */
    private fun rendererCode(): List<String> {
        val path = "src/main/kotlin/com/paperscrape/livewallpaper/engine/PaperRenderer.kt"
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val file = File(dir, prefix + path)
                if (file.isFile) return file.readLines().map { it.substringBefore("//").trim() }.filter { it.isNotEmpty() }
            }
            dir = dir.parentFile
        }
        error("could not locate $path")
    }
}
