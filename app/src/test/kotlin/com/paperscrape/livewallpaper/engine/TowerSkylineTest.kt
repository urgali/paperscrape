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

    /**
     * **The crest rule** ([SceneSpace.towerDrawnDepth]): only a tower whose foot stands within the
     * clearance of the crest is drawn forward, never past 0.29, never back; the stored depth -- what the
     * density, the coin, the deal and the shop plan read -- is untouched.
     */
    @Test
    fun `only the towers on the crest are drawn forward, and not past the shops`() {
        val moved = mutableMapOf<String, Int>()
        for (theme in ThemeCatalog.ALL) {
            val c = defaultCustomizationFor(theme.id)
            val phase = SceneSpace.hillCrestPhase(theme.id)
            var n = 0
            for (t in towersOf(theme.id)) {
                val drawn = SceneSpace.towerDrawnDepth(t.depthFraction, t.tileFractionX, c.hillsVariation, phase)
                assertTrue("${theme.id}: drawn behind where it stands", drawn >= t.depthFraction)
                assertTrue("${theme.id}: drawn in front of the shops' band", drawn <= SceneSpace.TOWER_PLANTED_MAX_DEPTH)
                val crest = SceneSpace.hillCrestYFraction(t.tileFractionX, c.hillsVariation, phase)
                val foot = SceneSpace.groundYFraction(t.depthFraction)
                if (drawn > t.depthFraction) {
                    n++
                    assertTrue("${theme.id}: moved a tower that stood clear", foot - crest < SceneSpace.TOWER_CREST_CLEARANCE_FRACTION)
                    val newFoot = SceneSpace.groundYFraction(drawn)
                    assertTrue(
                        "${theme.id}: brought forward and still on the crest",
                        newFoot - crest >= SceneSpace.TOWER_CREST_CLEARANCE_FRACTION - 1e-4f ||
                            drawn == SceneSpace.TOWER_PLANTED_MAX_DEPTH,
                    )
                } else {
                    assertTrue("${theme.id}: left a tower on the crest", foot - crest >= SceneSpace.TOWER_CREST_CLEARANCE_FRACTION - 1e-4f)
                }
            }
            moved[theme.id] = n
        }
        // None or one a theme on decision 139's hills, seven on the twelve, the same every day (decision 49): the two
        // candidates that are places among the houses (decision 60) stand no tower, so none is brought forward there.
        assertEquals(
            mapOf(
                "sunset" to 1, "autumn" to 0, "winter" to 0, "desert" to 1, "christmas" to 0, "new_year" to 1,
                "beach" to 1, "city" to 1, "tundra" to 1, "easter" to 1, "halloween" to 0, "spring" to 0,
            ),
            moved,
        )
    }

    /**
     * Under the crest's lowest point, too -- at full variation 0.597 to 0.602 of the screen on decision 139's hills,
     * whatever the phase, where a tower would be wanted past the shops' band: what stands from
     * [SceneSpace.BUILDING_TOWER_MAX_DEPTH] on is drawn where it stands, and the cap stays behind every shop.
     */
    @Test
    fun `a shop or anything else is drawn where it stands`() {
        for (p in -627..627 step 3) {
            val phase = p / 100f
            val crest = SceneSpace.hillCrestShape(phase)
            val valleyY = SceneSpace.HILL_LAYER_TOP_FRACTION + SceneSpace.HILL_LAYER_HEIGHT_FRACTION *
                (SceneSpace.HILL_CREST_CENTRE_FRACTION + SceneSpace.HILL_CREST_MAX_AMPLITUDE_FRACTION * crest.valleyWave)
            assertTrue("phase $phase: the valley at $valleyY", valleyY in 0.597f..0.602f)
            val underTheLowestCrest = (0 until 512).map { it / 512f }.maxBy { SceneSpace.hillCrestYFraction(it, 1f, phase) }
            for (depth in listOf(0.30f, 0.356f, 0.5f, 0.8f)) {
                assertEquals(depth, SceneSpace.towerDrawnDepth(depth, 0.3f, 1f, phase), 0f)
                assertEquals(depth, SceneSpace.towerDrawnDepth(depth, underTheLowestCrest, 1f, phase), 0f)
            }
        }
        assertTrue(
            "the cap stands in front of every tower and behind every shop",
            SceneSpace.TOWER_PLANTED_MAX_DEPTH < SceneSpace.BUILDING_TOWER_MAX_DEPTH,
        )
    }

    /** One crest: the hills are drawn with the function the towers are planted by. */
    @Test
    fun `the hills are drawn with the crest the towers are planted by`() {
        val renderer = File(sourceRoot(), "engine/PaperRenderer.kt").readText()
        val path = renderer.substring(renderer.indexOf("private fun buildBaseHillPath("))
        assertTrue(path.contains("SceneSpace.hillCrestFraction(f, hillsVariation, phase)"))
        // The whole line, so that nothing joins the theme's phase (the day, say).
        assertTrue(path.lines().map { it.trim() }.contains("val phase = SceneSpace.hillCrestPhase(theme.id, layer)"))
    }

    /**
     * The crest of decision 139: three waves inside `0.13 +/- 0.09` of the layer at every phase an id can give, flat at
     * *Hills variation* 0, whole at the tile's end, its highest hump 0.84 to 0.90 of the swing, and the same every day
     * (the phase reads the theme alone, and the hill path is not rebuilt for a new day).
     */
    @Test
    fun `the crest is three waves, inside the derived range, the same every day`() {
        var highest = 0f
        var lowestHump = 1f
        for (p in -627..627) {
            val phase = p / 100f
            var hump = 0f
            for (i in 0..2000) {
                val c = SceneSpace.hillCrestFraction(i / 2000f, 1f, phase)
                assertTrue("phase $phase, f ${i / 2000f}: $c", c >= 0.04f - 1e-6f && c <= 0.22f + 1e-6f)
                hump = maxOf(hump, (0.13f - c) / 0.09f)
            }
            assertEquals(SceneSpace.hillCrestFraction(0f, 1f, phase), SceneSpace.hillCrestFraction(1f, 1f, phase), 1e-5f)
            assertEquals(0.13f, SceneSpace.hillCrestFraction(0.3f, 0f, phase), 1e-6f)
            highest = maxOf(highest, hump)
            lowestHump = minOf(lowestHump, hump)
        }
        assertTrue("highest hump $lowestHump..$highest", lowestHump > 0.83f && highest < 0.91f)
        // Not a single sine: at phase 0 the crest is off the centre where a single sine would cross it.
        assertTrue(kotlin.math.abs(SceneSpace.hillCrestFraction(0f, 1f, 0f) - 0.13f) > 0.01f)
        val renderer = File(sourceRoot(), "engine/PaperRenderer.kt").readText()
        val rebuild = renderer.substring(renderer.indexOf("private fun rebuildHillPathsIfNeeded("))
        assertFalse(rebuild.substring(0, rebuild.indexOf("for (layer")).contains("sceneDay"))
    }

    private fun sourceRoot(): File {
        val candidates = listOf(
            File("src/main/kotlin/com/paperscrape/livewallpaper"),
            File("app/src/main/kotlin/com/paperscrape/livewallpaper"),
        )
        return candidates.first { it.isDirectory }
    }
}
