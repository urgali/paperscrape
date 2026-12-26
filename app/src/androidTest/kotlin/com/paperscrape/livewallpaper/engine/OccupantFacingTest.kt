package com.paperscrape.livewallpaper.engine

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.paperscrape.livewallpaper.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.sign

/**
 * **Every occupant looks the way their vehicle is going.**
 *
 * The seated artwork is drawn three-quarter with the hair toward -x,
 * so the face looks toward +x of its canvas, and +x in a vehicle's local frame is its rear. Drawn
 * as it is, every occupant would ride facing the boot, in both directions equally: the bust is
 * mirrored (`SceneObjectRenderer.drawSeatedOccupant`, `scale(-scale, scale)`). On a cabin with
 * symmetric clearance the reversal would be invisible to every other test and every golden.
 *
 * This asserts it end to end, from the three things that decide it and nothing else:
 *
 * - **which way the vehicle travels**, read off two frames of the real renderer a second apart;
 * - **which way the artwork faces**, read off the adult seated heads' own hair masks -- the hair
 *   mass behind the eye axis is the back of the head;
 * - **which way the bust is blitted**, read off the transform in force when the renderer draws it,
 *   recorded through a `SceneCanvas` that keeps the matrix.
 *
 * Taking the mirror away turns every one of the eight runs below red: four vehicle types, each way.
 */
@RunWith(AndroidJUnit4::class)
class OccupantFacingTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun everyOccupantLooksTheWayItsVehicleIsGoing() {
        val artFacing = artworkFacing()
        for (type in listOf(CarType.PLAIN, CarType.TAXI, CarType.POLICE, CarType.FIRE_TRUCK)) {
            val travels = mutableListOf<Float>()
            for (reverse in listOf(false, true)) {
                val seen = observe(type, reverse)
                val label = "$type, ${if (reverse) "reverse" else "forward"}"
                assertTrue("$label: the vehicle did not move, so its direction cannot be read", seen.travel != 0f)
                travels += seen.travel
                assertEquals("$label: the amber lamp is not at the front of the way it travels", seen.travel, seen.lampsFront)
                assertTrue("$label: no occupant was drawn", seen.bustScaleSigns.isNotEmpty())
                for (s in seen.bustScaleSigns) {
                    assertEquals("$label: an occupant looks the other way from the one the vehicle is going", seen.travel, s * artFacing)
                }
            }
            // The renderer draws the direction it is asked for, read off its own frames.
            assertEquals("$type: forward and reverse travel the same way, so the flag is ignored", -travels[0], travels[1])
        }
    }

    /**
     * +1 when the seated artwork's face looks toward +x of its canvas, -1 toward -x: the side of the
     * eye axis opposite the hair mass, measured on the two adults' summer heads, where the hair is
     * unambiguous (the children's caps and the winter hats sit nearly on the axis).
     */
    private fun artworkFacing(): Float {
        val eyeAxisPx = SceneObjectRenderer.HEAD_CAR_ANCHOR_X_UNITS * SpriteBlitter.SPRITE_PIXELS_PER_UNIT
        val sides = listOf(R.drawable.person_man_summer_head_car_mh, R.drawable.person_woman_summer_head_car_mh).map { res ->
            val options = BitmapFactory.Options().apply { inScaled = false }
            val bitmap = BitmapFactory.decodeResource(context.resources, res, options)
            var weight = 0.0
            var sum = 0.0
            for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
                val a = (bitmap.getPixel(x, y) ushr 24).toDouble()
                weight += a; sum += a * x
            }
            val hairCentre = sum / weight
            assertTrue("the hair mass is on the eye axis ($hairCentre px against $eyeAxisPx), so it says nothing", kotlin.math.abs(hairCentre - eyeAxisPx) > 5.0)
            -sign(hairCentre - eyeAxisPx).toFloat()
        }
        assertEquals("the two adults are drawn facing different ways", sides[0], sides[1])
        return sides[0]
    }

    private class Seen(val travel: Float, val lampsFront: Float, val bustScaleSigns: List<Float>)

    private fun observe(type: CarType, reverse: Boolean): Seen {
        val defaults = defaultCustomizationFor("sunset")
        val customization = defaults.copy(
            cars = defaults.cars.copy(visible = true, density = 1f),
            people = defaults.people.copy(visible = false),
            // The two parked cars (decision 124) stand still and carry lamps too: off, so the lamps read are the one car's.
            parkedCars = false,
        )
        val layout = SceneObjectLayout(
            staticObjects = emptyList(),
            cars = listOf(
                CarObject(
                    laneYFraction = SceneSpace.ROAD_LANE_NEAR_Y_FRACTION,
                    speedFraction = 0.05f,
                    startDelaySeconds = -0.5f,
                    color = 0xFFB4513C.toInt(),
                    reverse = reverse,
                    type = type,
                ),
            ),
        )
        // The deck dealt to this one car, or the renderer would draw the first card of the suite's fixed deck whatever the type.
        val renderer = OneCarDeck.around(layout) { SceneObjectRenderer(layout, customization, context, "sunset") }
        val first = MatrixRecorder()
        renderer.draw(first, GroundGeometry(0f, 1080f), dayBlend = 1f, elapsedSeconds = SceneTime(120.0), screenWidth = 1080f, screenHeight = 2400f)
        renderer.update(1f)
        val second = MatrixRecorder()
        renderer.draw(second, GroundGeometry(0f, 1080f), dayBlend = 1f, elapsedSeconds = SceneTime(121.0), screenWidth = 1080f, screenHeight = 2400f)
        val frontBefore = first.blits.first { it.res == R.drawable.car_lamp_front }
        val frontAfter = second.blits.first { it.res == R.drawable.car_lamp_front }
        val rear = first.blits.first { it.res == R.drawable.car_lamp_rear }
        return Seen(
            travel = sign(frontAfter.x - frontBefore.x),
            lampsFront = sign(frontBefore.x - rear.x),
            bustScaleSigns = first.blits.filter { it.res in OCCUPANT_LAYERS }.map { sign(it.scaleX) },
        )
    }

    private class Blit(val res: Int, val x: Float, val scaleX: Float)

    /** Keeps the affine transform the renderer builds, and records each sprite with it. */
    private class MatrixRecorder : TransformRecorder() {
        val blits = mutableListOf<Blit>()
        override fun drawSprite(resId: Int, source: SpriteSource, left: Float, top: Float, tintColor: Int, alpha: Int, additive: Boolean) {
            blits += Blit(resId, m[0] * left + m[2] * top + m[4], m[0])
        }
    }

    private companion object {
        /** Every drawable a seated occupant is made of, read off the engine's own table. */
        val OCCUPANT_LAYERS: Set<Int> = PeopleLayerTable.CAR
            .flatMap { season -> season.flatMap { shape -> shape.filter { it != 0 } } }
            .toSet()
    }
}
