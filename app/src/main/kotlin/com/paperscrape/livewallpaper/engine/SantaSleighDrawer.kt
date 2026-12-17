package com.paperscrape.livewallpaper.engine

import android.graphics.Paint
import kotlin.math.min

/**
 * How large Santa's sleigh is drawn: **in proportion to the people**, so on every phone Santa stands in the
 * same relation to an adult walking near the road.
 *
 * Santa is in proportion to the people (decision 73): [SantaSleighTable.SANTA_TO_PEDESTRIAN]. A pedestrian's height
 * follows the screen's height (`SceneSpace.sceneScale`), so the group does too. Never drawn larger than its sprites'
 * own detail, [MAX_PX_PER_UNIT].
 */
internal object SantaSleighScale {

    /** The sprites' own detail: 3 px a unit (`SpriteBlitter.SPRITE_PIXELS_PER_UNIT`), never exceeded. */
    const val MAX_PX_PER_UNIT = 3f

    /** An adult walking on the near row of the pavement, in px, on a screen [screenHeightPx] tall. */
    fun pedestrianPx(screenHeightPx: Float): Float =
        SceneSpace.PERSON_METRES_TALL * SceneSpace.pixelsPerMetre(screenHeightPx) *
            SceneSpace.perspectiveScaleAt(SceneSpace.PAVEMENT_NEAR_Y_FRACTION)

    /** Santa's height in the group's units: his hat's top to the sleigh's rim, what is seen of him. */
    val SANTA_UNITS_TALL: Float get() = SantaSleighTable.SANTA_BOTTOM - SantaSleighTable.SANTA_TOP

    /** Pixels a unit of the group on a screen [screenHeightPx] tall. */
    fun pxPerUnit(screenHeightPx: Float): Float =
        min(SantaSleighTable.SANTA_TO_PEDESTRIAN * pedestrianPx(screenHeightPx) / SANTA_UNITS_TALL, MAX_PX_PER_UNIT)
}

/**
 * Draws Santa's sleigh group from its pieces: two reindeer galloping in four poses, the cords, the sleigh with Santa and
 * his sack, Santa's waving arm and his head, and Rudolph's red nose. The pieces and where they stand are [SantaSleighTable], written by
 * `tools/assets/sleigh/build_sleigh.py`; the flight and the gifts are [SantaSleighEffect]'s (whole in and out, never faded).
 *
 * - **The reindeer gallop**: four poses each, [POSES_PER_SECOND], each on its own beat (the second half a stride
 *   behind), each bobbing with its stride; the sleigh sways a little behind them; the cords follow.
 * - **Santa is merry** ("Allegro"): he waves briskly, his arm turned round the shoulder from its rest
 *   ([SantaSleighTable.ARM_REST_DEGREES], [SantaSleighTable.ARM_SWING_DEGREES] each way, [ARM_RATE]); his head nods along
 *   round the neck ([SantaSleighTable.HEAD_SWING_DEGREES]); the sleigh bounces with the gallop, rocking round its front
 *   where the traces pull ([SantaSleighTable.ROCK_SWING_DEGREES], [ROCK_RATE]), the fist the reins leave rocking with it.
 * - **The group follows its flight**: turned by the angle of the flight's slope ([SantaSleighEffect], a slow wave),
 *   round the flight point.
 * - **The cords keep every detail whole**: the traces behind everything; the reins over the sleigh and behind
 *   the reindeer, from the top of Santa's fist to the front of each collar. The sleigh is drawn before the reindeer for
 *   that -- the two do not overlap. Reins drawn over everything would cut the glove, the sleigh's front scroll,
 *   Rudolph's bell and the second reindeer's head into pieces under 2 px on the BV6600.
 * - **By night as by day** (decision 73): no shade on
 *   the group; Rudolph's nose is the same red at every hour.
 * - **Rudolph is the second reindeer's drawing with a red nose over it** -- a disc of the atlas, by day and by night
 *   -- so the group has one series of poses.
 *
 * Nothing is allocated while drawing: the paints are built once, the table is read by index, the alpha is set with
 * [setAlphaWithoutAllocating] (`Paint.alpha =` allocates on Android 10).
 */
internal class SantaSleighDrawer(private val sprites: SpriteBlitter) {

    private val rein = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = SantaSleighTable.REIN_COLOUR
    }
    private val trace = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = SantaSleighTable.TRACE_COLOUR
    }

    /** The group's middle, in its units: the flight point is drawn there. */
    val middle: Float get() = MIDDLE

    /** Half the group's width in px at [pxPerUnit], for the effect's margins off the screen's edges. */
    fun halfWidthPx(pxPerUnit: Float): Float = (SantaSleighTable.RIGHT - SantaSleighTable.LEFT) * 0.5f * pxPerUnit

    /** Where a gift leaves the presents behind Santa, from the flight point, in px, for a group flying left. */
    fun sackDxPx(pxPerUnit: Float): Float = (SantaSleighTable.SACK_X - middle) * pxPerUnit
    fun sackDyPx(pxPerUnit: Float): Float = SantaSleighTable.SACK_Y * pxPerUnit

    /**
     * The group with its middle at ([x], [y]), facing [dir] (+1 to the left, the drawings' own way; -1 mirrored, to
     * the right), at [alpha] (1: the sleigh is never faded), at [pxPerUnit] ([SantaSleighScale.pxPerUnit]).
     */
    fun draw(canvas: SceneCanvas, x: Float, y: Float, dir: Float, alpha: Float, t: SceneTime, pxPerUnit: Float, pathDegrees: Float = 0f) {
        val sc = pxPerUnit
        val a = (alpha * 255).toInt().coerceIn(0, 255)
        val sleighBob = t.sinAt(SLEIGH_BOB_RATE) * SANTA_SLEIGH_BOB_UNITS
        // Santa's swings: the sleigh's rock round its front, the arm's wave round the shoulder, the head's nod round the neck.
        val rock = t.sinAt(ROCK_RATE) * SantaSleighTable.ROCK_SWING_DEGREES
        val arm = t.sinAt(ARM_RATE) * SantaSleighTable.ARM_SWING_DEGREES + SantaSleighTable.ARM_REST_DEGREES
        val head = t.sinAt(ROCK_RATE, HEAD_LAG) * SantaSleighTable.HEAD_SWING_DEGREES
        // The whole group turned with its flight's slope, round the flight point.
        canvas.save()
        if (pathDegrees != 0f) {
            canvas.translate(x, y)
            canvas.rotate(pathDegrees)
            canvas.translate(-x, -y)
        }
        val leadPose = pose(LEAD, t)
        val nearPose = pose(NEAR, t)
        val leadBob = deerBob(LEAD, t)
        val nearBob = deerBob(NEAR, t)
        // 1. the traces, behind the reindeer: Rudolph's girth to the second's collar, the second's girth to the sleigh
        trace.strokeWidth = SantaSleighTable.SANTA_TRACE_UNITS * sc
        trace.setAlphaWithoutAllocating(a)
        line(
            canvas, x, y, dir, sc, trace,
            SantaSleighTable.LEAD_X + SantaSleighTable.GIRTH_X[leadPose], SantaSleighTable.LEAD_Y + SantaSleighTable.GIRTH_Y[leadPose] + leadBob,
            SantaSleighTable.NEAR_X + SantaSleighTable.COLLAR_X[nearPose], SantaSleighTable.NEAR_Y + SantaSleighTable.COLLAR_Y[nearPose] + nearBob,
        )
        line(
            canvas, x, y, dir, sc, trace,
            SantaSleighTable.NEAR_X + SantaSleighTable.GIRTH_X[nearPose], SantaSleighTable.NEAR_Y + SantaSleighTable.GIRTH_Y[nearPose] + nearBob,
            SantaSleighTable.FRONT_X, SantaSleighTable.FRONT_Y + sleighBob,
        )
        // 2. the sleigh with Santa and his sack, rocking round its front; over it his arm, turned round the shoulder, and
        // his head, turned round the neck
        canvas.save()
        canvas.translate(px(x, 0f, dir, sc), y + sleighBob * sc)
        canvas.scale(dirScale(dir) * sc, sc)
        turn(canvas, SantaSleighTable.FRONT_X, SantaSleighTable.FRONT_Y, rock)
        sprites.draw(canvas, SantaSleighTable.SLEIGH_RES, SantaSleighTable.SLEIGH_X, SantaSleighTable.SLEIGH_Y, SpriteScale.SCENE_UNITS, a)
        canvas.save()
        turn(canvas, SantaSleighTable.SHOULDER_X, SantaSleighTable.SHOULDER_Y, arm)
        sprites.draw(canvas, SantaSleighTable.ARM_RES, SantaSleighTable.ARM_X, SantaSleighTable.ARM_Y, SpriteScale.SCENE_UNITS, a)
        canvas.restore()
        canvas.save()
        turn(canvas, SantaSleighTable.NECK_X, SantaSleighTable.NECK_Y, head)
        sprites.draw(canvas, SantaSleighTable.HEAD_RES, SantaSleighTable.HEAD_X, SantaSleighTable.HEAD_Y, SpriteScale.SCENE_UNITS, a)
        canvas.restore()
        canvas.restore()
        // 3. the reins, from the top of Santa's fist (rocking with the sleigh) to the front of each collar: over the
        // sleigh, behind the reindeer
        rein.strokeWidth = SantaSleighTable.SANTA_REIN_UNITS * sc
        rein.setAlphaWithoutAllocating(a)
        val r = Math.toRadians(rock.toDouble())
        val c = Math.cos(r).toFloat()
        val s = Math.sin(r).toFloat()
        val dx = SantaSleighTable.HAND_X - SantaSleighTable.FRONT_X
        val dy = SantaSleighTable.HAND_Y - SantaSleighTable.FRONT_Y
        val hx = SantaSleighTable.FRONT_X + dx * c - dy * s
        val hy = SantaSleighTable.FRONT_Y + dx * s + dy * c + sleighBob
        line(canvas, x, y, dir, sc, rein, hx, hy,
            SantaSleighTable.LEAD_X + SantaSleighTable.REIN_X[leadPose], SantaSleighTable.LEAD_Y + SantaSleighTable.REIN_Y[leadPose] + leadBob)
        line(canvas, x, y, dir, sc, rein, hx, hy,
            SantaSleighTable.NEAR_X + SantaSleighTable.REIN_X[nearPose], SantaSleighTable.NEAR_Y + SantaSleighTable.REIN_Y[nearPose] + nearBob)
        // 4. the reindeer
        drawDeer(canvas, x, y, dir, sc, a, SantaSleighTable.LEAD_X, SantaSleighTable.LEAD_Y + leadBob, leadPose)
        drawDeer(canvas, x, y, dir, sc, a, SantaSleighTable.NEAR_X, SantaSleighTable.NEAR_Y + nearBob, nearPose)
        // 5. Rudolph's nose, over his own
        sprites.drawDisc(
            canvas,
            px(x, SantaSleighTable.LEAD_X + SantaSleighTable.NOSE_X[leadPose], dir, sc),
            y + (SantaSleighTable.LEAD_Y + SantaSleighTable.NOSE_Y[leadPose] + leadBob) * sc,
            SantaSleighTable.RUDOLPH_NOSE_RADIUS * sc, SantaSleighTable.RUDOLPH_NOSE_COLOUR, a,
        )
        canvas.restore()
    }

    /** Turns what follows [degrees] round ([u], [v]) of the group's frame. */
    private fun turn(canvas: SceneCanvas, u: Float, v: Float, degrees: Float) {
        canvas.translate(u, v)
        canvas.rotate(degrees)
        canvas.translate(-u, -v)
    }

    private fun drawDeer(canvas: SceneCanvas, x: Float, y: Float, dir: Float, sc: Float, a: Int, dx: Float, dy: Float, pose: Int) {
        canvas.save()
        canvas.translate(px(x, dx, dir, sc), y + dy * sc)
        canvas.scale(dirScale(dir) * sc, sc)
        sprites.draw(canvas, SantaSleighTable.DEER_RES[pose], SantaSleighTable.DEER_X[pose], SantaSleighTable.DEER_Y[pose], SpriteScale.SCENE_UNITS, a)
        canvas.restore()
    }

    private fun line(canvas: SceneCanvas, x: Float, y: Float, dir: Float, sc: Float, paint: Paint, u0: Float, v0: Float, u1: Float, v1: Float) {
        canvas.drawLine(px(x, u0, dir, sc), y + v0 * sc, px(x, u1, dir, sc), y + v1 * sc, paint)
    }

    /** +1 keeps the drawings (they face left: the group flies left), -1 mirrors them. */
    private fun dirScale(dir: Float) = if (dir < 0f) -1f else 1f

    private fun px(x: Float, u: Float, dir: Float, sc: Float) = screenX(x, u, dir, sc)

    /** Which of the four poses a reindeer is in: [LEAD] or [NEAR]. */
    internal fun pose(deer: Int, t: SceneTime) = t.frameIndex(POSES_PER_SECOND, DEER_PHASE[deer], 4)

    private fun deerBob(deer: Int, t: SceneTime) = t.sinAt(DEER_BOB_RATE, DEER_PHASE[deer] * QUARTER_TURN) * SANTA_DEER_BOB_UNITS

    companion object {
        const val LEAD = 0
        const val NEAR = 1

        /** The group's middle, in its units. */
        val MIDDLE: Float = (SantaSleighTable.LEFT + SantaSleighTable.RIGHT) * 0.5f

        /** A group unit [u]'s x on the screen at [sc] px a unit: the group's middle on [x], mirrored when [dir] is -1 (flying right). */
        fun screenX(x: Float, u: Float, dir: Float, sc: Float): Float = x + (u - MIDDLE) * sc * (if (dir < 0f) -1f else 1f)

        /** How fast the gallop goes, in poses a second: a stride of four poses in two thirds of a second. */
        const val POSES_PER_SECOND = 6f

        /** Each reindeer's beat, in poses: the second half a stride behind Rudolph. */
        val DEER_PHASE = floatArrayOf(0f, 2f)

        /** The reindeer's bob with their stride: once a stride (6 poses a second over 4 is 1.5 strides, 9.42 rad/s), 1.4 units. */
        const val DEER_BOB_RATE = 9.424778f
        const val SANTA_DEER_BOB_UNITS = 1.4f
        const val QUARTER_TURN = 1.5707964f

        /** The sleigh's bounce with the gallop, and the head's nod with it a little behind: 4.71 rad/s (0.75 a second). */
        const val ROCK_RATE = 4.712389f
        const val HEAD_LAG = -0.6f

        /** Santa's brisk wave: 10.5 rad/s, about 1.7 waves a second. */
        const val ARM_RATE = 10.5f

        /** The sleigh's slow sway behind the team: 2.2 rad/s, one unit. */
        const val SLEIGH_BOB_RATE = 2.2f
        const val SANTA_SLEIGH_BOB_UNITS = 1.0f
    }
}
