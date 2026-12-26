package com.paperscrape.livewallpaper.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes

/**
 * Decodes each sprite resource once and keeps the [Bitmap], releasing it again under memory
 * pressure or once the GPU backend has uploaded it ([release]). The sprites are PNGs under
 * `res/drawable-nodpi/`, so drawing one is a blit of pixels decoded once, not a `Path` walked with
 * antialiasing every frame.
 *
 * A plain object rather than something tied to a particular renderer instance's lifecycle:
 * [Bitmap]s decoded from resources are immutable and resource IDs are stable for the whole
 * process, so there's no reason to re-decode when [SceneObjectRenderer] itself gets recreated
 * (e.g. on every theme switch, see `PaperRenderer.syncObjectRendererWithTheme`). A wallpaper
 * process can also host a preview engine and the live engine at the same time, and both share this
 * cache.
 *
 * ## Memory pressure
 *
 * Every sprite here is re-decodable from resources, so nothing needs to be kept: the only cost of
 * dropping one is decoding it again the next time it is drawn. That makes the cache a good citizen
 * under pressure; holding every decoded sprite unconditionally (`SpriteGeometryTest.decodedByteBudget`
 * measures what the set decodes to) would make this process a preferred victim of the low-memory
 * killer -- which for a live wallpaper means the user's home screen goes black.
 *
 * [onTrimMemory] applies [MemoryPressurePolicy], evicting least-recently-drawn sprites down to a
 * fraction of current usage, or everything when the process is a kill candidate. Sprites are
 * dropped, never `recycle()`d: dropping the reference is enough for the platform to reclaim the
 * pixels (bitmap storage has been GC-tracked native memory since API 26, and `minSdk` is 26), and
 * `recycle()` would risk an `IllegalStateException` if anything still held a reference.
 *
 * ## Synchronisation
 *
 * Every mutating path is guarded by the cache's own monitor, because several threads reach this
 * object: each GPU engine's render thread decodes sprites (a process can host two engines at once),
 * and the main thread delivers the memory-pressure signals and draws the `Canvas` fallback and the
 * settings previews. A trim can therefore come in the middle of another thread's draw.
 *
 * Locking here is cheap in the case that matters. A steady frame is all cache *hits*, and an
 * uncontended monitor on a hit costs a biased/thin-lock acquire and no allocation; the expensive
 * path is the decode, which happens once per sprite until the bitmap is released -- by an upload
 * on the GPU path or by memory pressure -- and never on a steady frame.
 *
 * `drawable-nodpi` (not a density-specific bucket like `drawable-xxhdpi`) is deliberate -- these
 * sprites are drawn at a fixed "sprite pixels per unit" scale via an explicit `canvas.scale()` at
 * draw time (the `canvas.scale()` [SpriteBlitter]'s `blit` makes for
 * [SpriteScale.SCENE_UNITS]). Keeping the assets out of a density bucket avoids Android's automatic
 * density upscaling working against that explicit scale.
 */
object SpriteCache {

    private val index = SpriteCacheIndex()
    private var bitmaps = arrayOfNulls<Bitmap>(32)

    /**
     * Reused across every decode. `BitmapFactory.Options` is not consulted after `decodeResource`
     * returns, so one shared instance avoids an allocation per cache miss.
     */
    private val decodeOptions = BitmapFactory.Options().apply { inScaled = false }

    /** Bytes currently held. Exposed for diagnostics; not used by the render path. */
    val cachedBytes: Long get() = index.totalBytes

    /** Number of sprites currently decoded. Exposed for diagnostics. */
    val cachedCount: Int get() = index.size

    @Synchronized
    fun get(context: Context, @DrawableRes resId: Int): Bitmap {
        val existing = index.find(resId)
        if (existing >= 0) {
            bitmaps[existing]?.let { return it }
        }
        val bitmap = BitmapFactory.decodeResource(context.resources, resId, decodeOptions)
            ?: error("SpriteCache: failed to decode resource $resId")
        val slot = index.put(resId, bitmap.allocationByteCount)
        if (slot >= bitmaps.size) {
            bitmaps = bitmaps.copyOf(maxOf(slot + 1, bitmaps.size * 2))
        }
        bitmaps[slot] = bitmap
        return bitmap
    }

    /**
     * Applies [MemoryPressurePolicy] for one `onTrimMemory` level.
     *
     * @param anyEngineVisible whether any wallpaper engine is currently drawing. The settings
     *   screen's previews also draw from this cache, in this process, and are not counted; with no
     *   visible engine a full release costs the wallpaper nothing until it is shown again.
     */
    @Synchronized
    fun onTrimMemory(level: Int, anyEngineVisible: Boolean) {
        when (MemoryPressurePolicy.actionFor(level, anyEngineVisible)) {
            TrimAction.KEEP_ALL -> Unit
            TrimAction.TRIM_TO_HALF -> evictTo(index.totalBytes / 2)
            TrimAction.TRIM_TO_QUARTER -> evictTo(index.totalBytes / 4)
            TrimAction.RELEASE_ALL -> clear()
        }
    }

    /**
     * Drops the decoded pixels for [resId], which the caller has finished with.
     *
     * The GPU renderer calls this once it has uploaded a sprite into a texture: from then on the
     * pixels live on the GPU and the CPU copy is a duplicate, heap held for no benefit. Re-decoding
     * is always available — that is the same property that makes memory-pressure eviction safe — so
     * the only cost of being wrong here is one decode.
     *
     * Deliberately *not* folded into [get]: the `Canvas` backend, which the settings preview and
     * the EGL fallback both use, needs the bitmap on every single frame and must not release it.
     * Who releases and when is the caller's decision, not this cache's.
     */
    @Synchronized
    fun release(@DrawableRes resId: Int) {
        val slot = index.remove(resId)
        if (slot >= 0) bitmaps[slot] = null
    }

    /** Drops every cached sprite. They are re-decoded lazily the next time they are drawn. */
    @Synchronized
    fun clear() {
        java.util.Arrays.fill(bitmaps, null)
        index.clear()
    }

    /**
     * Evicts least-recently-drawn sprites until at most [budgetBytes] remain.
     *
     * Least-recently-drawn rather than largest-first on purpose: the biggest sprites are seasonal
     * set pieces such as the sleigh, which are drawn rarely and so fall out naturally, while a
     * size-first policy would evict them and then immediately re-decode them mid-effect.
     */
    private fun evictTo(budgetBytes: Long) {
        while (index.totalBytes > budgetBytes) {
            val slot = index.evictLeastRecentlyUsed()
            if (slot < 0) break
            bitmaps[slot] = null
        }
    }
}
