package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A vehicle leaves the screen only once it has left the screen.
 *
 * [SceneObjectRenderer.vehicleEdgeMarginPx] is the widest vehicle's half at the near lane, the bus
 * or the fire engine (decision 123), plus a tenth, so it scales with the viewport; 120 canvas pixels
 * ([SceneObjectRenderer.LEGACY_EDGE_MARGIN_PX]) is its floor. A flat 120 alone would be crossed by
 * the bus's scaled half-width from about 1860 px of screen height, and by the fire engine's from about
 * 2770 px, and the far end of a vehicle would still be on screen when its copy is declared gone.
 */
class VehicleEdgeMarginTest {

    private fun fireTruckHalfPx(screenHeight: Float): Float =
        SceneObjectRenderer.FIRE_TRUCK_HALF_WIDTH_UNITS *
            SceneSpace.FIRE_TRUCK_BASE_SCALE *
            SceneSpace.perspectiveScaleAt(SceneSpace.ROAD_LANE_NEAR_Y_FRACTION) *
            SceneSpace.sceneScale(screenHeight)

    private fun busHalfPx(screenHeight: Float): Float =
        CarShell.BUS.lengthUnits / 2f *
            SceneSpace.CAR_BASE_SCALE *
            SceneSpace.perspectiveScaleAt(SceneSpace.ROAD_LANE_NEAR_Y_FRACTION) *
            SceneSpace.sceneScale(screenHeight)

    @Test
    fun `the margin clears the widest vehicle, the bus or the fire engine, at every plausible viewport`() {
        // Including two nobody sells, because that is the point: the rule holds rather than the
        // number happening to be big enough.
        for (height in listOf(800f, 1920f, 2340f, 2400f, 3200f, 3900f, 4800f)) {
            val margin = SceneObjectRenderer.vehicleEdgeMarginPx(height)
            val widestHalf = maxOf(fireTruckHalfPx(height), busHalfPx(height))
            assertTrue(
                "at ${height}px the margin $margin does not clear a ${widestHalf}px half-width",
                margin > widestHalf,
            )
        }
    }

    @Test
    fun `the flat 120 does not clear the fire engine at 3900 px`() {
        // Why the margin scales: at 3900 px the fire engine's half-width alone is past the floor. If
        // this fails, the vehicle artwork or the scale table changed and the margin should be revisited.
        assertTrue(
            "a flat 120px margin should be too small at 3900px -- half-width is ${fireTruckHalfPx(3900f)}",
            fireTruckHalfPx(3900f) > SceneObjectRenderer.LEGACY_EDGE_MARGIN_PX,
        )
    }

    @Test
    fun `at 2340 and 2400 px the bus decides the margin, at 1440 px the floor does`() {
        // At 2340 and 2400 px the bus's half at the near lane is past the floor, so the margin every vehicle enters and
        // leaves at is the bus's half plus a tenth; on a 720 x 1440 screen the derived value is under the floor.
        for (height in listOf(2340f, 2400f)) {
            assertTrue(
                "at ${height}px the bus's half ${busHalfPx(height)} must be past the floor",
                busHalfPx(height) > SceneObjectRenderer.LEGACY_EDGE_MARGIN_PX,
            )
            assertEquals(
                "the margin at ${height}px must be the bus's half plus a tenth",
                busHalfPx(height) * 1.1f,
                SceneObjectRenderer.vehicleEdgeMarginPx(height),
                0.001f,
            )
        }
        assertEquals(
            "the margin at 1440px must be the floor, 120",
            SceneObjectRenderer.LEGACY_EDGE_MARGIN_PX,
            SceneObjectRenderer.vehicleEdgeMarginPx(1440f),
            0.001f,
        )
    }

    @Test
    fun `the declared half-width matches the artwork`() {
        val truck = java.io.File(drawableDir(), "firetruck_body.png")
        val width = javax.imageio.ImageIO.read(truck).width / SpriteBlitter.SPRITE_PIXELS_PER_UNIT
        assertEquals(
            "FIRE_TRUCK_HALF_WIDTH_UNITS must be half of firetruck_body's canvas",
            width / 2f,
            SceneObjectRenderer.FIRE_TRUCK_HALF_WIDTH_UNITS,
            0.001f,
        )
    }

    private fun drawableDir(): java.io.File {
        var dir: java.io.File? = java.io.File(".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = java.io.File(dir, prefix + "src/main/res/drawable-nodpi")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        error("could not locate src/main/res/drawable-nodpi")
    }
}
