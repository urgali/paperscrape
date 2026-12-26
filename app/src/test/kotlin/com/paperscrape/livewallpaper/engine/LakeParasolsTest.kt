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

    /**
     * A shore is the water standing a parasol above the lowest point any stretch's crest can reach (decisions 137 and 143,
     * [LakeParasols.valleyFraction]): the same on every stretch and every theme, so the switch's line is true wherever the
     * scene has got to. The bound is the crest's: no stretch's crest goes below it, and stretches come within a hair of it.
     */
    @Test
    fun `a shore is the water standing a parasol above the lowest any stretch's crest can reach`() {
        assertEquals(LakeParasols.Shore.NO_LAKE, LakeParasols.shore(lake(false, 0.9f), 1f))
        assertEquals(LakeParasols.Shore.NO_LAKE, LakeParasols.shore(lake(true, 0f), 1f))
        assertEquals(LakeParasols.Shore.SHORE, LakeParasols.shore(lake(true, 0.9f), 1f))
        assertEquals(LakeParasols.Shore.TOO_LOW, LakeParasols.shore(lake(true, 0.1f), 1f))
        var edgesHeld = 0
        for (variation in listOf(0f, 0.5f, 1f)) {
            var lowest = 0f
            for (seed in listOf(1, 0x6A1B, -77)) for (h in -300 until 300) for (i in 0..200) {
                lowest = maxOf(lowest, EndlessHills.crestYFraction(seed, h, i / 200f, variation))
            }
            val bound = LakeParasols.valleyFraction(variation)
            assertTrue("variation $variation: a crest at $lowest below the bound $bound", lowest <= bound + 1e-6f)
            assertTrue("variation $variation: the bound $bound far from every crest ($lowest)", bound - lowest < 0.004f)
            val need = bound - LakeParasols.WATER_ABOVE_METRES * LakeParasols.METRE_FRACTION
            // The lowest height whose water reaches it, and a hair under it.
            val h = (SceneSpace.GROUND_SOLID_TOP_Y_FRACTION - need) / LakeParasols.LAKE_BAND_MAX_HEIGHT_FRACTION
            if (h in 0.001f..0.999f) {
                assertEquals(LakeParasols.Shore.SHORE, LakeParasols.shore(lake(true, h + 0.001f), variation))
                assertEquals(LakeParasols.Shore.TOO_LOW, LakeParasols.shore(lake(true, h - 0.001f), variation))
                edgesHeld++
            }
        }
        // The edge is measured where a lake can stand: for at least one of the hills' variations it falls inside the band.
        assertTrue("variations whose shore edge falls inside the lake's band: $edgesHeld", edgesHeld > 0)
    }

    /**
     * **A group of parasols at every hump of every stretch** (decisions 137 and 143): [EndlessHills.Humps] finds each hump of a
     * stretch -- where the crest stands highest between its neighbours, the seams with the next stretches included: every one
     * it finds is a hump of a dense reading, every hump the paper shows is among them, and never more than [EndlessHills.MAX_HUMPS].
     */
    @Test
    fun `a group at every hump of every stretch`() {
        val humps = EndlessHills.Humps()
        val n = 4096
        for (seed in listOf(5, 0x6A1B)) for (h in -100 until 100) {
            fun wave(i: Int): Float = when {
                i < 0 -> EndlessHills.waveAt(seed, h - 1, (n + i) / n.toFloat())
                i >= n -> EndlessHills.waveAt(seed, h + 1, (i - n) / n.toFloat())
                else -> EndlessHills.waveAt(seed, h, i / n.toFloat())
            }
            // Every minimum of a dense reading, and those of them a hump the paper shows: the crest between one and the next
            // rises a 512th of the wave or more (two minima with less between are one hump with a ripple in its top).
            val minima = (0 until n).filter { wave(it) < wave(it - 1) && wave(it) <= wave(it + 1) }
            val shown = ArrayList<Int>()
            for (i in minima) {
                val prev = shown.lastOrNull()
                if (prev != null && (prev..i).maxOf { wave(it) } - maxOf(wave(prev), wave(i)) < 1f / 512f) continue
                shown.add(i)
            }
            val all = minima.map { it / n.toFloat() - 0.25f }
            val dense = shown.map { it / n.toFloat() - 0.25f }
            val slot = humps.slotOf(seed, h)
            val found = (0 until humps.count(slot)).map { humps.x(slot, it) }
            assertTrue("seed $seed stretch $h: ${found.size} humps", found.size in 1..EndlessHills.MAX_HUMPS)
            // Each group stands on a hump of the crest, and no hump the paper shows goes without one.
            for (x in found) assertTrue("seed $seed stretch $h: $x is no hump of $all", all.any { kotlin.math.abs(it - x) <= 2f / 512f })
            for (x in dense) assertTrue("seed $seed stretch $h: the hump at $x has no group in $found", found.any { kotlin.math.abs(it - x) <= 2f / 512f })
        }
    }

    /**
     * The groups' numbers seed who sits under their parasols: no two alike over [LakeParasols.GROUP_STRETCHES] stretches in a row,
     * far more than the four copies the renderer draws, whatever the scene's seed; nor their parasols' seeds, five a group.
     */
    @Test
    fun `every group has a number of its own`() {
        for (seed in listOf(0, 1, 0x6A1B, -1)) {
            val seen = HashSet<Int>()
            for (h in -1000 until -1000 + LakeParasols.GROUP_STRETCHES) for (hump in 0 until EndlessHills.MAX_HUMPS) {
                val g = LakeParasols.groupNumber(seed, h, hump)
                assertTrue("seed $seed: group $g twice", seen.add(g))
                assertTrue(g >= 0)
            }
            val seeds = seen.flatMap { g -> (0 until LakeParasols.MOST).map { g * 17 + it } }
            assertEquals(seeds.size, seeds.toSet().size)
        }
    }

    @Test
    fun `the lake's band is laid out by the same share as the renderer's`() {
        val source = java.io.File("src/main/kotlin/com/paperscrape/livewallpaper/engine/PaperRenderer.kt").readText()
        // The function's lines, whole and with the comments taken off: a line lengthened or commented out does not pass.
        val body = source.substringAfter("private fun updateLakeBandY()", "").substringBefore("\n    }\n")
            .lines().map { it.substringBefore("//").trim() }
        assertTrue(
            "updateLakeBandY sizes the band by LakeParasols.LAKE_BAND_MAX_HEIGHT_FRACTION",
            "val bandHeight = screenHeight * LakeParasols.LAKE_BAND_MAX_HEIGHT_FRACTION * lake.height.coerceIn(0f, 1f)" in body,
        )
    }

    /**
     * A group stands at its high point if the water stands a parasol above it, else down the right-hand slope to the first spot
     * where it does, never past the valley after it ([LakeParasols.groupX]): swept over stretches and lake tops on the BV6600's
     * screen, at every hump, and the renderer draws the group where it says, numbered by [LakeParasols.groupNumber].
     */
    @Test
    fun `a group stands at its high point or down the slope after it, never past the valley`() {
        val screenH = 1440f
        val tile = 1440f
        val m = SceneSpace.LAKE_PIXELS_PER_METRE * SceneSpace.sceneScale(screenH)
        val water = LakeParasols.WATER_ABOVE_METRES * m
        val seed = 0x6A1B
        fun crestY(h: Int, x: Float) = screenH * EndlessHills.crestYFraction(seed, h, x, 1f) + 1f
        var atTheTop = 0
        var down = 0
        var none = 0
        val humps = EndlessHills.Humps()
        for (h in -40 until 40) {
            val slot = humps.slotOf(seed, h)
            for (i in 0 until humps.count(slot)) {
                val high = humps.x(slot, i)
                for (top in (700..860 step 4).map { it.toFloat() }) {
                    val g = LakeParasols.groupX(seed, h, high, top, screenH, tile, m, 1f)
                    if (g.isNaN()) {
                        none++
                        continue
                    }
                    assertTrue("stretch $h, top $top: water behind the group", top <= crestY(h, g) - water)
                    // From the high point to the group the crest only goes down: never past the valley after it.
                    var y = crestY(h, high)
                    var x = high
                    while (x < g - 1e-6f) {
                        x += 0.5f * m / tile
                        val next = crestY(h, minOf(x, g))
                        assertTrue("stretch $h, top $top: climbs at $x before the group at $g", next >= y - 0.01f)
                        y = next
                    }
                    if (g == high) atTheTop++ else down++
                }
            }
        }
        assertTrue("at the top $atTheTop, down $down, none $none", atTheTop > 0 && down > 0 && none > 0)
        // The renderer stands each group where the function says, at every hump of each copy's stretch.
        val sor = java.io.File("src/main/kotlin/com/paperscrape/livewallpaper/engine/SceneObjectRenderer.kt").readLines().map { it.trim() }
        val from = sor.indexOf("for (copy in -1..2) {")
        val block = sor.subList(from, sor.indexOf("val peak = LakeParasols.groupNumber(seed, h, hump)") + 1).filterNot { it.startsWith("//") }
        assertEquals(listOf(
            "for (copy in -1..2) {",
            "val h = copy - tileBias",
            "val slot = humps.slotOf(seed, h)",
            "for (hump in 0 until humps.count(slot)) {",
            "val high = humps.x(slot, hump)",
            "val peakX = shift + (high + copy) * tileWidth",
            "if (peakX < -tileWidth * 0.5f - 12f * m || peakX > screenW + 12f * m) continue",
            "val gx = LakeParasols.groupX(seed, h, high, lakeTop, screenH, tileWidth, m, variation)",
            "if (gx.isNaN()) continue",
            "val cx = shift + (gx + copy) * tileWidth",
            "if (cx < -12f * m || cx > screenW + 12f * m) continue",
            "val peak = LakeParasols.groupNumber(seed, h, hump)",
        ), block)
        assertTrue(sor.contains("val spot = peak * 17 + k"))
    }

    /**
     * **A group keeps its number when the hills' scroll wraps**: the renderer draws the copies -1 to 2 of the hills from a shift
     * wrapped into one tile, and numbers each by its stretch on the unwrapped scroll (`copy - tileBias`), so one stretch keeps
     * its groups' cloths and people whatever the scroll, and four copies side by side are four stretches.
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
                val h = copy - bias
                val group = LakeParasols.groupNumber(7, h, 0)
                here += group
                // The copy drawn at `shift + copy * tileWidth` is the stretch that stands there on the unwrapped scroll.
                assertEquals("copy $copy at $raw", raw + h * tileWidth.toDouble(), shift + copy * tileWidth.toDouble(), 1e-3)
                assertEquals("stretch $h at $raw", numberOf.getOrPut(h) { group }, group)
            }
            assertEquals("four copies, four numbers at $raw", 4, here.size)
            raw -= tileWidth / 7.0
        }
        assertTrue("the sweep wraps: $wraps", wraps >= 5)
        val renderer = java.io.File("src/main/kotlin/com/paperscrape/livewallpaper/engine/PaperRenderer.kt").readLines()
            .map { it.substringBefore("//").trim() }
        assertTrue(renderer.contains("val shift = wrappedScrollShift(parallax, tileWidth)"))
        assertTrue(renderer.contains("val bias = tileBias(parallax, shift, tileWidth)"))
    }

    @Test
    fun `only Beach ships the parasols on`() {
        for (theme in ThemeCatalog.ALL) {
            val c = defaultCustomizationFor(theme.id)
            assertEquals(theme.id, theme.id == "beach", c.parasols.visible)
        }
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
        assertEquals(LakeParasols.Shore.TOO_LOW, LakeParasols.shore(low.lake, low.hillsVariation))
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
    fun `the parasol's first stripe is Color 1 and its second Color 2, by day and by night`() {
        val c = SceneCustomization.DEFAULT
        assertEquals(listOf(c.parasols.colorDay1, c.parasols.colorDay2), listOf(c.parasolStripeColor(0, 1f), c.parasolStripeColor(1, 1f)))
        assertEquals(listOf(c.parasols.colorNight1, c.parasols.colorNight2), listOf(c.parasolStripeColor(0, 0f), c.parasolStripeColor(1, 0f)))
    }

    @Test
    fun `nobody on the shore while rain or snow falls`() {
        val renderer = java.io.File("src/main/kotlin/com/paperscrape/livewallpaper/engine/PaperRenderer.kt").readLines().map { it.trim() }
        assertTrue(renderer.contains("bias, SceneState.seed, endlessHumps, dayPhase.dayBlend, rainingNow || snowingNow,"))
        val sor = java.io.File("src/main/kotlin/com/paperscrape/livewallpaper/engine/SceneObjectRenderer.kt").readLines().map { it.trim() }
        assertTrue(sor.contains("val people = dayBlend > 0.5f && !falling && outdoorSeasonIndex() == 0"))
        assertTrue(sor.contains("if (people) drawShoreVisitor(canvas, x, y, m, t, spot)"))
    }
}
