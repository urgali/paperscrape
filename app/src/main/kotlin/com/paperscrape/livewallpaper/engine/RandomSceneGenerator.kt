package com.paperscrape.livewallpaper.engine

import android.graphics.Color
import kotlin.random.Random

/**
 * Generates brand-new, never-preset color themes and object layouts on demand — this is what
 * powers the "Randomize" button in settings, mirroring the classic live-wallpaper feature of
 * producing an unlimited number of fresh combinations instead of just cycling fixed presets.
 *
 * Design: a randomized theme's [SceneTheme.id] is the string `"random:<seed>"`. Everything is
 * regenerated deterministically from that seed, so:
 *  - the same generated theme reliably looks the same across app restarts (it's just persisted
 *    as a normal themeId string in [com.paperscrape.livewallpaper.prefs.WallpaperPrefs])
 *  - [ThemeCatalog.byId] and [SceneObjectCatalog.layoutFor] only need one extra branch each to
 *    support it — no separate storage/model needed for "the current random theme".
 */
object RandomSceneGenerator {

    private const val PREFIX = "random:"

    fun isRandomThemeId(id: String): Boolean = id.startsWith(PREFIX)

    /** Call this from the "Randomize" button — produces a fresh, never-seen-before theme id. */
    fun newThemeId(): String = PREFIX + Random.nextInt(0, Int.MAX_VALUE)

    private fun seedOf(themeId: String): Int = themeId.removePrefix(PREFIX).toIntOrNull() ?: 0

    private fun hsv(h: Float, s: Float, v: Float, alpha: Int = 0xFF): Int =
        Color.HSVToColor(alpha, floatArrayOf(((h % 360f) + 360f) % 360f, s.coerceIn(0f, 1f), v.coerceIn(0f, 1f)))

    fun generateTheme(themeId: String): SceneTheme {
        val rnd = Random(seedOf(themeId))

        // Pick a base sky hue, then derive a hill hue that's harmonious (analogous or
        // complementary) rather than a totally unrelated random hue — keeps results looking
        // "designed" instead of muddy.
        val skyHue = rnd.nextFloat() * 360f
        val hillHueOffset = listOf(-40f, -25f, 25f, 40f, 150f, 180f).random(rnd)
        val hillHue = skyHue + hillHueOffset

        val skyDay = intArrayOf(hsv(skyHue, 0.45f, 0.95f), hsv(skyHue, 0.15f, 1f))
        val skyDawn = intArrayOf(hsv(skyHue + 20f, 0.55f, 0.95f), hsv(skyHue + 40f, 0.35f, 0.98f))
        val skyDusk = intArrayOf(hsv(skyHue - 20f, 0.6f, 0.85f), hsv(skyHue + 10f, 0.4f, 0.95f))
        val skyNight = intArrayOf(hsv(skyHue, 0.55f, 0.14f), hsv(skyHue, 0.45f, 0.22f))

        val hillColorsDay = intArrayOf(
            hsv(hillHue, 0.5f, 0.86f),
            hsv(hillHue, 0.58f, 0.68f),
            hsv(hillHue, 0.65f, 0.5f),
        )
        val hillColorsNight = intArrayOf(
            hsv(hillHue, 0.4f, 0.28f),
            hsv(hillHue, 0.4f, 0.2f),
            hsv(hillHue, 0.4f, 0.13f),
        )

        val accentColor = hsv(hillHue + 180f, 0.7f, 0.95f)

        return SceneTheme(
            id = themeId,
            displayName = "Random",
            skyNight = skyNight,
            skyDawn = skyDawn,
            skyDay = skyDay,
            skyDusk = skyDusk,
            hillColorsDay = hillColorsDay,
            hillColorsNight = hillColorsNight,
            sunColor = hsv(48f, 0.25f, 1f),
            moonColor = hsv(230f, 0.15f, 1f),
            starColor = 0xFFFFFFFF.toInt(),
            accentColor = accentColor,
            hasFireworks = rnd.nextFloat() < 0.2f,
            // One of the built-in themes' night skies (decision 120), picked by the id: no draw from `rnd`, so
            // every colour above stays what it was.
            starSky = StarSky.forRandom(themeId, ThemeCatalog.ALL),
        )
    }

    private val OBJECT_POOL = listOf(
        // No dogs: the codebase draws none, so there is none to pick (not one excluded here).
        SceneObjectType.HOUSE, SceneObjectType.TREE,
        SceneObjectType.SNOWMAN, SceneObjectType.GIFT, SceneObjectType.PALM_TREE, SceneObjectType.PARASOL,
        SceneObjectType.SKYSCRAPER, SceneObjectType.PENGUIN,
        SceneObjectType.BUNNY, SceneObjectType.EASTER_EGG,
    )

    /**
     * [objects] with at most [StorefrontStreet.RUN] places among the houses: a building candidate of
     * the shop band past the fourth, in the order they were rolled, stands on the skyline instead, its depth
     * scaled into the towers' band. The street never puts a building twice in four places in a row, so a tile
     * of four places or fewer never shows two alike on a screen; a random theme rolls up to six objects, and five
     * places in one tile -- about three random themes in a million, the first of them `random:23018`
     * (`StorefrontStreetTest`) -- is what this rules out rather than leaves to chance. The random sequence is
     * untouched: everything else about the theme is what it always was.
     */
    internal fun atMostFourPlaces(objects: List<StaticSceneObject>): List<StaticSceneObject> {
        var places = 0
        return objects.map { o ->
            if (!StorefrontStreet.isPlace(o)) return@map o
            places++
            if (places <= StorefrontStreet.RUN) o
            else o.copy(depthFraction = o.depthFraction * SceneSpace.BUILDING_TOWER_MAX_DEPTH * 0.999f)
        }
    }

    /**
     * What a random theme's street is born with, without its cars' colours: its static objects, as [generateLayout]
     * places them, and how many cars it rolls. Reads no colour, so it runs on the JVM for every id, where
     * [generateLayout] needs Android's HSV for a theme of two cars. What the catalogue gives a street born without a
     * category starts off ([born] in `defaultCustomizationFor`, `DESIGN_NOTES.md` decisions 102 and 104).
     */
    internal class Born(val staticObjects: List<StaticSceneObject>, val carCount: Int, internal val rnd: Random)

    /**
     * The street [themeId] is born with ([Born]), or with the month's [salt] ([SceneDay.monthSalt]) the street it is made
     * again with that month; the random sequence is [generateLayout]'s, which goes on from it.
     */
    internal fun born(themeId: String, salt: Int = 0): Born {
        // XOR a constant so the layout's random sequence diverges from the theme's, even though
        // both start from the same seed — avoids the two generators "rhyming" (e.g. always
        // picking the first object when the theme also picked its first hue option).
        val rnd = Random(seedOf(themeId) xor 0x5EED xor salt)

        val objectCount = rnd.nextInt(3, 7)
        val staticObjects = (0 until objectCount).map {
            StaticSceneObject(
                type = OBJECT_POOL.random(rnd),
                // The full 0..1 range: SceneSpace places the object band above the road by
                // construction, so no depth is painted over by the road and none needs a cap.
                depthFraction = rnd.nextFloat(),
                tileFractionX = rnd.nextFloat(),
                // A relative size variation around 1, not a size -- see StaticSceneObject.scale.
                // The chaos themes get a wider spread than the built-in ones on purpose.
                scale = 0.82f + rnd.nextFloat() * 0.36f,
            )
        }

        val carCount = rnd.nextInt(0, 3)
        return Born(atMostFourPlaces(staticObjects), carCount, rnd)
    }

    /**
     * [themeId]'s street: with the month's [salt] ([SceneDay.monthSalt]) its static objects are the month's ([born]); its
     * cars are always those it was born with, rolled on from the sequence of salt 0.
     */
    fun generateLayout(themeId: String, accentColor: Int, salt: Int = 0): SceneObjectLayout {
        val born = born(themeId)
        val rnd = born.rnd
        val placed = if (salt == 0) born.staticObjects else born(themeId, salt).staticObjects
        val rolled = (0 until born.carCount).map { index ->
            // Lane, speed and direction are the canonical ones, not rolls of their own. A random
            // lane y would put chaos-theme cars on a band of their own that the road would then be
            // stretched to cover, and a random speed inside a lane is what makes a queue collapse into a
            // pack. What stays random here is what the chaos themes are actually for: how many
            // cars there are, what colour they are and what type.
            val nearLane = index % 2 == 0
            CarObject(
                laneYFraction = if (nearLane) SceneSpace.ROAD_LANE_NEAR_Y_FRACTION else SceneSpace.ROAD_LANE_FAR_Y_FRACTION,
                speedFraction = if (nearLane) SceneSpace.CAR_SPEED_NEAR else SceneSpace.CAR_SPEED_FAR,
                startDelaySeconds = SceneObjectCatalog.CAR_LOOP_ENTRY_PROGRESS +
                    SceneObjectCatalog.CAR_LOOP_SPAN * (index / 2) / SceneObjectCatalog.CAR_SLOTS_PER_LANE,
                color = if (index == 0) accentColor else hsv(rnd.nextFloat() * 360f, 0.55f, 0.85f),
                reverse = !nearLane,
                type = if (rnd.nextFloat() < 0.75f) CarType.PLAIN else CarType.entries.random(rnd),
            )
        }

        // The per-type cap is applied *after* the roll rather than in place of it, so the random
        // sequence this generator consumes is the same as without it and a chaos theme keeps its
        // colours. Two fire engines in a two-car theme is the same defect the catalogue's own
        // cap closes, and a chaos theme is where it would read worst.
        // See `SceneObjectCatalog.capSpecialsToOnePerType`.
        val capped = SceneObjectCatalog.capSpecialsToOnePerType(rolled.map { it.type })
        val cars = rolled.mapIndexed { index, car -> car.copy(type = capped[index]) }

        return SceneObjectLayout(staticObjects = placed, cars = cars)
    }
}
