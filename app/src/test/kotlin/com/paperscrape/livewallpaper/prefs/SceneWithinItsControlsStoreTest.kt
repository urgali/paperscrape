package com.paperscrape.livewallpaper.prefs

import com.paperscrape.livewallpaper.engine.TestFiles
import android.content.Context
import android.content.ContextWrapper
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.paperscrape.livewallpaper.engine.CustomThemeData
import com.paperscrape.livewallpaper.engine.CustomThemeRegistry
import com.paperscrape.livewallpaper.engine.SceneCustomization
import com.paperscrape.livewallpaper.engine.customThemeDataFromJsonString
import com.paperscrape.livewallpaper.engine.defaultCustomizationFor
import com.paperscrape.livewallpaper.engine.toJson
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * **The live edit in the preferences is read within the limits of its controls** (extends decision 162), by the app's own
 * reader over a scratch file, with the keys as the setters write them: a value outside its control as the control writes
 * it, a value that is not finite (which only a store can hold) as the theme starts it, a value inside bit for bit. The
 * keeping comes first, before the reads that judge the scene by its amounts, so a value that is no number reads as if the
 * store held the theme's own. The archived edits of the other themes, kept as text in the same store, are read the same
 * way, so is a theme of the saved themes' store, read once (what a backup takes) and as the wallpaper follows it, and a
 * backup taken of the store holds what was read.
 */
class SceneWithinItsControlsStoreTest {

    private lateinit var dir: File
    private lateinit var scope: CoroutineScope
    private lateinit var store: DataStore<Preferences>
    private lateinit var prefs: WallpaperPrefs

    @Before
    fun open() {
        CustomThemeRegistry.update(CustomThemeData.EMPTY)
        dir = kotlin.io.path.createTempDirectory("scene-within-its-controls").toFile()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        store = PreferenceDataStoreFactory.create(scope = scope) { File(dir, "prefs.preferences_pb") }
        prefs = WallpaperPrefs(store)
    }

    @After
    fun close() {
        scope.cancel()
        dir.deleteRecursively()
        CustomThemeRegistry.update(CustomThemeData.EMPTY)
    }

    private val pending = stringPreferencesKey("pending_customization_theme_id")
    private fun f(name: String) = floatPreferencesKey(name)
    private fun i(name: String) = intPreferencesKey(name)
    private fun b(name: String) = booleanPreferencesKey(name)

    private fun assertSameBits(message: String, expected: Float, actual: Float) =
        assertEquals("$message: expected $expected, read $actual", expected.toRawBits(), actual.toRawBits())

    /** The live edit of [themeId] after [edit], by both of the store's readers, which must agree. */
    private fun read(themeId: String, edit: (MutablePreferences) -> Unit): SceneCustomization = runBlocking {
        store.edit { it.clear(); it[pending] = themeId; edit(it) }
        val flow = prefs.settingsFlow.first().pendingCustomization
        val once = checkNotNull(prefs.readSettings()).pendingCustomization
        assertEquals("settingsFlow and readSettings", flow, once)
        flow
    }

    @Test
    fun `every amount of the live edit outside 0 to 1 reads as its slider writes it`() {
        val keys = listOf(
            "obj_HOUSES_density", "obj_BUILDINGS_density", "obj_SHOPS_density", "obj_PUBLICS_density", "obj_CARS_density",
            "obj_PARASOLS_density", "obj_PEOPLE_density", "obj_TREES_density", "obj_SNOWMEN_density", "obj_GIFTS_density",
            "obj_PENGUINS_density", "obj_BUNNIES_density", "obj_EASTER_EGGS_density", "obj_PUMPKINS_density",
            "obj_SCARECROWS_density", "people_night_density", "cars_night_density", "hills_variation", "snow_piles", "leaf_piles",
            "lake_height", "lake_sailboats_density", "lake_dolphins_density", "stars_amount", "clouds_density", "birds_density",
            "precipitation_intensity", "rainbow_opacity", "distant_houses_density", "birds_weight_0", "birds_weight_3",
        )
        val wrong = ArrayList<String>()
        for (key in keys) for ((stored, expected) in listOf(1.5f to 1f, Float.MAX_VALUE to 1f, -0.5f to 0f, -0f to -0f, 0.37f to 0.37f, 1f to 1f)) {
            val c = read("autumn") {
                // As a store the 6.0 wrote: the shops' and the public buildings' keys of their own.
                it[b("scratch_knows_shops")] = true
                it[b("scratch_knows_publics")] = true
                it[f(key)] = stored
            }
            val back = WrittenAmounts.of(c)[key] ?: error("no reading for $key")
            if (back.toRawBits() != expected.toRawBits()) wrong += "$key $stored read $back, not $expected"
        }
        assertEquals(wrong.joinToString("\n"), emptyList<String>(), wrong)
    }

    @Test
    fun `an amount that is not finite reads as the theme starts it`() {
        val christmas = defaultCustomizationFor("christmas")
        for (stored in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            val c = read("christmas") {
                it[f("obj_SNOWMEN_density")] = stored
                it[f("lake_height")] = stored
                it[f("birds_weight_2")] = stored
                it[f("sky_sun_cloud_height")] = stored
                it[f("shop_open_hour")] = stored
            }
            assertSameBits("snowmen $stored", christmas.snowmen.density, c.snowmen.density)
            assertSameBits("lake $stored", christmas.lake.height, c.lake.height)
            assertSameBits("bird weight $stored", christmas.birds.colors[2].weight, c.birds.colors[2].weight)
            assertSameBits("sun/cloud $stored", christmas.sky.sunCloudHeight, c.sky.sunCloudHeight)
            assertSameBits("shops open $stored", christmas.shopOpenHour, c.shopOpenHour)
        }
    }

    @Test
    fun `a value that is no number is kept before the scene is judged by its amounts`() {
        // The Christmas side is only the trees' lights, so whether it is on is the trees' amount: kept first, the trees stand
        // and the two sides on together are judged; judged first, a tree amount that is no number stands for no tree.
        val christmas = defaultCustomizationFor("christmas")
        val sides: (MutablePreferences) -> Unit = {
            it[b("christmas_decorations_enabled")] = false
            it[b("christmas_tree_lights_enabled")] = true
            it[b("christmas_firs_enabled")] = false
            it[b("halloween_decorations_enabled")] = true
        }
        val noNumber = read("christmas") { sides(it); it[f("obj_TREES_density")] = Float.NaN }
        val theThemes = read("christmas") { sides(it); it[f("obj_TREES_density")] = christmas.trees.density }
        assertTrue("the theme's trees stand", christmas.trees.visible && christmas.trees.density > 0f)
        assertFalse("both sides read on together", noNumber.christmasTreeLightsEnabled && noNumber.halloweenDecorationsEnabled)
        assertEquals(theThemes, noNumber)
    }

    @Test
    fun `the opening hours read on the clock at the quarter hour, an older store's one setting too`() {
        val c = read("city") {
            it[f("shop_open_hour")] = 30f
            it[f("shop_close_hour")] = 23.9f
            it[f("tower_open_hour")] = -1f
            it[f("tower_close_hour")] = 8.3f
            it[f("public_open_hour")] = -0f
            it[f("public_close_hour")] = 24f
        }
        assertSameBits("shops open", 6f, c.shopOpenHour)
        assertSameBits("shops close", 24f, c.shopCloseHour)
        assertSameBits("towers open", 23f, c.towerOpenHour)
        assertSameBits("towers close", 8.25f, c.towerCloseHour)
        assertSameBits("publics open, -0 as written", -0f, c.publicOpenHour)
        assertSameBits("publics close", 24f, c.publicCloseHour)

        val older = read("city") { it[f("business_open_hour")] = 30f; it[f("business_close_hour")] = 17.1f }
        assertSameBits("shops from the one setting", 6f, older.shopOpenHour)
        assertSameBits("towers from the one setting", 6f, older.towerOpenHour)
        assertSameBits("publics from the shops'", 6f, older.publicOpenHour)
        assertSameBits("shops close from the one setting", 17f, older.shopCloseHour)
    }

    @Test
    fun `the colours with a picker read opaque, the people's and the scarecrows' as written`() {
        val c = read("autumn") {
            it[i("obj_HOUSES_color_day_1")] = 0x00123456
            it[i("lake_color_night")] = 0x00654321
            it[i("sun_color")] = 0
            it[i("birds_color_1")] = 0x7F010203
            it[i("hills_color_day")] = 0x00ABCDEF
            it[i("obj_PEOPLE_color_day_1")] = 0
            it[i("obj_SCARECROWS_color_night_2")] = 0x00111111
        }
        assertEquals(0xFF123456.toInt(), c.houses.colorDay1)
        assertEquals(0xFF654321.toInt(), c.lake.colorNight)
        assertEquals(0xFF000000.toInt(), c.sun.color)
        assertEquals(0xFF010203.toInt(), c.birds.colors[1].color)
        assertEquals(0xFFABCDEF.toInt(), c.hillsColorDay)
        assertEquals(0, c.people.colorDay1)
        assertEquals(0x00111111, c.scarecrows.colorNight2)
    }

    @Test
    fun `Fall Colors reads off under Winter Colors, Sun-Cloud Height within its range, the stars within 0 to 1`() {
        val c = read("autumn") {
            it[b("fall_colors_enabled")] = true
            it[b("winter_colors_enabled")] = true
            it[f("sky_sun_cloud_height")] = 0.9f
            it[f("stars_amount")] = 2f
        }
        assertFalse(c.fallColorsEnabled)
        assertTrue(c.winterColorsEnabled)
        assertSameBits("sun/cloud", 0.6f, c.sky.sunCloudHeight)
        assertSameBits("stars", 1f, c.stars.density)
        val fallAlone = read("autumn") { it[b("fall_colors_enabled")] = true; it[b("winter_colors_enabled")] = false }
        assertTrue(fallAlone.fallColorsEnabled)
    }

    @Test
    fun `the setter writes what it is given, and the read keeps it within the slider`() = runBlocking {
        store.edit { it.clear() }
        prefs.setLakeHeight(1.5f, "autumn")
        assertSameBits("written", 1.5f, checkNotNull(store.data.first()[f("lake_height")]))
        assertSameBits("read", 1f, prefs.settingsFlow.first().pendingCustomization.lake.height)
        prefs.setLakeHeight(0.37f, "autumn")
        assertSameBits("read inside", 0.37f, prefs.settingsFlow.first().pendingCustomization.lake.height)
    }

    @Test
    fun `the archived edit of another theme, kept as text, reads within its controls`() = runBlocking {
        val archived = defaultCustomizationFor("winter").toJson().apply {
            getJSONObject("lake").put("dolphinsDensity", 4.0)
            put("shopOpenHour", 30.0)
            put("hillsColorDay", 0x00123456)
        }
        store.edit { it.clear(); it[stringPreferencesKey("theme_customization_winter")] = archived.toString() }
        val c = prefs.settingsFlow.first().themeCustomizations.getValue("winter")
        assertSameBits("dolphins", 1f, c.lake.dolphinsDensity)
        assertSameBits("shops open", 6f, c.shopOpenHour)
        assertEquals(0xFF123456.toInt(), c.hillsColorDay)
    }

    private class FilesDirContext(private val dir: File) : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = dir
    }

    private fun resource(path: String): String =
        checkNotNull(javaClass.classLoader!!.getResource(path)) { path }.readText()

    @Test
    fun `a theme the saved themes' store holds outside its controls reads within them, read once and followed`() = runBlocking {
        // The saved themes' store is one per process, bound to the first Context that reads it: the theme goes in through
        // the app's own setter, which writes what it is given, is read both ways, and is taken out again, so the store is
        // left with no theme, as every other test finds it.
        val themes = CustomThemeStore(
            FilesDirContext(TestFiles.temporaryFolder("paperscrape-saved-themes-within")),
        )
        val saved = customThemeDataFromJsonString(resource("update/store-saved-by-v6.0.json")).overrides.getValue("halloween")
        val start = saved.customization
        val outside = saved.copy(
            customization = start.copy(lake = start.lake.copy(dolphinsDensity = 4f), shopOpenHour = 30f, hillsColorDay = 0x00123456),
        )
        try {
            themes.setOverride("halloween", outside)
            val once = checkNotNull(themes.readOnce()).overrides.getValue("halloween").customization
            val followed = themes.dataFlow.first().overrides.getValue("halloween").customization
            for ((how, c) in listOf("read once" to once, "followed" to followed)) {
                assertSameBits("$how: dolphins", 1f, c.lake.dolphinsDensity)
                assertSameBits("$how: shops open", 6f, c.shopOpenHour)
                assertEquals("$how: hills", 0xFF123456.toInt(), c.hillsColorDay)
            }
        } finally {
            themes.clearOverride("halloween")
        }
        assertEquals("the store is left with no theme", CustomThemeData(), themes.readOnce())
    }

    @Test
    fun `a backup taken of the store holds what was read`() = runBlocking {
        store.edit {
            it.clear()
            it[pending] = "autumn"
            it[f("lake_dolphins_density")] = 9f
            it[f("shop_open_hour")] = 30f
            it[f("scroll_speed")] = 4f
        }
        val themesContext = FilesDirContext(TestFiles.temporaryFolder("paperscrape-no-saved-themes"))
        val snapshot = BackupRepository(prefs, CustomThemeStore(themesContext), "6.1", now = { 0L }).snapshot()
        assertNotNull(snapshot)
        val edit = snapshot!!.themeCustomizations.getValue("autumn")
        assertSameBits("dolphins", 1f, edit.lake.dolphinsDensity)
        assertSameBits("shops open", 6f, edit.shopOpenHour)
        assertSameBits("scroll speed", 1f, snapshot.settings.scrollSpeed)
    }
}

/** Each amount of a customization, by the store key that holds it. */
internal object WrittenAmounts {
    fun of(c: SceneCustomization): Map<String, Float> = mapOf(
        "obj_HOUSES_density" to c.houses.density, "obj_BUILDINGS_density" to c.buildings.density,
        "obj_SHOPS_density" to c.shops.density, "obj_PUBLICS_density" to c.publics.density, "obj_CARS_density" to c.cars.density,
        "obj_PARASOLS_density" to c.parasols.density, "obj_PEOPLE_density" to c.people.density,
        "obj_TREES_density" to c.trees.density, "obj_SNOWMEN_density" to c.snowmen.density, "obj_GIFTS_density" to c.gifts.density,
        "obj_PENGUINS_density" to c.penguins.density, "obj_BUNNIES_density" to c.bunnies.density,
        "obj_EASTER_EGGS_density" to c.easterEggs.density, "obj_PUMPKINS_density" to c.pumpkins.density,
        "obj_SCARECROWS_density" to c.scarecrows.density, "people_night_density" to c.peopleNightDensity,
        "cars_night_density" to c.carsNightDensity, "hills_variation" to c.hillsVariation, "snow_piles" to c.snowPiles,
        "leaf_piles" to c.leafPiles, "lake_height" to c.lake.height, "lake_sailboats_density" to c.lake.sailboatsDensity,
        "lake_dolphins_density" to c.lake.dolphinsDensity, "stars_amount" to c.stars.density, "clouds_density" to c.clouds.density,
        "birds_density" to c.birds.density, "precipitation_intensity" to c.precipitation.intensity,
        "rainbow_opacity" to c.rainbow.opacity, "distant_houses_density" to c.distantHouses.density,
        "birds_weight_0" to c.birds.colors[0].weight, "birds_weight_3" to c.birds.colors[3].weight,
    )
}
