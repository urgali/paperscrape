package com.paperscrape.livewallpaper.engine

import android.graphics.LinearGradient
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.ColorUtils

/**
 * Reuses gradient `Shader` instances instead of constructing one per gradient per frame.
 *
 * ### What it saves
 *
 * [CanvasSceneTarget]'s gradient entry points ([SceneCanvas.drawVerticalGradientRect],
 * [SceneCanvas.drawVerticalGradientShape], [SceneCanvas.drawRadialGlow], [SceneCanvas.drawFadingGlow])
 * each need a `LinearGradient` or a `RadialGradient`, a native-backed object. Their arguments come from
 * the day phase and the palette, and the engine's hour (`PaperWallpaperService.sceneHourNow`) quantises
 * the clock to the minute, so a frame asks for the gradients the frame before asked for, and almost
 * every request repeats one already built. Scrolling changes nothing: the gradient is vertical and the
 * scroll is horizontal, so a moving scene asks for the same gradients as a still one. A glow that moves -- the moon
 * hopping while it laughs, the sun and the moon where the sky scrolls -- keeps its shader too: it is drawn round (0, 0)
 * and the canvas moves it.
 * `CanvasGradientAllocationTest` drives the real renderer and holds both halves: a small fixed set of
 * distinct gradients over a minute's frames, and one shader built per distinct gradient.
 *
 * ### Why bounded, and why the hit rate is nonetheless high
 *
 * The same reasoning as [TintFilterCache]. Colours are day/night blends, so a new one can appear on
 * any frame and an unbounded map would grow for as long as the wallpaper runs; [IntKeyLruSlots]
 * caps each table at [CAPACITY] with exact LRU eviction, so memory is constant regardless of
 * uptime. The key holds the alpha too, so a glow whose alpha changed every frame would miss every
 * frame: such a glow is [SceneCanvas.drawFadingGlow], one gradient at full alpha faded by the paint. The still moon's
 * alone does, in the seconds it takes to come out and to fade.
 * Misses happen at the minute boundary and during the dawn and dusk ramps, and each builds one shader.
 *
 * ### Why per-instance and not an `object`
 *
 * [TintFilterCache] is a global and pays `@Synchronized` for it. This one is owned by the
 * [CanvasSceneTarget] that uses it, and a target is used by exactly one thread: the engine's
 * fallback target by the main looper, the settings preview's by the Compose UI thread, a test's by
 * its own. There is nothing to synchronise, so a draw call takes no monitor. It also means the
 * many short-lived targets the theme gallery creates cannot pollute a shared table, and that each
 * cache dies with its owner rather than needing a trim hook.
 */
internal class GradientShaderCache {

    /**
     * Comfortably above the number of distinct gradients live at once (`CanvasGradientAllocationTest`
     * holds a day scene's to six), so a frame never evicts an entry it is about to need again, with
     * room for the transient extras a dawn ramp produces. Constant memory: at most [CAPACITY] shaders
     * per kind plus two `IntArray(80)` and two `IntArray(16)`.
     */
    private val linearSlots = IntKeyLruSlots(CAPACITY)
    private val linearShaders = arrayOfNulls<LinearGradient>(CAPACITY)

    private val radialSlots = IntKeyLruSlots(CAPACITY)
    private val radialShaders = arrayOfNulls<RadialGradient>(CAPACITY)

    /**
     * How many `Shader` objects this cache has constructed since it was created.
     *
     * Exists so the saving is measured rather than asserted: `CanvasGradientAllocationTest`
     * drives the real renderer and checks this against the number of *distinct* gradients it asked
     * for. Incremented only on a miss, so it costs nothing on the path it measures.
     */
    var built: Int = 0
        private set

    /**
     * A vertical two-stop gradient from [topColor] at [topY] to [bottomColor] at [bottomY].
     *
     * The returned shader must be treated as immutable and must not be retained beyond the current
     * draw call — after eviction the same instance belongs to a different gradient. Assigning it to
     * a `Paint` for the duration of one draw, which is how the backend uses it, is safe.
     */
    fun linear(topY: Float, bottomY: Float, topColor: Int, bottomColor: Int): LinearGradient {
        val k0 = topY.toRawBits()
        val k1 = bottomY.toRawBits()
        val existing = linearSlots.find(k0, k1, topColor, bottomColor, 0)
        if (existing >= 0) {
            // A slot found by `find` always has its shader populated, but fall through to
            // construction rather than asserting: a null here would mean a bug in this class, and
            // silently rendering correctly beats taking the wallpaper down.
            linearShaders[existing]?.let { return it }
        }
        val slot = if (existing >= 0) existing else linearSlots.reserve(k0, k1, topColor, bottomColor, 0)
        val shader = LinearGradient(
            0f, topY, 0f, bottomY, topColor, bottomColor, Shader.TileMode.CLAMP,
        )
        linearShaders[slot] = shader
        built++
        return shader
    }

    /**
     * A radial falloff round (0, 0) from [color] at [centerAlpha] in the middle to the same colour at alpha 0 at
     * [radius]; the canvas is translated to the glow's place. Same retention rule as [linear].
     */
    fun radial(radius: Float, color: Int, centerAlpha: Int): RadialGradient {
        val k0 = radius.toRawBits()
        val existing = radialSlots.find(k0, color, centerAlpha, 0, 0)
        if (existing >= 0) {
            radialShaders[existing]?.let { return it }
        }
        val slot = if (existing >= 0) existing else radialSlots.reserve(k0, color, centerAlpha, 0, 0)
        val shader = RadialGradient(
            0f, 0f, radius,
            ColorUtils.setAlphaComponent(color, centerAlpha),
            ColorUtils.setAlphaComponent(color, 0),
            Shader.TileMode.CLAMP,
        )
        radialShaders[slot] = shader
        built++
        return shader
    }

    private companion object {
        const val CAPACITY = 16
    }
}
