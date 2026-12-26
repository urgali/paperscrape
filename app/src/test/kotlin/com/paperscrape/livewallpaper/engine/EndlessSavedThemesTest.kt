package com.paperscrape.livewallpaper.engine

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **Themes saved by older releases open in the endless scene, and always change** (`DESIGN_NOTES.md` §12, decisions 143 and
 * 150). The streets as the 5.12 and the 5.13B saved them (`themes/streets-saved-by-v5.12.json`, `-v5.13B.json`, written by those
 * releases' own serialisers) and the Christmas themes saved by the 5.16 and the 5.17 (`christmas-saved-by-v5.16.json`,
 * `-v5.17.json`, whole theme files) are read with today's readers, recognised as their built-in where they come from one
 * ([SceneObjectCatalog.builtInSourceOf]) and turned into stretches ([EndlessStreets.builtInStreet], or [EndlessStreets.freed] for
 * a street with no origin): each stretch has a street, the built-in's its five places, and no two stretches are alike.
 *
 * And what this tree writes the 6.0 reads: a saved theme's file has the keys the 6.0 wrote, no more (the scene's state is in
 * no theme's file, [SceneState]).
 */
class EndlessSavedThemesTest {

    private fun resource(name: String) = javaClass.classLoader!!.getResource("themes/$name")!!.readText()

    private fun salt(k: Int) = SceneSalt.stretchSalt(99, SceneSalt.LAYER_STREET, k)

    @Test
    fun `old saved streets open, are recognised and give stretches`() {
        var recognised = 0
        for (file in listOf("streets-saved-by-v5.12.json", "streets-saved-by-v5.13B.json")) {
            val all = JSONObject(resource(file))
            for (id in all.keys()) {
                val saved = sceneObjectLayoutFromJson(all.getJSONObject(id))
                val source = SceneObjectCatalog.builtInSourceOf(saved)
                if (source != null) {
                    recognised++
                    val places = (0 until 5).map { StorefrontStreet.places(EndlessStreets.builtInStreet(source, salt(it))).size }
                    assertTrue("$file $id: five places a stretch $places", places.all { it == 5 })
                }
                // With no origin the saved street is freed stretch by stretch: every object kept, five stretches all different.
                val freed = (0 until 5).map { EndlessStreets.freed(saved, salt(it)) }
                assertTrue("$file $id", freed.all { it.staticObjects.size == saved.staticObjects.size })
                assertEquals("$file $id", 5, freed.map { l -> l.staticObjects.map { it.tileFractionX } }.distinct().size)
            }
        }
        for (file in listOf("christmas-saved-by-v5.16.json", "christmas-saved-by-v5.17.json")) {
            val data = customThemeDataFromJsonString(resource(file))
            val entries = data.customThemes + data.overrides.values
            assertTrue("$file has themes", entries.isNotEmpty())
            for (e in entries) {
                val source = SceneObjectCatalog.builtInSourceOf(e.layout)
                if (source != null) recognised++
                val stretches = (0 until 5).map {
                    if (source != null) EndlessStreets.builtInStreet(source, salt(it)) else EndlessStreets.freed(e.layout, salt(it))
                }
                assertTrue("$file ${e.name}", stretches.all { it.staticObjects.isNotEmpty() })
                assertEquals("$file ${e.name}", 5, stretches.map { l -> l.staticObjects.map { it.tileFractionX to it.type } }.distinct().size)
            }
        }
        assertTrue("some saved themes recognised as their built-in: $recognised", recognised > 0)
    }

    /** What a stretch's street shows: each object's type, place and depth, in order. */
    private fun shown(l: SceneObjectLayout) = l.staticObjects.map { Triple(it.type, it.tileFractionX, it.depthFraction) }

    @Test
    fun `a saved theme has the stretches of the theme it was saved from`() {
        val accent = 0xFF336699.toInt()
        try {
            val random = (1..400).map { "random:$it" }.first { id -> runCatching { EndlessStreets.layoutFor(id, accent, salt(0)) }.isSuccess }
            val fromRandom = CustomThemeEntry(
                id = "custom:r", name = "Saved", theme = ThemeCatalog.SUNSET.copy(id = "custom:r", displayName = "Saved"),
                layout = SceneObjectCatalog.layoutFor("autumn", accent), randomSourceId = random,
            )
            val fromAutumn = CustomThemeEntry(
                id = "custom:a", name = "Saved", theme = ThemeCatalog.SUNSET.copy(id = "custom:a", displayName = "Saved"),
                layout = SceneObjectCatalog.layoutFor("autumn", accent),
            )
            CustomThemeRegistry.update(CustomThemeData(customThemes = listOf(fromRandom, fromAutumn)))
            for (k in 0 until 6) {
                assertEquals("stretch $k of a theme saved from $random", shown(EndlessStreets.layoutFor(random, accent, salt(k))),
                    shown(EndlessStreets.layoutFor("custom:r", accent, salt(k))))
                assertEquals("stretch $k of a theme saved from autumn", shown(EndlessStreets.layoutFor("autumn", accent, salt(k))),
                    shown(EndlessStreets.layoutFor("custom:a", accent, salt(k))))
            }
            assertTrue("the stretches change", shown(EndlessStreets.layoutFor("custom:a", accent, salt(0))) !=
                shown(EndlessStreets.layoutFor("custom:a", accent, salt(1))))
        } finally {
            CustomThemeRegistry.update(CustomThemeData.EMPTY)
        }
    }

    /**
     * **A theme saved with only what stood is not thinned again** (decision 150): a street an old release saved from a random
     * theme, which holds the trees, the houses and the towers its amounts kept, by either rule of keeping, has as many of
     * each on every stretch as the saved street has, and fewer when an amount goes down, as the saved street has.
     */
    @Test
    fun `an old saved street stands whole on every stretch`() {
        val accent = 0xFF336699.toInt()
        val types = listOf(SceneObjectType.TREE, SceneObjectType.HOUSE, SceneObjectType.SKYSCRAPER, SceneObjectType.PARASOL, SceneObjectType.SCARECROW)
        fun at(density: Float) = SceneCustomization.DEFAULT.let { d ->
            d.copy(
                trees = d.trees.copy(density = density), houses = d.houses.copy(density = density), buildings = d.buildings.copy(density = density),
                scarecrows = d.scarecrows.copy(visible = true, density = density),
            )
        }
        fun standing(l: SceneObjectLayout, c: SceneCustomization) =
            types.map { t -> l.staticObjects.count { it.type == t && !StorefrontStreet.isPlace(it) && c.keepCandidate(it, l.densityScheme) } }
        var streets = 0
        var thinned = 0
        try {
            for (density in listOf(0.4f, 0.65f, 1f)) for (scheme in listOf(DENSITY_SCHEME_GRID, DENSITY_SCHEME_FRACTION)) for (r in 1..12) {
                val c = at(density)
                val full = SceneObjectLayout(RandomSceneGenerator.born("random:$r", 0).staticObjects, emptyList())
                val stored = full.copy(staticObjects = full.staticObjects.filter { c.keepCandidate(it, scheme) }, densityScheme = scheme)
                if (SceneObjectCatalog.builtInSourceOf(stored) != null) continue
                val entry = CustomThemeEntry(id = "custom:old", name = "Old", theme = ThemeCatalog.SUNSET.copy(id = "custom:old", displayName = "Old"), layout = stored)
                CustomThemeRegistry.update(CustomThemeData(customThemes = listOf(entry)))
                streets++
                val own = SceneObjectCatalog.layoutFor("custom:old", accent)
                for (k in 0 until 3) {
                    val stretch = EndlessStreets.layoutFor("custom:old", accent, salt(k))
                    for (amount in listOf(density, density / 2f)) {
                        assertEquals("random:$r at $density, rule $scheme, stretch $k at $amount", standing(own, at(amount)), standing(stretch, at(amount)))
                    }
                    val forgetful = stretch.copy(staticObjects = stretch.staticObjects.map { it.copy(savedTileX = StaticSceneObject.UNMOVED) })
                    if (standing(forgetful, c) != standing(own, c)) thinned++
                }
            }
        } finally {
            CustomThemeRegistry.update(CustomThemeData.EMPTY)
        }
        assertTrue("streets with no origin: $streets", streets > 30)
        assertTrue("without the saved place the coin is thrown again: $thinned", thinned > streets)
    }

    /**
     * A built-in theme replaced by a saved one (*Replace with current*, an override of its own id) has the stretches of the
     * theme it was saved from: Christmas replaced by a saved Autumn has Autumn's, Beach replaced by a saved random theme has
     * that random theme's, not their own any more.
     */
    @Test
    fun `an override of a built-in's own id has the stretches of the theme it was saved from`() {
        val accent = 0xFF336699.toInt()
        try {
            val random = (1..400).map { "random:$it" }.first { id -> runCatching { EndlessStreets.layoutFor(id, accent, salt(0)) }.isSuccess }
            val ownChristmas = (0 until 6).map { shown(EndlessStreets.layoutFor("christmas", accent, salt(it))) }
            val ownBeach = (0 until 6).map { shown(EndlessStreets.layoutFor("beach", accent, salt(it))) }
            val christmasFromAutumn = CustomThemeEntry(
                id = "christmas", name = "Christmas", theme = ThemeCatalog.byId("christmas"),
                layout = SceneObjectCatalog.layoutFor("autumn", accent),
            )
            val beachFromRandom = CustomThemeEntry(
                id = "beach", name = "Beach", theme = ThemeCatalog.byId("beach"),
                layout = SceneObjectCatalog.layoutFor("autumn", accent), randomSourceId = random,
            )
            CustomThemeRegistry.update(CustomThemeData(overrides = mapOf("christmas" to christmasFromAutumn, "beach" to beachFromRandom)))
            for (k in 0 until 6) {
                assertEquals("stretch $k of Christmas replaced by a saved Autumn", shown(EndlessStreets.layoutFor("autumn", accent, salt(k))),
                    shown(EndlessStreets.layoutFor("christmas", accent, salt(k))))
                assertEquals("stretch $k of Beach replaced by a theme saved from $random", shown(EndlessStreets.layoutFor(random, accent, salt(k))),
                    shown(EndlessStreets.layoutFor("beach", accent, salt(k))))
            }
            assertTrue("Christmas replaced no longer has its own stretches",
                (0 until 6).map { shown(EndlessStreets.layoutFor("christmas", accent, salt(it))) } != ownChristmas)
            assertTrue("Beach replaced no longer has its own stretches",
                (0 until 6).map { shown(EndlessStreets.layoutFor("beach", accent, salt(it))) } != ownBeach)
        } finally {
            CustomThemeRegistry.update(CustomThemeData.EMPTY)
        }
    }

    @Test
    fun `a layout written today has the keys the 6_0 wrote`() {
        val layout = SceneObjectCatalog.layoutFor("autumn", ThemeCatalog.byId("autumn").accentColor)
        val json = layout.toJson()
        assertEquals(LAYOUT_KEYS_6_0, json.keys().asSequence().toSortedSet())
        // And it reads back as it was written: the street saved is street 0 of the built-in, recognised as such.
        assertEquals("autumn", SceneObjectCatalog.builtInSourceOf(sceneObjectLayoutFromJson(json)))
    }

    companion object {
        /** The keys of a layout's JSON as the 6.0's `SceneObjectLayout.toJson` wrote them (its source is unchanged in 6.1). */
        val LAYOUT_KEYS_6_0 = sortedSetOf("cars", "densityScheme", "staticObjects")
    }
}
