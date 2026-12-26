package com.paperscrape.livewallpaper.prefs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.paperscrape.livewallpaper.engine.CustomThemeData
import com.paperscrape.livewallpaper.engine.CustomThemeRegistry
import com.paperscrape.livewallpaper.engine.SceneCustomization
import com.paperscrape.livewallpaper.engine.customThemeDataFromJsonString
import com.paperscrape.livewallpaper.engine.sceneObjectLayoutFromJson
import com.paperscrape.livewallpaper.engine.toJson
import com.paperscrape.livewallpaper.engine.toJsonString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.math.BigInteger

/**
 * **Every value a release of the app wrote reads back as it was written, bit for bit** (extends decision 162): the files of
 * `resources/` as the releases left them -- the backups, the saved-theme stores, the shared themes, the saved streets and the
 * preference store of the 6.0 -- read by the app's own readers and written again by its own writers.
 *
 * Each file is walked beside its rewritten copy: every leaf at the same path in both is compared, a number that is an integer
 * on both sides exactly, any other number as the bits of its 32-bit `Float`, a switch and a text exactly; lists by index, and
 * of the same length. A leaf on one side only is not a value read back and is not compared, nor are the leaves a reader takes in another
 * meaning by design ([skipped]). A backup's fixed hour is compared with the nearest whole hour of what was written, taken
 * round the clock (24 is 0), which is how it reads (decision 162): the 6.0's backup holds 7.5, which the probe gave the 6.0's
 * setter and no slider writes. The colours the files hold are counted too: those that are not opaque are the people's and
 * the scarecrows', which the app writes as 0 and nothing paints, and they read back as 0.
 */
class WrittenValuesReadToTheBitTest {

    @After
    fun clear() = CustomThemeRegistry.update(CustomThemeData.EMPTY)

    private fun resource(path: String): String =
        checkNotNull(javaClass.classLoader!!.getResource(path)) { path }.readText()

    private fun resourceFile(path: String): File =
        File(checkNotNull(javaClass.classLoader!!.getResource(path)) { path }.toURI())

    /** What a walk found: the leaves that differ, how many were compared (and of them texts), every colour of the files as written. */
    private class Walk {
        val differences = ArrayList<String>()
        var compared = 0
        var texts = 0
        val colours = ArrayList<Pair<String, Int>>()
    }

    /**
     * The leaves a reader takes in another meaning, by design, and that are not values read back: a document's version stamp,
     * written as this build's; the one opening-hours setting of before (`business*`), written as the shops'; the stars' linear
     * `density` of a file without `amount`, read as the stars it drew (`StarAmount.fromLegacy`) and written again in that
     * meaning from them; a vehicle's lane, a copy of the road's geometry recomputed at every load
     * (`SceneObjectCatalog.canonicaliseTraffic`).
     */
    private fun skipped(path: String, key: String, raw: JSONObject): Boolean = when {
        path.isEmpty() && (key == "schemaVersion" || key == "customThemeSchemaVersion") -> true
        key.startsWith("business") -> true
        path.endsWith(".stars") && key == "density" && !raw.has("amount") -> true
        key == "laneYFraction" && path.contains(".layout.cars[") -> true
        else -> false
    }

    /**
     * Whether a list may read back longer than written: a street of a store of schema 4 gets the school the step to 5 adds
     * (`addMissingSchool`), after the objects it was saved with, which are compared one by one.
     */
    private fun grows(path: String): Boolean = path.endsWith(".layout.staticObjects")

    private fun isInteger(n: Any): Boolean = n is Int || n is Long || n is Short || n is Byte || n is BigInteger ||
        (n is BigDecimal && n.scale() <= 0)

    private val colourKey = Regex("(?i)colou?r|^sky(Night|Dawn|Day|Dusk)$")

    private fun walk(path: String, key: String, raw: Any?, written: Any?, w: Walk) {
        when {
            raw is JSONObject && written is JSONObject -> for (k in raw.keys()) {
                if (!written.has(k) || skipped(path, k, raw)) continue
                walk("$path.$k", k, raw.get(k), written.get(k), w)
            }
            raw is JSONArray && written is JSONArray -> {
                val lengthKept = raw.length() == written.length() || (grows(path) && written.length() > raw.length())
                if (!lengthKept) w.differences += "$path: ${raw.length()} items written, ${written.length()} read back"
                for (i in 0 until minOf(raw.length(), written.length())) walk("$path[$i]", key, raw.get(i), written.get(i), w)
            }
            raw is Number && written is Number -> {
                w.compared++
                val expected: Number = if (path == ".settings.fixedHour") {
                    Math.floorMod(Math.round(raw.toFloat()), 24)
                } else {
                    raw
                }
                val same = if (isInteger(expected) && isInteger(written)) {
                    expected.toLong() == written.toLong()
                } else {
                    expected.toDouble().toFloat().toRawBits() == written.toDouble().toFloat().toRawBits()
                }
                if (!same) w.differences += "$path: $raw written, $written read back"
                if (isInteger(raw) && colourKey.containsMatchIn(key)) w.colours += path to raw.toInt()
            }
            raw is Boolean && written is Boolean -> {
                w.compared++
                if (raw != written) w.differences += "$path: $raw written, $written read back"
            }
            raw is String && written is String -> {
                w.compared++
                w.texts++
                if (raw != written) w.differences += "$path: \"$raw\" written, \"$written\" read back"
            }
            else -> Unit
        }
    }

    private fun walked(raw: String, written: String): Walk = Walk().also { walk("", "", JSONObject(raw), JSONObject(written), it) }

    private val backups = listOf("v5.13", "v5.14", "v5.15", "v5.16", "v6.0").map { "update/backup-written-by-$it.json" }
    private val stores = listOf("v5.13", "v5.14", "v5.15", "v5.16", "v6.0").map { "update/store-saved-by-$it.json" } +
        listOf("themes/christmas-saved-by-v5.16.json", "themes/christmas-saved-by-v5.17.json", "themes/store-saved-by-v5.5.json")
    private val shares = listOf("v5.13", "v5.14", "v5.15", "v5.16", "v6.0").map { "update/theme-shared-by-$it.json" }
    private val streets = listOf("themes/streets-saved-by-v5.12.json", "themes/streets-saved-by-v5.13B.json")

    /** Each file of `resources/`, its rewritten copy by the app's own reader and writer. */
    private fun everyFileRewritten(): List<Triple<String, String, String>> {
        val out = ArrayList<Triple<String, String, String>>()
        for (name in backups) {
            val raw = resource(name)
            val parsed = parseAppBackup(raw)
            assertTrue("$name: $parsed", parsed is BackupParseResult.Ok)
            out += Triple(name, raw, (parsed as BackupParseResult.Ok).backup.toJsonString())
        }
        for (name in stores) {
            val raw = resource(name)
            out += Triple(name, raw, customThemeDataFromJsonString(raw).toJsonString())
        }
        for (name in shares) {
            val raw = resource(name)
            val parsed = parseThemeShare(raw)
            assertTrue("$name: $parsed", parsed is ThemeParseResult.Ok)
            out += Triple(name, raw, (parsed as ThemeParseResult.Ok).share.toJsonString())
        }
        for (name in streets) {
            val raw = resource(name)
            val root = JSONObject(raw)
            val written = JSONObject()
            for (id in root.keys()) written.put(id, sceneObjectLayoutFromJson(root.getJSONObject(id)).toJson())
            out += Triple(name, raw, written.toString())
        }
        return out
    }

    @Test
    fun `every number, switch and text of the files a release wrote reads back with the same bits`() {
        CustomThemeRegistry.update(CustomThemeData.EMPTY)
        var compared = 0
        var texts = 0
        val differences = ArrayList<String>()
        for ((name, raw, written) in everyFileRewritten()) {
            val w = walked(raw, written)
            assertTrue("$name: nothing compared", w.compared > 0)
            compared += w.compared
            texts += w.texts
            differences += w.differences.map { "$name $it" }
        }
        assertEquals("leaves that read back otherwise than written:\n" + differences.joinToString("\n"), emptyList<String>(), differences)
        assertTrue("only $compared leaves compared", compared > 10_000)
        // Every text the files hold, as a count over the raw files gives it: names, ids, keys, the place's label, the provider.
        assertEquals("texts compared", 6_572, texts)
    }

    @Test
    fun `the colours the files hold that are not opaque are the people's and the scarecrows', and read back as written`() {
        CustomThemeRegistry.update(CustomThemeData.EMPTY)
        val colours = everyFileRewritten().flatMap { (name, raw, written) -> walked(raw, written).colours.map { (p, c) -> "$name $p" to c } }
        val notOpaque = colours.filter { (_, c) -> c ushr 24 != 0xFF }
        // The counts of the files as the releases left them, as a count over the raw files gives them: every whole number under
        // a colour's key (the themes' palettes, the customizations, the street's cars), and the people's and the scarecrows'.
        assertEquals("colours in the files", 4_924, colours.size)
        assertEquals("colours that are not opaque: the people's and the scarecrows', 0 in the files", 272, notOpaque.size)
        val elsewhere = notOpaque.filterNot { (p, _) -> p.contains(".people.") || p.contains(".scarecrows.") }
        assertEquals("colours that are not opaque outside the people and the scarecrows", emptyList<Pair<String, Int>>(), elsewhere)
    }

    /** The settings of the store as [read] them, by the store's key. */
    private fun flatNumbers(s: WallpaperSettings): Map<String, Number> {
        val c: SceneCustomization = s.pendingCustomization
        val out = HashMap<String, Number>()
        out["scroll_speed"] = s.scrollSpeed
        out["custom_location_lat"] = s.customLocationLatitude
        out["custom_location_lon"] = s.customLocationLongitude
        val categories = mapOf(
            ObjectCategory.HOUSES to c.houses, ObjectCategory.BUILDINGS to c.buildings, ObjectCategory.CARS to c.cars,
            ObjectCategory.PARASOLS to c.parasols, ObjectCategory.TREES to c.trees, ObjectCategory.SHOPS to c.shops,
            ObjectCategory.PUBLICS to c.publics, ObjectCategory.PEOPLE to c.people, ObjectCategory.SNOWMEN to c.snowmen,
            ObjectCategory.GIFTS to c.gifts, ObjectCategory.PENGUINS to c.penguins, ObjectCategory.BUNNIES to c.bunnies,
            ObjectCategory.EASTER_EGGS to c.easterEggs, ObjectCategory.PUMPKINS to c.pumpkins, ObjectCategory.SCARECROWS to c.scarecrows,
        )
        for ((category, config) in categories) {
            out["obj_${category.name}_density"] = config.density
            out["obj_${category.name}_color_day_1"] = config.colorDay1
            out["obj_${category.name}_color_night_1"] = config.colorNight1
            out["obj_${category.name}_color_day_2"] = config.colorDay2
            out["obj_${category.name}_color_night_2"] = config.colorNight2
        }
        out["people_night_density"] = c.peopleNightDensity
        out["cars_night_density"] = c.carsNightDensity
        out["shop_open_hour"] = c.shopOpenHour; out["shop_close_hour"] = c.shopCloseHour
        out["tower_open_hour"] = c.towerOpenHour; out["tower_close_hour"] = c.towerCloseHour
        out["public_open_hour"] = c.publicOpenHour; out["public_close_hour"] = c.publicCloseHour
        out["hills_variation"] = c.hillsVariation
        out["snow_piles"] = c.snowPiles
        out["leaf_piles"] = c.leafPiles
        out["hills_color_day"] = c.hillsColorDay; out["hills_color_night"] = c.hillsColorNight
        for ((front, layer) in listOf(true to c.mountainsFront, false to c.mountainsBack)) {
            val side = if (front) "front" else "back"
            out["mountain_${side}_density"] = layer.density
            out["mountain_${side}_color_day"] = layer.colorDay
            out["mountain_${side}_color_night"] = layer.colorNight
        }
        out["distant_houses_density"] = c.distantHouses.density
        out["distant_houses_color_day_1"] = c.distantHouses.colours.colorDay1
        out["distant_houses_color_night_1"] = c.distantHouses.colours.colorNight1
        out["distant_houses_color_day_2"] = c.distantHouses.colours.colorDay2
        out["distant_houses_color_night_2"] = c.distantHouses.colours.colorNight2
        out["lake_color_day"] = c.lake.colorDay; out["lake_color_night"] = c.lake.colorNight
        out["lake_height"] = c.lake.height
        out["lake_sailboats_density"] = c.lake.sailboatsDensity
        out["lake_dolphins_density"] = c.lake.dolphinsDensity
        out["stars_amount"] = c.stars.density
        out["sky_color_day_high"] = c.sky.colorDayHigh; out["sky_color_day_low"] = c.sky.colorDayLow
        out["sky_color_night_high"] = c.sky.colorNightHigh; out["sky_color_night_low"] = c.sky.colorNightLow
        out["sky_color_sunrise_low"] = c.sky.colorSunriseLow; out["sky_color_sunset_low"] = c.sky.colorSunsetLow
        out["sky_sun_cloud_height"] = c.sky.sunCloudHeight
        out["sun_color"] = c.sun.color
        out["moon_color"] = c.moon.color
        out["clouds_density"] = c.clouds.density
        out["clouds_color_day"] = c.clouds.colorDay; out["clouds_color_night"] = c.clouds.colorNight
        out["birds_density"] = c.birds.density
        c.birds.colors.forEachIndexed { i, b -> out["birds_color_$i"] = b.color; out["birds_weight_$i"] = b.weight }
        out["precipitation_intensity"] = c.precipitation.intensity
        out["precipitation_rain_color_day"] = c.precipitation.rainColorDay
        out["precipitation_rain_color_night"] = c.precipitation.rainColorNight
        out["precipitation_snow_color_day"] = c.precipitation.snowColorDay
        out["precipitation_snow_color_night"] = c.precipitation.snowColorNight
        out["rainbow_opacity"] = c.rainbow.opacity
        return out
    }

    private fun flatSwitches(s: WallpaperSettings): Map<String, Boolean> = mapOf(
        "use_location" to s.useLocationForSunTimes,
        "use_custom_location" to s.useCustomLocation,
        "fall_colors_enabled" to s.pendingCustomization.fallColorsEnabled,
        "winter_colors_enabled" to s.pendingCustomization.winterColorsEnabled,
    )

    /** The keys of the store [raw] holds that [read] gives back otherwise, each compared as [flatNumbers] and [flatSwitches] map them. */
    private fun storeDifferences(raw: Preferences, read: WallpaperSettings, compared: MutableSet<String>): List<String> {
        val out = ArrayList<String>()
        val numbers = flatNumbers(read)
        val switches = flatSwitches(read)
        for ((key, value) in raw.asMap()) {
            val name = key.name
            when {
                value is Float && name in numbers -> {
                    compared += name
                    val back = numbers.getValue(name)
                    if (back !is Float || back.toRawBits() != value.toRawBits()) out += "$name: $value stored, $back read"
                }
                value is Int && name in numbers -> {
                    compared += name
                    if (numbers.getValue(name) != value) out += "$name: $value stored, ${numbers.getValue(name)} read"
                }
                value is Boolean && name in switches -> {
                    compared += name
                    if (switches.getValue(name) != value) out += "$name: $value stored, ${switches.getValue(name)} read"
                }
                value is String && name.startsWith(THEME_CUSTOMIZATION_KEY_PREFIX) -> {
                    val id = name.removePrefix(THEME_CUSTOMIZATION_KEY_PREFIX)
                    compared += name
                    val back = read.themeCustomizations[id]
                    if (back == null) {
                        out += "$name: not read"
                    } else {
                        out += walked(value, back.toJson().toString()).differences.map { "$name $it" }
                    }
                }
            }
        }
        return out
    }

    @Test
    fun `the preference store the 6_0 wrote reads every value of a control with the same bits`() = runBlocking {
        val dir = kotlin.io.path.createTempDirectory("written-to-the-bit").toFile()
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            CustomThemeRegistry.update(CustomThemeData.EMPTY)
            resourceFile("update/preferences-saved-by-v6.0.preferences_pb").copyTo(File(dir, "paperscrape_prefs.preferences_pb"))
            val store = PreferenceDataStoreFactory.create(scope = scope) { File(dir, "paperscrape_prefs.preferences_pb") }
            val raw = store.data.first()
            val prefs = WallpaperPrefs(store)
            for ((how, read) in listOf("settingsFlow" to prefs.settingsFlow.first(), "readSettings" to checkNotNull(prefs.readSettings()))) {
                val compared = HashSet<String>()
                assertEquals(how, emptyList<String>(), storeDifferences(raw, read, compared))
                assertEquals(
                    how,
                    setOf(
                        "scroll_speed", "custom_location_lat", "custom_location_lon", "use_location", "use_custom_location",
                        "obj_BUILDINGS_density", "obj_TREES_density", "hills_variation", "distant_houses_density",
                        "theme_customization_halloween",
                    ),
                    compared,
                )
            }
            // The store holds them as the 6.0's setters wrote them.
            assertEquals(0.3f, raw[floatPreferencesKey("scroll_speed")])
            assertEquals(true, raw[booleanPreferencesKey("use_custom_location")])
            assertTrue(raw[stringPreferencesKey("theme_customization_halloween")]!!.isNotEmpty())
            assertEquals(null, raw[intPreferencesKey("obj_PEOPLE_color_day_1")])
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }
}
