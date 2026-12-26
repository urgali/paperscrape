package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins each sky sprite's PNG size against the scale convention and the origin its call site
 * passes, because those three numbers are only correct *together* and nothing else checks that.
 *
 * A sprite's authoring convention is not recorded in the PNG, so swapping the file silently changes what an unchanged
 * call site means: a sprite redrawn three times larger and left under the old call site renders three times too large
 * and hangs off its anchor, and a raw-pixel sprite given an oversampled one's origin hangs the other way.
 *
 * The property asserted is the one both defects break: **the sprite's own centre must land on the
 * point the caller anchored it to.** For a sprite blitted under `canvas.translate(centre)` with
 * origin `o`, the bitmap covers `bitmapPx / pixelsPerUnit` local units starting at `o`, so its
 * centre sits at `o + bitmapPx / pixelsPerUnit / 2`, and that must be 0.
 *
 * The PNG dimensions are read from the file rather than restated here. Restating them would make
 * this test agree with itself while the asset moved underneath it -- which is exactly the failure
 * being guarded against.
 */
class SkySpriteAnchoringTest {

    /**
     * @param name the drawable, without extension
     * @param scale the convention its call site passes
     * @param origin the origin argument at that call site, in the caller's local units
     * @param nominalRadiusUnits the radius the caller's own `canvas.scale` is expressed against:
     *   120 for the sun and moon (`radius / 120f`).
     */
    private data class SkySprite(
        val name: String,
        val scale: SpriteScale,
        val origin: Float,
        val nominalRadiusUnits: Float,
    )

    /**
     * The scale and origin come from `PaperRenderer`'s own constants, never restated here: the
     * call sites pass those same constants, so a change at either end reaches this test. Values
     * declared here instead would leave every assertion green with a call site's argument changed.
     */
    private val skySprites = listOf(
        SkySprite(
            "sun_body",
            PaperRenderer.CELESTIAL_DISC_SCALE,
            PaperRenderer.CELESTIAL_DISC_ORIGIN_UNITS,
            120f,
        ),
        SkySprite(
            "sun_glow",
            PaperRenderer.SUN_GLOW_SCALE,
            PaperRenderer.SUN_GLOW_ORIGIN_UNITS,
            120f,
        ),
        SkySprite(
            "moon_full",
            PaperRenderer.CELESTIAL_DISC_SCALE,
            PaperRenderer.CELESTIAL_DISC_ORIGIN_UNITS,
            120f,
        ),
        SkySprite(
            "moon_crescent",
            PaperRenderer.CELESTIAL_DISC_SCALE,
            PaperRenderer.CELESTIAL_DISC_ORIGIN_UNITS,
            120f,
        ),
        SkySprite(
            "moon_half",
            PaperRenderer.CELESTIAL_DISC_SCALE,
            PaperRenderer.CELESTIAL_DISC_ORIGIN_UNITS,
            120f,
        ),
        SkySprite(
            "moon_gibbous",
            PaperRenderer.CELESTIAL_DISC_SCALE,
            PaperRenderer.CELESTIAL_DISC_ORIGIN_UNITS,
            120f,
        ),
    )

    private fun pixelsPerUnit(scale: SpriteScale) = when (scale) {
        SpriteScale.SCENE_UNITS -> SpriteBlitter.SPRITE_PIXELS_PER_UNIT
        SpriteScale.CANVAS_PIXELS -> 1f
    }

    /** Local units the bitmap covers once [SpriteBlitter] has applied the convention. */
    private fun sideUnits(sprite: SkySprite) =
        pngSize(sprite.name).first / pixelsPerUnit(sprite.scale)

    // --- The property both defects break ------------------------------------------------------

    @Test
    fun `every sky sprite is centred on the point its call site anchors it to`() {
        for (sprite in skySprites) {
            val centre = sprite.origin + sideUnits(sprite) / 2f
            assertEquals(
                "${sprite.name} is anchored ${centre} units off its own centre: a " +
                    "${pngSize(sprite.name).first}px bitmap read as ${sprite.scale} covers " +
                    "${sideUnits(sprite)} units, so the origin has to be " +
                    "${-sideUnits(sprite) / 2f}, not ${sprite.origin}",
                0f, centre, 0.001f,
            )
        }
    }

    /** Square, so one origin argument can serve both axes as every call site assumes. */
    @Test
    fun `every sky sprite is square`() {
        for (sprite in skySprites) {
            val (w, h) = pngSize(sprite.name)
            assertEquals("${sprite.name} is not square", w, h)
        }
    }

    // --- The size each convention implies ------------------------------------------------------

    /**
     * The sun's disc and the moon's phases must come out at exactly the radius the caller scaled
     * for, since the whole celestial geometry -- including the bound that keeps the body on
     * screen -- is expressed against it.
     */
    @Test
    fun `the sun and moon discs come out at exactly the nominal radius`() {
        for (sprite in skySprites.filter { it.name == "sun_body" || it.name.startsWith("moon_") }) {
            assertEquals(
                "${sprite.name} does not span the nominal diameter",
                sprite.nominalRadiusUnits * 2f, sideUnits(sprite), 0.001f,
            )
        }
    }

    /**
     * The sunburst has to reach past the disc it rings, or it is drawn every frame and never
     * seen. This is what rules out reading `sun_glow.png` as an oversampled sprite: at that
     * reading it would cover 132 units and sit entirely inside the disc's 240.
     */
    @Test
    fun `the sunburst reaches beyond the disc it rings`() {
        val glow = skySprites.first { it.name == "sun_glow" }
        val disc = skySprites.first { it.name == "sun_body" }
        assertTrue(
            "sun_glow covers ${sideUnits(glow)} units against the disc's ${sideUnits(disc)}",
            sideUnits(glow) / 2f > sideUnits(disc) / 2f,
        )
    }

    // --- Reading the PNG header ----------------------------------------------------------------

    /** Width and height out of the PNG's IHDR chunk, nothing decoded ([TestFiles.pngSize]). */
    private fun pngSize(name: String): Pair<Int, Int> = TestFiles.pngSize(name)
}
