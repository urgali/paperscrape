package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **The scene's renderer leaves its street to the stretches** (decision 143): on the wallpaper every stretch of the endless
 * street is drawn by a renderer of its own ([EndlessStreet]), so the scene's renderer, which [PaperRenderer] makes for each
 * theme, is made with `streetDrawnByStretches` on and builds no street -- no places, no masks of the houses' shapes, no
 * buildings with their rosters, no row below the road, neither when it is made nor at a settings change -- while a stretch's
 * renderer, made with the parameter at its default, builds its own. Read off the sources as whole lines, each cut at its
 * `//`: the renderer needs a phone to be made.
 */
class SceneRendererBuildsNoStreetTest {

    private val engine = listOf(File("src/main/kotlin"), File("app/src/main/kotlin")).first { it.isDirectory }
        .resolve("com/paperscrape/livewallpaper/engine")

    /** The lines of the engine's file [name], each cut at its `//` and trimmed, the empty ones left out. */
    private fun code(name: String): List<String> =
        File(engine, name).readLines().map { it.substringBefore("//").trim() }.filter { it.isNotEmpty() }

    @Test
    fun `both street renderers the scene makes leave their street to the stretches`() {
        val code = code("PaperRenderer.kt")
        val made = code.filter { it.contains("SceneObjectRenderer(") && !it.startsWith("private fun") }
        assertEquals("two street renderers made, the first and a new theme's: $made", 2, made.size)
        assertTrue(
            "the first one, the engine's: ${made[0]}",
            made[0] == "private var objectRenderer = SceneObjectRenderer(SceneObjectCatalog.layoutFor(theme.id, theme.accentColor), " +
                "sceneCustomization, context, theme.id, streetDrawnByStretches = true)",
        )
        val again = code.indexOf("objectRenderer = SceneObjectRenderer(")
        assertTrue("a new theme's renderer", again >= 0)
        assertEquals(
            "a new theme's renderer's arguments",
            listOf(
                "SceneObjectCatalog.layoutFor(theme.id, theme.accentColor),",
                "sceneCustomization,",
                "context,",
                "theme.id,",
                "streetDrawnByStretches = true,",
            ),
            code.drop(again + 1).takeWhile { it != ").also(::attachEndless)" },
        )
    }

    @Test
    fun `with the parameter on the renderer builds no places, masks, buildings, rosters or row below the road`() {
        val code = code("SceneObjectRenderer.kt")
        assertTrue("the parameter, off by default", "private val streetDrawnByStretches: Boolean = false," in code)
        val built = listOf(
            "private val places: List<StaticSceneObject> = if (streetDrawnByStretches) emptyList() else StorefrontStreet.places(layout)",
            "private val houseShapeMasks: Map<StaticSceneObject, Int> = if (streetDrawnByStretches) emptyMap() else " +
                "SceneObjectCatalog.houseShapeMasks(layout.staticObjects)",
            "private val placeIdentities: Array<StaticSceneObject>? = if (streetDrawnByStretches) null else StorefrontStreet.identities(",
            "if (streetDrawnByStretches) SceneObjectCatalog.NearRowPlan(emptyList(), emptyList(), emptyList())",
            "else nearPlanOverride ?: SceneObjectCatalog.nearRowOf(layout)",
            // The near row's buildings: none on an empty plan.
            "private val nearShops: Array<StaticRuntime>? = if (nearPlan.shops.isEmpty()) null else placeIdentities?.let { identities ->",
            "private var staticRuntimes: List<StaticRuntime> = if (streetDrawnByStretches) emptyList() else buildStaticRuntimes()",
            "private var nearRuntimes: List<StaticRuntime> = if (streetDrawnByStretches) emptyList() else buildNearRuntimes()",
        )
        for (line in built) assertTrue("missing: $line", line in code)
        // Nothing else works them out: each is called on those lines only, the lists also where a settings change builds
        // them again, which returns at once with the parameter on. A call is the name with no letter, digit or `_` just
        // before it: `rebuildStaticRuntimes()` is another function.
        fun calling(call: String): List<String> {
            val named = Regex("(^|[^A-Za-z0-9_])" + Regex.escape(call))
            return code.filter { named.containsMatchIn(it) && !it.startsWith("private fun") }
        }
        assertEquals(listOf(built[0]), calling("StorefrontStreet.places("))
        assertEquals(listOf(built[1]), calling("SceneObjectCatalog.houseShapeMasks("))
        assertEquals(listOf(built[4]), calling("SceneObjectCatalog.nearRowOf("))
        assertEquals(listOf(built[2]), calling("StorefrontStreet.identities("))
        assertTrue("the places' buildings: none without identities", "private val storefronts: Array<StaticRuntime>? = placeIdentities?.let { identities ->" in code)
        assertEquals(listOf(built[6], "staticRuntimes = buildStaticRuntimes()"), calling("buildStaticRuntimes()"))
        assertEquals(listOf(built[7], "nearRuntimes = buildNearRuntimes()"), calling("buildNearRuntimes()"))
        val rebuild = code.indexOf("private fun rebuildStaticRuntimes() {")
        assertTrue("the list built again", rebuild >= 0)
        assertEquals("the list built again returns at once", "if (streetDrawnByStretches) return", code[rebuild + 1])
    }

    /** A stretch's renderer builds its street: the endless street makes it with the parameter at its default. */
    @Test
    fun `a stretch's renderer builds its own street`() {
        val street = code("EndlessStreet.kt")
        assertTrue("EndlessStreet.build makes the stretch's renderer", "val r = SceneObjectRenderer(" in street)
        assertFalse("the endless street turns the parameter on", street.any { it.contains("streetDrawnByStretches") })
    }
}
