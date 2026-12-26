package com.paperscrape.livewallpaper.engine

import com.paperscrape.livewallpaper.prefs.AppBackup
import com.paperscrape.livewallpaper.prefs.BackupParseResult
import com.paperscrape.livewallpaper.prefs.ThemeParseResult
import com.paperscrape.livewallpaper.prefs.ThemeShare
import com.paperscrape.livewallpaper.prefs.WallpaperSettings
import com.paperscrape.livewallpaper.prefs.parseAppBackup
import com.paperscrape.livewallpaper.prefs.parseThemeShare
import com.paperscrape.livewallpaper.prefs.toJsonString
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **A theme's customization is read within the limits of its controls** (extends decision 162), by every reader of a
 * file: the customization read alone, a theme file, a backup (its themes' edits, its overrides and its saved themes) and
 * the saved-themes store. A value outside its control reads as the control writes it -- an amount, *Intensity*,
 * *Opacity*, *Variation*, the piles and the birds' weights within 0..1, Sun/Cloud Height within its stored range, an
 * opening hour on the clock at its quarter hour, a colour with a picker opaque, the birds with four colours, *Fall Colors*
 * off under *Winter Colors* -- and a value inside it reads the same, bit for bit. The people's and the scarecrows' colours,
 * which have no picker and which the app writes as 0, and the amount inside the village's own colours, which nothing
 * reads, are read as written.
 *
 * Each case plants one value in a customization the app wrote, reads it with the app's reader and looks at what the app's
 * writer gives back at the same place.
 */
class SceneWithinItsControlsTest {

    @After
    fun clear() = CustomThemeRegistry.update(CustomThemeData.EMPTY)

    private fun resource(path: String): String =
        checkNotNull(javaClass.classLoader!!.getResource(path)) { path }.readText()

    // ---- paths in a JSON document: "lake.dolphinsDensity", "birds.colors[2].weight" ----

    private val step = Regex("""([A-Za-z0-9_:]+)(?:\[(\d+)])?""")

    private fun parent(root: JSONObject, path: String): Pair<Any, Any> {
        val parts = path.split('.')
        var node: Any = root
        for ((i, part) in parts.withIndex()) {
            val m = checkNotNull(step.matchEntire(part)) { part }
            val key = m.groupValues[1]
            val index = m.groupValues[2].takeIf { it.isNotEmpty() }?.toInt()
            val last = i == parts.lastIndex
            if (last && index == null) return node to key
            val obj = node as JSONObject
            if (index == null) {
                node = obj.getJSONObject(key)
            } else {
                val arr = obj.getJSONArray(key)
                if (last) return arr to index
                node = arr.getJSONObject(index)
            }
        }
        error(path)
    }

    private fun put(root: JSONObject, path: String, value: Any) {
        val (node, key) = parent(root, path)
        if (node is JSONObject) node.put(key as String, value) else (node as JSONArray).put(key as Int, value)
    }

    private fun get(root: JSONObject, path: String): Any {
        val (node, key) = parent(root, path)
        return if (node is JSONObject) node.get(key as String) else (node as JSONArray).get(key as Int)
    }

    private fun planted(base: JSONObject, vararg values: Pair<String, Any>): JSONObject =
        JSONObject(base.toString()).also { json -> for ((path, value) in values) put(json, path, value) }

    // ---- the controls ----

    private val categories = listOf(
        "houses", "buildings", "shops", "publics", "cars", "parasols", "people", "trees",
        "snowmen", "gifts", "penguins", "bunnies", "easterEggs", "pumpkins", "scarecrows",
    )
    private val colourSlots = listOf("colorDay1", "colorNight1", "colorDay2", "colorNight2")

    /** Every 0-100 % control, by its place in the file. */
    private val amounts: List<String> = categories.map { "$it.density" } + listOf(
        "peopleNightDensity", "carsNightDensity", "hillsVariation", "snowPiles", "leafPiles",
        "mountainsFront.density", "mountainsBack.density", "distantHouses.density",
        "lake.height", "lake.sailboatsDensity", "lake.dolphinsDensity", "stars.amount", "clouds.density",
        "birds.density", "precipitation.intensity", "rainbow.opacity",
    ) + (0 until 4).map { "birds.colors[$it].weight" }

    private val hours = listOf("shopOpenHour", "shopCloseHour", "towerOpenHour", "towerCloseHour", "publicOpenHour", "publicCloseHour")

    /** Every colour a picker sets. */
    private val pickedColours: List<String> =
        categories.filter { it != "people" && it != "scarecrows" }.flatMap { c -> colourSlots.map { "$c.$it" } } +
            colourSlots.map { "distantHouses.colours.$it" } +
            listOf(
                "hillsColorDay", "hillsColorNight",
                "mountainsFront.colorDay", "mountainsFront.colorNight", "mountainsBack.colorDay", "mountainsBack.colorNight",
                "lake.colorDay", "lake.colorNight",
                "sky.colorDayHigh", "sky.colorDayLow", "sky.colorNightHigh", "sky.colorNightLow", "sky.colorSunriseLow",
                "sky.colorSunsetLow",
                "sun.color", "moon.color", "clouds.colorDay", "clouds.colorNight",
                "precipitation.rainColorDay", "precipitation.rainColorNight", "precipitation.snowColorDay",
                "precipitation.snowColorNight",
            ) + (0 until 4).map { "birds.colors[$it].color" }

    /** The numbers read as they are written: colours without a picker, and the amount nothing reads. */
    private val readAsWritten: List<String> =
        listOf("people", "scarecrows").flatMap { c -> colourSlots.map { "$c.$it" } } + "distantHouses.colours.density"

    /** The numbers a file holds that are another's copy: the shops' hours for an older build, the stars in the linear meaning. */
    private val copies = listOf("businessOpenHour", "businessCloseHour", "stars.density")

    private val base: JSONObject get() = SceneCustomization.DEFAULT.toJson()

    private fun readBack(json: JSONObject, theme: SceneTheme? = null): JSONObject = sceneCustomizationFromJson(json, theme).toJson()

    private fun bits(value: Any): Int = (value as Number).toDouble().toFloat().toRawBits()

    /** (planted, read as) for every 0-100 % control; and Sun/Cloud Height's own. */
    private val amountCases = listOf(1.5 to 1f, 1e30 to 1f, -0.5 to 0f, -1e30 to 0f, Math.nextUp(1f).toDouble() to 1f)
    private val sunCloudCases = listOf(0.9 to SUN_CLOUD_HEIGHT_MAX, 2.0 to SUN_CLOUD_HEIGHT_MAX, 0.0 to SUN_CLOUD_HEIGHT_MIN, -3.0 to SUN_CLOUD_HEIGHT_MIN)

    /** (planted, read as) for every opening hour: on the clock as the scene keeps it, at the quarter hour the slider stores. */
    private val hourCases = listOf(
        30.0 to 6f, -1.0 to 23f, 48.5 to 0.5f, 8.3 to 8.25f, 8.125 to 8.25f, 23.9 to 24f, 24.1 to 0f, 9.1 to 9f, -0.1 to 24f,
        -24.0 to 0f,
    )

    @Test
    fun `every control of a customization outside its limits reads as the control writes it`() {
        val wrong = ArrayList<String>()
        for (path in amounts) for ((plant, expected) in amountCases) {
            val back = get(readBack(planted(base, path to plant)), path)
            if (bits(back) != expected.toRawBits()) wrong += "$path $plant read $back, not $expected"
        }
        for ((plant, expected) in sunCloudCases) {
            val back = get(readBack(planted(base, "sky.sunCloudHeight" to plant)), "sky.sunCloudHeight")
            if (bits(back) != expected.toRawBits()) wrong += "sky.sunCloudHeight $plant read $back, not $expected"
        }
        for (path in hours) for ((plant, expected) in hourCases) {
            val back = get(readBack(planted(base, path to plant)), path)
            if (bits(back) != expected.toRawBits()) wrong += "$path $plant read $back, not $expected"
        }
        for (path in pickedColours) for ((plant, expected) in listOf(0x00123456 to 0xFF123456.toInt(), 0 to 0xFF000000.toInt(), 0x7FABCDEF to 0xFFABCDEF.toInt())) {
            val back = get(readBack(planted(base, path to plant)), path)
            if (back != expected) wrong += "$path ${Integer.toHexString(plant)} read ${Integer.toHexString(back as Int)}"
        }
        assertEquals(wrong.joinToString("\n"), emptyList<String>(), wrong)
    }

    @Test
    fun `a value inside its control reads the same, bit for bit`() {
        val wrong = ArrayList<String>()
        val insideAmounts = listOf(0f, -0f, 1f, Math.nextDown(1f), Float.MIN_VALUE, 0.37f, 2f / 3f)
        for (path in amounts) for (inside in insideAmounts) {
            val back = get(readBack(planted(base, path to inside.toDouble())), path)
            if (bits(back) != inside.toRawBits()) wrong += "$path $inside read $back"
        }
        for (inside in listOf(0.1f, 0.42f, 0.6f, 1f / 3f)) {
            val back = get(readBack(planted(base, "sky.sunCloudHeight" to inside.toDouble())), "sky.sunCloudHeight")
            if (bits(back) != inside.toRawBits()) wrong += "sky.sunCloudHeight $inside read $back"
        }
        for (path in hours) for (inside in listOf(0f, -0f, 0.25f, 8.25f, 17.5f, 23.75f, 24f)) {
            val back = get(readBack(planted(base, path to inside.toDouble())), path)
            if (bits(back) != inside.toRawBits()) wrong += "$path $inside read $back"
        }
        for (path in pickedColours + readAsWritten.filter { !it.endsWith("density") }) {
            for (inside in listOf(0xFF123456.toInt(), -1, 0xFF000000.toInt())) {
                val back = get(readBack(planted(base, path to inside)), path)
                if (back != inside) wrong += "$path ${Integer.toHexString(inside)} read ${Integer.toHexString(back as Int)}"
            }
        }
        assertEquals(wrong.joinToString("\n"), emptyList<String>(), wrong)
    }

    @Test
    fun `the people's and the scarecrows' colours and the village's own amount read as they are written`() {
        for (path in readAsWritten) {
            val plants: List<Any> = if (path.endsWith("density")) listOf(5.0, -2.0, 0.5) else listOf(0, 0x00123456, 0x7F000001)
            for (plant in plants) {
                val back = get(readBack(planted(base, path to plant)), path)
                if (plant is Int) assertEquals(path, plant, back) else assertEquals(path, bits(plant), bits(back))
            }
        }
    }

    @Test
    fun `every number a customization holds is a control's, a copy of one, or one read as written`() {
        val leaves = ArrayList<String>()
        fun walk(prefix: String, node: Any) {
            when (node) {
                is JSONObject -> for (k in node.keys()) walk(if (prefix.isEmpty()) k else "$prefix.$k", node.get(k))
                is JSONArray -> for (i in 0 until node.length()) walk("$prefix[$i]", node.get(i))
                is Number -> leaves += prefix
            }
        }
        walk("", base)
        val known = amounts + "sky.sunCloudHeight" + hours + pickedColours + readAsWritten + copies
        assertEquals("numbers of a customization nobody classified", emptyList<String>(), leaves.filter { it !in known })
        assertEquals("classified numbers a customization does not hold", emptyList<String>(), known.filter { it !in leaves })
        assertEquals("classified twice", known.size, known.toSet().size)
    }

    @Test
    fun `the birds read with four colours, the first ones kept and any missing as the theme starts them`() {
        val starts = SceneCustomization.DEFAULT.birds.colors
        fun colours(vararg c: Pair<Int, Double>) = JSONArray().apply {
            for ((colour, weight) in c) put(JSONObject().put("color", colour).put("weight", weight))
        }
        val two = sceneCustomizationFromJson(planted(base, "birds.colors" to colours(0xFF010203.toInt() to 0.5, 0x00040506 to 3.0)))
        assertEquals(
            listOf(BirdColorWeight(0xFF010203.toInt(), 0.5f), BirdColorWeight(0xFF040506.toInt(), 1f)) + starts.drop(2),
            two.birds.colors,
        )
        val six = sceneCustomizationFromJson(
            planted(base, "birds.colors" to colours(*Array(6) { (0xFF000000.toInt() + it) to 0.1 * it })),
        )
        assertEquals((0 until 4).map { BirdColorWeight(0xFF000000.toInt() + it, (0.1 * it).toFloat()) }, six.birds.colors)
        val none = sceneCustomizationFromJson(planted(base, "birds.colors" to JSONArray()))
        assertEquals(starts, none.birds.colors)
        val four = sceneCustomizationFromJson(base)
        assertEquals(starts, four.birds.colors)
    }

    @Test
    fun `Fall Colors reads off where Winter Colors is on, and each alone as written`() {
        for ((fall, winter) in listOf(true to true, true to false, false to true, false to false)) {
            val read = sceneCustomizationFromJson(planted(base, "fallColorsEnabled" to fall, "winterColorsEnabled" to winter))
            assertEquals("fall $fall winter $winter", fall && !winter, read.fallColorsEnabled)
            assertEquals("fall $fall winter $winter", winter, read.winterColorsEnabled)
        }
    }

    /** The values planted in every file below, and what each must read as. */
    private val everyReaderPlants = listOf(
        "lake.dolphinsDensity" to 3.0, "trees.density" to -1.0, "shopOpenHour" to 30.0, "towerCloseHour" to 23.9,
        "hillsColorDay" to 0x00123456, "sky.colorNightLow" to 0x00654321, "birds.colors[1].weight" to 7.0,
        "fallColorsEnabled" to true, "winterColorsEnabled" to true, "people.colorDay1" to 0x00ABCDEF,
    )

    private fun assertKept(where: String, c: SceneCustomization) {
        assertEquals("$where dolphins", 1f.toRawBits(), c.lake.dolphinsDensity.toRawBits())
        assertEquals("$where trees", 0f.toRawBits(), c.trees.density.toRawBits())
        assertEquals("$where shops open", 6f, c.shopOpenHour)
        assertEquals("$where towers close", 24f, c.towerCloseHour)
        assertEquals("$where hills", 0xFF123456.toInt(), c.hillsColorDay)
        assertEquals("$where night sky", 0xFF654321.toInt(), c.sky.colorNightLow)
        assertEquals("$where bird weight", 1f, c.birds.colors[1].weight)
        assertEquals("$where birds", 4, c.birds.colors.size)
        assertFalse("$where fall under winter", c.fallColorsEnabled)
        assertTrue("$where winter", c.winterColorsEnabled)
        assertEquals("$where people's colour as written", 0x00ABCDEF, c.people.colorDay1)
    }

    private fun JSONObject.plantedIn(path: String): JSONObject {
        val target = get(this, path) as JSONObject
        for ((p, v) in everyReaderPlants) put(target, p, v)
        return this
    }

    @Test
    fun `a theme file reads them within their controls`() {
        val raw = JSONObject(resource("update/theme-shared-by-v6.0.json")).plantedIn("customization").toString()
        val parsed = parseThemeShare(raw)
        assertTrue("$parsed", parsed is ThemeParseResult.Ok)
        assertKept("theme file", (parsed as ThemeParseResult.Ok).share.customization)
    }

    @Test
    fun `a backup reads them within their controls, in its themes' edits, its overrides and its saved themes`() {
        CustomThemeRegistry.update(CustomThemeData.EMPTY)
        val raw = JSONObject(resource("update/backup-written-by-v6.0.json"))
            .plantedIn("themeCustomizations.autumn")
            .plantedIn("themeCustomizations.halloween")
            .plantedIn("overrides.halloween.customization")
            .plantedIn("customThemes[0].customization")
            .plantedIn("customThemes[1].customization")
            .toString()
        val parsed = parseAppBackup(raw)
        assertTrue("$parsed", parsed is BackupParseResult.Ok)
        val backup = (parsed as BackupParseResult.Ok).backup
        assertKept("edit of autumn", backup.themeCustomizations.getValue("autumn"))
        assertKept("edit of halloween", backup.themeCustomizations.getValue("halloween"))
        assertKept("override of halloween", backup.customThemeData.overrides.getValue("halloween").customization)
        for (entry in backup.customThemeData.customThemes) assertKept("saved theme ${entry.id}", entry.customization)
    }

    @Test
    fun `the saved-themes store reads them within their controls`() {
        val raw = JSONObject(resource("update/store-saved-by-v6.0.json"))
            .plantedIn("overrides.halloween.customization")
            .plantedIn("customThemes[0].customization")
            .plantedIn("customThemes[1].customization")
            .toString()
        val data = customThemeDataFromJsonString(raw)
        assertKept("override of halloween", data.overrides.getValue("halloween").customization)
        assertEquals(2, data.customThemes.size)
        for (entry in data.customThemes) assertKept("saved theme ${entry.id}", entry.customization)
    }

    /** A customization at the edges of every control, as the pages can leave it. */
    private val atTheEdges: SceneCustomization = SceneCustomization.DEFAULT.let { d ->
        d.copy(
            houses = d.houses.copy(density = 1f, colorDay1 = 0xFF000000.toInt()),
            trees = d.trees.copy(density = 0f),
            cars = d.cars.copy(density = -0f),
            peopleNightDensity = 1f,
            shopOpenHour = 0f, shopCloseHour = 24f, towerOpenHour = -0f, towerCloseHour = 23.75f,
            hillsVariation = 0f, snowPiles = 1f,
            lake = d.lake.copy(height = 1f, dolphinsDensity = 0f, colorNight = -1),
            sky = d.sky.copy(sunCloudHeight = SUN_CLOUD_HEIGHT_MAX),
            birds = d.birds.copy(colors = d.birds.colors.mapIndexed { i, c -> c.copy(weight = if (i == 0) 1f else 0f) }),
            precipitation = d.precipitation.copy(intensity = 1f),
            fallColorsEnabled = true,
        )
    }

    /**
     * [expected] and [actual] equal, and the two -0 of [atTheEdges] -0 still. Through a document's text the -0 comes back -0
     * with the `org.json` of these tests, which reads `-0` as a `Double`; the phone's `org.json` is another implementation,
     * whose reading of `-0` these tests do not prove, and a -0 drawn is a 0 drawn.
     */
    private fun assertSameBits(where: String, expected: SceneCustomization, actual: SceneCustomization) {
        assertEquals(where, expected, actual)
        assertEquals("$where -0 cars", expected.cars.density.toRawBits(), actual.cars.density.toRawBits())
        assertEquals("$where -0 towers", expected.towerOpenHour.toRawBits(), actual.towerOpenHour.toRawBits())
    }

    @Test
    fun `a theme file the app writes at the edges of every control comes back the same`() {
        val share = ThemeShare.of("autumn", "Edges", atTheEdges, "6.1", 0L)
        val parsed = parseThemeShare(share.toJsonString())
        assertTrue("$parsed", parsed is ThemeParseResult.Ok)
        assertSameBits("theme file", atTheEdges, (parsed as ThemeParseResult.Ok).share.customization)
    }

    @Test
    fun `a backup the app writes keeps them, and one written again after an import holds them within their controls`() {
        val written = AppBackup.from(
            WallpaperSettings(themeCustomizations = mapOf("autumn" to atTheEdges)), CustomThemeData.EMPTY, "6.1", 0L,
        ).toJsonString()
        val parsed = parseAppBackup(written)
        assertTrue("$parsed", parsed is BackupParseResult.Ok)
        assertSameBits("backup", atTheEdges, (parsed as BackupParseResult.Ok).backup.themeCustomizations.getValue("autumn"))

        val outside = JSONObject(resource("update/backup-written-by-v6.0.json")).plantedIn("themeCustomizations.autumn").toString()
        val first = (parseAppBackup(outside) as BackupParseResult.Ok).backup
        val again = JSONObject(first.toJsonString())
        val edit = again.getJSONObject("themeCustomizations").getJSONObject("autumn")
        assertEquals(1.0, edit.getJSONObject("lake").getDouble("dolphinsDensity"), 0.0)
        assertEquals(6.0, edit.getDouble("shopOpenHour"), 0.0)
        assertEquals(0xFF123456.toInt(), edit.getInt("hillsColorDay"))
        assertEquals(false, edit.getBoolean("fallColorsEnabled"))
        val second = (parseAppBackup(again.toString()) as BackupParseResult.Ok).backup
        assertEquals("read again as it was read", first.themeCustomizations, second.themeCustomizations)
    }
}
