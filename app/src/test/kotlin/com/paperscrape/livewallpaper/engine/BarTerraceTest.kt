package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/**
 * **The tables before the bar and its shop window** (decision 136, [BarTerrace]): nobody appears or disappears but at the
 * door (decision 59), nobody jumps, the seated get up and walk back in when it rains or the bar closes, in
 * the rain a customer stands at each table's window, and shut nobody is out nor at the glass.
 */
class BarTerraceTest {

    /** The chairs' and the window's answers, read as a renderer reads them ([BarTerrace.Reading]). */
    private val bar = BarTerrace.Reading()

    private val door = 14f
    private val doorW = 12f
    private val dt = 0.1

    /** A day of a bar in the rain now and then and shut now and then, frame by frame (every 0.1 s). */
    private class Weather(seed: Long) {
        private val random = Random(seed)
        private val changes = ArrayList<Pair<Double, Int>>()
        init {
            var t = 0.0
            while (t < 6 * 3600.0) {
                t += 30.0 + random.nextDouble() * 1800.0
                changes += t to random.nextInt(4) // 0 dry and open, 1 raining, 2 shut, 3 shut in the rain
            }
        }
        fun stateAt(t: Double): Int {
            var s = 0
            for ((at, state) in changes) if (at <= t) s = state else break
            return s
        }
    }

    @Test
    fun `nobody appears or disappears but at the door, nobody jumps, and out of use the chairs empty by walking in`() {
        var walksIn = 0
        var sat = 0
        var cups = 0
        var sittingFrames = 0
        val families = IntArray(4)
        for (seed in listOf(3, 77, 1201, -5)) {
            val weather = Weather(seed.toLong())
            val terrace = BarTerrace.Flips()
            val wasThere = BooleanArray(BarTerrace.CHAIRS)
            val lastX = FloatArray(BarTerrace.CHAIRS)
            val lastWho = IntArray(BarTerrace.CHAIRS)
            var outOfUseFor = 0.0
            var t = 0.0
            var frame = 0L
            while (t < 6 * 3600.0) {
                t = ++frame * dt
                val w = weather.stateAt(t)
                val open = w < 2
                val dry = w % 2 == 0
                terrace.update(open && dry, t, cut = false)
                outOfUseFor = if (open && dry) 0.0 else outOfUseFor + dt
                for (c in 0 until BarTerrace.CHAIRS) {
                    val state = bar.chair(t, seed, c, door, doorW, terrace)
                    val there = state != BarTerrace.NOBODY
                    // The first frame is how the scene starts, not an arrival.
                    if (frame > 1 && there && !wasThere[c]) {
                        assertTrue("seed $seed chair $c at $t: came out at ${bar.x}, not the door", abs(bar.x - door) < 1.5f)
                    }
                    if (!there && wasThere[c]) {
                        assertTrue("seed $seed chair $c at $t: gone at ${lastX[c]}, not the door", abs(lastX[c] - door) < 1.5f)
                        walksIn++
                    }
                    if (there && wasThere[c]) {
                        assertEquals("seed $seed chair $c at $t: the person changed while out", lastWho[c], bar.who)
                        assertTrue("seed $seed chair $c at $t: jumped ${lastX[c]} -> ${bar.x}",
                            abs(bar.x - lastX[c]) <= BarTerrace.PACE * dt * 1.6 + 0.01)
                    }
                    if (state == BarTerrace.SITTING) {
                        sittingFrames++
                        if (bar.cup) cups++
                        assertTrue("seed $seed at $t: sitting out of use", open && dry)
                    }
                    if (there && !wasThere[c]) { sat++; families[bar.family]++ }
                    // Out of use for longer than any walk back: nobody out.
                    if (outOfUseFor > 8.0) assertFalse("seed $seed chair $c at $t: out while the terrace is not in use", there)
                    wasThere[c] = there
                    lastX[c] = bar.x
                    lastWho[c] = bar.who
                }
            }
        }
        assertTrue("customers came $sat times", sat > 200)
        assertTrue("walked back in $walksIn times", walksIn > 200)
        val cupShare = cups.toDouble() / sittingFrames
        assertTrue("the cup at the mouth $cupShare of the sitting", cupShare in 0.2..0.4)
        assertTrue("the families ${families.toList()}", families[0] > families[2] && families[1] > families[3] && families[2] > 0 && families[3] > 0)
    }

    @Test
    fun `the shop window - nobody appears or disappears but at the door, in the rain one at each table's window, shut nobody`() {
        val spots = floatArrayOf(-8f, -26f)
        var rainStands = 0
        var rainFrames = 0
        for (seed in listOf(3, 77, 1201, -5)) {
            val weather = Weather(seed.toLong() * 7)
            val terrace = BarTerrace.Flips()
            val hours = BarTerrace.Flips()
            val wasThere = BooleanArray(2)
            val lastX = FloatArray(2)
            var shutFor = 0.0
            var rainFor = 0.0
            var t = 0.0
            var frame = 0L
            while (t < 6 * 3600.0) {
                t = ++frame * dt
                val w = weather.stateAt(t)
                val open = w < 2
                val dry = w % 2 == 0
                hours.update(open, t, cut = false)
                terrace.update(open && dry, t, cut = false)
                shutFor = if (open) 0.0 else shutFor + dt
                rainFor = if (open && !dry) rainFor + dt else 0.0
                for (k in 0 until 2) {
                    val there = bar.customer(k, t, seed, spots[k], door, doorW, terrace, hours)
                    if (frame > 1 && there && !wasThere[k]) {
                        assertTrue("seed $seed window $k at $t: came in at ${bar.windowX}", abs(bar.windowX - door) < 1.5f)
                    }
                    if (!there && wasThere[k]) {
                        assertTrue("seed $seed window $k at $t: gone at ${lastX[k]}", abs(lastX[k] - door) < 1.5f)
                    }
                    if (there && wasThere[k]) {
                        assertTrue("seed $seed window $k at $t: jumped ${lastX[k]} -> ${bar.windowX}",
                            abs(bar.windowX - lastX[k]) <= BarTerrace.PACE * dt * 1.6 + 0.01)
                    }
                    if (shutFor > 8.0) assertFalse("seed $seed window $k at $t: at the glass while shut", there)
                    if (rainFor > 20.0) {
                        rainFrames++
                        if (there && bar.standing) rainStands++
                    }
                    wasThere[k] = there
                    lastX[k] = if (there) bar.windowX else lastX[k]
                }
            }
        }
        // In the rain, after the walks back in and to the window, a customer stands at each table's window.
        assertTrue("standing in the rain $rainStands of $rainFrames", rainFrames > 1000 && rainStands > rainFrames * 0.97)
    }

    /** Who is at the glass, as [bar] has just read it. */
    private class Seen(val there: Boolean, bar: BarTerrace.Reading) {
        val x = bar.windowX
        val look = bar.look
        val standing = bar.standing
        val facing = bar.windowFacing
    }

    /**
     * Around every beginning and end of the rain and of the opening, at many bars: whoever is at the glass or walking along it
     * goes on from where they were, the same person, and nobody comes or goes but at the door. In rain that comes back within
     * the minute too, before anybody has come out, and in rain of a few seconds.
     */
    @Test
    fun `at the shop window a change of weather or a closing moves nobody, brings nobody out of nothing and makes nobody another`() {
        val spots = floatArrayOf(-8f, -26f)
        var turnedBack = 0
        var seen = 0
        val wrong = ArrayList<String>()
        for (seed in 0 until 600) {
            val random = Random(seed.toLong() * 31 + 5)
            val terrace = BarTerrace.Flips()
            val hours = BarTerrace.Flips()
            terrace.update(true, 0.0, cut = false)
            hours.update(true, 0.0, cut = false)
            var at = 600.0
            var open = true
            var dry = true
            repeat(30) {
                at += when {
                    random.nextInt(4) == 0 -> 13.0 + random.nextDouble() * 40.0
                    !dry && open && it % 5 == 0 -> 0.5 + random.nextDouble() * 4.0
                    else -> 30.0 + random.nextDouble() * 900.0
                }
                if (random.nextInt(6) == 0) open = !open else dry = !dry
                // The frame before the change, then twelve seconds from it.
                val before = Array(2) { k -> Seen(bar.customer(k, at - dt, seed, spots[k], door, doorW, terrace, hours), bar) }
                hours.update(open, at, cut = false)
                terrace.update(open && dry, at, cut = false)
                for (k in 0 until 2) {
                    var there = before[k].there
                    var x = before[k].x
                    var look = before[k].look
                    val leaving = there && !before[k].standing && before[k].facing == 1
                    if (there) seen++
                    for (f in 0 until 120) {
                        val now = bar.customer(k, at + f * dt, seed, spots[k], door, doorW, terrace, hours)
                        val where = "seed $seed window $k, change $it, ${f * dt} s after"
                        if (now && !there && abs(bar.windowX - door) > 1.5f) wrong += "$where: came in at ${bar.windowX}"
                        if (!now && there && abs(x - door) > 1.5f) wrong += "$where: gone at $x"
                        if (now && there && abs(bar.windowX - x) > BarTerrace.PACE * dt * 1.6 + 0.01) wrong += "$where: jumped $x -> ${bar.windowX}"
                        if (now && there && bar.look != look) wrong += "$where: another person"
                        if (f == 60 && leaving && open && !dry && now && bar.standing) turnedBack++
                        there = now
                        x = bar.windowX
                        look = bar.look
                    }
                }
            }
        }
        assertEquals("${wrong.size} of $seen", emptyList<String>(), wrong.take(20))
        assertTrue("seen at a change $seen, turned back $turnedBack", seen > 5000 && turnedBack > 20)
    }

    @Test
    fun `a cut makes nobody walk - after an hour's jump the state is the new one at once`() {
        val terrace = BarTerrace.Flips()
        terrace.update(true, 100.0, cut = false)
        terrace.update(false, 200.0, cut = true)
        assertEquals(Double.NEGATIVE_INFINITY, terrace.since, 0.0)
        for (c in 0 until BarTerrace.CHAIRS) assertEquals(BarTerrace.NOBODY, bar.chair(200.05, 9, c, door, doorW, terrace))
    }

    /** Rain that stops and starts again in one moment (two frames with no time between) is one rain: the walks back in go on. */
    @Test
    fun `a stretch of use that lasts no time is none`() {
        var walking = 0
        for (seed in 0 until 40) {
            val once = BarTerrace.Flips()
            val twice = BarTerrace.Flips()
            for (f in listOf(once, twice)) {
                f.update(true, 0.0, cut = false)
                f.update(false, 1000.0, cut = false)
            }
            twice.update(true, 1000.0, cut = false)
            twice.update(false, 1000.0, cut = false)
            for (c in 0 until BarTerrace.CHAIRS) for (after in 0 until 10) {
                val state = bar.chair(1000.0 + after, seed, c, door, doorW, once)
                val x = bar.x
                assertEquals("seed $seed, chair $c, $after s after", state, bar.chair(1000.0 + after, seed, c, door, doorW, twice))
                if (state != BarTerrace.NOBODY) {
                    assertEquals(x, bar.x, 0f)
                    walking++
                }
            }
        }
        assertTrue("walking back in $walking", walking > 100)
    }

    @Test
    fun `the two tables stand on the side of the wall, a chair each side facing its table`() {
        // Door on the right of the middle: the tables to its left, the nearer 11 units from its edge, the other 22 further.
        assertEquals(14f - 6f - 11f, BarTerrace.tableX(0, 14f, 12f), 0f)
        assertEquals(14f - 6f - 33f, BarTerrace.tableX(1, 14f, 12f), 0f)
        assertEquals(-14f + 6f + 11f, BarTerrace.tableX(0, -14f, 12f), 0f)
        assertEquals(BarTerrace.tableX(0, 14f, 12f) - 7.5f, BarTerrace.chairX(0, 14f, 12f), 0f)
        assertEquals(1, BarTerrace.chairFacing(0))
        assertEquals(-1, BarTerrace.chairFacing(1))
    }

    /**
     * After the terrace goes back in use, a chair is taken only by a round that begins [BarTerrace.RESUME_SECONDS] after:
     * nobody comes out in the first six seconds, the time a customer at the window takes to walk back to the door.
     */
    @Test
    fun `back in use, nobody comes out in the first six seconds`() {
        var after = 0
        for (seed in 0 until 400) {
            val start = 5000.0 + seed * 37.3
            val flips = BarTerrace.Flips()
            flips.update(false, 0.0, false)
            flips.update(true, start, false)
            for (c in 0 until BarTerrace.CHAIRS) {
                var t = start
                while (t < start + BarTerrace.RESUME_SECONDS) {
                    assertEquals("seed $seed, chair $c, ${t - start} s after the use began", BarTerrace.NOBODY,
                        bar.chair(t, seed, c, door, doorW, flips))
                    t += 0.25
                }
                // Someone does come out soon after, at some chairs: the test sees rounds.
                t = start + BarTerrace.RESUME_SECONDS
                while (t < start + 400.0) {
                    if (bar.chair(t, seed, c, door, doorW, flips) != BarTerrace.NOBODY) { after++; break }
                    t += 1.0
                }
            }
        }
        assertTrue("nobody came out after the six seconds either: $after", after > 100)
    }

    /**
     * The bar's roster is given as the renderer is built ([SceneObjectRenderer]'s `storefronts`), with the bar's upper deal:
     * that deal is made before, or the first engine closes at its start (a `val` read before its initialiser is null).
     */
    @Test
    fun `the renderer makes the bar's upper deal before it gives the buildings their rosters`() {
        val lines = engineLines("SceneObjectRenderer.kt")
        val deal = lines.indexOf("private val barUpperDeal = NeighbourhoodComposer.Deal()")
        val storefronts = lines.indexOfFirst { it.startsWith("private val storefronts: Array<StaticRuntime>? =") }
        assertTrue("no bar deal", deal >= 0)
        assertTrue("no storefronts", storefronts >= 0)
        assertTrue("the bar's upper deal is made after the rosters are given", deal < storefronts)
    }

    /**
     * The tables are in use while the bar has its people and it neither rains nor snows (decision 136):
     * the renderer hands the terrace both, and the frame sets the snow beside the rain.
     */
    @Test
    fun `the customers go back in when it snows, as in the rain`() {
        assertTrue(engineLines("SceneObjectRenderer.kt").contains("terraceFlips.update(barIn && !rainingNow && !snowingNow, elapsed.seconds, settle)"))
        val frame = engineLines("PaperRenderer.kt")
        assertTrue(frame.contains("rainingNow = falls == PrecipitationLook.RAIN && intensity > 0f"))
        assertTrue(frame.contains("snowingNow = falls == PrecipitationLook.SNOW && intensity > 0f"))
        assertTrue(frame.contains("objectRenderer.rainingNow = rainingNow"))
        assertTrue(frame.contains("objectRenderer.snowingNow = snowingNow"))
    }

    /** The lines of the engine's source file [name], each trimmed and without its comment: the code, compared whole. */
    private fun engineLines(name: String): List<String> {
        val path = "src/main/kotlin/com/paperscrape/livewallpaper/engine/$name"
        var dir: java.io.File? = java.io.File(".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val file = java.io.File(dir, prefix + path)
                if (file.isFile) return file.readLines().map { it.substringBefore("//").trim() }
            }
            dir = dir.parentFile
        }
        error("could not locate $path")
    }
}
