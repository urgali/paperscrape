package com.paperscrape.livewallpaper.engine

import android.graphics.Paint

/**
 * `Paint.setAlpha(alpha)` without the object Android 10 allocates on every call.
 *
 * On API 29 `setAlpha` unpacks the paint's colour through `Color.colorSpace`, and that goes through
 * `ColorSpace.get`, which clones the `ColorSpace.Named` enum array: one object per call, invisible
 * in this code and visible only in an allocation trace, and the draw path sets an alpha in many
 * places -- the stars, the falling leaves, the porch lights, the chimney smoke, the rain -- most of
 * them every frame: on the BV6600 that was most of what a night frame allocated. Later Android looks
 * the space up in a map and allocates nothing.
 *
 * Writing the alpha byte into the colour instead is the same state for the paints this app uses: an
 * sRGB colour set with `setColor(int)` (`Color.pack(int)` packs it exactly), and an alpha in
 * `0..255`. Java's colour and the native paint's colour both come out as `setAlpha` leaves them, and
 * both backends read the colour -- `GlSceneTarget.beginSolid` reads `paint.color`, and Canvas draws
 * with the native paint. `PaintAlphaEquivalenceTest` checks it on the device for all 256 values:
 * the colour, the alpha, the colour as a `long`, and the pixel drawn with it.
 *
 * The clamp only guards the byte: every call site already passes a value in `0..255`.
 */
@Suppress("NOTHING_TO_INLINE")
internal inline fun Paint.setAlphaWithoutAllocating(alpha: Int) {
    color = (alpha.coerceIn(0, 255) shl 24) or (color and 0x00FFFFFF)
}

/**
 * `color = colour` then [setAlphaWithoutAllocating] in one `setColor`: the same state, for one native call where the two
 * took two and a read back. For a paint coloured afresh before each mark, where the colour and the alpha are known
 * together.
 */
@Suppress("NOTHING_TO_INLINE")
internal inline fun Paint.setColourWithAlpha(colour: Int, alpha: Int) {
    color = (alpha.coerceIn(0, 255) shl 24) or (colour and 0x00FFFFFF)
}
