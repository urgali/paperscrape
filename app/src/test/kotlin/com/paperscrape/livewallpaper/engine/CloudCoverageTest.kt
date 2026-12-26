package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Tests for [CloudCoverage] and for the rain-follows-cloud rule built on it.
 *
 * The renderer itself needs a `Canvas`, so these exercise the coverage field directly and then
 * run the presence test `GroundedPrecipitation.drawCandidate` performs ([drops]) --
 * `intensity × coverage(x)` fed to [CandidateThreshold.isPresent] -- over the real
 * candidate positions; `the drops are the renderer's presence test` holds the renderer's lines to it.
 * That presence test is the whole of the rule; the rest of the draw function places and draws the
 * drops it keeps.
 */
class CloudCoverageTest {

    private val screenWidth = 1080f
    private val precipitationOffset = CandidateThreshold.offsetFor(EffectId.PRECIPITATION)
    private val precipitationSeed = PaperRenderer.seedFor(ThemeCatalog.byId("sunset"), EffectId.PRECIPITATION)

    /** Base x of precipitation candidate [i], exactly as the renderer computes it. */
    private fun dropX(i: Int): Float =
        CandidateNoise.value(precipitationSeed, i, CandidateNoise.CH_X) * screenWidth

    /** The drops the renderer would draw, given a coverage field and an intensity. */
    private fun drops(coverage: CloudCoverage, intensity: Float): List<Int> {
        val fallback = CandidateThreshold.fallbackIndexFor(
            intensity, PaperRenderer.PRECIPITATION_POOL_SIZE, precipitationOffset,
        )
        return (0 until PaperRenderer.PRECIPITATION_POOL_SIZE).filter { i ->
            val local = intensity * coverage.at(dropX(i), screenWidth)
            local > 0f && CandidateThreshold.isPresent(i, local, precipitationOffset, fallback)
        }
    }

    /** A coverage field with clouds evenly covering [fraction] of the width. */
    private fun coverageCovering(fraction: Float): CloudCoverage {
        val coverage = CloudCoverage()
        coverage.beginFrame()
        if (fraction <= 0f) return coverage
        val halfWidth = screenWidth * fraction / 2f
        coverage.addCloud(screenWidth / 2f, halfWidth * 0.6f, halfWidth, screenWidth)
        return coverage
    }

    // --- The field itself -------------------------------------------------------------------

    @Test
    fun `coverage peaks at a cloud's centre and falls to zero at its edge`() {
        val coverage = CloudCoverage()
        coverage.beginFrame()
        coverage.addCloud(centerX = 540f, coreHalfWidth = 120f, spreadHalfWidth = 200f, screenWidth = screenWidth)

        assertTrue("centre should be near full", coverage.at(540f, screenWidth) > 0.95f)
        assertEquals("inside the silhouette should be full", 1f, coverage.at(600f, screenWidth), 0f)
        assertTrue("the margin should be partial", coverage.at(720f, screenWidth) in 0.1f..0.9f)
        assertEquals("beyond the span should be clear", 0f, coverage.at(60f, screenWidth), 0f)
        assertEquals("beyond the span should be clear", 0f, coverage.at(1020f, screenWidth), 0f)
    }

    @Test
    fun `coverage falls off monotonically away from a cloud centre`() {
        // This gradual falloff is what softens the edge without any diffuse floor.
        val coverage = CloudCoverage()
        coverage.beginFrame()
        coverage.addCloud(540f, 150f, 240f, screenWidth)
        var previous = coverage.at(540f, screenWidth)
        var x = 540f
        while (x <= 800f) {
            val current = coverage.at(x, screenWidth)
            assertTrue("coverage rose again at x=$x", current <= previous + 1e-5f)
            previous = current
            x += 10f
        }
        assertEquals(0f, coverage.at(800f, screenWidth), 0f)
    }

    @Test
    fun `overlapping clouds never exceed full coverage`() {
        val coverage = CloudCoverage()
        coverage.beginFrame()
        repeat(12) { coverage.addCloud(500f + it * 8f, 140f, 220f, screenWidth) }
        for (column in 0 until coverage.columns()) {
            assertTrue("column $column exceeded 1", coverage.columnValue(column) <= 1f)
        }
    }

    @Test
    fun `clouds off the edges do not wrap around`() {
        val coverage = CloudCoverage()
        coverage.beginFrame()
        coverage.addCloud(-300f, 90f, 150f, screenWidth)
        coverage.addCloud(1400f, 90f, 150f, screenWidth)
        for (x in 0..1080 step 20) assertEquals(0f, coverage.at(x.toFloat(), screenWidth), 0f)
    }

    @Test
    fun `sampling is clamped at both ends`() {
        val coverage = CloudCoverage()
        coverage.beginFrame()
        // The first column covered and the second clear; the last column but one covered and the last clear.
        coverage.addCloud(0f, 10f, 20f, screenWidth)
        coverage.addCloud(screenWidth - 25f, 5f, 10f, screenWidth)
        assertEquals(1f, coverage.at(0f, screenWidth), 0f)
        assertEquals("left of the screen reads the first column", 1f, coverage.at(-5000f, screenWidth), 0f)
        assertEquals(0f, coverage.at(screenWidth - 1f, screenWidth), 0f)
        assertEquals("right of the screen reads the last column", 0f, coverage.at(50_000f, screenWidth), 0f)
        assertEquals(0f, coverage.at(0f, 0f), 0f)
    }

    @Test
    fun `degenerate clouds are ignored`() {
        val coverage = CloudCoverage()
        coverage.beginFrame()
        coverage.addCloud(540f, 0f, 0f, screenWidth)
        coverage.addCloud(540f, -50f, -50f, screenWidth)
        coverage.addCloud(540f, 60f, 100f, 0f)
        for (x in 0..1080 step 20) assertEquals(0f, coverage.at(x.toFloat(), screenWidth), 0f)
    }

    // --- No cloud, no rain (`DESIGN_NOTES.md` §12, decision 98) ----------------------------

    /**
     * **No cloud placed and none showing: nothing falls.** Without a lapse the rain's field is the drawn clouds',
     * whatever the theme's density (none, 0 or 0.4); the field the renderer begins its frame with is clear, and without a
     * cloud added it stays clear at every intensity. The coverage is built here with no cloud in it, not through a
     * setting: that the cloud layer switched off or at 0 % adds none is the renderer's side.
     */
    @Test
    fun `with no cloud the field is clear and no drop falls`() {
        val field = CloudCoverage.rainField(lapsed = false, themeDensity = Float.NaN)
        assertEquals(CloudCoverage.RAIN_UNDER_DRAWN_CLOUDS, field)
        val coverage = CloudCoverage()
        coverage.beginFrame()
        for (x in 0..1080 step 10) assertEquals(0f, coverage.at(x.toFloat(), screenWidth), 0f)
        // The at-least-one floor, which keeps a category at low settings, does not beat a clear sky either.
        for (intensity in listOf(0.001f, 0.01f, 0.1f, 0.6f, 1f)) assertEquals(emptyList<Int>(), drops(coverage, intensity))
        assertEquals(CloudCoverage.RAIN_UNDER_DRAWN_CLOUDS, CloudCoverage.rainField(lapsed = false, themeDensity = 0f))
        assertEquals(CloudCoverage.RAIN_UNDER_DRAWN_CLOUDS, CloudCoverage.rainField(lapsed = false, themeDensity = 0.4f))
    }

    /**
     * **When the forecast lapses, the theme's rain falls under the theme's clouds, from that frame**, not under the
     * forecast's that fade out over seconds: falling through those, it would shrink with them. With the theme's cloud
     * layer off or at 0 % there is no cloud to fall from: the field is the drawn clouds', and the renderer draws nothing
     * from a cloudless sky (`LiveWeatherSceneRules.cloudlessSky`).
     */
    @Test
    fun `after a lapse the theme's rain falls through the theme's clouds and not the fading forecast's`() {
        assertEquals(CloudCoverage.RAIN_UNDER_THEME_CLOUDS, CloudCoverage.rainField(lapsed = true, themeDensity = 0.4f))
        assertEquals(CloudCoverage.RAIN_UNDER_DRAWN_CLOUDS, CloudCoverage.rainField(lapsed = true, themeDensity = Float.NaN))
        assertEquals(CloudCoverage.RAIN_UNDER_DRAWN_CLOUDS, CloudCoverage.rainField(lapsed = true, themeDensity = 0f))
        assertTrue(LiveWeatherSceneRules.cloudlessSky(lapsed = true, themeDensity = 0f, placedDensity = 0.6f, cloudsShowing = true))
    }

    @Test
    fun `beginFrame clears what the last frame added`() {
        val coverage = CloudCoverage()
        coverage.beginFrame()
        coverage.addCloud(540f, 100f, 160f, screenWidth)
        assertEquals(1f, coverage.at(540f, screenWidth), 0f)
        coverage.beginFrame()
        assertEquals(0f, coverage.at(540f, screenWidth), 0f)
    }

    /** Presence decided by intensity alone, with no coverage: what full cover and a hidden cloud layer draw. */
    private fun referenceDrops(intensity: Float): List<Int> {
        val fallback = CandidateThreshold.fallbackIndexFor(
            intensity, PaperRenderer.PRECIPITATION_POOL_SIZE, precipitationOffset,
        )
        return (0 until PaperRenderer.PRECIPITATION_POOL_SIZE).filter {
            CandidateThreshold.isPresent(it, intensity, precipitationOffset, fallback)
        }
    }

    // --- Full coverage draws what intensity alone draws --------------------------------

    @Test
    fun `full coverage draws exactly the drops intensity alone draws`() {
        val coverage = CloudCoverage()
        coverage.beginFrame()
        // Enough overlapping clouds to saturate the width.
        var centre = -100f
        while (centre <= screenWidth + 100f) {
            coverage.addCloud(centre, 150f, 240f, screenWidth)
            centre += 120f
        }
        for (x in 0..1080 step 20) {
            assertTrue("column at $x not saturated", coverage.at(x.toFloat(), screenWidth) > 0.99f)
        }
        for (intensity in listOf(0.2f, 0.6f, 1f)) {
            assertEquals(
                "overcast sky changed at intensity $intensity",
                referenceDrops(intensity),
                drops(coverage, intensity),
            )
        }
    }

    // --- More cover keeps every drop ------------------------------------------------------

    @Test
    fun `raising cloud cover only adds drops`() {
        var previous = drops(coverageCovering(0f), 0.6f).toSet()
        for (step in 1..20) {
            val current = drops(coverageCovering(step / 20f), 0.6f).toSet()
            assertTrue(
                "cover ${step / 20f} lost drops ${previous - current}",
                current.containsAll(previous),
            )
            previous = current
        }
        assertTrue("full cover should produce a substantial field", previous.size > 20)
    }

    // --- Intensity --------------------------------------------------------------------------

    @Test
    fun `intensity still governs under a fixed cloud field`() {
        val coverage = coverageCovering(1f)
        val low = drops(coverage, 0.2f).size
        val high = drops(coverage, 0.9f).size
        assertTrue("intensity stopped mattering: $low vs $high", high > low)
    }

    // --- The renderer's presence test ------------------------------------------------------

    /**
     * [drops] is the renderer's presence test: `GroundedPrecipitation.drawCandidate` hands [CandidateThreshold.isPresent]
     * `intensity x coverage(x)` at the candidate's base x and draws nothing where that is 0. Its lines, whole, comments off.
     */
    @Test
    fun `the drops are the renderer's presence test`() {
        val lines = precipitationCode()
        val at = lines.indexOf("val localDensity = intensity * coverage.at(xf * screenW, screenW)")
        assertTrue("drawCandidate does not read the coverage at the candidate's x", at >= 0)
        assertEquals(
            "the presence test drawCandidate runs",
            listOf(
                "if (localDensity <= 0f) return",
                "if (!CandidateThreshold.isPresent(i, localDensity, effectOffset, fallbackIndex)) return",
            ),
            lines.subList(at + 1, minOf(at + 3, lines.size)),
        )
        assertTrue("the candidate's x", lines.contains("xFraction[i] = CandidateNoise.value(seed, i, CandidateNoise.CH_X)"))
    }

    /** `GroundedPrecipitation.kt`'s code lines, each trimmed and without its comment, the blank ones left out. */
    private fun precipitationCode(): List<String> {
        val path = "src/main/kotlin/com/paperscrape/livewallpaper/engine/GroundedPrecipitation.kt"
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
