package com.paperscrape.livewallpaper.engine

import android.graphics.Paint
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin

/**
 * About once a minute of wallpaper on screen, Santa's sleigh -- pulled by two reindeer -- glides across the upper
 * sky, dropping a little trail of falling gifts as it goes. Purely decorative and self-contained, following the same
 * "periodic event" pattern as [FireworkEffect].
 *
 * **The rhythm** is `DESIGN_NOTES.md` §12, decision 73's: the next flight sets off 25 to 60 s after the last one
 * ends, and a flight lasts 9 to 13 s, so a pass comes every 34 to 73 s of wallpaper on screen, 49 to 106 an hour; the
 * line under *Santa* says "about once a minute".
 *
 * The group itself is drawn by the caller through [draw]'s `spriteDraw` ([SantaSleighDrawer], from its pieces); only
 * the falling gifts are drawn here. They leave from the presents behind Santa and keep some of the
 * sleigh's speed as they fall, at the group's scale ([setGroupGeometry]).
 */
class SantaSleighEffect {

    /**
     * Blits the sleigh: its centre, its facing (+1/-1), its alpha and the turn of its flight's slope in degrees ([pathDegrees]).
     * A `fun interface` with `Float` parameters rather than a function type, which would box the floats on every call.
     */
    fun interface SleighBlit {
        fun blit(x: Float, y: Float, dir: Float, alpha: Float, pathDegrees: Float)
    }

    private data class FallingGift(
        val x: Float,
        val startY: Float,
        /** The sleigh's speed across it keeps for a moment, in px a second, slowing to a stop as it lands. */
        val vx: Float,
        /** Half its side, in px: at the group's scale. */
        val half: Float,
        val targetY: Float,
        val fallDuration: Float,
        var age: Float = 0f,
        val colorIndex: Int,
    ) {
        /** Eased (progress²) fall -- starts slow right after being tossed, accelerates like
         * gravity, and lands exactly on [targetY] after [fallDuration], regardless of screen
         * size (both Y values are already absolute pixel positions computed from the actual
         * screen height at spawn time). */
        val y: Float
            get() {
                val progress = (age / fallDuration).coerceIn(0f, 1f)
                return startY + (targetY - startY) * progress * progress
            }

        /** Where it is across: the speed it left the sleigh with, falling to nothing by the end of the fall. */
        val xNow: Float
            get() {
                val a = age.coerceIn(0f, fallDuration)
                return x + vx * a * (1f - a / (2f * fallDuration))
            }
    }

    private var flying = false
    private var flightProgress = 0f // 0..1 across the screen
    private var flightDuration = 10f
    private var flightY = 0f
    private var reverse = false
    private var timeUntilNextFlight = 8f
    private var giftDropTimer = 0f

    /** How high the flight's slow wave goes, in px: [WAVE_HEIGHT] of the screen's height. */
    private var waveAmpPx = 0f
    private val fallingGifts = mutableListOf<FallingGift>()

    /** How many gifts are falling now (`PaperRenderer.santaGiftsFallingForTest`). */
    internal val giftsFalling: Int get() = fallingGifts.size

    /**
     * Seconds until the sleigh is in the sky: 0 from the moment it sets off to the end of its crossing, out of sight past
     * the edge of the screen; its countdown to the next flight while it waits. What the Headless Horseman reads to keep out of its way
     * (`HorsemanFlight.SKY_NEEDED_SECONDS`); read only: the sleigh's rhythm is its own and waits for nobody.
     */
    internal val secondsToFlight: Float get() = if (flying) 0f else maxOf(0f, timeUntilNextFlight)

    /** Whether a flight is in the sky, one flying on out after the switch went off included. */
    internal val inSky: Boolean get() = flying

    /**
     * The group's geometry on this screen, in px ([setGroupGeometry]): where a gift leaves the sack behind Santa from
     * the flight point (for a group flying left), the gifts' half side, and how far off each edge of the screen a
     * flight starts and ends -- past the group's whole half width, its bob and its turns included, or [MIN_MARGIN_PX],
     * whichever is more, so the group comes in and goes out whole, with nothing faded and nothing cut short.
     */
    private var sackDxPx = 0f
    private var sackDyPx = 10f
    private var giftHalfPx = 11f
    private var marginPx = MIN_MARGIN_PX

    /**
     * For the tests that count what a frame of the sleigh in flight allocates and packs into the atlas: from 0 to 1,
     * the flight held at that point of its crossing at every update; negative, the sleigh flies as it does on the
     * wallpaper. Nothing in the app sets it.
     */
    internal var heldProgress = -1f

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    /** The falling gifts' bow, scratch of [FallingGiftDrawer.draw]: this effect's own. */
    private val giftBow = SceneShape(4)

    /**
     * The group's size on this screen, from the renderer whenever the screen's size changes: where a gift
     * leaves the sack ([sackDx], [sackDy] px from the flight point, for a group flying left), its half side
     * ([giftHalf] px), and the group's half width ([groupHalfWidth] px), which keeps a flight starting and ending out
     * of sight: [EDGE_SPARE] of it and [EDGE_SPARE_PX] more, for the group's bob and its turns.
     */
    fun setGroupGeometry(sackDx: Float, sackDy: Float, giftHalf: Float, groupHalfWidth: Float) {
        sackDxPx = sackDx
        sackDyPx = sackDy
        giftHalfPx = giftHalf
        marginPx = maxOf(MIN_MARGIN_PX, groupHalfWidth * EDGE_SPARE + EDGE_SPARE_PX)
    }

    fun update(deltaSeconds: Float, enabled: Boolean, screenWidth: Float, screenHeight: Float) {
        // Falling gifts keep animating even if the flight itself is disabled mid-drop. By index,
        // from the end so a removal does not skip the next gift: an iterator here would be an object
        // every frame, gifts or none. `removeAt` keeps the others in order.
        for (i in fallingGifts.size - 1 downTo 0) {
            val g = fallingGifts[i]
            g.age += deltaSeconds
            // Landed, it rests on the pavement before it goes ([FallingGiftDrawer.REST_SECONDS]).
            if (g.age >= g.fallDuration + FallingGiftDrawer.REST_SECONDS) fallingGifts.removeAt(i)
        }

        // Switched off (or the theme changed), a flight under way flies on out of the screen, throwing nothing more; no
        // new one starts.
        if (!enabled && (!flying || heldProgress >= 0f)) {
            flying = false
            return
        }
        if (heldProgress >= 0f) {
            if (!flying) startFlight(screenHeight)
            flightProgress = heldProgress
        }

        if (flying) {
            flightProgress += deltaSeconds / flightDuration
            giftDropTimer -= deltaSeconds
            if (enabled && giftDropTimer <= 0f && flightProgress in 0.1f..0.9f) {
                spawnFallingGift(screenWidth, screenHeight)
                giftDropTimer = 0.9f + SceneRandom.source.nextFloat() * 0.6f
            }
            if (heldProgress >= 0f) {
                flightProgress = heldProgress
            } else if (flightProgress >= 1f) {
                flying = false
                timeUntilNextFlight = 25f + SceneRandom.source.nextFloat() * 35f // next flight in ~25-60s
            }
        } else {
            timeUntilNextFlight -= deltaSeconds
            if (timeUntilNextFlight <= 0f) {
                startFlight(screenHeight)
            }
        }
    }

    private fun startFlight(screenHeight: Float) {
        flying = true
        flightProgress = 0f
        flightDuration = 9f + SceneRandom.source.nextFloat() * 4f
        flightY = screenHeight * (0.10f + SceneRandom.source.nextFloat() * 0.16f)
        reverse = SceneRandom.source.nextBoolean()
        giftDropTimer = 1.2f
        waveAmpPx = screenHeight * WAVE_HEIGHT
    }

    /** How far the slow wave lifts the flight at [progress] of its crossing, in px (positive up). */
    private fun waveLift(progress: Float): Float = sin(progress * WAVE_RADIANS) * waveAmpPx

    private fun spawnFallingGift(screenWidth: Float, screenHeight: Float) {
        val x = currentX(screenWidth)
        // Lands on the pavement, the band derived from PAVEMENT_FAR/NEAR rather than restated, so it
        // moves with the road. Houses stop at OBJECT_BAND_BOTTOM_Y_FRACTION (0.710), the painted
        // carriageway runs 0.7378..0.7982 and its two wheel lines sit at 0.754 and 0.782; this effect
        // draws after the cars, so a gift aimed at the road would land over a car roof whenever a
        // drop met traffic.
        val targetY = screenHeight * (
            SceneSpace.PAVEMENT_FAR_Y_FRACTION +
                SceneRandom.source.nextFloat() *
                (SceneSpace.PAVEMENT_NEAR_Y_FRACTION - SceneSpace.PAVEMENT_FAR_Y_FRACTION)
            )
        // From the presents behind Santa ([giftStartX]), and with half the sleigh's speed across, the way it flies,
        // which it loses as it falls.
        val speed = (screenWidth + marginPx * 2f) / flightDuration * motion(reverse)
        fallingGifts.add(
            FallingGift(
                x = giftStartX(x, sackDxPx, reverse),
                startY = flightY + sackDyPx - waveLift(flightProgress),
                vx = speed * GIFT_KEEPS_SPEED,
                half = giftHalfPx,
                targetY = targetY,
                fallDuration = 1.6f + SceneRandom.source.nextFloat() * 0.5f,
                // A draw of three, whatever the gifts look like, so the random stream after it, and every flight it
                // decides, stays the same: what it picks is the gift's look with its fall's length ([FallingGiftDrawer]).
                colorIndex = SceneRandom.source.nextInt(GIFT_COLOUR_DRAWS),
            ),
        )
    }

    private fun currentX(screenWidth: Float): Float {
        val travel = screenWidth + marginPx * 2f
        val raw = flightProgress * travel - marginPx
        return if (reverse) screenWidth - raw else raw
    }

    /**
     * The group itself is drawn from sprites -- its pieces, by [SantaSleighDrawer] -- and this class has
     * no [android.content.Context]/[SpriteCache] access of its own, so the drawing is delegated back to the caller
     * (which already has it) via [spriteDraw]. The falling gifts are flat shapes ([FallingGiftDrawer]), drawn only
     * while any are falling or resting on the pavement; their state lives in this class.
     *
     * [spriteDraw] receives the sleigh's current center (x, y), on its slow wave, its facing direction (+1/-1, already
     * accounting for [reverse]), its alpha (1: the group comes in and goes out whole, past the edges, never faded) and
     * the turn of the wave's slope -- called once per frame while it flies.
     */
    fun draw(canvas: SceneCanvas, elapsedSeconds: SceneTime, screenWidth: Float, spriteDraw: SleighBlit) {
        // By index: a `for (g in fallingGifts)` builds an iterator every frame.
        for (i in fallingGifts.indices) {
            val g = fallingGifts[i]
            FallingGiftDrawer.draw(canvas, fillPaint, giftBow, g.xNow, g.y, g.half, g.age, g.fallDuration, g.colorIndex, g.vx)
        }

        if (!flying) return
        val x = currentX(screenWidth)
        // The sleigh faces left -- the reindeer are drawn at the left end of the group and pull away
        // from the sleigh -- so the unflipped group is the leftward-travelling one (`reverse`: the
        // flight runs from the right edge to the left).
        val dir = -motion(reverse)
        val bob = elapsedSeconds.sinAt(3f) * 4f
        // The group's nose follows the wave's slope: dy/dx on the screen, y down and x the way it flies.
        val slope = cos(flightProgress * WAVE_RADIANS) * WAVE_RADIANS * waveAmpPx / (screenWidth + marginPx * 2f)
        val pathDegrees = Math.toDegrees(atan((-slope * motion(reverse)).toDouble())).toFloat()
        spriteDraw.blit(x, flightY + bob - waveLift(flightProgress), dir, 1f, pathDegrees)
    }

    companion object {
        /** The least distance off each edge of the screen a flight starts and ends at, in px. */
        const val MIN_MARGIN_PX = 160f

        /** How far past the group's half width a flight starts and ends: its bob and its turns, so it leaves whole. */
        const val EDGE_SPARE = 1.08f
        const val EDGE_SPARE_PX = 8f

        /**
         * The flight's slow wave ("Lenta"): [WAVE_HEIGHT] of the screen's height (about 14 px on the BV6600), one wave
         * across the crossing.
         */
        const val WAVE_HEIGHT = 0.010f
        const val WAVE_RADIANS = 6.2831855f

        /** Which way a flight crosses the screen: -1 to the left ([reverse], the drawings' own way), +1 to the right. */
        internal fun motion(reverse: Boolean): Float = if (reverse) -1f else 1f

        /**
         * Where a gift leaves the presents behind Santa, from the flight point [x]: [sackDxPx] to the right of it for a
         * group flying left (its drawings' own way, `SantaSleighDrawer.sackDxPx`), to the left when mirrored -- the
         * side the group comes from.
         */
        internal fun giftStartX(x: Float, sackDxPx: Float, reverse: Boolean): Float = x - sackDxPx * motion(reverse)

        /** How many values a gift's colour draw takes from [SceneRandom.source]: three. */
        const val GIFT_COLOUR_DRAWS = 3

        /** How much of the sleigh's speed across a gift leaves with. */
        const val GIFT_KEEPS_SPEED = 0.5f

    }

}
