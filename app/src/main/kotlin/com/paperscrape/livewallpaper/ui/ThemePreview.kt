package com.paperscrape.livewallpaper.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import com.paperscrape.livewallpaper.engine.CanvasSceneTarget
import com.paperscrape.livewallpaper.engine.DistantVillage
import com.paperscrape.livewallpaper.engine.PaperMountain
import com.paperscrape.livewallpaper.engine.PaperRenderer
import com.paperscrape.livewallpaper.engine.SceneState
import com.paperscrape.livewallpaper.engine.StarField
import com.paperscrape.livewallpaper.engine.PreviewItem
import com.paperscrape.livewallpaper.engine.SceneCustomization
import com.paperscrape.livewallpaper.engine.SceneShape
import com.paperscrape.livewallpaper.engine.SceneTheme
import com.paperscrape.livewallpaper.engine.SpriteBlitter
import com.paperscrape.livewallpaper.engine.SpriteScale
import com.paperscrape.livewallpaper.engine.ThemePreviewGeometry
import com.paperscrape.livewallpaper.engine.ThemePreviewScene
import com.paperscrape.livewallpaper.engine.ThemePreviewScenes
import com.paperscrape.livewallpaper.engine.setColourWithAlpha
import kotlin.math.sin

/**
 * A theme's preview: a real mini scene, drawn from the shipping sprites with the theme's own
 * palette and the customization it actually carries.
 *
 * **Deliberately not a live wallpaper in a card.** There is no GL context, no animation, no timer
 * and no per-frame state: [ThemePreviewScenes.forScene] builds a plain description, kept across recompositions
 * until what it shows changes, and this composable replays it. **The card draws the stretch of the scene where the wallpaper is
 * now** (decision 149, [ThemePreviewScenes.forScene]): its street, worked out off the main thread, the card blank until it
 * is first ready, so a card never shows another stretch first. A change of what it shows (a setting, another stretch read
 * at a recomposition) keeps the card drawn until the new one is ready and replaces it whole. The stretch is read when the
 * card's street is worked out and at each composition: the wallpaper does not move while the settings cover it. Sprite bitmaps come from
 * the process-wide `SpriteCache`, so twelve cards decode one
 * shared set rather than twelve. The whole cost of a card is a fixed set of static blits, paid on
 * composition and on scroll, and nothing at rest.
 *
 * A sky gradient, a circle for the sun and a rectangle for the hills would be honest about the
 * palette and silent about everything else, and would leave six of the twelve built-in themes
 * looking alike in the gallery.
 */
@Composable
internal fun ThemeScenePreview(
    theme: SceneTheme,
    /** What the wallpaper would draw for [theme]: its callers resolve it as the engine does. */
    customization: SceneCustomization,
    modifier: Modifier = Modifier,
    forceNight: Boolean? = null,
) {
    val context = LocalContext.current
    // The scene's seed and the stretch on the wallpaper's screen ([SceneState]): the card shows where the scene is now. The
    // file is read, once a process, off the main thread before the street is worked out; until then the keys below hold the
    // defaults, so the first composition after it works the same card out once more.
    val scene by produceState<ThemePreviewScene?>(null, theme.id, customization, forceNight, SceneState.seed, SceneState.shownStretch) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            SceneState.load(context)
            ThemePreviewScenes.forScene(theme, customization, forceNight, SceneState.seed, SceneState.shownStretch)
        }
    }
    // One blitter, one canvas adapter, one paint and one shape per preview, built once.
    val blitter = remember(context) { SpriteBlitter(context) }
    val target = remember { CanvasSceneTarget() }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val shape = remember { SceneShape() }

    Canvas(modifier = modifier) {
        val ready = scene ?: return@Canvas
        val scale = ThemePreviewGeometry.scaleFor(size.width)
        drawIntoCanvas { canvas ->
            target.bind(canvas.nativeCanvas)
            target.save()
            target.scale(scale, scale)
            drawScene(ready, target, blitter, paint, shape)
            target.restore()
            target.unbind()
        }
    }
}

private fun drawScene(
    scene: ThemePreviewScene,
    target: CanvasSceneTarget,
    blitter: SpriteBlitter,
    paint: Paint,
    shape: SceneShape,
) {
    val w = ThemePreviewScene.WIDTH_UNITS
    val h = ThemePreviewScene.HEIGHT_UNITS
    val horizon = ThemePreviewScene.HORIZON_UNITS

    // Sky, then the band below it flooded with the sky's low colour so the hill silhouette's
    // troughs have something behind them.
    target.drawVerticalGradientRect(0f, 0f, w, horizon, scene.skyTop, scene.skyBottom)
    paint.color = scene.skyBottom
    target.drawRect(0f, horizon - 1f, w, h, paint)

    // The sky's own dots: the stars, which stay above the town -- points, and the scene's paper crosses and five-pointed
    // stars (decision 120).
    for (dot in scene.dots) {
        if (dot.front) continue
        if (dot.y > horizon - 8f) continue
        paint.setColourWithAlpha(dot.colour, dot.alpha)
        when (dot.kind) {
            StarField.CROSS -> {
                diamond(shape, dot.x, dot.y, dot.radius, 0.24f * dot.radius)
                target.drawShape(shape, paint)
                diamond(shape, dot.x, dot.y, 0.19f * dot.radius, 0.8f * dot.radius)
                target.drawShape(shape, paint)
            }
            StarField.STAR5 -> {
                shape.reset()
                shape.moveTo(dot.x, dot.y)
                for (k in 0..10) {
                    val a = (-90.0 + 36.0 * k) * Math.PI / 180.0
                    val r = if (k % 2 == 0) dot.radius else dot.radius * 0.45f
                    shape.lineTo(dot.x + (r * Math.cos(a)).toFloat(), dot.y + (r * Math.sin(a)).toFloat())
                }
                shape.close()
                target.drawShape(shape, paint)
            }
            else -> target.drawCircle(dot.x, dot.y, dot.radius, paint)
        }
    }

    for (item in scene.backdrop) if (item.y < horizon) drawItem(item, target, blitter, paint, shape)

    // The wallpaper's own mountain, the parabolic arch of [PaperMountain], standing on the ground
    // line; the hills, drawn next, cover its foot. The Desert has no dunes here: the wallpaper
    // draws none, so neither does the card.
    val base = horizon + 2f
    for (peak in scene.peaks) {
        // The wallpaper's own paper mountain, two tones over its shadow ([PaperMountain], decision 127).
        val height = base - peak.peakY
        PaperMountain.draw(target, shape, paint, peak.x, base, peak.halfWidth * 2f, height, peak.colour, PaperRenderer.mountainShadowOffset(height))
        // Its village, before the next mountain covers what it covers ([DistantVillage]): a pixel of the gallery card.
        val v = peak.village ?: continue
        val px = 1f / ThemePreviewScenes.GALLERY_PX_PER_UNIT
        cardVillage.layout(peak.x, base, peak.halfWidth * 2f, height, v.seed, v.houses, v.unit, px)
        cardVillage.draw(target, blitter, v.seed, v.unit, px, peak.colour, v.night, v.snow ?: DistantVillage.NO_SNOW, v.christmas, v.walls, v.houseColours, bulbRadius = 1.1f * px)
    }

    // The hills: one silhouette with a gentle wave, matching the single hill layer the scene
    // actually draws.
    paint.color = scene.groundColour
    shape.reset()
    shape.moveTo(0f, h)
    shape.lineTo(0f, horizon + 4f)
    var i = 0
    while (i <= 32) {
        val x = i * (w / 32f)
        shape.lineTo(x, horizon + 2f + 3f * sin(i * 0.7f + 1.2f) + 1.6f * sin(i * 1.9f))
        i++
    }
    shape.lineTo(w, horizon + 4f)
    shape.lineTo(w, h)
    shape.close()
    target.drawShape(shape, paint)

    if (scene.hasLake) {
        paint.color = scene.lake.colour
        target.drawRect(0f, scene.lake.top, w, scene.lake.bottom, paint)
    }
    // Immediately after the water, and in a pass of its own: see [ThemePreviewScene.water]. In
    // `backdrop`, which is split at the horizon, the boats of the one theme whose water reaches
    // above the horizon would be painted under it and vanish.
    for (item in scene.water) drawItem(item, target, blitter, paint, shape)

    for (item in scene.backdrop) if (item.y >= horizon) drawItem(item, target, blitter, paint, shape)
    for (item in scene.items) drawItem(item, target, blitter, paint, shape)

    if (scene.hasRoad) {
        paint.color = scene.roadColour
        target.drawRect(0f, ThemePreviewScenes.ROAD_TOP, w, ThemePreviewScenes.ROAD_BOTTOM, paint)
        paint.color = ROAD_LINE_COLOUR
        var x = 4f
        while (x < w) {
            target.drawRect(x, (ThemePreviewScenes.ROAD_TOP + ThemePreviewScenes.ROAD_BOTTOM) / 2f - 0.8f, x + 16f, (ThemePreviewScenes.ROAD_TOP + ThemePreviewScenes.ROAD_BOTTOM) / 2f + 0.8f, paint)
            x += 36f
        }
        for (item in scene.cars) drawItem(item, target, blitter, paint, shape)
    }

    for (item in scene.ground) drawItem(item, target, blitter, paint, shape)

    // Rain, snow and falling leaves are drawn over the scene, the way the real precipitation layer
    // is. Told apart from the stars by radius they would be painted in the sky pass, rain and snow
    // being smaller than a leaf, and a snowy card would snow only behind the town.
    for (dot in scene.dots) {
        if (!dot.front) continue
        paint.setColourWithAlpha(dot.colour, dot.alpha)
        target.drawCircle(dot.x, dot.y, dot.radius, paint)
    }
}

private fun drawItem(item: PreviewItem, target: CanvasSceneTarget, blitter: SpriteBlitter, paint: Paint, shape: SceneShape) {
    target.save()
    target.translate(item.x, item.y)
    target.scale(item.scale, item.scale)
    for (part in item.parts) {
        val outline = part.outline
        if (part.rectWidth > 0f) {
            // A flat card, not a sprite: a house's lit window over its dark glass at night, a shut
            // building's blinds, or a band of the bar's tables and chairs or of a parasol on the lake's shore.
            paint.color = part.tint ?: continue
            target.drawRect(part.ox, part.oy, part.ox + part.rectWidth, part.oy + part.rectHeight, paint)
        } else if (outline != null) {
            // A flat card of a shape: a band of a shut building's shutter, cut from its door's outline, a tower's
            // Christmas star, a shore parasol's sail or deckchair, or a petal of a firework's paper flower.
            paint.color = part.tint ?: continue
            shape.reset()
            shape.moveTo(outline[0], outline[1])
            var i = 2
            while (i < outline.size) {
                shape.lineTo(outline[i], outline[i + 1])
                i += 2
            }
            shape.close()
            target.drawShape(shape, paint)
        } else if (part.discRadius > 0f) {
            // A Christmas bulb, Rudolph's nose or a paper flower's middle: a disc, as the wallpaper's preview draws
            // one -- a circle on a Canvas.
            blitter.drawDisc(target, part.ox, part.oy, part.discRadius, part.tint ?: continue, part.alpha)
        } else if (part.scale != 1f || part.mirrored) {
            // A sprite drawn at a scale of its own from its origin: a decoration of a building, larger than its size
            // (a wreath, scaled as `drawWreath` scales it), or the scarecrow at a snowman's height; or mirrored about
            // it, a roof's right-hand cobweb -- tinted where it is a mask, as the cobweb is.
            target.save()
            target.translate(part.ox, part.oy)
            target.scale(if (part.mirrored) -part.scale else part.scale, part.scale)
            val tint = part.tint
            if (tint != null) {
                blitter.drawTinted(target, part.resId, 0f, 0f, SpriteScale.SCENE_UNITS, tint, part.alpha)
            } else {
                blitter.draw(target, part.resId, 0f, 0f, SpriteScale.SCENE_UNITS, part.alpha, part.shade)
            }
            target.restore()
        } else if (part.tint != null) {
            if (part.added) {
                blitter.drawTintedAdded(target, part.resId, part.ox, part.oy, SpriteScale.SCENE_UNITS, part.tint, part.alpha)
            } else {
                blitter.drawTinted(target, part.resId, part.ox, part.oy, SpriteScale.SCENE_UNITS, part.tint, part.alpha)
            }
        } else {
            blitter.draw(target, part.resId, part.ox, part.oy, SpriteScale.SCENE_UNITS, part.alpha, part.shade)
        }
    }
    target.restore()
}

private const val ROAD_LINE_COLOUR = 0xFFE8E2D2.toInt()

/** The card's villages, laid out and drawn one at a time on the UI thread. */
private val cardVillage = DistantVillage()

/** A diamond about ([cx], [cy]) reaching [rx] across and [ry] up and down, into [shape]: half of a paper cross. */
private fun diamond(shape: SceneShape, cx: Float, cy: Float, rx: Float, ry: Float) {
    shape.reset()
    shape.moveTo(cx - rx, cy)
    shape.lineTo(cx, cy - ry)
    shape.lineTo(cx + rx, cy)
    shape.lineTo(cx, cy + ry)
    shape.close()
}
