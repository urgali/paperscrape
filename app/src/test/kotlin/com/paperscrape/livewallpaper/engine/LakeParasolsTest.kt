package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The parasols on the lake's shore (`DESIGN_NOTES.md` §12, decision 137, [LakeParasols]): where the lake gives them a shore,
 * who comes and goes and how, and which themes ship them on.
 */
class LakeParasolsTest {

    /** Who is under a parasol, read as a renderer reads it ([LakeParasols.Visitor]). */
    private val visitor = LakeParasols.Visitor()
    private fun lake(visible: Boolean, height: Float) = SceneCustomization.DEFAULT.lake.copy(visible = visible, height = height)

    @Test
    fun `a shore is the water standing a parasol above the valley of the theme's own crest`() {
        val anyCrest = SceneSpace.hillCrestShape(0f)
        assertEquals(LakeParasols.Shore.NO_LAKE, LakeParasols.shore(lake(false, 0.9f), 1f, anyCrest))
        assertEquals(LakeParasols.Shore.NO_LAKE, LakeParasols.shore(lake(true, 0f), 1f, anyCrest))
        assertEquals(LakeParasols.Shore.SHORE, LakeParasols.shore(lake(true, 0.9f), 1f, anyCrest))
        assertEquals(LakeParasols.Shore.TOO_LOW, LakeParasols.shore(lake(true, 0.1f), 1f, anyCrest))
        // The threshold, worked out from the crest of each phase: its own lowest point (decision 139).
        for (phase in listOf(-6.27f, -4.3f, -1.93f, 0f, 1.3f, 2.9f, 3.33f, 5.1f, 6.27f)) {
            val crest = SceneSpace.hillCrestShape(phase)
            for (variation in listOf(0f, 0.5f, 1f)) {
                var lowest = 0f
                for (i in 0..4000) lowest = maxOf(lowest, SceneSpace.hillCrestYFraction(i / 4000f, variation, phase))
                assertEquals("phase $phase, variation $variation: the valley", lowest, LakeParasols.valleyFraction(variation, crest), 1e-4f)
                val need = lowest - LakeParasols.WATER_ABOVE_METRES * LakeParasols.METRE_FRACTION
                // The lowest height whose water reaches it, and a hair under it.
                val h = (SceneSpace.GROUND_SOLID_TOP_Y_FRACTION - need) / LakeParasols.LAKE_BAND_MAX_HEIGHT_FRACTION
                if (h in 0.001f..0.999f) {
                    assertEquals(LakeParasols.Shore.SHORE, LakeParasols.shore(lake(true, h + 0.001f), variation, crest))
                    assertEquals(LakeParasols.Shore.TOO_LOW, LakeParasols.shore(lake(true, h - 0.001f), variation, crest))
                }
            }
        }
    }

    /**
     * The crest's two high points a tile are its two big humps (decision 137 on decision 139's hills): the two highest of its
     * humps, the left one first, each standing higher than any other hump of the tile, on every built-in theme and on every
     * phase a random theme can have.
     */
    @Test
    fun `the parasols' two high points a tile are the crest's two big humps`() {
        val phases = (-627..627 step 7).map { it / 100f } + ThemeCatalog.ALL.map { SceneSpace.hillCrestPhase(it.id) }
        for (phase in phases) {
            val crest = SceneSpace.hillCrestShape(phase)
            val n = 4000
            val wave = FloatArray(n) { SceneSpace.hillCrestWave(it / n.toFloat(), phase) }
            val humps = (0 until n).filter { wave[it] < wave[(it + n - 1) % n] && wave[it] <= wave[(it + 1) % n] }
                .sortedBy { wave[it] }
            assertTrue("phase $phase: ${humps.size} humps", humps.size >= 2)
            val big = humps.take(2).map { (it / n.toFloat() - 0.25f).let { x -> x - kotlin.math.floor(x) } }.sorted()
            fun near(a: Float, b: Float) = kotlin.math.abs(a - b).let { minOf(it, 1f - it) } < 2f / SceneSpace.HILL_SHAPE_SAMPLES
            assertTrue("phase $phase: ${crest.highTileX0} for ${big[0]}", near(crest.highTileX0, big[0]))
            assertTrue("phase $phase: ${crest.highTileX1} for ${big[1]}", near(crest.highTileX1, big[1]))
            assertTrue(crest.highTileX0 < crest.highTileX1)
            // The crest stands at its highest there: the wave at either is under every third hump's.
            val third = humps.getOrNull(2)?.let { wave[it] } ?: 1f
            for (x in listOf(crest.highTileX0, crest.highTileX1)) {
                assertTrue("phase $phase", SceneSpace.hillCrestWave(x + 0.25f, phase) < third + 1e-3f)
            }
            // Every hump, left to right, the two big ones the same floats.
            val all = humps.map { (it / n.toFloat() - 0.25f).let { x -> x - kotlin.math.floor(x) } }.sorted()
            assertEquals("phase $phase: every hump", all.size, crest.humpTileX.size)
            all.zip(crest.humpTileX.toList()).forEach { (a, b) -> assertTrue("phase $phase: $b for $a", near(a, b)) }
            assertEquals(crest.humpTileX.toList(), crest.humpTileX.sorted())
            assertTrue(crest.humpTileX.any { it == crest.highTileX0 } && crest.humpTileX.any { it == crest.highTileX1 })
        }
    }

    /**
     * **A group of parasols at every hump** (decision 137): the twelve themes' crests have three
     * humps a tile, City four, so as many groups; on Beach as it ships every group stands on its hump's top, the water a
     * parasol above each, on the BV6600's screen.
     */
    @Test
    fun `a group at every hump, three a tile and four on City`() {
        val expected = ThemeCatalog.ALL.associate { it.id to if (it.id == "city") 4 else 3 }
        assertEquals(12, expected.size)
        for (theme in ThemeCatalog.ALL) {
            val crest = SceneSpace.hillCrestShape(SceneSpace.hillCrestPhase(theme.id))
            assertEquals("${theme.id}: groups a tile", expected.getValue(theme.id), crest.humpTileX.size)
        }
        val beach = defaultCustomizationFor("beach")
        val screenH = 1440f
        val m = SceneSpace.LAKE_PIXELS_PER_METRE * SceneSpace.sceneScale(screenH)
        val top = screenH * LakeParasols.lakeTopFraction(beach.lake.height)
        val crest = SceneSpace.hillCrestShape(SceneSpace.hillCrestPhase("beach"))
        for (hump in crest.humpTileX) {
            assertEquals("Beach: the group on the hump at $hump", hump,
                LakeParasols.groupTileX(hump, top, screenH, 1440f, m, beach.hillsVariation, crest.phase))
        }
    }

    /**
     * The groups' numbers seed who sits under their parasols: the big humps' `copy * 2` and `copy * 2 + 1`, the small humps'
     * their own, no two alike over the four copies the renderer draws, on every phase a random theme can have.
     */
    @Test
    fun `every group has a number of its own, the big humps' as before`() {
        val phases = (-627..627 step 7).map { it / 100f } + ThemeCatalog.ALL.map { SceneSpace.hillCrestPhase(it.id) }
        for (phase in phases) {
            val crest = SceneSpace.hillCrestShape(phase)
            val seen = HashSet<Int>()
            for (copy in -1..2) for (hump in crest.humpTileX.indices) {
                val g = LakeParasols.groupNumber(copy, hump, crest)
                assertTrue("phase $phase: group $g twice", seen.add(g))
                when (crest.humpTileX[hump]) {
                    crest.highTileX0 -> assertEquals(copy * 2, g)
                    crest.highTileX1 -> assertEquals(copy * 2 + 1, g)
                    else -> assertTrue("phase $phase: a small hump's group past the big ones'", g >= LakeParasols.SMALL_HUMP_GROUPS)
                }
            }
            // The parasols' seeds too: five a group.
            val seeds = seen.flatMap { g -> (0 until LakeParasols.MOST).map { g * 17 + it } }
            assertEquals(seeds.size, seeds.toSet().size)
        }
    }

    @Test
    fun `the lake's band is laid out by the same share as the renderer's`() {
        val source = java.io.File("src/main/kotlin/com/paperscrape/livewallpaper/engine/PaperRenderer.kt").readText()
        assertTrue(
            "updateLakeBandY sizes the band by LakeParasols.LAKE_BAND_MAX_HEIGHT_FRACTION",
            source.substringAfter("private fun updateLakeBandY()").substringBefore("\n    }\n")
                .lines().map { it.trim() }.filter { !it.startsWith("*") && !it.startsWith("/*") }
                .any { it.substringBefore("//").contains("LakeParasols.LAKE_BAND_MAX_HEIGHT_FRACTION") },
        )
    }

    /**
     * A group stands at its high point if the water stands a parasol above it, else down the right-hand slope to the first spot
     * where it does, never past the valley after it ([LakeParasols.groupTileX]): swept over phases and lake tops on the
     * BV6600's screen, at every hump, and the renderer draws the group where it says.
     */
    @Test
    fun `a group stands at its high point or down the slope after it, never past the valley`() {
        val screenH = 1440f
        val tile = 1440f
        val m = SceneSpace.LAKE_PIXELS_PER_METRE * SceneSpace.sceneScale(screenH)
        val water = LakeParasols.WATER_ABOVE_METRES * m
        fun crestY(x: Float, phase: Float) = screenH * SceneSpace.hillCrestYFraction(x - kotlin.math.floor(x), 1f, phase) + 1f
        var atTheTop = 0
        var down = 0
        var none = 0
        val phases = (-627..627 step 19).map { it / 100f } + SceneSpace.hillCrestPhase("beach")
        for (phase in phases) {
            val crest = SceneSpace.hillCrestShape(phase)
            for (high in crest.humpTileX) {
                for (top in (700..860 step 4).map { it.toFloat() }) {
                    val g = LakeParasols.groupTileX(high, top, screenH, tile, m, 1f, phase)
                    if (g.isNaN()) {
                        none++
                        continue
                    }
                    assertTrue("phase $phase, top $top: water behind the group", top <= crestY(g, phase) - water)
                    // From the high point to the group the crest only goes down: never past the valley after it.
                    var y = crestY(high, phase)
                    var x = high
                    while (x < g - 1e-6f) {
                        x += 0.5f * m / tile
                        val next = crestY(minOf(x, g), phase)
                        assertTrue("phase $phase, top $top: climbs at $x before the group at $g", next >= y - 0.01f)
                        y = next
                    }
                    if (g == high) atTheTop++ else down++
                }
            }
        }
        println("groups at the high point $atTheTop, down the slope $down, none $none")
        assertTrue(atTheTop > 0 && down > 0 && none > 0)
        // The renderer stands each group where the function says, at every hump, numbered by [LakeParasols.groupNumber].
        val sor = java.io.File("src/main/kotlin/com/paperscrape/livewallpaper/engine/SceneObjectRenderer.kt").readLines().map { it.trim() }
        // The loop over the humps whole, comments taken off: no hump skipped on the way to its group.
        val from = sor.indexOf("val humps = crest.humpTileX")
        val block = sor.subList(from, sor.indexOf("val peak = LakeParasols.groupNumber(LakeParasols.groupCopy(copy, tileBias), hump, crest)") + 1).filterNot { it.startsWith("//") }
        assertEquals(listOf(
            "val humps = crest.humpTileX",
            "for (copy in -1..2) for (hump in humps.indices) {",
            "val high = humps[hump]",
            "val peakX = shift + (high + copy) * tileWidth",
            "if (peakX < -tileWidth * 0.5f - 12f * m || peakX > screenW + 12f * m) continue",
            "val cx = shift + (LakeParasols.groupTileX(high, lakeTop, screenH, tileWidth, m, variation, phase) + copy) * tileWidth",
            "if (cx.isNaN() || cx < -12f * m || cx > screenW + 12f * m) continue",
            "val peak = LakeParasols.groupNumber(LakeParasols.groupCopy(copy, tileBias), hump, crest)",
        ), block)
        assertTrue(sor.contains("val seed = peak * 17 + k"))
        assertTrue(sor.contains("val cx = shift + (LakeParasols.groupTileX(high, lakeTop, screenH, tileWidth, m, variation, phase) + copy) * tileWidth"))
        assertTrue(sor.contains("val crest = crestShapeAt(phase)"))
    }

    /**
     * **A group keeps its number when the hills' scroll wraps** ([LakeParasols.groupCopy]): the renderer draws the copies -1 to
     * 2 of the hills from a shift wrapped into one tile, so the copy an index names changes at each wrap; numbered by the copy
     * on the unwrapped scroll, one copy of the hills keeps its groups' cloths and people whatever the scroll, and four copies
     * side by side keep four numbers.
     */
    @Test
    fun `a group keeps its number when the hills' scroll wraps`() {
        val tileWidth = 1440f
        val numberOf = HashMap<Int, Int>()
        var wraps = 0
        var lastBias = 0
        var raw = 0.0
        while (raw > -6.0 * tileWidth) {
            // The renderer's own arithmetic (PaperRenderer: wrappedScrollShift and its tile bias).
            var shift = raw % tileWidth
            if (shift > 0.0) shift -= tileWidth
            val bias = Math.round((raw - shift) / tileWidth).toInt()
            if (bias != lastBias) wraps++
            lastBias = bias
            val here = HashSet<Int>()
            for (copy in -1..2) {
                val group = LakeParasols.groupCopy(copy, bias)
                assertTrue("copy $copy at $raw: $group", group in -1..2)
                here += group
                val absolute = copy - bias
                assertEquals("the hills' copy $absolute at $raw", numberOf.getOrPut(absolute) { group }, group)
            }
            assertEquals("four copies, four numbers at $raw", 4, here.size)
            raw -= tileWidth / 7.0
        }
        assertTrue("the sweep wraps: $wraps", wraps >= 5)
        val renderer = java.io.File("src/main/kotlin/com/paperscrape/livewallpaper/engine/PaperRenderer.kt").readLines()
            .map { it.substringBefore("//").trim() }
        assertTrue(renderer.contains("val shift = wrappedScrollShift(parallax, tileWidth)"))
        assertTrue(renderer.contains("val tileBias = Math.round((-scrollProgress * screenWidth * parallax - shift) / tileWidth).toInt()"))
    }

    @Test
    fun `only Beach ships the parasols on, and Beach has a shore`() {
        for (theme in ThemeCatalog.ALL) {
            val c = defaultCustomizationFor(theme.id)
            assertEquals(theme.id, theme.id == "beach", c.parasols.visible)
        }
        val beach = defaultCustomizationFor("beach")
        assertEquals(LakeParasols.Shore.SHORE, LakeParasols.shoreOf(beach.lake, beach.hillsVariation, "beach"))
        // The two other lakes on as the themes ship, on decision 139's hills: Spring's water stands above its valley, Tundra's
        // meltwater (at 0.25) does not, about 8 px short on the BV6600, so Show Parasols there says the lake is too low.
        val spring = defaultCustomizationFor("spring")
        assertEquals(LakeParasols.Shore.SHORE, LakeParasols.shoreOf(spring.lake, spring.hillsVariation, "spring"))
        val tundra = defaultCustomizationFor("tundra")
        assertEquals(LakeParasols.Shore.TOO_LOW, LakeParasols.shoreOf(tundra.lake, tundra.hillsVariation, "tundra"))
    }

    @Test
    fun `nobody appears or vanishes, they come up from behind the dune and go back down`() {
        val dt = 1.0 / 30.0
        for (seed in 0 until 40) {
            var was = false
            var wasAlong = 0f
            var frame = 0L
            var stays = 0
            while (frame < 30L * 60 * 40) {
                val t = ++frame * dt
                val now = visitor.visit(t, seed)
                val along = if (now) visitor.along else 0f
                if (frame > 1) {
                    // At each change somebody is behind the dune: along is 0 at both ends of a visit.
                    if (now != was) assertTrue("seed $seed at $t: changed at along $along / $wasAlong", maxOf(along, wasAlong) < 0.02f)
                    if (now && was) assertTrue("seed $seed at $t: a jump from $wasAlong to $along", kotlin.math.abs(along - wasAlong) < 0.02f)
                }
                if (now && !was) stays++
                was = now
                wasAlong = along
            }
            assertTrue("seed $seed: somebody came in 40 minutes", stays >= 2)
        }
    }

    @Test
    fun `who comes is dealt again each time, the families by their shares, and the friend only beside a deckchair`() {
        val families = IntArray(4)
        var friends = 0
        var deckchairVisits = 0
        for (seed in 0 until 200) {
            var last = -1
            var t = 0.0
            while (t < 3 * 3600.0) {
                t += 5.0
                if (!visitor.visit(t, seed)) continue
                if (visitor.address == last) continue
                last = visitor.address
                families[visitor.kind]++
                if (LakeParasols.towelSpot(seed)) {
                    assertFalse("seed $seed: no friend standing on a towel", visitor.withFriend)
                } else {
                    deckchairVisits++
                    if (visitor.withFriend) friends++
                }
            }
        }
        val total = families.sum().toFloat()
        assertEquals(0.4f, families[0] / total, 0.04f)
        assertEquals(0.4f, families[1] / total, 0.04f)
        assertEquals(0.1f, families[2] / total, 0.03f)
        assertEquals(0.1f, families[3] / total, 0.03f)
        assertEquals(LakeParasols.STANDING_SHARE, friends / deckchairVisits.toFloat(), 0.05f)
    }

    @Test
    fun `four parasols in ten have a towel, and an amount adds them in their order`() {
        val towels = (0 until 2000).count { LakeParasols.towelSpot(it) }
        assertEquals(LakeParasols.TOWEL_SHARE, towels / 2000f, 0.04f)
        assertEquals(0, LakeParasols.count(0f))
        assertEquals(0, LakeParasols.count(0.09f))
        assertEquals(1, LakeParasols.count(0.1f))
        assertEquals(3, LakeParasols.count(0.65f))
        assertEquals(5, LakeParasols.count(1f))
    }

    @Test
    fun `the stay and the gap are the decided lengths`() {
        for (seed in 0 until 60) {
            var t = 0.0
            var was = visitor.visit(t, seed)
            var since = 0.0
            var first = true
            while (t < 4 * 3600.0) {
                t += 0.5
                val now = visitor.visit(t, seed)
                if (now != was) {
                    if (!first) {
                        val length = t - since
                        if (was) assertTrue("seed $seed: a stay of $length s", length in 239.0..601.0)
                        else assertTrue("seed $seed: a gap of $length s", length in 119.0..301.0)
                    }
                    first = false
                    since = t
                    was = now
                }
            }
        }
    }

    /** The gallery card draws the shore's parasols where the wallpaper's lake has a shore, and none where it has none. */
    @Test
    fun `the card draws the parasols on the shore only where the wallpaper's lake has one`() {
        val beach = ThemeCatalog.byId("beach")
        val c = defaultCustomizationFor("beach")
        fun shoreParts(x: SceneCustomization) =
            ThemePreviewScenes.forTheme(beach, x, forceNight = false).water.sumOf { item -> item.parts.count { it.shore } }
        assertTrue("Beach as it ships: parasols on its shore", shoreParts(c) > 0)
        val low = c.copy(lake = c.lake.copy(height = 0.1f))
        assertEquals(LakeParasols.Shore.TOO_LOW, LakeParasols.shoreOf(low.lake, low.hillsVariation, "beach"))
        assertEquals("a lake too low for a shore: none on the card", 0, shoreParts(low))
        assertEquals("the parasols off: none", 0, shoreParts(c.copy(parasols = c.parasols.copy(visible = false))))
        assertEquals("under 10 %: none", 0, shoreParts(c.copy(parasols = c.parasols.copy(density = 0.05f))))
        // An amount: one parasol more for each fifth, as the wallpaper's group.
        val one = shoreParts(c.copy(parasols = c.parasols.copy(density = 0.2f)))
        val five = shoreParts(c.copy(parasols = c.parasols.copy(density = 1f)))
        assertTrue("five parasols draw more than one", five > one && one > 0)
    }

    /** Nobody on the shore while rain or snow falls: the renderer hands the parasols both, and the people read it. */
    @Test
    fun `nobody on the shore while rain or snow falls`() {
        val renderer = java.io.File("src/main/kotlin/com/paperscrape/livewallpaper/engine/PaperRenderer.kt").readLines().map { it.trim() }
        assertTrue(renderer.contains("tileBias, SceneSpace.hillCrestPhase(theme.id, 0), dayPhase.dayBlend, rainingNow || snowingNow,"))
        val sor = java.io.File("src/main/kotlin/com/paperscrape/livewallpaper/engine/SceneObjectRenderer.kt").readLines().map { it.trim() }
        assertTrue(sor.contains("val people = dayBlend > 0.5f && !falling && outdoorSeasonIndex() == 0"))
        assertTrue(sor.contains("if (people) drawShoreVisitor(canvas, x, y, m, t, seed)"))
    }
}
