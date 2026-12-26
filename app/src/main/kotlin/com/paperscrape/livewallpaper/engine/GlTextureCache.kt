package com.paperscrape.livewallpaper.engine

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.graphics.set

/**
 * Where each sprite lives on the GPU: which texture, which rectangle of it, and how big it is.
 *
 * Every entry is derived data — the pixels it was uploaded from can always be decoded again from
 * resources — so dropping one costs a re-upload and nothing else. That is what makes both the
 * memory-pressure response and [SpriteCache.release] safe.
 *
 * ## Two placements
 *
 * A sprite goes into the shared [GlTextureAtlas] when it fits, and gets a texture of its own when it
 * does not. Callers do not care which: they receive a texture handle and a UV rectangle either way,
 * and a standalone texture simply reports the full `0..1` rectangle.
 *
 * ## One entry per sprite *and level*
 *
 * A sprite is uploaded pre-reduced, at the [SpriteDetailLevel] the draw about to happen asks for, so
 * the GPU samples it at roughly 1:1 instead of minifying it several times over. A sprite drawn at
 * two very different sizes in one scene therefore holds two entries, keyed by `(resId, level)`.
 *
 * That is fewer texels, not more, and by a wide margin. **The figures are not written here**,
 * because a figure typed into a comment goes stale with the next drawing, and a stale one makes the
 * atlas look roomier than it is. The measurements live where they can fail:
 * `SpriteDrawScaleTest.uploadedTexelBudget` for a host-side upper bound on what the set uploads
 * (every sprite at its largest drawn scale; it fails above its ceiling and prints the figure on
 * every run), and
 * `SpriteGeometryTest.decodedByteBudget` for what it decodes. The *ratio* is what matters here.
 *
 * ## Why the size is recorded here, and *which* size
 *
 * Recording each sprite's pixel dimensions is what lets the renderer draw an already-uploaded sprite
 * **without touching [SpriteCache] at all**. Without it every blit would go through a synchronised
 * cache lookup with an LRU touch, once per sprite per frame, purely to recover a width and a height
 * the GPU already knows. On a star field that is hundreds of monitor acquisitions per frame for
 * information that never changes.
 *
 * The recorded size is the sprite's **authored** size, not the reduced texture's. The quad is built
 * in the sprite's own coordinates and the caller's transform scales it, so a sprite must occupy the
 * same rectangle whichever level backs it — the level changes how many texels are sampled, never how
 * large the sprite is drawn. Recording the reduced size instead would shrink every reduced sprite on
 * screen, which is a silent, level-dependent size bug.
 *
 * ## Storage and threading
 *
 * Parallel primitive arrays rather than a `Map<Int, …>`: a map boxes its key on every lookup, and
 * this is the per-blit path. The table holds one entry per shipped sprite per level a scene actually
 * draws it at, and [find] reaches an entry through [SpriteEntryIndex], an open-addressing hash over
 * the same `(resId, level)` keys, in primitive arrays too. A scan of the table from the start on
 * every blit is not an option: the table only grows, so the sprites registered last -- the people
 * and the cars -- would pay the longest scans, measured with the blit itself at 8.5 % of the
 * render thread on the BV6600.
 *
 * Every method runs on the render thread; [register], [registerWhitePixel], [clear] and [clearStandalone] touch GL and
 * need the context current, while [find], the accessors and [invalidate] do not.
 */
internal class GlTextureCache {

    private val atlas = GlTextureAtlas()

    private var resIds = IntArray(INITIAL_CAPACITY)
    private var levels = IntArray(INITIAL_CAPACITY)
    private var handles = IntArray(INITIAL_CAPACITY)
    private var widths = IntArray(INITIAL_CAPACITY)
    private var heights = IntArray(INITIAL_CAPACITY)

    /** `[u0, v0, u1, v1]` per entry, flattened. */
    private var uvs = FloatArray(INITIAL_CAPACITY * 4)

    /**
     * `[left, top, right, bottom]` per entry, as fractions of the **authored** box: where the
     * uploaded texels sit inside the sprite's own canvas.
     *
     * `0, 0, 1, 1` for a sprite whose ink reaches every edge, which is most of them.
     */
    private var content = FloatArray(INITIAL_CAPACITY * 4)
    private var count = 0

    /** `(resId, level)` to entry index, so a blit does not scan the table. */
    private val index = SpriteEntryIndex(INITIAL_CAPACITY * 4)

    private val scratch = IntArray(1)
    private val scratchRect = FloatArray(4)

    /** How many sprite-and-level entries are currently uploaded. Exposed for diagnostics. */
    val size: Int get() = count

    /**
     * How many entries needed a texture of their own because the atlas would not take them.
     *
     * **Zero is the property to keep.** A standalone texture is its own GL allocation and it ends
     * the batch every time the draw order crosses it, which is the cost that would make a person in
     * five layers expensive. Counted rather than assumed: `GlAtlasOccupancyTest` reads it off a real
     * theme sweep on the device.
     */
    var standaloneCount = 0
        private set

    /** Rows the atlas has reached into. Diagnostics only. */
    val atlasRowsUsed: Int get() = atlas.rowsUsed

    /** Whether [resId] is uploaded at some level. Diagnostics only: a scan of the table, never on the draw path. */
    fun holds(resId: Int): Boolean = (0 until count).any { resIds[it] == resId }

    /**
     * Index of the entry for [resId] at [level], or `-1` if that pairing has not been uploaded yet.
     *
     * Allocation-free and, unlike [SpriteCache], not synchronised: this table belongs to one render
     * thread.
     */
    fun find(resId: Int, level: Int): Int = index.find(resId, level)

    /**
     * Uploads [bitmap] for [resId], reduced to [level], and returns its entry index, or `-1` if it
     * could not be uploaded.
     *
     * A failure is not fatal: the caller skips that sprite for the frame rather than taking the
     * whole scene down, and tries again next frame.
     */
    fun register(resId: Int, level: Int, bitmap: Bitmap): Int {
        val full = reduce(bitmap, level)
        // **Cropped after the reduction, never before it.**
        //
        // Uploading the empty texels around a sprite's ink is the single largest avoidable item in
        // the texture budget once a figure is drawn in layers: a mask for one region covers a few
        // tenths of its canvas and the rest is transparent. Cropping the *PNG* instead would be
        // cheaper still -- it would cut the decoded bytes too -- but it is not exact:
        // `SpriteDetailLevel.reduced` truncates, so a 117-wide canvas reduced twice is 29 texels of
        // 4.0345 authored pixels each while a 96-wide crop of it is 24 texels of 4.0000, and the two
        // layers drift apart across the sprite. Measured: dE 5.6 at the device's level and 14.4 one
        // level up.
        //
        // Cropping *after* the reduction has no such step to match, because the crop's texels **are**
        // the canvas's texels -- the same halvings produced them. The only thing the crop changes is
        // what the bilinear tap reads just outside the ink, and there it reads the transparent texel
        // [GlTextureAtlas.PADDING] puts between two entries, which is what it would have read from
        // the sprite's own transparent border anyway.
        val reduced = cropToContent(full)
        try {
            val handle: Int
            if (atlas.add(reduced, scratchRect)) {
                handle = atlas.textureHandle
            } else {
                handle = uploadStandalone(reduced)
                if (handle == 0) return -1
                standaloneCount++
                scratchRect[0] = 0f
                scratchRect[1] = 0f
                scratchRect[2] = 1f
                scratchRect[3] = 1f
            }
            if (count == resIds.size) grow()
            val i = count
            resIds[i] = resId
            levels[i] = level
            handles[i] = handle
            // The authored size, not the reduced one. See the class comment: the quad must not move.
            widths[i] = bitmap.width
            heights[i] = bitmap.height
            uvs[i * 4] = scratchRect[0]
            uvs[i * 4 + 1] = scratchRect[1]
            uvs[i * 4 + 2] = scratchRect[2]
            uvs[i * 4 + 3] = scratchRect[3]
            // The crop is measured on the reduced bitmap and reported as a fraction of the authored
            // box, because that is the frame the quad is built in and the two differ by the very
            // truncation this avoids depending on.
            val fw = full.width.toFloat()
            val fh = full.height.toFloat()
            content[i * 4] = cropX / fw
            content[i * 4 + 1] = cropY / fh
            content[i * 4 + 2] = (cropX + reduced.width) / fw
            content[i * 4 + 3] = (cropY + reduced.height) / fh
            // Only [register] adds, and only for a pairing [find] did not have, so a key is indexed
            // once and the index answers what a scan of the table would.
            index.add(resId, level, i)
            count++
            return i
        } finally {
            if (reduced !== full) reduced.recycle()
            if (full !== bitmap) full.recycle()
        }
    }

    /** Where [cropToContent] took its last crop from, in the reduced bitmap's own texels. */
    private var cropX = 0
    private var cropY = 0

    /**
     * [reduced] with its fully transparent border removed, or [reduced] itself when it has none.
     *
     * Scans the alpha channel once per upload -- an upload happens once per sprite per level per
     * atlas (each engine has its own, and a trim or a lost context empties it), not per frame. A
     * bitmap with no opaque texel at all is returned whole: there is nothing to centre a crop on,
     * and the atlas is perfectly able to hold it.
     *
     * **This crops to zero margin on every side, and that is only safe because of what happens
     * next.** A sprite's outermost transparent texel is what the bilinear sampler reads at the
     * drawing's edge; remove it and the sampler clamps and reads the ink twice, so the edge comes
     * out heavier without anything having moved. [GlTextureAtlas.add] puts a one-texel transparent
     * border back around every entry before upload -- see its "Bleeding" note -- so the guard texel
     * this takes away is restored before any sampler sees it.
     *
     * **The exception is [uploadStandalone]**, which has no atlas and no border and is bound
     * `GL_CLAMP_TO_EDGE` with `GL_LINEAR`. The tall page leaves nothing for it --
     * `GlAtlasOccupancyTest` counts zero standalone entries, after a long use too -- but where the
     * device keeps the square page something reaches it, and its edge is the clamped one. `ARCHITECTURE.md` §5 "The transparent margin is part of
     * the drawing" has the general rule, the measurement behind it, and where each of the four
     * draw paths stands.
     */
    private fun cropToContent(reduced: Bitmap): Bitmap {
        val w = reduced.width
        val h = reduced.height
        if (w * h > pixelScratch.size) pixelScratch = IntArray(w * h)
        reduced.getPixels(pixelScratch, 0, w, 0, 0, w, h)
        var left = w
        var top = h
        var right = -1
        var bottom = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if (pixelScratch[row + x] ushr 24 == 0) continue
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                bottom = y
            }
        }
        if (right < 0) {
            cropX = 0
            cropY = 0
            return reduced
        }
        if (left == 0 && top == 0 && right == w - 1 && bottom == h - 1) {
            cropX = 0
            cropY = 0
            return reduced
        }
        cropX = left
        cropY = top
        return Bitmap.createBitmap(reduced, left, top, right - left + 1, bottom - top + 1)
    }

    private var pixelScratch = IntArray(0)

    /**
     * [bitmap] halved [level] times, or [bitmap] itself at level 0.
     *
     * Halved repeatedly rather than scaled once to the final size: one filtered step from a seventh
     * of the way down reads four source pixels out of forty-nine and is the very aliasing this
     * exists to remove, whereas each halving averages the four pixels that become one. That is the
     * same reduction a mip chain performs, done where the atlas and the ES 2.0 non-power-of-two
     * rules cannot interfere with it.
     *
     * `filter = true` is what makes a halving an average rather than a drop of every other pixel.
     * The source is premultiplied and stays premultiplied, so no colour bleeds out of a transparent
     * edge.
     */
    private fun reduce(bitmap: Bitmap, level: Int): Bitmap {
        if (level <= 0) return bitmap
        var current = bitmap
        for (step in 1..level) {
            val width = SpriteDetailLevel.reduced(bitmap.width, step)
            val height = SpriteDetailLevel.reduced(bitmap.height, step)
            if (width == current.width && height == current.height) break
            val next = current.scale(width, height, filter = true)
            if (current !== bitmap) current.recycle()
            current = next
        }
        return current
    }

    fun handleAt(index: Int): Int = handles[index]

    fun widthAt(index: Int): Int = widths[index]

    fun heightAt(index: Int): Int = heights[index]

    fun u0At(index: Int): Float = uvs[index * 4]

    fun v0At(index: Int): Float = uvs[index * 4 + 1]

    fun u1At(index: Int): Float = uvs[index * 4 + 2]

    fun v1At(index: Int): Float = uvs[index * 4 + 3]

    /** Where this entry's uploaded texels start inside the authored box, as a fraction of it. */
    fun contentLeftAt(index: Int): Float = content[index * 4]

    fun contentTopAt(index: Int): Float = content[index * 4 + 1]

    fun contentRightAt(index: Int): Float = content[index * 4 + 2]

    fun contentBottomAt(index: Int): Float = content[index * 4 + 3]

    /**
     * Packs a 1x1 opaque white pixel under [key] and returns its entry index, or `-1` on failure.
     *
     * White is the identity for both the `MULTIPLY` tint and the flat-fill path, so sampling this
     * entry turns a solid colour into an ordinary textured quad. Registering it in the *atlas*
     * rather than as its own texture is the point: it puts flat geometry and sprites in the same
     * texture, so a solid detail drawn between two sprites does not end the batch.
     *
     * [key] is a sentinel rather than a real drawable id — there is no white-pixel resource, and
     * inventing one would put a file in `res/` that only this line would ever read.
     */
    fun registerWhitePixel(key: Int): Int {
        val bitmap = createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        bitmap[0, 0] = WHITE
        val index = register(key, 0, bitmap)
        bitmap.recycle()
        return index
    }

    private fun uploadStandalone(bitmap: Bitmap): Int {
        GLES20.glGenTextures(1, scratch, 0)
        val handle = scratch[0]
        if (handle == 0) return 0
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, handle)
        // CLAMP_TO_EDGE and a non-mipmapped minification filter are not a preference: ES 2.0 only
        // supports non-power-of-two textures under exactly these settings, and the sprite set is
        // authored to its content boxes rather than to power-of-two canvases.
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        return handle
    }

    /** Deletes every texture, the atlas included. Sprites are re-uploaded on next use. */
    fun clear() {
        val atlasHandle = atlas.textureHandle
        for (i in 0 until count) {
            // Standalone textures only: every entry packed into the atlas shares its single handle,
            // which the atlas deletes itself.
            if (handles[i] != atlasHandle && handles[i] != 0) {
                scratch[0] = handles[i]
                GLES20.glDeleteTextures(1, scratch, 0)
            }
        }
        atlas.clear()
        count = 0
        index.clear()
        standaloneCount = 0
        pixelScratch = IntArray(0)
        generation++
    }

    /**
     * Deletes the textures of the entries the atlas would not take, and forgets those entries; the atlas and every entry
     * packed into it stay, numbered again in their order. What a memory trim takes from an engine that is drawing
     * (`GlSceneTarget.trimTextures`): the atlas page is what its next frame draws from. With no such entry nothing
     * changes and no GL call is made.
     */
    fun clearStandalone() {
        val atlasHandle = atlas.textureHandle
        var kept = 0
        for (i in 0 until count) {
            val handle = handles[i]
            if (handle != atlasHandle) {
                scratch[0] = handle
                GLES20.glDeleteTextures(1, scratch, 0)
                continue
            }
            if (kept != i) {
                resIds[kept] = resIds[i]
                levels[kept] = levels[i]
                handles[kept] = handle
                widths[kept] = widths[i]
                heights[kept] = heights[i]
                for (k in 0 until 4) {
                    uvs[kept * 4 + k] = uvs[i * 4 + k]
                    content[kept * 4 + k] = content[i * 4 + k]
                }
            }
            kept++
        }
        if (kept == count) return
        count = kept
        index.clear()
        for (i in 0 until count) index.add(resIds[i], levels[i], i)
        standaloneCount = 0
        generation++
    }

    /**
     * Forgets every handle **without** a GL call, for a context that has already been destroyed.
     *
     * Deleting names from a dead context is at best a no-op and at worst deletes a name that the
     * next context has since handed to something else.
     */
    fun invalidate() {
        atlas.invalidate()
        count = 0
        index.clear()
        standaloneCount = 0
        pixelScratch = IntArray(0)
        generation++
    }

    /**
     * Counts the times the entries were taken away or numbered again ([clear], [clearStandalone], [invalidate]): an entry
     * index found since the count last moved still names the same sprite at the same level ([register] only adds), so a
     * caller may keep one while the count stays (`GlSceneTarget.drawDisc`).
     */
    var generation = 0
        private set

    private fun grow() {
        val capacity = resIds.size * 2
        resIds = resIds.copyOf(capacity)
        levels = levels.copyOf(capacity)
        handles = handles.copyOf(capacity)
        widths = widths.copyOf(capacity)
        heights = heights.copyOf(capacity)
        uvs = uvs.copyOf(capacity * 4)
        content = content.copyOf(capacity * 4)
    }

    private companion object {
        const val INITIAL_CAPACITY = 128
        const val WHITE = 0xFFFFFFFF.toInt()
    }
}
