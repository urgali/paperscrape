package com.paperscrape.livewallpaper.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.platform.app.InstrumentationRegistry
import com.paperscrape.livewallpaper.weather.LiveWeatherSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Rain, snow and lightning measured against the world they fall through, on real pixels.
 *
 * ### Why both a floor and a ceiling, on four viewports
 *
 * One bound alone lets the effect go wrong the other way: a floor alone, that rain covers *at
 * least* a share of a phone frame, is met by making every drop three times longer, until a
 * raindrop is **1.15 times the height of the pedestrian beside it**. And an effect sized in
 * absolute pixels looks correct at 360x800 and is invisible at 1080x2424.
 *
 * So every size here is checked **at four viewport sizes** and bounded **above and below**,
 * against something in the scene rather than against a share of the frame: a pedestrian for the
 * falling particles, the painted skyline for the bolt. How much falls is bounded on both sides at
 * the same four sizes.
 *
 * ### What "Location off, Live Weather off" means at this layer
 *
 * Exactly `liveWeatherOverride == null`. The service clears the snapshot when Live Weather is off
 * and never fetches one without a location, so location-off, location-on-but-weather-off and
 * weather-on-with-nowhere-to-check all arrive here as the same state.
 */
class PrecipitationPixelTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    /** The four viewports: the golden frame, a mid phone, a Pixel 9, and a tall flagship. */
    private val viewports = listOf(360 to 800, 720 to 1600, 1080 to 2424, 1440 to 3200)

    private fun scene(
        precipitation: Boolean = true,
        type: PrecipitationType = PrecipitationType.RAIN,
        intensity: Float = 0.5f,
        clouds: Boolean = true,
        people: Boolean? = null,
        buildings: Boolean? = null,
        live: LiveWeatherSnapshot? = null,
    ) = GoldenScene(
        name = "precipitation", dayPhase = GoldenScene.day(), themeId = "sunset", weather = live,
        customise = { c ->
            c.copy(
                clouds = c.clouds.copy(visible = clouds),
                people = people?.let { c.people.copy(visible = it, density = 1f) } ?: c.people,
                buildings = buildings?.let { c.buildings.copy(visible = it, density = 1f) } ?: c.buildings,
                precipitation = c.precipitation.copy(
                    visible = precipitation, type = type, intensity = intensity,
                ),
            )
        },
    )

    private fun renderAt(w: Int, h: Int, scene: GoldenScene): Bitmap {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val target = CanvasSceneTarget()
        target.bind(Canvas(bitmap))
        val renderer = PaperRenderer(w, h, context)
        scene.configure(renderer)
        renderer.draw(target, scene.dayPhase, SceneTime(scene.sceneSeconds), 0f)
        target.unbind()
        return bitmap
    }

    private fun maskOf(a: Bitmap, b: Bitmap, w: Int, h: Int): Array<BooleanArray> {
        val m = Array(h) { BooleanArray(w) }
        // A row of each frame at a time, read whole into two arrays used for every row: one call a row, not two a pixel.
        val row = IntArray(w)
        val otherRow = IntArray(w)
        for (y in 0 until h) {
            a.getPixels(row, 0, w, 0, y, w, 1)
            b.getPixels(otherRow, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val p = row[x]
                val q = otherRow[x]
                val d = maxOf(
                    abs(((p shr 16) and 0xFF) - ((q shr 16) and 0xFF)),
                    abs(((p shr 8) and 0xFF) - ((q shr 8) and 0xFF)),
                    abs((p and 0xFF) - (q and 0xFF)),
                )
                m[y][x] = d > 6
            }
        }
        return m
    }

    /** The tallest run of changed pixels in any column: a figure's height, a building's height. */
    private fun tallest(m: Array<BooleanArray>, w: Int, h: Int): Int {
        var best = 0
        for (x in 0 until w) {
            var run = 0
            for (y in 0 until h) if (m[y][x]) { run++; if (run > best) best = run } else run = 0
        }
        return best
    }

    private class Particles(val count: Int, val medianHeight: Int, val medianWidth: Int)

    /** Connected components of the effect layer: one blob is one drop or one flake. */
    private fun particles(m: Array<BooleanArray>, w: Int, h: Int): Particles {
        val seen = Array(h) { BooleanArray(w) }
        val heights = ArrayList<Int>()
        val widths = ArrayList<Int>()
        val sy = IntArray(w * h)
        val sx = IntArray(w * h)
        for (y0 in 0 until h) for (x0 in 0 until w) {
            if (!m[y0][x0] || seen[y0][x0]) continue
            var top = 0
            sy[0] = y0; sx[0] = x0; top = 1; seen[y0][x0] = true
            var minY = y0; var maxY = y0; var minX = x0; var maxX = x0; var n = 0
            while (top > 0) {
                top--
                val cy = sy[top]; val cx = sx[top]; n++
                if (cy < minY) minY = cy
                if (cy > maxY) maxY = cy
                if (cx < minX) minX = cx
                if (cx > maxX) maxX = cx
                for (dy in -1..1) for (dx in -1..1) {
                    val ny = cy + dy; val nx = cx + dx
                    if (ny in 0 until h && nx in 0 until w && m[ny][nx] && !seen[ny][nx]) {
                        seen[ny][nx] = true; sy[top] = ny; sx[top] = nx; top++
                    }
                }
            }
            if (n >= 6) { heights.add(maxY - minY + 1); widths.add(maxX - minX + 1) }
        }
        heights.sort(); widths.sort()
        return Particles(
            heights.size,
            if (heights.isEmpty()) 0 else heights[heights.size / 2],
            if (widths.isEmpty()) 0 else widths[widths.size / 2],
        )
    }

    private fun coverage(m: Array<BooleanArray>, w: Int, h: Int): Double {
        var n = 0
        for (y in 0 until h) for (x in 0 until w) if (m[y][x]) n++
        return n.toDouble() / (w * h)
    }

    /**
     * The 6x12 grid from the clouds' band to the bottom of the screen: the share of its cells some rain reaches and the widest
     * run of dry cells in a row, counted over the rows wholly above [bottomY]; the grid itself, a
     * row of `#` and `.` a row; and how many of its rows no rain reaches at all.
     */
    private class Spread(val occupancy: Double, val biggestHole: Int, val grid: String, val dryRows: Int)

    private fun spreadOf(m: Array<BooleanArray>, w: Int, h: Int, bottomY: Int): Spread {
        val bandTop = CloudBand.precipitationOriginY(w, h, SceneCustomization.DEFAULT.sky.sunCloudHeight).toInt()
        val cols = 6
        val rows = 12
        val cellW = w / cols
        val cellH = (h - bandTop) / rows
        var occupied = 0
        var counted = 0
        var biggestHole = 0
        var dryRows = 0
        val grid = StringBuilder()
        for (r in 0 until rows) {
            if (r > 0) grid.append(' ')
            val counts = bandTop + (r + 1) * cellH <= bottomY
            var run = 0
            var rowAny = false
            for (c in 0 until cols) {
                var any = false
                var y = bandTop + r * cellH
                outer@ while (y < bandTop + (r + 1) * cellH) {
                    var x = c * cellW
                    while (x < (c + 1) * cellW) {
                        if (m[y][x]) { any = true; break@outer }
                        x++
                    }
                    y++
                }
                grid.append(if (any) '#' else '.')
                if (any) rowAny = true
                if (!counts) continue
                counted++
                if (any) { occupied++; run = 0 } else { run++; if (run > biggestHole) biggestHole = run }
            }
            if (!rowAny) dryRows++
        }
        return Spread(occupied.toDouble() / counted.coerceAtLeast(1), biggestHole, grid.toString(), dryRows)
    }

    /** The tallest pedestrian actually painted: the yardstick a falling particle answers to. */
    private fun pedestrianPx(w: Int, h: Int): Int = pedestrians.getOrPut(w to h) {
        val without = renderAt(w, h, scene(precipitation = false, people = false))
        val with = renderAt(w, h, scene(precipitation = false, people = true))
        tallest(maskOf(without, with, w, h), w, h)
    }

    /**
     * What [type] adds to the dry frame of one viewport: its particles, the share of the frame they cover, and their
     * [Spread] over the grid, counted above the street's band ([SceneSpace.OBJECT_BAND_TOP_Y_FRACTION]).
     */
    private class Effect(val particles: Particles, val coverage: Double, val spread: Spread)

    private data class EffectKey(val w: Int, val h: Int, val type: PrecipitationType, val clouds: Boolean)

    private fun effect(w: Int, h: Int, type: PrecipitationType, clouds: Boolean = true): Effect =
        effects.getOrPut(EffectKey(w, h, type, clouds)) {
            val dry = renderAt(w, h, scene(precipitation = false, clouds = clouds))
            val wet = renderAt(w, h, scene(type = type, clouds = clouds))
            val m = maskOf(dry, wet, w, h)
            Effect(particles(m, w, h), coverage(m, w, h), spreadOf(m, w, h, (h * SceneSpace.OBJECT_BAND_TOP_Y_FRACTION).toInt()))
        }

    // -- rain ------------------------------------------------------------------------------------

    /**
     * **The two bounds together.** A raindrop must be clearly smaller than a pedestrian and
     * clearly not nothing, on every viewport.
     *
     * The median streak is about 0.40 of the tallest painted pedestrian; drops three times longer
     * measured 1.13, and drops sized in absolute pixels 0.11 on the largest viewport. The band
     * below refuses both.
     */
    @Test
    fun aRaindropIsSmallerThanAPedestrianAndBiggerThanNothing() {
        for ((w, h) in viewports) {
            val person = pedestrianPx(w, h)
            val p = effect(w, h, PrecipitationType.RAIN).particles
            val ratio = p.medianHeight.toDouble() / person
            println("MEASURE ${w}x$h rain median ${p.medianHeight}px / pedestrian ${person}px = %.3f".format(ratio))
            assertTrue("no rain at all on ${w}x$h", p.count > 0)
            assertTrue(
                "a raindrop is $ratio of a pedestrian on ${w}x$h -- too large",
                ratio <= 0.62,
            )
            assertTrue(
                "a raindrop is $ratio of a pedestrian on ${w}x$h -- too small to see",
                ratio >= 0.20,
            )
        }
    }

    /** Presence, bounded on both sides: enough ink to read, not so much it is a curtain of sticks. */
    @Test
    fun rainCoversAConsistentShareOfEveryViewport() {
        for ((w, h) in viewports) {
            val cov = effect(w, h, PrecipitationType.RAIN).coverage
            println("MEASURE ${w}x$h rain coverage %.4f%%".format(cov * 100))
            assertTrue("rain covers only ${cov * 100}% of ${w}x$h", cov >= 0.0015)
            assertTrue("rain covers ${cov * 100}% of ${w}x$h -- far too much", cov <= 0.0060)
        }
    }

    /**
     * **Density, which drops made longer only seem to give.** The curtain has to be
     * spread across the frame, not bunched: at the shipped pool the swept frames filled 86 % of a
     * 6x12 grid with no dry hole wider than two of six columns; at a pool of 90 they filled 46 %
     * and left holes four columns wide. Judged above the street's band: each drop stops on the
     * ground of its own distance, as many landing on each screen row from there down (decision 138),
     * so a row below that line is crossed only by the drops that land lower and thins out towards
     * the bottom of the screen by design -- and still no row of the whole grid stays dry.
     */
    @Test
    fun rainIsSpreadAcrossTheFrameRatherThanBunched() {
        for ((w, h) in viewports) {
            val spread = effect(w, h, PrecipitationType.RAIN).spread
            val grid = spread.grid
            println("MEASURE ${w}x$h rain occupancy %.0f%% biggest hole ${spread.biggestHole} dry rows ${spread.dryRows} rows $grid".format(spread.occupancy * 100))
            assertTrue("rain fills only ${spread.occupancy * 100}% of the grid above the street on ${w}x$h (rows $grid)", spread.occupancy >= 0.70)
            assertTrue("rain leaves a dry hole ${spread.biggestHole} columns wide above the street on ${w}x$h (rows $grid)", spread.biggestHole <= 3)
            assertEquals("rows no rain reaches on ${w}x$h (rows $grid)", 0, spread.dryRows)
        }
    }

    // -- snow ------------------------------------------------------------------------------------

    /** A flake is judged on width, being round, and is bounded at a head's share of the tallest pedestrian, not at the figure. */
    @Test
    fun aSnowflakeIsSmallerThanAHeadAndBiggerThanNothing() {
        for ((w, h) in viewports) {
            val person = pedestrianPx(w, h)
            val p = effect(w, h, PrecipitationType.SNOW).particles
            val ratio = p.medianWidth.toDouble() / person
            println("MEASURE ${w}x$h snow median ${p.medianWidth}px / pedestrian ${person}px = %.3f".format(ratio))
            assertTrue("no snow at all on ${w}x$h", p.count > 0)
            assertTrue("a snowflake is $ratio of a pedestrian on ${w}x$h -- too large", ratio <= 0.28)
            assertTrue("a snowflake is $ratio of a pedestrian on ${w}x$h -- too small", ratio >= 0.07)
        }
    }

    @Test
    fun snowCoversAConsistentShareOfEveryViewport() {
        for ((w, h) in viewports) {
            val cov = effect(w, h, PrecipitationType.SNOW).coverage
            println("MEASURE ${w}x$h snow coverage %.4f%%".format(cov * 100))
            assertTrue("snow covers only ${cov * 100}% of ${w}x$h", cov >= 0.0015)
            assertTrue("snow covers ${cov * 100}% of ${w}x$h -- far too much", cov <= 0.0070)
        }
    }

    // -- lightning ---------------------------------------------------------------------------------

    /**
     * **A bolt never out-tops the skyline it strikes behind.**
     *
     * The oracle is the *painted* building, not the size table: a tower is 16.8 m but is drawn far
     * back, where perspective shrinks it, so a bolt that measures taller than anything in the scene
     * can look defensible by the metres. Measured on 1080x2424 the tallest painted
     * building is 288 px, which a bolt sized by the size table's metres (325 px) out-tops.
     *
     * The bolt itself fires off an unseeded timer, so the *constant* is compared rather than a
     * captured strike -- which is the stronger check anyway, since it bounds every roll rather
     * than the one that happened to be caught.
     */
    @Test
    fun aLightningBoltNeverOutTopsThePaintedSkyline() {
        for ((w, h) in viewports) {
            val without = renderAt(w, h, scene(precipitation = false, people = false, buildings = false))
            val with = renderAt(w, h, scene(precipitation = false, people = false, buildings = true))
            val building = tallest(maskOf(without, with, w, h), w, h)
            val tallestBolt = h * (PaperRenderer.LIGHTNING_BOLT_MIN_HEIGHT_FRACTION +
                PaperRenderer.LIGHTNING_BOLT_HEIGHT_SPREAD_FRACTION)
            val ratio = tallestBolt / building
            println("MEASURE ${w}x$h bolt %.0fpx / building ${building}px = %.3f".format(tallestBolt, ratio))
            assertTrue("no building painted on ${w}x$h", building > 0)
            assertTrue(
                "the tallest bolt is $ratio of the tallest painted building on ${w}x$h",
                ratio <= 0.85f,
            )
            assertTrue("the bolt has shrunk to nothing on ${w}x$h", ratio >= 0.25f)
        }
    }

    // -- the state contract ---------------------------------------------------------------------

    /**
     * **No rain without clouds** (decision 98): with the cloud layer off the frame is the dry one: no pixel differs from it by
     * more than [maskOf]'s threshold.
     */
    @Test
    fun noRainFallsWithTheCloudLayerSwitchedOff() {
        val off = effect(1080, 2424, PrecipitationType.RAIN, clouds = false)
        assertTrue(
            "rain with the clouds off: ${off.particles.count} drops, ${off.coverage * 100}% of the frame",
            off.particles.count == 0 && off.coverage == 0.0,
        )
        val on = effect(1080, 2424, PrecipitationType.RAIN, clouds = true)
        assertTrue("no rain with the clouds on either: the check above is about nothing", on.particles.count > 0 && on.coverage > 0.0)
    }

    @Test
    fun rainFromLiveWeatherIsOnScreenToo() {
        val raining = LiveWeatherSnapshot(
            precipitationType = PrecipitationType.RAIN, precipitationIntensity = 0.5f,
            cloudCoverFraction = 0.9f, isThunderstorm = false, fetchedAtMillis = 0L,
        )
        val dry = renderAt(1080, 2424, scene(precipitation = false, live = raining.copy(
            precipitationType = null, precipitationIntensity = 0f,
        )))
        val wet = renderAt(1080, 2424, scene(precipitation = false, live = raining))
        val m = maskOf(dry, wet, 1080, 2424)
        assertTrue("Live Weather's rain is not on screen", coverage(m, 1080, 2424) > 0.0015)
    }

    @Test
    fun intensityStillGovernsHowMuchFalls() {
        val dry = renderAt(1080, 2424, scene(precipitation = false))
        fun cov(i: Float): Double = coverage(maskOf(dry, renderAt(1080, 2424, scene(intensity = i)), 1080, 2424), 1080, 2424)
        assertTrue("heavier rain is not heavier", cov(1f) > cov(0.15f) * 2)
    }

    private companion object {
        /**
         * Each viewport's measures, worked out by the first test that asks for them and read by the others in any order:
         * every frame here comes from a fresh renderer of a fixed scene, its rain and snow seeded, so a second render is the
         * same frame. Only the numbers are kept, never a bitmap or a mask.
         */
        val effects = HashMap<EffectKey, Effect>()
        val pedestrians = HashMap<Pair<Int, Int>, Int>()
    }
}
