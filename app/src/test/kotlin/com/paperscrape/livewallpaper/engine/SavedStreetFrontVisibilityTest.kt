package com.paperscrape.livewallpaper.engine

import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The streets users saved, measured as [StorefrontFrontVisibilityTest] measures the built-in streets (its KDoc says how): a
 * class of its own so that the two halves run in two of the test processes GitHub runs side by side.
 */
class SavedStreetFrontVisibilityTest : StorefrontFrontVisibilityBase() {
    /**
     * **The streets users saved**: a saved version of a built-in theme, or a theme of the user's own
     * copied from one, keeps the street as it stood when it was saved -- its places where that release
     * planned them, each for the one building a place held in that release. Here the twelve built-in streets as the
     * 5.12 and the 5.13B laid them out, every candidate standing (the most a saved street can hold), written by
     * each release's own serialiser from its own tree (`themes/streets-saved-by-v5.12.json`, `-v5.13B.json`),
     * and read by today's loader, which moves a place where a building is crossed or covered past the rule
     * ([SceneObjectCatalog.placesClearedOnSavedStreet], decision 60): all seven in each of their places, with the trees
     * and with the palms, against both rules, and nothing but those places moved. As stored, some fronts were outside
     * the rules -- the 5.12's near place on Autumn, Christmas and New Year, and Desert's school with its palms switched
     * off (which the 5.13B saved too). Printed: what moved, and by how much.
     */
    @Test
    fun `on the streets users saved from v5_12 and v5_13B, the places are moved where a building would be crossed`() {
        val report = StringBuilder()
        var fronts = 0
        var moved = 0
        val failures = ArrayList<String>()
        for (version in listOf("v5.12", "v5.13B")) {
            val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("themes/streets-saved-by-$version.json")) { version }
            val saved = org.json.JSONObject(stream.bufferedReader().readText())
            for (themeId in themes) {
                val stored = saved.getJSONObject(themeId).getJSONArray("staticObjects")
                val layout = sceneObjectLayoutFromJson(saved.getJSONObject(themeId))
                val masks = SceneObjectCatalog.houseShapeMasks(layout.staticObjects)
                assertEquals(stored.length(), layout.staticObjects.size)
                for ((k, o) in layout.staticObjects.withIndex()) {
                    val was = staticSceneObjectFromJson(stored.getJSONObject(k))
                    if (was == o) continue
                    assertTrue("$version $themeId #$k: only a place moves", StorefrontStreet.isPlace(was))
                    assertEquals("$version $themeId #$k: only its position", was.copy(tileFractionX = o.tileFractionX), o)
                    moved++
                    val d = (o.tileFractionX - was.tileFractionX).mod(1f).let { if (it > 0.5f) it - 1f else it }
                    report.append("SAVED_MOVED $version %-10s %s place %.3f -> %.3f (%+.3f of the tile, %+.0f px of the BV6600)\n".format(
                        themeId, SceneObjectRenderer.variantFor(o), was.tileFractionX, o.tileFractionX, d, d * 1440f,
                    ))
                }
                for (species in listOf("trees", "palms")) {
                    val objects = layout.staticObjects.map {
                        when {
                            species == "trees" -> it
                            layout.hasPalmSlots() && it.type == SceneObjectType.PALM_TREE -> it.copy(type = SceneObjectType.TREE)
                            !layout.hasPalmSlots() && it.type == SceneObjectType.TREE -> it.copy(type = SceneObjectType.PALM_TREE)
                            else -> it
                        }
                    }
                    val places = objects.filter { StorefrontStreet.isPlace(it) }
                    assertEquals("$version $themeId: three places", 3, places.size)
                    for (place in places) for (storefront in Storefront.ALL) {
                        fronts++
                        val name = "$version $themeId/$species/${SceneObjectRenderer.variantFor(place)}@%.3f/$storefront".format(place.tileFractionX)
                        val coverage = maxOf(coverage(objects, place, storefront, false, masks), coverage(objects, place, storefront, true, masks))
                        val f = front(place, storefront, onInk = false)
                        val cx = (f[0] + f[2]) / 2f
                        val crossed = objects.filter { it.depthFraction > place.depthFraction }
                            .mapNotNull { member(it)?.let { m -> wrap(m, cx) } }
                            .any { b -> b[2] > f[0] && b[0] < f[2] && b[3] > f[1] && b[1] < f[3] }
                        if (coverage > 0.40f || crossed) failures += "$name ${"%.1f".format(coverage * 100)}%${if (crossed) " crossed" else ""}"
                    }
                }
            }
        }
        println(report)
        println("SAVED_FRONTS $fronts fronts of the saved streets, ${failures.size} outside the rules; $moved places moved")
        assertTrue("saved streets: $failures", failures.isEmpty())
        assertTrue("the loader moved nothing: this test saw nothing to repair", moved > 0)
    }

    /**
     * **A place moved on a saved street keeps its buildings' colours and people, and is saved back where the
     * theme stored it**: the move is made on the promise that the rest of the theme
     * stays as it is, colours included. The seven buildings take their identity -- the object their colour coin,
     * figure and people are read from -- from the places as stored ([SceneObjectLayout.placesAsSaved],
     * [StorefrontStreet.identities]), so on the streets above they are the identities of the street as it was
     * stored; a save writes the street as it was stored, so the next load moves the same place the same way;
     * and a copy the gallery saves of that theme ([com.paperscrape.livewallpaper.ui.snapshotEntry]) carries the
     * same, through the saved version of a built-in theme the renderer draws.
     */
    @Test
    fun `a place moved on a saved street keeps its buildings' identity and is saved where it was stored`() {
        var moved = 0
        try {
            for (version in listOf("v5.12", "v5.13B")) {
                val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("themes/streets-saved-by-$version.json")) { version }
                val saved = org.json.JSONObject(stream.bufferedReader().readText())
                for (themeId in themes) {
                    val stored = saved.getJSONObject(themeId).getJSONArray("staticObjects")
                    val asStored = (0 until stored.length()).map { staticSceneObjectFromJson(stored.getJSONObject(it)) }
                    val layout = sceneObjectLayoutFromJson(saved.getJSONObject(themeId))
                    val identities = StorefrontStreet.identities(StorefrontStreet.places(SceneObjectLayout(asStored, layout.cars)))!!
                    assertTrue("$version $themeId: the identities", identities.contentEquals(StorefrontStreet.identities(layout)))
                    val written = layout.toJson().getJSONArray("staticObjects")
                    assertEquals(asStored, (0 until written.length()).map { staticSceneObjectFromJson(written.getJSONObject(it)) })
                    assertEquals("$version $themeId: loads again as it loaded", layout, sceneObjectLayoutFromJson(layout.toJson()))
                    if (layout.placesAsSaved.isEmpty()) continue
                    moved++
                    // The gallery's copy of the saved version of the theme, as the renderer then reads it.
                    val theme = ThemeCatalog.byId(themeId)
                    CustomThemeRegistry.update(CustomThemeData(overrides = mapOf(themeId to CustomThemeEntry(themeId, theme.displayName, theme, layout, defaultCustomizationFor(themeId)))))
                    val copy = com.paperscrape.livewallpaper.ui.snapshotEntry(
                        targetId = "custom_copy", targetName = "Copy", sourceThemeId = themeId,
                        pendingCustomization = defaultCustomizationFor(themeId), pendingCustomizationThemeId = themeId,
                    )
                    assertTrue("$version $themeId: the gallery's copy", identities.contentEquals(StorefrontStreet.identities(copy.layout)))
                    val copied = copy.layout.toJson().getJSONArray("staticObjects")
                    val places = (0 until copied.length()).map { staticSceneObjectFromJson(copied.getJSONObject(it)) }.filter { StorefrontStreet.isPlace(it) }
                    assertEquals("$version $themeId: the copy saves the places as stored", asStored.filter { StorefrontStreet.isPlace(it) }, places)
                }
            }
        } finally {
            CustomThemeRegistry.update(CustomThemeData())
        }
        assertTrue("no saved street had a place moved: this test saw nothing", moved > 0)
    }

    /**
     * **A built-in theme saved keeps its seven buildings' identities**: saved as a copy from the gallery
     * ([com.paperscrape.livewallpaper.ui.snapshotEntry]), written and read back, its street is the built-in
     * street, places included ([StorefrontStreet.builtInStreetOf]), and its seven buildings keep the identities --
     * colours and people -- the built-in theme gives them, read as the renderer reads a saved theme (no theme
     * id): saving a theme changes nothing it shows. No other street is taken for a built-in one: the streets
     * the 5.12 and the 5.13B saved are none.
     */
    @Test
    fun `a built-in theme saved keeps its seven buildings' identities`() {
        try {
            CustomThemeRegistry.update(CustomThemeData())
            for (themeId in themes) {
                val builtIn = StorefrontStreet.identities(SceneObjectCatalog.layoutFor(themeId, ThemeCatalog.byId(themeId).accentColor), themeId)!!
                val copy = com.paperscrape.livewallpaper.ui.snapshotEntry(
                    targetId = "custom_copy", targetName = "Copy", sourceThemeId = themeId,
                    pendingCustomization = defaultCustomizationFor(themeId), pendingCustomizationThemeId = themeId,
                )
                val loaded = sceneObjectLayoutFromJson(copy.layout.toJson())
                assertEquals(themeId, StorefrontStreet.builtInStreetOf(StorefrontStreet.places(loaded)))
                assertTrue("$themeId: the saved copy's identities", builtIn.contentEquals(StorefrontStreet.identities(loaded)))
            }
            for (version in listOf("v5.12", "v5.13B")) {
                val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("themes/streets-saved-by-$version.json")) { version }
                val saved = org.json.JSONObject(stream.bufferedReader().readText())
                for (themeId in themes) {
                    val places = StorefrontStreet.places(sceneObjectLayoutFromJson(saved.getJSONObject(themeId)))
                    assertEquals("$version $themeId taken for a built-in street", null, StorefrontStreet.builtInStreetOf(places))
                }
            }
        } finally {
            CustomThemeRegistry.update(CustomThemeData())
        }
    }

    /**
     * **A built-in theme saved with the streets' plan that kept room for the street's parasols keeps its
     * buildings' identities** (decision 137). Its street 0's places, and the trees and
     * parasols that plan moved, stand where it put them -- `themes/street-places-saved-by-v5.23.txt`, the 5.23's table,
     * which its gallery's saves hold to the bit --
     * and the street is still read as the built-in's ([StorefrontStreet.builtInStreetOf]), its seven buildings keeping the
     * identities -- colours and people -- the built-in theme gives them (the hospital, which no such save showed, takes
     * its home's place's). No row of those is today's street 0 of another theme.
     */
    @Test
    fun `a built-in theme saved before the parasols left the plan keeps its buildings' identities`() {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("themes/street-places-saved-by-v5.23.txt"))
        // The 5.23's street 0, a theme a line: its places and the trees it moved.
        val plans = parsePlans(stream.bufferedReader().readLines().filter { it.isNotBlank() && !it.startsWith("#") }.joinToString("\n"))
            .mapValues { requireNotNull(it.value) }
        val rows = plans.mapValues { it.value.placeX }
        assertEquals("a row for every built-in street", themes.toSet(), rows.keys)
        try {
            CustomThemeRegistry.update(CustomThemeData())
            for (themeId in themes) {
                val old = rows.getValue(themeId)
                val builtIn = StorefrontStreet.identities(SceneObjectCatalog.layoutFor(themeId, ThemeCatalog.byId(themeId).accentColor), themeId)!!
                val copy = com.paperscrape.livewallpaper.ui.snapshotEntry(
                    targetId = "custom_copy", targetName = "Copy", sourceThemeId = themeId,
                    pendingCustomization = defaultCustomizationFor(themeId), pendingCustomizationThemeId = themeId,
                )
                // The copy as the earlier plan saved it: each place, tree and parasol where that plan stood it (a candidate
                // is told by its kind and depth; the plan moves an x only).
                val earlier = SceneObjectCatalog.streetLaidOutBy(themeId, plans.getValue(themeId))!!
                assertEquals("$themeId: places", old.size, earlier.count { StorefrontStreet.isPlace(it) })
                val moved = copy.layout.staticObjects.map { o ->
                    earlier.firstOrNull { it.type == o.type && kotlin.math.abs(it.depthFraction - o.depthFraction) < 1e-6f }
                        ?.let { o.copy(tileFractionX = it.tileFractionX) } ?: o
                }
                assertEquals(
                    "$themeId: the places where the earlier plan stood them", old.toList().sorted(),
                    moved.filter { StorefrontStreet.isPlace(it) }.map { it.tileFractionX }.sorted(),
                )
                val saved = copy.layout.copy(staticObjects = moved, placesAsSaved = emptyMap())
                val loaded = sceneObjectLayoutFromJson(saved.toJson())
                assertEquals("$themeId: the earlier street 0 recognised", themeId, StorefrontStreet.builtInStreetOf(StorefrontStreet.places(loaded)))
                val got = StorefrontStreet.identities(loaded)!!
                for (b in Storefront.ALL) {
                    if (b == Storefront.HOSPITAL) continue
                    assertEquals("$themeId: the $b's identity", builtIn[b.ordinal], got[b.ordinal])
                }
            }
        } finally {
            CustomThemeRegistry.update(CustomThemeData())
        }
        for ((id, old) in rows) {
            val sorted = old.copyOf().also { it.sort() }
            for ((other, now) in ShopPlanTable.SHOP_X) {
                if (other == id) continue
                assertFalse("$id's earlier street 0 is $other's today", now.copyOf().also { it.sort() }.contentEquals(sorted))
            }
        }
    }
}
