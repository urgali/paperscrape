package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import java.lang.reflect.Field
import java.lang.reflect.Modifier

/**
 * **Every number of a customization is kept within its control, or is one of the few read as written** (extends decision
 * 162): [keptWithinItsControls] is asked about each number the data classes hold, found by reading their fields (a number
 * added later is found too, and must be put in [perimeter] or in [readAsWritten]). Each is planted outside its control in a
 * new customization built by the classes' own constructors -- nothing is written into an existing object, which the themes
 * share -- and must come back within it; planted as no number, as the theme starts it. The ones read as written come back
 * as planted. A customization with nothing outside is returned itself: the factory one, every built-in theme's and a
 * random theme's.
 *
 * The functions the readers and the pages share are pinned here too, at their edges.
 */
class SceneWithinItsControlsCompletenessTest {

    // ---- the numbers of a customization, by path: "lake.dolphinsDensity", "birds.colors[].weight" ----

    private fun fieldsOf(c: Class<*>): List<Field> =
        c.declaredFields.filter { !Modifier.isStatic(it.modifiers) }.onEach { it.isAccessible = true }

    private fun isConfig(c: Class<*>) = c.name.startsWith("com.paperscrape.livewallpaper.engine.") && !c.isEnum

    private fun leaves(prefix: String, value: Any, out: MutableList<Pair<String, Class<*>>>) {
        for (f in fieldsOf(value.javaClass)) {
            val path = if (prefix.isEmpty()) f.name else "$prefix.${f.name}"
            val v = f.get(value)
            when {
                f.type == java.lang.Float.TYPE || f.type == Integer.TYPE -> out += path to f.type
                v is List<*> -> v.firstOrNull()?.let { leaves("$path[]", it, out) }
                v != null && isConfig(v.javaClass) -> leaves(path, v, out)
            }
        }
    }

    private val allLeaves: List<Pair<String, Class<*>>> by lazy {
        ArrayList<Pair<String, Class<*>>>().also { leaves("", SceneCustomization.DEFAULT, it) }
    }

    private val categories = listOf(
        "houses", "buildings", "shops", "publics", "cars", "parasols", "people", "trees",
        "snowmen", "gifts", "penguins", "bunnies", "easterEggs", "pumpkins", "scarecrows",
    )
    private val slots = listOf("colorDay1", "colorNight1", "colorDay2", "colorNight2")

    /** The numbers kept within a control. */
    private val perimeter: Set<String> = (
        categories.map { "$it.density" } +
            categories.filter { it != "people" && it != "scarecrows" }.flatMap { c -> slots.map { "$c.$it" } } +
            listOf(
                "peopleNightDensity", "carsNightDensity",
                "shopOpenHour", "shopCloseHour", "towerOpenHour", "towerCloseHour", "publicOpenHour", "publicCloseHour",
                "hillsVariation", "snowPiles", "leafPiles", "hillsColorDay", "hillsColorNight",
                "mountainsFront.density", "mountainsFront.colorDay", "mountainsFront.colorNight",
                "mountainsBack.density", "mountainsBack.colorDay", "mountainsBack.colorNight",
                "distantHouses.density",
                "lake.colorDay", "lake.colorNight", "lake.height", "lake.sailboatsDensity", "lake.dolphinsDensity",
                "birds.density", "birds.colors[].color", "birds.colors[].weight",
                "stars.density",
                "sky.colorDayHigh", "sky.colorDayLow", "sky.colorNightHigh", "sky.colorNightLow", "sky.colorSunriseLow",
                "sky.colorSunsetLow", "sky.sunCloudHeight",
                "sun.color", "moon.color",
                "clouds.density", "clouds.colorDay", "clouds.colorNight",
                "precipitation.intensity", "precipitation.rainColorDay", "precipitation.rainColorNight",
                "precipitation.snowColorDay", "precipitation.snowColorNight",
                "rainbow.opacity",
            ) + slots.map { "distantHouses.colours.$it" }
        ).toSet()

    /** The numbers read as written: the colours without a picker, which the app writes as 0, and the amount nothing reads. */
    private val readAsWritten: Set<String> =
        (listOf("people", "scarecrows").flatMap { c -> slots.map { "$c.$it" } } + "distantHouses.colours.density").toSet()

    @Test
    fun `every number of a customization is kept within its control or read as written, and none is both`() {
        val found = allLeaves.map { it.first }
        assertEquals("a number found twice", found.size, found.toSet().size)
        assertEquals("numbers nobody classified", emptySet<String>(), found.toSet() - perimeter - readAsWritten)
        assertEquals("classified numbers the classes do not hold", emptySet<String>(), (perimeter + readAsWritten) - found.toSet())
        assertEquals(emptySet<String>(), perimeter.intersect(readAsWritten))
    }

    // ---- a new customization with one number changed, built by the constructors ----

    private fun rebuilt(obj: Any, field: String, value: Any?): Any {
        val fields = fieldsOf(obj.javaClass)
        val ctor = obj.javaClass.declaredConstructors.single { it.parameterCount == fields.size && !it.isSynthetic }
        ctor.isAccessible = true
        return ctor.newInstance(*fields.map { if (it.name == field) value else it.get(obj) }.toTypedArray())
    }

    /** [root] with the number at [path] set to [value]; a list path ("birds.colors[]") sets the item at [index]. */
    private fun planted(root: Any, path: String, value: Any, index: Int = 0): Any {
        val head = path.substringBefore('.')
        val rest = path.substringAfter('.', "")
        val field = fieldsOf(root.javaClass).single { it.name == head.removeSuffix("[]") }
        val current = field.get(root)
        val next: Any = when {
            rest.isEmpty() -> value
            head.endsWith("[]") -> (current as List<*>).mapIndexed { i, item -> if (i == index) planted(item!!, rest, value, index) else item }
            else -> planted(current!!, rest, value, index)
        }
        return rebuilt(root, field.name, next)
    }

    private fun valueAt(root: Any, path: String, index: Int = 0): Any {
        var node: Any = root
        for (part in path.split('.')) {
            val v = fieldsOf(node.javaClass).single { it.name == part.removeSuffix("[]") }.get(node)!!
            node = if (part.endsWith("[]")) (v as List<*>)[index]!! else v
        }
        return node
    }

    @Test
    fun `a customization rebuilt by the constructors with every number as it was is the same customization`() {
        val start = defaultCustomizationFor("christmas")
        for ((path, _) in allLeaves) {
            val same = planted(start, path, valueAt(start, path))
            assertEquals(path, start, same)
        }
    }

    @Test
    fun `every number outside its control comes back within it, and the ones read as written as planted`() {
        val start = defaultCustomizationFor("christmas")
        val wrong = ArrayList<String>()
        for ((path, type) in allLeaves) {
            val indices = if (path.contains("[]")) 0 until BIRD_COLOUR_COUNT else 0..0
            for (index in indices) {
                val outside: Any = if (type == java.lang.Float.TYPE) 30f else 0x00123456
                val c = planted(SceneCustomization.DEFAULT, path, outside, index) as SceneCustomization
                val kept = c.keptWithinItsControls(start)
                val back = valueAt(kept, path, index)
                if (path in readAsWritten) {
                    if (kept !== c) wrong += "$path: read as written, but the customization was rebuilt"
                    if (back != outside) wrong += "$path: read as written, came back $back"
                    continue
                }
                val within = when {
                    type == Integer.TYPE -> back == 0xFF123456.toInt()
                    path.endsWith("Hour") -> back == 6f
                    path == "sky.sunCloudHeight" -> back == SUN_CLOUD_HEIGHT_MAX
                    else -> back == AMOUNT_MAX
                }
                if (!within) wrong += "$path[$index]: $outside came back $back"
                if (type == java.lang.Float.TYPE) {
                    val noNumber = planted(SceneCustomization.DEFAULT, path, Float.NaN, index) as SceneCustomization
                    val asItStarts = valueAt(start, path, index)
                    val read = valueAt(noNumber.keptWithinItsControls(start), path, index)
                    if ((read as Float).toRawBits() != (asItStarts as Float).toRawBits()) {
                        wrong += "$path[$index]: no number came back $read, not the theme's $asItStarts"
                    }
                }
            }
        }
        assertEquals(wrong.joinToString("\n"), emptyList<String>(), wrong)
    }

    @Test
    fun `a customization with nothing outside its controls is returned itself`() {
        assertSame(SceneCustomization.DEFAULT, SceneCustomization.DEFAULT.keptWithinItsControls(SceneCustomization.DEFAULT))
        for (theme in ThemeCatalog.ALL) {
            val c = defaultCustomizationFor(theme.id)
            assertSame(theme.id, c, c.keptWithinItsControls(c))
            assertSame("${theme.id} against the factory", c, c.keptWithinItsControls(SceneCustomization.DEFAULT))
        }
        val random = defaultCustomizationFor("random:7", ThemeCatalog.byId("autumn").copy(id = "random:7"))
        assertSame(random, random.keptWithinItsControls(random))
        val outside = SceneCustomization.DEFAULT.copy(snowPiles = 2f)
        assertNotSame(outside, outside.keptWithinItsControls(SceneCustomization.DEFAULT))
        // What did not change is the same object: the theme's nested settings are shared, not copied.
        val kept = outside.keptWithinItsControls(SceneCustomization.DEFAULT)
        assertSame(outside.lake, kept.lake)
        assertSame(outside.birds.colors, kept.birds.colors)
    }

    @Test
    fun `the birds keep four colours, the first ones, any missing as the theme starts them`() {
        val start = SceneCustomization.DEFAULT
        val birds = start.birds
        val one = start.copy(birds = birds.copy(colors = listOf(BirdColorWeight(0x00010203, -1f))))
        assertEquals(
            listOf(BirdColorWeight(0xFF010203.toInt(), 0f)) + birds.colors.drop(1),
            one.keptWithinItsControls(start).birds.colors,
        )
        val five = start.copy(birds = birds.copy(colors = birds.colors + BirdColorWeight(-1, 0.5f)))
        assertEquals(birds.colors, five.keptWithinItsControls(start).birds.colors)
        val none = start.copy(birds = birds.copy(colors = emptyList()))
        assertEquals(birds.colors, none.keptWithinItsControls(start).birds.colors)
        val noWeight = start.copy(birds = birds.copy(colors = birds.colors.map { it.copy(weight = Float.NaN) }))
        val christmas = defaultCustomizationFor("christmas")
        assertEquals(christmas.birds.colors.map { it.weight }, noWeight.keptWithinItsControls(christmas).birds.colors.map { it.weight })
    }

    @Test
    fun `Fall Colors is kept off under Winter Colors`() {
        val both = SceneCustomization.DEFAULT.copy(fallColorsEnabled = true, winterColorsEnabled = true)
        assertEquals(false, both.keptWithinItsControls(SceneCustomization.DEFAULT).fallColorsEnabled)
        assertEquals(true, both.keptWithinItsControls(SceneCustomization.DEFAULT).winterColorsEnabled)
        assertEquals(true, fallColoursKept(fallColorsEnabled = true, winterColorsEnabled = false))
        assertEquals(false, fallColoursKept(fallColorsEnabled = false, winterColorsEnabled = false))
        assertEquals(false, fallColoursKept(fallColorsEnabled = false, winterColorsEnabled = true))
    }

    private fun assertSameBits(message: String, expected: Float, actual: Float) =
        assertEquals("$message: expected $expected, read $actual", expected.toRawBits(), actual.toRawBits())

    @Test
    fun `an amount is kept within 0 to 1, bit for bit inside, the fallback where it is no number`() {
        assertEquals(0f, AMOUNT_MIN)
        assertEquals(1f, AMOUNT_MAX)
        for ((v, e) in listOf(1.5f to 1f, Math.nextUp(1f) to 1f, -0.5f to 0f, -Float.MAX_VALUE to 0f, -0f to -0f, 0f to 0f,
            Float.MIN_VALUE to Float.MIN_VALUE, 0.37f to 0.37f, Math.nextDown(1f) to Math.nextDown(1f), 1f to 1f)) {
            assertSameBits("$v", e, amountAsItsSliderWrites(v, 0.25f))
        }
        for (v in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) assertSameBits("$v", 0.25f, amountAsItsSliderWrites(v, 0.25f))
        assertSameBits("sun/cloud above", SUN_CLOUD_HEIGHT_MAX, sunCloudHeightAsItsSliderWrites(0.9f, 0.42f))
        assertSameBits("sun/cloud below", SUN_CLOUD_HEIGHT_MIN, sunCloudHeightAsItsSliderWrites(0f, 0.42f))
        assertSameBits("sun/cloud inside", 1f / 3f, sunCloudHeightAsItsSliderWrites(1f / 3f, 0.42f))
        assertSameBits("sun/cloud no number", 0.42f, sunCloudHeightAsItsSliderWrites(Float.NaN, 0.42f))
        // Every value the slider writes is kept as it is.
        for (step in 0..100) {
            val written = sunCloudHeightForFraction(step / 100f)
            assertSameBits("sun/cloud $step %", written, sunCloudHeightAsItsSliderWrites(written, 0.42f))
        }
    }

    @Test
    fun `an opening hour is kept on the clock at the quarter hour, one on a quarter bit for bit`() {
        assertEquals(0f, OPENING_HOUR_MIN)
        assertEquals(24f, OPENING_HOUR_MAX)
        val cases = listOf(
            30f to 6f, -1f to 23f, 48.5f to 0.5f, -24f to 0f, 24.1f to 0f, -0.1f to 24f,
            8.3f to 8.25f, 8.125f to 8.25f, 8.124f to 8f, 23.9f to 24f, 9.1f to 9f,
            0f to 0f, -0f to -0f, 0.25f to 0.25f, 17.5f to 17.5f, 23.75f to 23.75f, 24f to 24f,
        )
        for ((v, e) in cases) assertSameBits("$v", e, openingHourAsTheSceneKeepsIt(v, 9f))
        for (v in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) assertSameBits("$v", 9f, openingHourAsTheSceneKeepsIt(v, 9f))
        // Every value the sliders store is kept as it is.
        for (quarter in 0..96) assertSameBits("$quarter quarters", quarter / 4f, openingHourAsTheSceneKeepsIt(quarter / 4f, 9f))
        assertSameBits("the slider's quarter", 8.25f, quantiseToQuarterHour(8.3f))
        assertSameBits("the slider's end", 24f, quantiseToQuarterHour(30f))
        assertSameBits("the slider's start", 0f, quantiseToQuarterHour(-3f))
    }

    @Test
    fun `a colour is kept opaque with its red, green and blue`() {
        assertEquals(0xFF123456.toInt(), opaqueAsThePickerWrites(0x00123456))
        assertEquals(0xFF123456.toInt(), opaqueAsThePickerWrites(0x7F123456))
        assertEquals(0xFF000000.toInt(), opaqueAsThePickerWrites(0))
        assertEquals(-1, opaqueAsThePickerWrites(-1))
        assertEquals(0xFF123456.toInt(), opaqueAsThePickerWrites(0xFF123456.toInt()))
    }
}
