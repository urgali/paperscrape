package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **At a fixed hour the location does not count** (decision 41): the
 * scene draws the default 6:00 and 20:00 and the wallpaper asks the phone for
 * nothing, so the Location row's grey "Available while the scene follows real time" is true.
 *
 * The rules are [SolarDaySchedule.sceneDay] and [SolarDaySchedule.onTick] (`SolarDayScheduleTest`); this
 * holds the engine to calling them, on its source -- the engine is a `WallpaperService` inner class the
 * JVM cannot build, the reasoning `WeatherLoopVisibilityTest` gives. Lines are compared whole, trimmed and with
 * their comments taken off.
 */
class FixedHourIgnoresLocationTest {

    private val engine: String by lazy {
        var dir: File? = File(".").absoluteFile
        val suffix = "src/main/kotlin/com/paperscrape/livewallpaper/engine/PaperWallpaperService.kt"
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val f = File(dir, "$prefix$suffix")
                if (f.isFile) return@lazy f.readText()
            }
            dir = dir.parentFile
        }
        error("not found")
    }

    /** The engine's lines, trimmed, a line comment cut and a KDoc or block comment line dropped. */
    private val code: List<String> by lazy {
        engine.lines().map { it.substringBefore("//").trim() }
            .filterNot { it.isEmpty() || it.startsWith("*") || it.startsWith("/*") }
    }

    /** `renderScene`, from its header to the brace that closes it, as [code]. */
    private val renderScene: List<String> by lazy {
        val start = code.indexOfFirst { it.startsWith("private fun renderScene(") }
        assertTrue("the engine draws its frames in renderScene", start >= 0)
        var depth = 0
        var end = start
        while (true) {
            depth += code[end].count { it == '{' } - code[end].count { it == '}' }
            if (depth == 0) break
            end++
        }
        code.subList(start, end + 1)
    }

    @Test
    fun `the frame draws the scene day, never the held one directly`() {
        val render = renderScene
        val drawAt = render.indexOfFirst { it.startsWith("renderer?.draw(") }
        assertTrue("renderScene hands the frame to the renderer", drawAt > 0)
        val frame = render.subList(0, drawAt).joinToString("\n")
        assertTrue(render.contains("val today = SolarDaySchedule.sceneDay(current.syncWithRealTime, held.day)"))
        // ...from the same read of the settings as the hour, so one frame cannot mix the two.
        assertTrue(render.contains("val current = settings"))
        assertTrue(render.contains("current.fixedHour"))
        // ...and from one read of the sun times, the hour's offset with them (SolarDaySchedule.sceneHour).
        assertEquals("the sun times are read once a frame", 1, Regex("""\bsunTimes\b""").findAll(frame).count())
        assertEquals("the day reaches the frame only through sceneDay", 1, Regex("""\bheld\.day\b""").findAll(frame).count())
        assertEquals("never the held day directly", 0, Regex("""\bsolarDay\b""").findAll(frame).count())
    }

    @Test
    fun `a settings change at a fixed hour asks the phone for nothing`() {
        val lines = engine.lines().map { it.trim() }
        val ask = lines.indexOf("if (!solarDay.hasFix && newSettings.syncWithRealTime) {")
        assertTrue("the collector asks only while the scene follows real time", ask >= 0)
        assertEquals(
            listOf("collectorSearch.startUnlessRunning(scope, requestedSource) {", "refreshDeviceFix(requestedSource)"),
            lines.subList(ask + 1, ask + 3),
        )
    }

    @Test
    fun `the loop tells the schedule whether the scene follows real time`() {
        assertTrue(code.contains("followRealTime = settings.syncWithRealTime,"))
    }
}
