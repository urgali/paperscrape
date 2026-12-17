package com.paperscrape.livewallpaper.engine

import com.paperscrape.livewallpaper.ui.snapshotEntry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test

/**
 * A theme saved from a built-in follows its built-in's thirty streets (decision 60): on day 0 the street as it was
 * saved, on any other day the built-in's street of that day, its cars kept as saved. A saved theme of no built-in does
 * not follow.
 */
class SavedStreetFollowsTest {

    @Before
    fun clearRegistry() = CustomThemeRegistry.update(CustomThemeData.EMPTY)

    @After
    fun clearRegistryAfter() = CustomThemeRegistry.update(CustomThemeData.EMPTY)

    private fun placesOf(layout: SceneObjectLayout) =
        layout.staticObjects.filter { StorefrontStreet.isPlace(it) }.map { it.tileFractionX }.sorted()

    private fun streetOf(layout: SceneObjectLayout) =
        layout.staticObjects.filter { it.type != SceneObjectType.SCARECROW }.map { Triple(it.type, it.tileFractionX, it.depthFraction) }.toSet()

    @Test
    fun `a saved autumn is its street on day 0 and autumn's street of the day on every other`() {
        val entry = snapshotEntry("custom:followed", "Autumn saved", "autumn", defaultCustomizationFor("autumn"), "autumn")
        CustomThemeRegistry.update(CustomThemeData(customThemes = listOf(entry)))
        val accent = ThemeCatalog.byId("autumn").accentColor
        val saved0 = SceneObjectCatalog.layoutFor("custom:followed", accent, 0)
        assertEquals("day 0: the places as saved", placesOf(entry.layout), placesOf(saved0))
        for (day in listOf(1, 7, 29, 31)) {
            val followed = SceneObjectCatalog.layoutFor("custom:followed", accent, day)
            val builtIn = SceneObjectCatalog.layoutFor("autumn", accent, day)
            assertEquals("day $day: autumn's street of the day", streetOf(builtIn), streetOf(followed))
            assertNotEquals("day $day: not the saved street", placesOf(saved0), placesOf(followed))
            assertEquals("day $day: the cars as saved", entry.layout.cars, followed.cars)
        }
        assertEquals("day 30 is day 0's street", placesOf(saved0), placesOf(SceneObjectCatalog.layoutFor("custom:followed", accent, 30)))
    }

    @Test
    fun `an override of a built-in's own id follows too`() {
        val entry = snapshotEntry("spring", "Spring", "spring", defaultCustomizationFor("spring"), "spring")
        CustomThemeRegistry.update(CustomThemeData(overrides = mapOf("spring" to entry)))
        val accent = ThemeCatalog.byId("spring").accentColor
        assertEquals(placesOf(entry.layout), placesOf(SceneObjectCatalog.layoutFor("spring", accent, 0)))
        CustomThemeRegistry.update(CustomThemeData.EMPTY)
        val builtIn = SceneObjectCatalog.layoutFor("spring", accent, 3)
        CustomThemeRegistry.update(CustomThemeData(overrides = mapOf("spring" to entry)))
        assertEquals(streetOf(builtIn), streetOf(SceneObjectCatalog.layoutFor("spring", accent, 3)))
    }
}
