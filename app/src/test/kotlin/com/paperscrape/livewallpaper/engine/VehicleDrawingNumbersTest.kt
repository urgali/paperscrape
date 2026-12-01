package com.paperscrape.livewallpaper.engine

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The vehicles' drawings and the renderer that places them are written in two languages: `tools/assets/vehicles/build_cars.py`
 * draws the cars' frames and the wheels (decision 121) with numbers of its own, and [SceneObjectRenderer] blits them with
 * its constants. These tests hold the two to one set of numbers -- the generator's constants against the renderer's, and the
 * drawings themselves where the renderer puts them: the wheel a disc of its radius about the point the renderer turns it on,
 * each pane's frame a band centred on the pane's edge.
 */
class VehicleDrawingNumbersTest {

    @Test
    fun `the generator draws with the renderer's numbers`() {
        val py = generatorConstants()
        assertEquals("the road under the wheels", SceneObjectRenderer.VEHICLE_GROUND_Y_UNITS, py.float("GROUND"), 0f)
        assertEquals("the wheels' radius", VehicleShapeTable.WHEEL_RADIUS_UNITS, py.float("WHEEL_R"), 0f)
        assertEquals("the fire engine's wheel radius", SceneObjectRenderer.FIRE_TRUCK_WHEEL_RADIUS_UNITS, py.float("FIRE_TRUCK_WHEEL_R"), 0f)
        assertEquals("the frame's half width", SceneObjectRenderer.CAR_FRAME_HALF_WIDTH_UNITS, py.float("FRAME_W"), 0f)
        assertEquals("the frame's colour", SceneObjectRenderer.CAR_FRAME_COLOUR, py.colour("FRAME"))
        assertEquals("the seated share", VehicleShapeTable.SEATED_SHARE, py.float("SEATED_SHARE"), 0f)
        assertEquals("the seated people's sill drop", VehicleShapeTable.SILL_DROP_UNITS, py.float("SILL_DROP"), 0f)
        assertEquals("the seated people's sill", SceneObjectRenderer.CAR_SILL_Y_UNITS, py.float("SILL") + py.float("SILL_DROP"), 1e-5f)
        // The seats' centre is three units ahead of the body's origin for the family the renderer's seats are measured on.
        val share = py.float("SEATED_SHARE")
        assertEquals("the driver's head", SceneObjectRenderer.CAR_HEAD_X_UNITS, 3f + (py.float("DRIVER_X") - 3f) * share, 1e-5f)
        assertEquals("the passenger's head", SceneObjectRenderer.CAR_PASSENGER_X_UNITS, 3f + (py.float("PASSENGER_X") - 3f) * share, 1e-5f)
    }

    /**
     * A wheel drawing is blitted at minus its reach about the point [SceneObjectRenderer.drawWheel] turns it on, so the disc
     * must be centred on the drawing and as large as the radius the renderer stands the wheel on: a drawing off centre would
     * wobble as it turns, one of another size would float above the road or sink into it. Its hub is the generator's share
     * of the tyre, and the two colours are the generator's.
     */
    @Test
    fun `each wheel drawing is a disc of its radius about its centre, with the generator's hub`() {
        val py = generatorConstants()
        for ((png, radius, reach) in listOf(
            Triple("vehicle_wheel", SceneObjectRenderer.CAR_WHEEL_RADIUS_UNITS, SceneObjectRenderer.CAR_WHEEL_SPRITE_REACH_UNITS),
            Triple("vehicle_wheel_fire_truck", SceneObjectRenderer.FIRE_TRUCK_WHEEL_RADIUS_UNITS, SceneObjectRenderer.FIRE_TRUCK_WHEEL_SPRITE_REACH_UNITS),
        )) {
            val image = drawing(png)
            val unit = SpriteBlitter.SPRITE_PIXELS_PER_UNIT
            var area = 0.0
            var sx = 0.0
            var sy = 0.0
            var hubReach = 0.0
            val counts = HashMap<Int, Int>()
            for (y in 0 until image.height) for (x in 0 until image.width) {
                val p = image.getRGB(x, y)
                val a = ((p ushr 24) and 0xFF) / 255.0
                area += a; sx += a * (x + 0.5); sy += a * (y + 0.5)
                if (a > 0.5 && ((p shr 16) and 0xFF) > 150) hubReach = maxOf(hubReach, hypot(x + 0.5 - reach * unit, y + 0.5 - reach * unit))
                if (a == 1.0) counts.merge(p and 0xFFFFFF, 1, Int::plus)
            }
            assertEquals("$png's disc is centred across", reach.toDouble(), sx / area / unit, 0.05)
            assertEquals("$png's disc is centred down", reach.toDouble(), sy / area / unit, 0.05)
            assertEquals("$png's disc is the radius the wheel stands on", radius.toDouble(), sqrt(area / PI) / unit, 0.05)
            assertEquals("$png's hub is the generator's share of the tyre", py.float("HUB_RATIO").toDouble(), hubReach / unit / radius, 0.02)
            val (tyre, hub) = counts.entries.sortedByDescending { it.value }.take(2).map { it.key or (0xFF shl 24) }
            assertEquals("$png's tyre is the generator's ink", py.colour("TYRE"), tyre)
            assertEquals("$png's hub is the generator's card", py.colour("HUB"), hub)
        }
    }

    /**
     * A car's frames drawing is blitted at its body's frames offset; across each pane edge, at the edge's middle, the frame's
     * paper must lie on the edge, [SceneObjectRenderer.CAR_FRAME_HALF_WIDTH_UNITS] each side of it: its opacity weighted
     * across the edge centred within a third of a unit, its width within two thirds of a unit of the frame's. A drawing moved
     * by two of its pixels (two thirds of a unit) fails it.
     */
    @Test
    fun `each car's frames drawing lies on its panes' edges`() {
        val w = SceneObjectRenderer.CAR_FRAME_HALF_WIDTH_UNITS
        val unit = SpriteBlitter.SPRITE_PIXELS_PER_UNIT
        var edges = 0
        for (shell in CarShell.entries) {
            if (shell.framesRes == NO_FRAMES_DRAWING) continue
            val png = "car_frames_" + shell.name.lowercase()
            val image = drawing(png)
            fun alphaAt(ux: Float, uy: Float): Double {
                val px = floor((ux - shell.framesXUnits) * unit).toInt()
                val py = floor((uy - shell.framesYUnits) * unit).toInt()
                if (px !in 0 until image.width || py !in 0 until image.height) return 0.0
                return ((image.getRGB(px, py) ushr 24) and 0xFF) / 255.0
            }
            for (pane in shell.panes) {
                val n = pane.size / 2
                val cx = (0 until n).map { pane[2 * it] }.average().toFloat()
                val cy = (0 until n).map { pane[2 * it + 1] }.average().toFloat()
                for (i in 0 until n) {
                    val ax = pane[2 * i]; val ay = pane[2 * i + 1]
                    val bx = pane[(2 * i + 2) % pane.size]; val by = pane[(2 * i + 3) % pane.size]
                    var nx = -(by - ay); var ny = bx - ax
                    val len = hypot(nx, ny)
                    nx /= len; ny /= len
                    if ((ax - cx) * nx + (ay - cy) * ny < 0f) { nx = -nx; ny = -ny }
                    val mx = (ax + bx) / 2f
                    val my = (ay + by) / 2f
                    var sum = 0.0
                    var weighted = 0.0
                    for (k in -4..4) {
                        val t = k / unit
                        val a = alphaAt(mx + nx * t, my + ny * t)
                        sum += a; weighted += a * t
                    }
                    val where = "$png, pane edge ($ax, $ay)-($bx, $by)"
                    assertTrue("$where: no frame across the edge", sum > 0.0)
                    assertEquals("$where: the frame is centred on the edge", 0.0, weighted / sum, 0.35)
                    assertEquals("$where: the frame is its width", 2.0 * w, sum / unit, 0.65)
                    edges++
                }
            }
        }
        assertTrue("every car's pane edges were measured", edges >= 25)
    }

    /**
     * `TwinAxleSpacingTest` stops its scan of the fire engine's wheel on the hub, whose share of the tyre it keeps as a number of
     * its own (the renderer draws a drawing, not a hub): that number is the generator's.
     */
    @Test
    fun `the twin axle test reads the generator's hub`() {
        val source = locate("src/androidTest/kotlin/com/paperscrape/livewallpaper/engine/TwinAxleSpacingTest.kt").readLines()
        val line = source.map { it.trim() }.single { it.startsWith("const val WHEEL_HUB_RATIO = ") }
        assertEquals("const val WHEEL_HUB_RATIO = ${generatorConstants().text("HUB_RATIO")}f", line)
    }

    private class Constants(private val values: Map<String, String>) {
        fun text(name: String): String = values[name] ?: error("build_cars.py has no $name")
        fun float(name: String): Float = text(name).toFloat()
        fun colour(name: String): Int = (0xFF000000 or text(name).trim('"').removePrefix("#").toLong(16)).toInt()
    }

    /** The module-level constants of `build_cars.py`: `NAME = value` and `A, B = x, y`, one line each. */
    private fun generatorConstants(): Constants {
        val values = HashMap<String, String>()
        val assignment = Regex("""^([A-Z][A-Z0-9_]*(?:\s*,\s*[A-Z][A-Z0-9_]*)*)\s*=\s*(.+)$""")
        for (line in locate("tools/assets/vehicles/build_cars.py").readLines()) {
            val m = assignment.matchEntire(line) ?: continue
            val names = m.groupValues[1].split(",").map { it.trim() }
            val parts = m.groupValues[2].split(",").map { it.trim() }
            if (names.size != parts.size) continue
            names.zip(parts).forEach { (k, v) -> values[k] = v }
        }
        return Constants(values)
    }

    private fun drawing(name: String): BufferedImage = ImageIO.read(locate("src/main/res/drawable-nodpi/$name.png"))

    private fun locate(suffix: String): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "$prefix$suffix")
                if (candidate.exists()) return candidate
            }
            dir = dir.parentFile
        }
        error("could not locate $suffix")
    }
}
