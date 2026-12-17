package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Atmospheric effects are sized against the world, with a floor **and** a ceiling.
 *
 * ### The two defects this file catches
 *
 * **Absolute pixels:** a size in `drawPrecipitation` written as an absolute canvas pixel makes the
 * effect the size it was tuned to be on exactly one viewport and about a ninth of that on a phone,
 * and the rain disappears. So the sizes are on the viewport scale.
 *
 * **Pixels at a reference height:** a size put on the scale but still expressed as *pixels at a
 * reference height* answers to nothing, and a magnitude three times too large cannot be seen in the
 * number. Sized so, on a 1080x2424 frame, a raindrop measures **1.52 m long, 1.15 times the
 * pedestrian standing beside it**; a snowflake 0.48 m across, twice a head; and the lightning bolt
 * is taller than the tallest building in the scene.
 *
 * Both say the same, and it is why this file exists in the shape it does: a test
 * with only a floor lets an effect grow without limit, and a test with only a ceiling lets it
 * vanish. **Every property below is bounded on both sides**, and every bound is a relation to
 * something in the world -- an adult, a head, the skyline -- rather than a share of the frame.
 *
 * **And every one of those things must be a thing that does not move.** *The child* is a drawing
 * and can be redrawn; a bound written against it moves with the redraw, with nobody deciding it
 * should. So both rain bounds are written against the adult. See both tests.
 *
 * `PrecipitationPixelTest` measures the rendered result; this pins the arithmetic behind it.
 */
class PrecipitationScaleTest {

    /**
     * The smallest human figure in the scene.
     *
     * Derived rather than declared: `SceneSpace.PERSON_METRES_TALL`'s own doc records how tall the
     * children are drawn against the 80 local units the adults fill (52).
     *
     * **No gate in this file is expressed against it, and that is deliberate**: a redraw of the
     * children must not move a tolerance. It is a **reported** figure: it appears in a failure
     * message so a reader is told how much rain a child is standing in, and nothing passes or fails
     * because of it.
     */
    private val childMetres = SceneSpace.PERSON_METRES_TALL * 52f / SceneSpace.PERSON_SPRITE_UNITS_TALL

    /** A head, for the round marks. About a seventh and a half of a standing figure. */
    private val headMetres = SceneSpace.PERSON_METRES_TALL / 7.5f

    private val viewports = listOf(800f, 1600f, 2400f, 2424f, 3200f)

    // -- the shared metric ---------------------------------------------------------------------

    @Test
    fun `one metre at the reference height is the reference pixels per metre`() {
        assertEquals(
            SceneSpace.PIXELS_PER_METRE_AT_REFERENCE,
            SceneSpace.pixelsPerMetre(SceneSpace.REFERENCE_SCREEN_HEIGHT_PX),
            1e-4f,
        )
    }

    /**
     * The viewport always shows the same amount of world, which is why a fixed particle count is
     * already a fixed density per square metre and only the particle *size* has to scale.
     */
    @Test
    fun `every viewport shows the same height of world`() {
        for (h in viewports) {
            assertEquals(
                "a ${h}px viewport should still show 53.3 m of world",
                SceneSpace.REFERENCE_SCREEN_HEIGHT_PX / SceneSpace.PIXELS_PER_METRE_AT_REFERENCE,
                h / SceneSpace.pixelsPerMetre(h),
                0.01f,
            )
        }
    }

    @Test
    fun `a degenerate viewport falls back to the reference scale`() {
        assertEquals(SceneSpace.PIXELS_PER_METRE_AT_REFERENCE, SceneSpace.pixelsPerMetre(0f), 1e-4f)
        assertEquals(SceneSpace.PIXELS_PER_METRE_AT_REFERENCE, SceneSpace.pixelsPerMetre(-100f), 1e-4f)
    }

    // -- rain ----------------------------------------------------------------------------------

    /**
     * **The ceiling.** A raindrop is at most `0.341` of an adult -- 0.597 m -- the bound expressed
     * against the figure the scene's metre is *defined* by.
     *
     * Against today's 1.1375 m child the shipped 0.58 m drop is **0.51 of a child**. 0.58 m is the
     * length that reads as rain; the next length up reads as a falling stick.
     *
     * The rain stays as it is at 0.51 of a child, a choice made on a photograph. This test holds the
     * ratio, not the verdict.
     */
    @Test
    fun `a raindrop is never more than a fraction of a child`() {
        // **Against the adult, not the child, and that is deliberate.**
        //
        // This ceiling exists so a drop cannot read as a falling stick beside a person: 0.34 of an
        // adult. The children are drawn at 0.65 of an adult -- a decision about the *drawing*, taken
        // from photographs -- which puts the same 0.58 m drop at 0.51 of a child.
        //
        // A ceiling held to the child would have to shrink the shipped rain at every redraw of the
        // children, an unasked-for change to precipitation made as a side effect of a change to
        // children, or be raised to stay green. So the ceiling is stated against the figure the
        // scene's metre is actually *defined* by -- `PERSON_METRES_TALL`, the adult. Whether 0.51
        // of a child is too much was judged from a photograph, and the rain stays (the KDoc above).
        assertTrue(
            "the longest raindrop is ${PaperRenderer.RAIN_LENGTH_MAX_METRES} m against a " +
                "${SceneSpace.PERSON_METRES_TALL} m adult and a $childMetres m child",
            PaperRenderer.RAIN_LENGTH_MAX_METRES <= 0.341f * SceneSpace.PERSON_METRES_TALL,
        )
    }

    /**
     * And the floor, so it cannot be shrunk back out of existence.
     *
     * Held to the adult for the same reason as the ceiling: hung off [childMetres], the floor would
     * move with every redraw of the children -- `0.20 x 1.35625` is **0.27125 m** against a 1.35625 m
     * child and `0.20 x 1.1375` **0.2275 m** against today's 1.1375 m one, **16.1 %** looser as a side
     * effect of a decision about how tall to draw a child.
     *
     * Stated against the adult: `0.155 x 1.75 = 0.27125`.
     */
    @Test
    fun `a raindrop is never small enough to disappear`() {
        assertTrue(
            "the shortest raindrop is ${PaperRenderer.RAIN_LENGTH_MIN_METRES} m against a " +
                "${SceneSpace.PERSON_METRES_TALL} m adult",
            PaperRenderer.RAIN_LENGTH_MIN_METRES >= 0.155f * SceneSpace.PERSON_METRES_TALL,
        )
        assertTrue(
            "the raindrop stroke is ${PaperRenderer.RAIN_STROKE_WIDTH_METRES} m",
            PaperRenderer.RAIN_STROKE_WIDTH_METRES >= 0.03f,
        )
    }

    /** A streak is a streak: longer than it is wide, by a lot, and never a square. */
    @Test
    fun `a raindrop is much longer than it is thick`() {
        assertTrue(
            PaperRenderer.RAIN_LENGTH_MIN_METRES > 5f * PaperRenderer.RAIN_STROKE_WIDTH_METRES,
        )
        assertTrue(PaperRenderer.RAIN_LENGTH_MAX_METRES > PaperRenderer.RAIN_LENGTH_MIN_METRES)
    }

    // -- snow ----------------------------------------------------------------------------------

    /** A flake is a disc, so it answers to a head rather than to a whole figure. */
    @Test
    fun `a snowflake is never wider than a head`() {
        assertTrue(
            "the largest flake is ${PaperRenderer.SNOW_DIAMETER_MAX_METRES} m against a " +
                "$headMetres m head",
            PaperRenderer.SNOW_DIAMETER_MAX_METRES <= 1.35f * headMetres,
        )
    }

    @Test
    fun `a snowflake is never small enough to disappear`() {
        assertTrue(PaperRenderer.SNOW_DIAMETER_MIN_METRES >= 0.08f)
        assertTrue(PaperRenderer.SNOW_DIAMETER_MAX_METRES > PaperRenderer.SNOW_DIAMETER_MIN_METRES)
    }

    /** Drift belongs to the flake it moves, not to a number of its own. */
    @Test
    fun `snow drifts by about one flake-and-a-bit`() {
        assertTrue(PaperRenderer.SNOW_SWAY_METRES in 0.15f..0.60f)
    }

    // -- density -------------------------------------------------------------------------------

    /**
     * The pool is the density, and the density is what makes rain read. Bounded on both sides:
     * below 180 the swept frames leave dry holes four columns of six wide; above 400 nothing is
     * gained and the loop is paid for nothing.
     */
    @Test
    fun `the precipitation pool is dense enough to read and not extravagant`() {
        assertTrue(
            "pool is ${PaperRenderer.PRECIPITATION_POOL_SIZE}",
            PaperRenderer.PRECIPITATION_POOL_SIZE in 180..400,
        )
    }

    // -- lightning -----------------------------------------------------------------------------

    /**
     * A bolt keeps its variety but never approaches the height a *painted* building reaches.
     *
     * The building is measured in `PrecipitationPixelTest`; what is pinned here is the fraction
     * range itself: a range whose own top -- 0.16, say -- is larger than anything in the scene draws a
     * bolt taller than every building.
     */
    @Test
    fun `a lightning bolt stays within its measured band`() {
        val max = PaperRenderer.LIGHTNING_BOLT_MIN_HEIGHT_FRACTION +
            PaperRenderer.LIGHTNING_BOLT_HEIGHT_SPREAD_FRACTION
        assertTrue("the tallest bolt is $max of screen height", max <= 0.10f)
        assertTrue(
            "the shortest bolt is ${PaperRenderer.LIGHTNING_BOLT_MIN_HEIGHT_FRACTION}",
            PaperRenderer.LIGHTNING_BOLT_MIN_HEIGHT_FRACTION >= 0.05f,
        )
        assertTrue(
            "a storm whose strikes are all one size reads as a loop",
            PaperRenderer.LIGHTNING_BOLT_HEIGHT_SPREAD_FRACTION > 0f,
        )
    }

    /** The bolt is a fraction of screen height, which is a size in metres. State it as one. */
    @Test
    fun `a lightning bolt is the same size in metres on every viewport`() {
        val max = PaperRenderer.LIGHTNING_BOLT_MIN_HEIGHT_FRACTION +
            PaperRenderer.LIGHTNING_BOLT_HEIGHT_SPREAD_FRACTION
        val expected = max * SceneSpace.REFERENCE_SCREEN_HEIGHT_PX / SceneSpace.PIXELS_PER_METRE_AT_REFERENCE
        for (h in viewports) {
            assertEquals(
                "a ${h}px viewport draws a differently sized bolt",
                expected, h * max / SceneSpace.pixelsPerMetre(h), 0.01f,
            )
        }
        assertTrue("the tallest bolt is $expected m", expected in 3.0f..5.5f)
    }

    /** The veil is measured and deliberately left as it is -- see its own doc. */
    @Test
    fun `the lightning veil is a named, bounded value`() {
        assertTrue(PaperRenderer.LIGHTNING_VEIL_MAX_ALPHA in 1f..255f)
    }

    // -- scale invariance ------------------------------------------------------------------------

    /** Every declared size is the same share of the frame on every viewport. */
    @Test
    fun `every declared size holds its share of the frame at every viewport`() {
        val declared = mapOf(
            "rain length max" to PaperRenderer.RAIN_LENGTH_MAX_METRES,
            "rain stroke" to PaperRenderer.RAIN_STROKE_WIDTH_METRES,
            "snow diameter max" to PaperRenderer.SNOW_DIAMETER_MAX_METRES,
            "snow sway" to PaperRenderer.SNOW_SWAY_METRES,
            "fall margin" to PaperRenderer.PRECIPITATION_BOTTOM_MARGIN_METRES,
        )
        for ((name, metres) in declared) {
            val reference = metres * SceneSpace.pixelsPerMetre(2400f) / 2400f
            for (h in viewports) {
                assertEquals(
                    "$name is not the same share of a ${h}px frame",
                    reference, metres * SceneSpace.pixelsPerMetre(h) / h, 1e-6f,
                )
            }
        }
    }
}
