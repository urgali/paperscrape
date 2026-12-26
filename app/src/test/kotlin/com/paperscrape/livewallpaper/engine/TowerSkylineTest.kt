package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The towers: three heights by a coin of their own under the crowns they had, and the ones whose
 * foot stands on the hill's crest drawn a little forward (`DESIGN_NOTES.md` §12, decisions 47 and 49); two
 * candidates fewer on every street, which are places among the houses (decision 60).
 */
class TowerSkylineTest {

    private fun towersOf(themeId: String): List<StaticSceneObject> {
        val theme = ThemeCatalog.byId(themeId)
        val layout = SceneObjectCatalog.layoutFor(theme.id, theme.accentColor)
        val c = defaultCustomizationFor(theme.id)
        return layout.staticObjects.filter {
            it.type == SceneObjectType.SKYSCRAPER && it.depthFraction < SceneSpace.BUILDING_TOWER_MAX_DEPTH &&
                c.keepCandidate(it, layout.densityScheme)
        }
    }

    /**
     * **The number of towers of every theme is a decided one** (decision 47), and only a decision moves it:
     * counted on every built-in at its factory settings, 45 on the twelve. Two of the seven tower candidates
     * of every street are places among the houses (decision 60, `SceneObjectCatalog.buildingCandidates`), so
     * no tower stands on them: two towers fewer and two more buildings among the houses every two screens,
     * one fewer and one more a screen. Every tower left stands where its candidate puts it -- the four
     * generated tower depths and the school third's surplus at 0.15 -- and nothing here may change one.
     */
    @Test
    fun `every built-in stands the towers it stood, less the two candidates that are places`() {
        val expected = mapOf(
            "sunset" to 3, "autumn" to 5, "winter" to 3, "desert" to 5, "christmas" to 3, "new_year" to 4,
            "beach" to 4, "city" to 5, "tundra" to 4, "easter" to 3, "halloween" to 3, "spring" to 3,
        )
        val counted = ThemeCatalog.ALL.associate { it.id to towersOf(it.id).size }
        assertEquals(expected, counted)
        assertEquals(45, counted.values.sum())
        val depths = (0 until 4).map { it / 9f * 0.80f } + 0.15f
        for (theme in ThemeCatalog.ALL) {
            val candidates = SceneObjectCatalog.layoutFor(theme.id, theme.accentColor).staticObjects
                .filter { it.type == SceneObjectType.SKYSCRAPER && it.depthFraction < SceneSpace.BUILDING_TOWER_MAX_DEPTH }
            assertEquals("${theme.id}: five tower candidates", 5, candidates.size)
            for (t in candidates) assertTrue("${theme.id}: a tower at ${t.depthFraction}", depths.any { kotlin.math.abs(it - t.depthFraction) < 1e-6f })
        }
    }

    @Test
    fun `the deal still sees one body, so the crowns are the ones they were`() {
        assertEquals("two tower silhouettes: one body under two crowns", 2, SilhouetteDeal.TOWERS.size)
        val tower = NeighbourhoodTable.FAMILIES.getValue(SceneSpace.SceneVariant.TOWER)
        assertEquals("the body the deal sees", 1, tower.slots[0].options.size)
        assertEquals("three heights beside it", 3, tower.slots[0].heights.size)
        assertTrue("the middle height is the dealt body", tower.slots[0].heights[1] === tower.slots[0].options[0])
    }

    @Test
    fun `the three heights are short, the old one and tall, and every one stands somewhere`() {
        val tower = NeighbourhoodTable.FAMILIES.getValue(SceneSpace.SceneVariant.TOWER)
        val heights = tower.slots[0].heights.map { it.height }
        assertEquals(listOf(148f, 188f, 224f), heights)
        val drawn = IntArray(3)
        for (theme in ThemeCatalog.ALL) {
            for (t in towersOf(theme.id)) drawn[NeighbourhoodComposer.heightIndex(t.tileFractionX, t.depthFraction, 3)]++
        }
        println("built-in towers by height, short/old/tall: ${drawn.toList()}")
        for (count in drawn) assertTrue("each height stands on the built-ins: ${drawn.toList()}", count >= 10)
    }

    /**
     * A tower's height is the same whichever way it is dealt -- from the silhouette the generator
     * recorded, or from its position (the gallery card, a saved theme that records no silhouette) -- because both read
     * the building's own identity.
     */
    @Test
    fun `a tower is one height whether it is dealt by silhouette or by position`() {
        val family = NeighbourhoodTable.FAMILIES.getValue(SceneSpace.SceneVariant.TOWER)
        val bySilhouette = NeighbourhoodComposer.Deal()
        val byPosition = NeighbourhoodComposer.Deal()
        for (theme in ThemeCatalog.ALL) {
            for (t in towersOf(theme.id)) {
                NeighbourhoodComposer.deal(family, t, bySilhouette)
                NeighbourhoodComposer.deal(family, t.tileFractionX, t.depthFraction, byPosition)
                assertTrue(bySilhouette[0].piece === byPosition[0].piece)
                assertEquals(bySilhouette[1].baseY, byPosition[1].baseY, 0f)
            }
        }
    }

    /** The towers of stretch [copy] of the endless street of [themeId], scene seed [seed], kept at the theme's amounts. */
    private fun stretchTowers(themeId: String, seed: Int, copy: Int): List<StaticSceneObject> {
        val theme = ThemeCatalog.byId(themeId)
        val layout = EndlessStreets.layoutFor(theme.id, theme.accentColor, SceneSalt.stretchSalt(seed, SceneSalt.LAYER_STREET, copy))
        val c = defaultCustomizationFor(theme.id)
        return layout.staticObjects.filter {
            it.type == SceneObjectType.SKYSCRAPER && it.depthFraction < SceneSpace.BUILDING_TOWER_MAX_DEPTH &&
                c.keepCandidate(it, layout.densityScheme)
        }
    }

    /**
     * **The crest rule** ([EndlessHills.towerDrawnDepth]), on every stretch of the endless crest: only a tower whose foot stands
     * within the clearance of its own stretch's crest is drawn forward, never past 0.29, never back; the stored depth -- what
     * the density, the coin and the deal read -- is untouched; and none is drawn farther than
     * [SceneSpace.TOWER_DRAWN_MIN_DEPTH], the 2 px of its decorations, which every tower of a built-in's stretches is large
     * enough for (so the floor of its size is that one). The floor is that one at [SceneSpace.TOWER_SMALLEST_BUILT_IN_SCALE]
     * itself too, the smallest size a built-in street gives a tower, not only at the sizes the stretches below happen to
     * draw. Twenty stretches of each built-in.
     */
    @Test
    fun `only the towers on the crest are drawn forward, and not past the shops`() {
        assertEquals(
            "the floor of the built-ins' smallest tower size",
            SceneSpace.TOWER_DRAWN_MIN_DEPTH,
            SceneSpace.towerDrawnMinDepth(SceneSpace.TOWER_SMALLEST_BUILT_IN_SCALE),
            0f,
        )
        var moved = 0
        var floored = 0
        var all = 0
        for (theme in ThemeCatalog.ALL) {
            val c = defaultCustomizationFor(theme.id)
            for (copy in -10 until 10) {
                for (t in stretchTowers(theme.id, SEED, copy)) {
                    all++
                    assertEquals("${theme.id} $copy: the floor of a built-in's size", SceneSpace.TOWER_DRAWN_MIN_DEPTH, SceneSpace.towerDrawnMinDepth(t.scale), 0f)
                    val drawn = EndlessHills.towerDrawnDepth(SEED, copy, t.depthFraction, t.tileFractionX, c.hillsVariation, t.scale)
                    assertTrue("${theme.id} $copy: drawn behind where it stands", drawn >= t.depthFraction)
                    assertTrue("${theme.id} $copy: drawn in front of the shops' band", drawn <= SceneSpace.TOWER_PLANTED_MAX_DEPTH)
                    val crest = EndlessHills.crestYFraction(SEED, copy, t.tileFractionX, c.hillsVariation)
                    val foot = SceneSpace.groundYFraction(t.depthFraction)
                    assertTrue("${theme.id} $copy: drawn farther than the floor", drawn >= SceneSpace.towerDrawnMinDepth(t.scale))
                    if (drawn > t.depthFraction && drawn == SceneSpace.towerDrawnMinDepth(t.scale) && foot - crest >= SceneSpace.TOWER_CREST_CLEARANCE_FRACTION) {
                        // Clear of the crest, only brought to the floor.
                        floored++
                    } else if (drawn > t.depthFraction) {
                        moved++
                        assertTrue("${theme.id} $copy: moved a tower that stood clear", foot - crest < SceneSpace.TOWER_CREST_CLEARANCE_FRACTION)
                        val newFoot = SceneSpace.groundYFraction(drawn)
                        assertTrue(
                            "${theme.id} $copy: brought forward and still on the crest",
                            newFoot - crest >= SceneSpace.TOWER_CREST_CLEARANCE_FRACTION - 1e-4f ||
                                drawn == SceneSpace.TOWER_PLANTED_MAX_DEPTH,
                        )
                    } else {
                        assertTrue("${theme.id} $copy: left a tower on the crest", foot - crest >= SceneSpace.TOWER_CREST_CLEARANCE_FRACTION - 1e-4f)
                    }
                }
            }
        }
        // The rule is exercised: some towers on some stretches stand on the crest and are brought forward, most do not.
        assertTrue("moved $moved of $all", moved in 1 until all / 2)
        // And the floor is exercised: some tower clear of the crest stands behind it and is brought to it.
        assertTrue("no tower was brought to the floor", floored > 0)
        println("TOWER_CREST moved $moved, brought to the floor $floored, of $all")
    }

    /**
     * **A random theme's towers** (sizes down to 0.82, `RandomSceneGenerator.born`), on their own stretches: never drawn
     * behind where they stand nor brought past the cap, and none farther than the floor of its size
     * ([SceneSpace.towerDrawnMinDepth]), where it is as large as the built-ins' smallest tower at theirs (decision 152). A
     * tower smaller than the built-ins' smallest, clear of the crest and behind that floor, is brought to it.
     */
    @Test
    fun `a random theme's smaller towers are drawn no farther than the floor of their size`() {
        var read = 0
        var raised = 0
        for (n in 1..60) {
            val id = "random:$n"
            for (copy in -10 until 10) {
                val layout = runCatching { EndlessStreets.layoutFor(id, 0xFF8899AA.toInt(), SceneSalt.stretchSalt(SEED, SceneSalt.LAYER_STREET, copy)) }
                    .getOrNull() ?: continue
                read++
                for (t in layout.staticObjects) {
                    if (t.type != SceneObjectType.SKYSCRAPER || t.depthFraction >= SceneSpace.BUILDING_TOWER_MAX_DEPTH) continue
                    val floor = SceneSpace.towerDrawnMinDepth(t.scale)
                    val drawn = EndlessHills.towerDrawnDepth(SEED, copy, t.depthFraction, t.tileFractionX, 1f, t.scale)
                    assertTrue("$id $copy: drawn behind where it stands", drawn >= t.depthFraction)
                    // A random tower can stand between the cap and the shops' band: there it is drawn where it stands.
                    assertTrue("$id $copy: brought in front of the cap", drawn <= maxOf(t.depthFraction, SceneSpace.TOWER_PLANTED_MAX_DEPTH))
                    assertTrue("$id $copy: size ${t.scale} drawn at $drawn, farther than $floor", drawn >= floor)
                    val asLarge = t.scale * SceneSpace.depthScale(drawn)
                    val smallestBuiltIn = SceneSpace.TOWER_SMALLEST_BUILT_IN_SCALE * SceneSpace.depthScale(SceneSpace.TOWER_DRAWN_MIN_DEPTH)
                    assertTrue("$id $copy: size ${t.scale} drawn at $drawn is smaller than the built-ins' smallest", asLarge >= smallestBuiltIn * (1f - 1e-4f))
                    if (t.scale < SceneSpace.TOWER_SMALLEST_BUILT_IN_SCALE && drawn == floor && t.depthFraction < floor) raised++
                }
            }
        }
        assertTrue("random themes' stretches read: $read", read > 400)
        assertTrue("no smaller tower was brought to the floor of its size", raised > 0)
        println("TOWER_RANDOM_FLOOR stretches $read, smaller towers brought to the floor of their size $raised")
    }

    /**
     * Under the endless crest's lowest point too ([EndlessHills.VALLEY_WAVE_BOUND]), where a tower would be wanted past the
     * shops' band: what stands from [SceneSpace.BUILDING_TOWER_MAX_DEPTH] on is drawn where it stands, on every stretch, and
     * the cap stays behind every shop.
     */
    @Test
    fun `a shop or anything else is drawn where it stands`() {
        for (copy in -50 until 50) {
            val underTheLowestCrest = (0 until 512).map { it / 512f }.maxBy { EndlessHills.crestYFraction(SEED, copy, it, 1f) }
            for (depth in listOf(0.30f, 0.356f, 0.5f, 0.8f)) {
                assertEquals(depth, EndlessHills.towerDrawnDepth(SEED, copy, depth, 0.3f, 1f, 0.82f), 0f)
                assertEquals(depth, EndlessHills.towerDrawnDepth(SEED, copy, depth, underTheLowestCrest, 1f, 0.82f), 0f)
            }
        }
        assertTrue(
            "the cap stands in front of every tower and behind every shop",
            SceneSpace.TOWER_PLANTED_MAX_DEPTH < SceneSpace.BUILDING_TOWER_MAX_DEPTH,
        )
    }

    /**
     * The renderer plants every tower with its own size, so a smaller tower gets the floor of its size (decision 152): the
     * call is read whole.
     */
    @Test
    fun `the renderer plants every tower by its own size`() {
        val lines = File(sourceRoot(), "engine/SceneObjectRenderer.kt").readLines().map { it.trim() }
        assertEquals(
            1,
            lines.count {
                it == "EndlessHills.towerDrawnDepth(seed, copy, r.spec.depthFraction, r.spec.tileFractionX, customization.hillsVariation, r.spec.scale)"
            },
        )
        assertEquals(1, lines.count { it.contains("EndlessHills.towerDrawnDepth(") })
    }

    /** One crest: the hills are drawn with the function the towers are planted by, stretch by stretch. */
    @Test
    fun `the hills are drawn with the crest the towers are planted by`() {
        val renderer = File(sourceRoot(), "engine/PaperRenderer.kt").readText()
        val path = renderer.substring(renderer.indexOf("private fun endlessHillPath("))
        assertTrue(path.substring(0, path.indexOf("\n    }\n")).contains("EndlessHills.buildPath("))
        val hills = File(sourceRoot(), "engine/EndlessHills.kt").readText()
        val build = hills.substring(hills.indexOf("fun buildPath("))
        assertTrue(build.substring(0, build.indexOf("\n    }\n")).contains("crestFraction(seed, h, f, hillsVariation)"))
        val planted = hills.substring(hills.indexOf("fun towerDrawnDepth("))
        assertTrue(planted.substring(0, planted.indexOf("\n    }\n")).contains("crestYFraction(seed, copy, tileFractionX, hillsVariation)"))
    }

    /**
     * The endless crest (decision 143): inside `0.13 +/- 0.09` of the layer on every stretch, flat at *Hills variation* 0,
     * continuous where two stretches meet, a stretch unlike its neighbours, and the same whatever the date (it reads the
     * scene's seed and the stretch alone, and the hill path is built from nothing else).
     */
    @Test
    fun `the crest stays inside the derived range, meets itself at the seams, and reads no date`() {
        for (copy in -200 until 200) {
            for (i in 0..400) {
                val c = EndlessHills.crestFraction(SEED, copy, i / 400f, 1f)
                assertTrue("stretch $copy, f ${i / 400f}: $c", c >= 0.04f - 1e-6f && c <= 0.22f + 1e-6f)
            }
            assertEquals(
                "the seam after stretch $copy",
                EndlessHills.crestFraction(SEED, copy, 1f, 1f), EndlessHills.crestFraction(SEED, copy + 1, 0f, 1f), 1e-5f,
            )
            assertEquals(0.13f, EndlessHills.crestFraction(SEED, copy, 0.3f, 0f), 1e-6f)
            assertTrue(EndlessHills.phaseOf(SEED, copy) != EndlessHills.phaseOf(SEED, copy + 1))
        }
        val renderer = File(sourceRoot(), "engine/PaperRenderer.kt").readText()
        val path = renderer.substring(renderer.indexOf("private fun endlessHillPath("))
        val body = path.substring(0, path.indexOf("\n    }\n"))
        for (word in listOf("day", "Day", "month", "Month", "date", "Date")) assertFalse("the hill path reads $word", body.contains(word))
    }

    private fun sourceRoot(): File {
        val candidates = listOf(
            File("src/main/kotlin/com/paperscrape/livewallpaper"),
            File("app/src/main/kotlin/com/paperscrape/livewallpaper"),
        )
        return candidates.first { it.isDirectory }
    }

    private companion object {
        const val SEED = 0x7A11
    }
}
