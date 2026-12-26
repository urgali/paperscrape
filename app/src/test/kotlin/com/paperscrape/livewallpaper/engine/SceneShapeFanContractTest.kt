package com.paperscrape.livewallpaper.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The GPU fan is only used for shapes it is correct for.
 *
 * `GlSceneTarget.drawShape` fills a triangle fan from vertex 0, which is correct precisely when the
 * polygon is star-shaped about that vertex. A stretch of the hills' crest can dip so that a fan from
 * its base-left corner runs above the crest, so the hill goes through `drawVerticalGradientShape`,
 * which tessellates columns to the base line and needs no such property. This test holds both
 * halves of that: some stretches' ridges really are not star-shaped, so the rule is load-bearing
 * rather than vacuous, and the hill really does not reach the fan (see the hill case below).
 */
class SceneShapeFanContractTest {

    /**
     * The wallpaper's hill ridge, one stretch of it ([EndlessHills.buildPath]'s own crest, [EndlessHills.crestFraction]): the
     * ridge **near the top** of the band (`top + height * frac`), where the renderer puts it, for the scene's seed [seed] and the
     * hill stretch [stretch].
     */
    private fun hillRidge(seed: Int, stretch: Int): List<Pair<Float, Float>> {
        val screenWidth = 1080f
        val width = screenWidth * 2f
        val startX = -screenWidth * 0.5f
        val top = 2424f * SceneSpace.HILL_LAYER_TOP_FRACTION
        val height = 2424f * SceneSpace.HILL_LAYER_HEIGHT_FRACTION
        val points = mutableListOf(startX to top + height)
        for (i in 0..64) {
            val f = i / 64f
            points += (startX + f * width) to (top + height * EndlessHills.crestFraction(seed, stretch, f, 1f))
        }
        points += (startX + width) to (top + height)
        return points
    }

    /** The mountain's paper, a shape that does reach the fan, as [PaperMountain.arch] builds it. */
    private fun mountainFace(): List<Pair<Float, Float>> {
        val shape = SceneShape()
        PaperMountain.arch(shape, cx = 100f, baseY = 100f, half = 100f, height = 80f)
        return (0 until shape.pointCount).map { shape.xAt(it) to shape.yAt(it) }
    }

    /** Whether every vertex is visible from vertex 0 without leaving the polygon. */
    private fun isStarShapedAboutFirst(points: List<Pair<Float, Float>>): Boolean {
        val (ax, ay) = points[0]
        // Sampling the segment from vertex 0 to each vertex and asking whether it ever rises above
        // the ridge directly beneath it. For a terrain polygon that is exactly the condition.
        for (i in 1 until points.size) {
            val (bx, by) = points[i]
            for (s in 1 until 40) {
                val t = s / 40f
                val x = ax + (bx - ax) * t
                val y = ay + (by - ay) * t
                val ridge = ridgeYAt(points, x) ?: continue
                if (y < ridge - 0.01f) return false
            }
        }
        return true
    }

    /** The ridge's y at [x], by linear interpolation between the sampled points. */
    private fun ridgeYAt(points: List<Pair<Float, Float>>, x: Float): Float? {
        for (i in 1 until points.size - 1) {
            val (x0, y0) = points[i]
            val (x1, y1) = points[i + 1]
            if (x in minOf(x0, x1)..maxOf(x0, x1) && x0 != x1) {
                return y0 + (y1 - y0) * ((x - x0) / (x1 - x0))
            }
        }
        return null
    }

    @Test
    fun `the hill ridge is not star-shaped about its first vertex`() {
        // Most stretches of the endless crest are star-shaped about the base's left corner; some are not, and for those a fan
        // would run above the crest: the rule is load-bearing as long as such stretches exist, whatever the seed.
        for (seed in listOf(1, 0x6A1B)) {
            val notStar = (-20 until 20).count { stretch -> !isStarShapedAboutFirst(hillRidge(seed, stretch)) }
            assertTrue("seed $seed: $notStar of 40 stretches' ridges are not star-shaped", notStar > 0)
        }
    }

    @Test
    fun `the mountain's arch is star-shaped about its first vertex`() {
        assertTrue(
            "the mountain's arch goes to the fan",
            isStarShapedAboutFirst(mountainFace()),
        )
    }

    /**
     * **No `drawShape` in the hill loop takes the hill's shape**: the renderer names it `path` (`val path = endlessHillPath(…)`,
     * one stretch a copy), fills it with the column-tessellated gradient and never hands it to the fan; and the shape is the one
     * [EndlessHills.buildPath] builds.
     */
    @Test
    fun `the hill is drawn only through the column-tessellated fill`() {
        val source = File(renderer()).readText()
        val start = source.indexOf("private fun drawHillLayers(")
        val body = source.substring(start, source.indexOf("\n    }\n", start))
        val hillVariable = Regex("""val (\w+) = endlessHillPath\(""").find(body)?.groupValues?.get(1)
        assertEquals("the hill shape's variable in drawHillLayers", "path", hillVariable)
        assertTrue(
            "the hill itself must be drawn with the gradient fill",
            Regex("""drawVerticalGradientShape\(\s*$hillVariable\b""").containsMatchIn(body),
        )
        val onTheFan = Regex("""drawShape\(\s*$hillVariable\s*,\s*(\w+)""").findAll(body).map { it.groupValues[1] }.toList()
        assertEquals("hill shapes filled as a fan", emptyList<String>(), onTheFan)
        val path = source.substringAfter("private fun endlessHillPath(").substringBefore("\n    }\n")
        assertTrue("endlessHillPath builds the crest of EndlessHills", path.contains("EndlessHills.buildPath("))
    }

    @Test
    fun `the theme preview, which does build a multi-peaked ridge, cannot reach a GPU fan`() {
        val preview = File(previewSource()).readText()
        assertTrue(
            "ThemePreview must stay typed to CanvasSceneTarget",
            preview.contains("target: CanvasSceneTarget"),
        )
        assertEquals(
            "and must not mention the GL target at all",
            0,
            Regex("""GlSceneTarget""").findAll(preview).count(),
        )
    }

    private fun renderer(): String = walkUp("src/main/kotlin/com/paperscrape/livewallpaper/engine/PaperRenderer.kt")

    private fun previewSource(): String = walkUp("src/main/kotlin/com/paperscrape/livewallpaper/ui/ThemePreview.kt")

    private fun walkUp(suffix: String): String {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, prefix + suffix)
                if (candidate.isFile) return candidate.path
            }
            dir = dir.parentFile
        }
        error("could not locate " + suffix)
    }
}
