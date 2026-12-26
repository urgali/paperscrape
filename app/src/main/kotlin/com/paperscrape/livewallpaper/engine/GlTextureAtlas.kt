package com.paperscrape.livewallpaper.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.opengl.GLES20
import android.opengl.GLUtils
import androidx.core.graphics.createBitmap
import java.nio.ByteBuffer

/**
 * One GL texture holding many sprites, packed as they are first drawn.
 *
 * ## Why
 *
 * A batch ends whenever the bound texture changes. With one texture per sprite, a scene object that
 * alternates a sprite blit with a flat detail — a house wall then its windows, a tree trunk then its
 * canopy — would end a batch at every transition, so the frame would cost roughly one draw call per part.
 *
 * Packing sprites together removes the transitions rather than reordering around them, which matters
 * because draw order *is* depth order here and cannot be changed. The flat-fill white pixel is
 * packed in as the first entry precisely so that solid geometry shares the atlas too: with both in
 * the same texture, an entire house — sprites and flat details alike — accumulates into a single
 * batch.
 *
 * ## Packing
 *
 * The placement arithmetic lives in [AtlasPacker], which is pure and unit tested; this class only
 * turns a placement into a texture upload. It packs to a skyline, and that class comment says why.
 *
 * Nothing is packed speculatively. A theme draws far fewer than the full sprite set, so filling the
 * atlas on first draw keeps it to the working set of the scene actually on screen.
 *
 * ## Bleeding
 *
 * Each entry is uploaded with a one-pixel transparent border, so a bilinear sample that strays past
 * an edge finds transparency rather than the neighbouring sprite. At 1:1 the sampling positions land
 * exactly on texel centres and the border is never read at all; it matters only where a sprite is
 * being magnified, which is why the border is uploaded rather than assumed — the contents of a
 * freshly allocated texture are undefined, so an unwritten gap would be whatever was in that memory.
 */
internal class GlTextureAtlas(
    private val size: Int = DEFAULT_SIZE,
    private val maxEntryDimension: Int = DEFAULT_MAX_ENTRY_DIMENSION,
    private val tallHeight: Int = TALL_HEIGHT,
    private val largestSide: () -> Int = ::deviceLargestSide,
) {

    var textureHandle = 0
        private set

    /** Rows of the page: [tallHeight] or [size], whichever [ensureTexture] got; [size] until there is a texture. */
    var pageHeight = size
        private set

    private var packer = AtlasPacker(size, size, PADDING)

    private val scratch = IntArray(1)

    /**
     * How many of the atlas's rows the skyline has reached into ([AtlasPacker.occupiedHeight]), for
     * diagnostics only.
     */
    val rowsUsed: Int get() = packer.occupiedHeight

    /**
     * Whether [width] x [height] is a candidate for the atlas at all.
     *
     * **No shipped sprite is turned away by its size here.** The largest single dimension anywhere
     * in the set is `cloud_body`'s, under [maxEntryDimension]; what turns a sprite away is a full
     * atlas, where [AtlasPacker.place] finds no room.
     *
     * The size test is a guard against a future sprite. A single 1024-square entry is 4 MiB of
     * texels — a quarter of a square page — and would push out many small sprites that repeat per
     * frame, which is the opposite of what the atlas is for. A sprite that large is also almost
     * always drawn once per frame, so standing outside the atlas costs it a single batch break.
     */
    fun accepts(width: Int, height: Int): Boolean =
        width <= maxEntryDimension && height <= maxEntryDimension && packer.fitsAtAll(width, height)

    /**
     * Packs [bitmap] and writes its texture rectangle into [outRect] as
     * `[u0, v0, u1, v1]` in normalised coordinates.
     *
     * Returns false when the bitmap does not fit or the texture could not be created, in which case
     * the caller falls back to a standalone texture.
     */
    fun add(bitmap: Bitmap, outRect: FloatArray): Boolean {
        if (!accepts(bitmap.width, bitmap.height)) return false
        if (!ensureTexture()) return false

        if (!packer.place(bitmap.width, bitmap.height)) return false
        val contentX = packer.contentX
        val contentY = packer.contentY

        val padded = createBitmap(
            bitmap.width + PADDING * 2, bitmap.height + PADDING * 2, Bitmap.Config.ARGB_8888,
        )
        try {
            // A fresh ARGB_8888 bitmap is fully transparent, so drawing the sprite one pixel in
            // leaves exactly the border this needs. Source-over onto transparency reproduces the
            // source unchanged, so the copy is lossless and stays premultiplied.
            Canvas(padded).drawBitmap(bitmap, PADDING.toFloat(), PADDING.toFloat(), null)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureHandle)
            GLUtils.texSubImage2D(
                GLES20.GL_TEXTURE_2D, 0, contentX - PADDING, contentY - PADDING, padded,
            )
        } finally {
            padded.recycle()
        }

        val inverseSize = 1f / size
        val inverseHeight = 1f / pageHeight
        outRect[0] = contentX * inverseSize
        outRect[1] = contentY * inverseHeight
        outRect[2] = (contentX + bitmap.width) * inverseSize
        outRect[3] = (contentY + bitmap.height) * inverseHeight
        return true
    }

    /** The tallest page the device gives ([pageHeights]): after one it refuses, the square one is asked for. */
    private fun ensureTexture(): Boolean {
        if (textureHandle != 0) return true
        for (height in pageHeights(size, tallHeight, largestSide())) {
            if (!allocate(height)) continue
            if (height != pageHeight) {
                pageHeight = height
                packer = AtlasPacker(size, height, PADDING)
            }
            packer.reset()
            return true
        }
        return false
    }

    private fun allocate(height: Int): Boolean {
        // GL keeps an error until it is read, and may keep several: one left by an earlier call, or by the tall page's
        // refusal, would read here as a refusal of this page.
        drainErrors()
        GLES20.glGenTextures(1, scratch, 0)
        val handle = scratch[0]
        if (handle == 0) return false
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, handle)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        // Storage only; every region is written by texSubImage2D before it can be sampled.
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, size, height, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
        )
        var refused = drainErrors()
        // Some drivers look for the memory at the first upload: one transparent texel in the last row brings that upload
        // here, where a refusal still has the square page to fall back to. One that waits for the first draw is not seen.
        if (!refused && height > size) {
            GLES20.glTexSubImage2D(
                GLES20.GL_TEXTURE_2D, 0, 0, height - 1, 1, 1,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, ByteBuffer.allocateDirect(BYTES_PER_TEXEL),
            )
            refused = drainErrors()
        }
        if (refused) {
            scratch[0] = handle
            GLES20.glDeleteTextures(1, scratch, 0)
            return false
        }
        textureHandle = handle
        return true
    }

    /** Reads every error GL holds, and says whether there was one. Bounded: a lost context may answer with an error for ever. */
    private fun drainErrors(): Boolean {
        repeat(MAX_HELD_ERRORS) { read -> if (GLES20.glGetError() == GLES20.GL_NO_ERROR) return read > 0 }
        return true
    }

    /** Deletes the atlas texture. Entries are re-packed on demand from [SpriteCache]. */
    fun clear() {
        if (textureHandle != 0) {
            scratch[0] = textureHandle
            GLES20.glDeleteTextures(1, scratch, 0)
            textureHandle = 0
        }
        packer.reset()
    }

    /** Forgets the handle without a GL call, for a context that has already been destroyed. */
    fun invalidate() {
        textureHandle = 0
        packer.reset()
    }

    companion object {
        /**
         * The page's width, and its height where [TALL_HEIGHT] is not to be had: 2048 is the smallest maximum
         * texture size the hardware this app targets offers, so a square page of it needs no capability
         * query to be safe. At RGBA that is 16 MiB of texture memory.
         *
         * **It is the floor, not a luxury.** What the sprite set uploads is not written here, since
         * a figure typed into a comment goes stale with the next drawing:
         * `SpriteDrawScaleTest.uploadedTexelBudget` bounds from the host what the whole set would
         * upload (every sprite at its largest drawn scale -- not a scene, and not this page's fill)
         * and fails when that bound passes its ceiling, and `SpriteGeometryTest.decodedByteBudget`
         * measures what it decodes. How much of the page the themes fill is read on the device by
         * `GlAtlasOccupancyTest`.
         *
         * So do not shrink this: the room comes from the packer ([AtlasPacker]) and from
         * [TALL_HEIGHT], not from a smaller page.
         */
        const val DEFAULT_SIZE = 2048

        /**
         * The page's height where the device takes it: 32 MiB of texture memory, allocated whole however little a
         * scene fills. One 2048 x 2048 page does not hold what the themes draw on a large screen, or what several of
         * them leave in it one after the other (an entry is never given back while the wallpaper draws), and every
         * drawing left out is a texture of its own that ends the batch wherever the draw order crosses it.
         *
         * Its last rows need `highp` texture coordinates: `mediump` may be 16 bits, whose step between 0.5 and 1 is
         * 1/2048, two of these rows. The sprite shaders ask for it where the device has it ([GlSpriteProgram]), and where
         * it does not the page stays square ([largestSide]).
         */
        const val TALL_HEIGHT = 4096

        /** See [accepts]. */
        const val DEFAULT_MAX_ENTRY_DIMENSION = 1024

        /** Transparent border around each entry, in texels. */
        const val PADDING = 1

        private const val BYTES_PER_TEXEL = 4

        /** The page heights to ask for, in order: [tallHeight] only where [largestSide] allows it, then the square. */
        fun pageHeights(size: Int, tallHeight: Int, largestSide: Int): IntArray =
            if (tallHeight > size && largestSide >= tallHeight) intArrayOf(tallHeight, size) else intArrayOf(size)

        /**
         * The longest side a page may have: the device's texture limit, and never over the square's where a fragment
         * shader has no `highp`, which OpenGL ES 2.0 leaves optional and answers with 0 bits.
         */
        fun largestSide(maxTextureSize: Int, fragmentHighpBits: Int): Int =
            if (fragmentHighpBits >= HIGHP_BITS) maxTextureSize else minOf(maxTextureSize, DEFAULT_SIZE)

        /** The mantissa OpenGL ES 2.0 asks of `highp`: 1/32 of a row's step at the foot of [TALL_HEIGHT]. */
        private const val HIGHP_BITS = 16

        /** More flags than OpenGL ES 2.0 has errors. */
        private const val MAX_HELD_ERRORS = 8

        /** [largestSide] of the device whose context is current. */
        fun deviceLargestSide(): Int {
            val value = IntArray(1)
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, value, 0)
            val bits = IntArray(1)
            GLES20.glGetShaderPrecisionFormat(GLES20.GL_FRAGMENT_SHADER, GLES20.GL_HIGH_FLOAT, IntArray(2), 0, bits, 0)
            return largestSide(value[0], bits[0])
        }
    }
}
