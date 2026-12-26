package com.paperscrape.livewallpaper.engine

import android.content.Context
import com.paperscrape.livewallpaper.R

/**
 * Which scale a sprite's pixels were authored at, and therefore how [SpriteBlitter] has to map the
 * bitmap onto the caller's current canvas transform.
 *
 * Two conventions coexist because the sprite sets were produced by different generation scripts
 * with different assumptions, and nothing in a PNG records which one applies to it. Choosing the
 * wrong one renders a sprite exactly [SpriteBlitter.SPRITE_PIXELS_PER_UNIT] times too large or too
 * small, with no error of any kind -- so the convention is passed here as a *named* argument at the
 * point of use, rather than being implied by which of several similarly named helper functions the
 * caller happened to pick.
 *
 * The convention is a property of the asset, so the asset declares it too: the `scale` field of its
 * entry in `tools/assets/sources/sprites.json`. The caller still names it here, and the asset
 * pipeline's `validate` checks the two agree at every call site it can resolve
 * (nothing in a PNG says which convention it was authored at).
 */
enum class SpriteScale {
    /**
     * Authored at [SpriteBlitter.SPRITE_PIXELS_PER_UNIT] pixels per local unit -- a fixed
     * oversample that exists so the downscale applied at draw time yields clean antialiased edges.
     * Houses, trees, vehicles, people, seasonal decorations, clouds, and the lake decorations.
     */
    SCENE_UNITS,

    /**
     * Authored at literal on-screen pixel size, so the bitmap is blitted with no division of its
     * own -- at whatever scale the caller's surrounding `canvas.scale()` already established, the
     * same way every raw-pixel procedural shape in the renderer works. Sun, moon and birds. (The
     * star sparkle is a [SCENE_UNITS] sprite, and so is the sleigh, scaled by its own call site.)
     */
    CANVAS_PIXELS,
}

/**
 * The single sprite-blitting path: every sprite in the app is drawn through [draw], [drawTinted] or
 * [drawTintedAdded], and all three reach the canvas through one private `blit`; a sprite of which only
 * a part is drawn -- a person walking out of a window, cut to its pane, a car's door band -- goes through [drawClipped], and the
 * small round dots -- snowflakes, point stars, Christmas bulbs -- through [drawDisc].
 *
 * One path, so the paint flags, the tint mode, the paint-state hygiene and the oversample factor
 * each have one definition. Copies of the blit drift apart -- one clearing the colour filter before
 * drawing, one after, one not at all -- and each copy is a way for the next caller to get a
 * different result from an identically named function.
 *
 * The tint colour and the alpha are passed explicitly on every blit rather than left as paint state,
 * so no blit can inherit either from whatever was drawn before it. How they are applied is the
 * backend's business: the `Canvas` backend builds a `PorterDuffColorFilter`, the GPU backend puts
 * the same numbers in the vertex colour.
 *
 * **Tinting uses `PorterDuff.Mode.MULTIPLY`, not `SRC_IN`.** `SRC_IN` replaces every opaque source
 * pixel with one flat colour, discarding the bitmap's own RGB, which means a sprite can carry no
 * baked-in shading at all. The sprites bake in subtle darker "paper fold" mottling -- never
 * anything lighter than the sprite's own base tone -- and `MULTIPLY` (`result = tint * source`,
 * alpha untouched) is what lets that mottling survive the tint as gentle shading instead of being
 * flattened away. The trade-off is that the on-screen colour is not bit-exact to the hex the
 * user picked: it is darkened by a few percent wherever mottling sits. The mottling is deliberately
 * low-strength and confined to individual object sprites rather than applied as a full-scene
 * overlay, so the deviation stays minor, but it is real. Measured on the BV6600's GPU, the real
 * renderer at noon: a tree's crown shows the picked colour a median of 1.1 to 6.6
 * units of L* darker over seven colours, exactly what the multiplication predicts, while a car's
 * body shows the picked colour itself: the body sprite is flat where the tint lands.
 *
 * Nothing here allocates: this runs for every sprite of every frame.
 */
class SpriteBlitter(private val context: Context) : SpriteSource {

    /**
     * The pixels for [resId], decoded on first use.
     *
     * How often this is called is up to the backend: the `Canvas` backend needs it for every blit,
     * the GPU backend once per sprite and detail level, and again after a trim or a lost context.
     */
    override fun bitmapFor(resId: Int): android.graphics.Bitmap = SpriteCache.get(context, resId)

    /**
     * Releases the decoded pixels once a backend holds a durable copy of them.
     *
     * Only the GPU backend calls this, and only after a successful texture upload. Holding both the
     * bitmap and the texture would be up to ~17 MB of heap duplicating what the GPU already has, and
     * the cache re-decodes on demand, so being wrong here costs one decode.
     */
    override fun onSpriteUploaded(resId: Int) {
        SpriteCache.release(resId)
    }

    /**
     * Blits the sprite's own baked-in colours as-is, positioned so that the bitmap's local origin
     * (pixel 0,0) lands at [originX]/[originY] in the caller's own coordinate space.
     *
     * For sprites whose colour is fixed art baked into the PNG at generation time -- a palm tree
     * trunk, a taxi's chequer stripe -- rather than a mask meant to be tinted at runtime.
     *
     * [alpha] exists for fixed art that fades rather than recolours: the rainbow's daylight
     * fade, a lightning bolt decaying. Routing them
     * through [drawTinted] with a white tint would say "tinted with the identity colour", which
     * is exactly the wording the fixed-art/tintable split exists to make unambiguous.
     *
     * [shade] is **how much light is falling on the artwork**, and it is why this is a parameter
     * of the fixed-art entry point rather than a use of [drawTinted]. A tint answers "what colour
     * is this object"; a shade answers "how lit is it", and the two are not the same question
     * even though `MULTIPLY` is the same arithmetic underneath. Fixed art keeps every colour it
     * was drawn with -- their relationships survive a neutral multiplier exactly, which is the
     * property the tint/fixed-art split is defined by -- and [UNTINTED], the default, is full
     * daylight.
     *
     * **Pass a neutral grey.** Nothing enforces it here, because there is no cheap way to, but a
     * coloured value through this argument is a tint wearing a shade's name and belongs in
     * [drawTinted] where the registry and `SpriteTintClassTest` can both see it. The callers are
     * [SceneObjectRenderer.drawPalmTree] and [SceneObjectRenderer.drawFir] (both
     * through `drawShadedSprite`), whose grey is derived from the scene's own day/night pair rather
     * than chosen; the gallery card's palm and fir pass the same grey.
     */
    fun draw(
        canvas: SceneCanvas,
        resId: Int,
        originX: Float,
        originY: Float,
        scale: SpriteScale,
        alpha: Int = 255,
        shade: Int = UNTINTED,
    ) {
        blit(canvas, resId, originX, originY, scale, shade, alpha, additive = false)
    }

    /**
     * Same placement as [draw], with the sprite multiplied by [tintColor] and drawn at [alpha].
     *
     * For sprites that are user-recolourable or theme-driven: tree canopies, clouds, the moon,
     * birds, the wave, car bodies and the seasonal props. House walls are layered masks and use
     * [drawTintedAdded]; the sun is fixed art and uses [draw].
     */
    fun drawTinted(
        canvas: SceneCanvas,
        resId: Int,
        originX: Float,
        originY: Float,
        scale: SpriteScale,
        tintColor: Int,
        alpha: Int = 255,
    ) {
        blit(canvas, resId, originX, originY, scale, tintColor, alpha, additive = false)
    }

    /**
     * As [drawTinted], but the contribution is **summed** into the frame.
     *
     * This is how one region's colour is applied to a figure drawn in layers: the fixed layer
     * carries the coverage and each mask carries only how much of its colour to add. See
     * [SceneCanvas.drawSprite] for why it has to be a sum and not an overlay.
     */
    fun drawTintedAdded(
        canvas: SceneCanvas,
        resId: Int,
        originX: Float,
        originY: Float,
        scale: SpriteScale,
        tintColor: Int,
        alpha: Int = 255,
    ) {
        blit(canvas, resId, originX, originY, scale, tintColor, alpha, additive = true)
    }

    /**
     * Same placement as [draw] and [drawTinted], keeping only the part of the sprite inside the box
     * [clipLeft]..[clipRight] x [clipTop]..[clipBottom], given in the caller's own coordinates -- the
     * ones [originX] and [originY] are in. [SceneCanvas.drawSpriteClipped] is the operation; this puts
     * the box through the same oversample [blit] puts the origin through. [tintColor] [UNTINTED] for
     * fixed art; [additive] as for [drawTintedAdded]. A person walking out of a window or into it, and a
     * car's door band drawn again over its seated people, are the callers.
     */
    fun drawClipped(
        canvas: SceneCanvas,
        resId: Int,
        originX: Float,
        originY: Float,
        scale: SpriteScale,
        tintColor: Int,
        additive: Boolean,
        clipLeft: Float,
        clipTop: Float,
        clipRight: Float,
        clipBottom: Float,
    ) {
        when (scale) {
            SpriteScale.SCENE_UNITS -> {
                canvas.save()
                canvas.scale(1f / SPRITE_PIXELS_PER_UNIT, 1f / SPRITE_PIXELS_PER_UNIT)
                canvas.drawSpriteClipped(
                    resId,
                    this,
                    originX * SPRITE_PIXELS_PER_UNIT,
                    originY * SPRITE_PIXELS_PER_UNIT,
                    tintColor,
                    255,
                    additive,
                    clipLeft * SPRITE_PIXELS_PER_UNIT,
                    clipTop * SPRITE_PIXELS_PER_UNIT,
                    clipRight * SPRITE_PIXELS_PER_UNIT,
                    clipBottom * SPRITE_PIXELS_PER_UNIT,
                )
                canvas.restore()
            }

            SpriteScale.CANVAS_PIXELS ->
                canvas.drawSpriteClipped(resId, this, originX, originY, tintColor, 255, additive, clipLeft, clipTop, clipRight, clipBottom)
        }
    }

    /**
     * A disc of [colour] at [alpha], [radius] either side of ([cx], [cy]) in the caller's own coordinates: every
     * falling snowflake, every point star and every Christmas bulb. [SceneCanvas.drawDisc] is the operation --
     * a quad of the atlas on the GPU, the circle itself on a Canvas -- and this names its drawing: `deco_bulb`, a white
     * disc 8 units (24 px) across that fills its box, the one disc both backends agree on (`DiscAgreementTest`). It is
     * authored larger than any disc is drawn -- a flake 0.30 m across is 18 px on a 3200-pixel screen, a tower's bulb
     * 21 -- so the GPU only ever reduces it ([SpriteDetailLevel]), and an edge is never a magnified texel.
     */
    fun drawDisc(canvas: SceneCanvas, cx: Float, cy: Float, radius: Float, colour: Int, alpha: Int = 255) {
        // On the GPU the same call made on the class, not through the interface (a saving that changes nothing drawn).
        if (canvas is GlSceneTarget) {
            canvas.drawDisc(R.drawable.deco_bulb, this, cx, cy, radius, colour, alpha)
            return
        }
        canvas.drawDisc(R.drawable.deco_bulb, this, cx, cy, radius, colour, alpha)
    }

    /**
     * Where a whole sprite reaches the canvas ([drawClipped] is where part of one does).
     *
     * [SpriteScale.SCENE_UNITS] divides the oversample back out with a single `canvas.scale()` and
     * pre-multiplies the origin by the same factor, so the `drawBitmap` call itself needs no
     * per-call `Matrix`. [SpriteScale.CANVAS_PIXELS] blits straight through: it deliberately does
     * not take the save/scale/restore path with a factor of 1, which would be arithmetically
     * identical but would add canvas work to every sky sprite of every frame for no result. On the GPU the same calls are
     * made on the class, not through the interface: a saving that changes nothing drawn.
     */
    private fun blit(
        canvas: SceneCanvas,
        resId: Int,
        originX: Float,
        originY: Float,
        scale: SpriteScale,
        tintColor: Int,
        alpha: Int,
        additive: Boolean,
    ) {
        if (canvas is GlSceneTarget) {
            when (scale) {
                SpriteScale.SCENE_UNITS -> {
                    canvas.save()
                    canvas.scale(1f / SPRITE_PIXELS_PER_UNIT, 1f / SPRITE_PIXELS_PER_UNIT)
                    canvas.drawSprite(
                        resId, this, originX * SPRITE_PIXELS_PER_UNIT, originY * SPRITE_PIXELS_PER_UNIT, tintColor, alpha, additive,
                    )
                    canvas.restore()
                }
                SpriteScale.CANVAS_PIXELS -> canvas.drawSprite(resId, this, originX, originY, tintColor, alpha, additive)
            }
            return
        }
        when (scale) {
            SpriteScale.SCENE_UNITS -> {
                canvas.save()
                canvas.scale(1f / SPRITE_PIXELS_PER_UNIT, 1f / SPRITE_PIXELS_PER_UNIT)
                canvas.drawSprite(
                    resId,
                    this,
                    originX * SPRITE_PIXELS_PER_UNIT,
                    originY * SPRITE_PIXELS_PER_UNIT,
                    tintColor,
                    alpha,
                    additive,
                )
                canvas.restore()
            }

            SpriteScale.CANVAS_PIXELS ->
                canvas.drawSprite(resId, this, originX, originY, tintColor, alpha, additive)
        }
    }

    companion object {
        /**
         * The `MULTIPLY` identity: multiplying a sprite by white leaves it exactly as authored, so
         * an untinted blit and a white-tinted one are the same operation and need no separate path.
         *
         * It is also full daylight for [draw]'s `shade`, and the same value serves both because
         * they are the same identity: nothing removed, nothing added.
         */
        internal const val UNTINTED = 0xFFFFFFFF.toInt()

        /**
         * The oversample baked into every [SpriteScale.SCENE_UNITS] sprite: it is authored at 3x
         * the size it is drawn at on screen, for clean antialiased edges after this exact
         * downscale.
         *
         * The value is baked into the sprites themselves at generation time, so this constant and
         * the generation scripts must always agree -- changing it invalidates the whole asset set
         * rather than rescaling it. It is defined here, once, so no copy of it can fall out of
         * step.
         */
        const val SPRITE_PIXELS_PER_UNIT = 3f
    }
}
