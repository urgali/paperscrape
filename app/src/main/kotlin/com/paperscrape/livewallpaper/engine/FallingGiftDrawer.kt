package com.paperscrape.livewallpaper.engine

import android.graphics.Paint
import kotlin.math.exp
import kotlin.math.sin

/**
 * **The gifts Santa drops** (decision 73): parcels of four shapes -- a cube with its lid, a long box, a tall
 * box, a round hatbox --, some striped, each with its ribbon and a bow of two loops and a knot, over an under-paper a shade
 * darker. They tumble out of the sack, the turn dying away into a swing, land on the pavement with a little squash and a
 * shadow under them, rest there [REST_SECONDS] and fade.
 *
 * The flight, the drop's rhythm, the start at the presents behind Santa, the fall's path and its 1.6 to 2.1 s are
 * [SantaSleighEffect]'s, unchanged. A gift's shape, paper and size come from its own fall's length and its colour draw, so
 * no draw more is taken from [SceneRandom.source] and the flights stay what they were. The gifts under the trees are
 * another drawing, untouched.
 *
 * Every piece is a rectangle, an oval, a disc or a triangle (no fan of a concave outline on the GPU); the thinnest, the
 * ribbon and the stripes, is 2 px. Nothing is allocated per frame.
 */
internal object FallingGiftDrawer {
    /** How long a gift rests on the pavement once landed, in seconds, the last [FADE_SECONDS] of it fading. */
    const val REST_SECONDS = 1.6f
    const val FADE_SECONDS = 0.5f

    /** The papers and their ribbons, pairwise. */
    private val PAPERS = intArrayOf(
        0xFFC1443B.toInt(), 0xFF3D5A9E.toInt(), 0xFF3F7A5C.toInt(), 0xFFD9A441.toInt(), 0xFFEFE6D2.toInt(),
    )
    private val RIBBONS = intArrayOf(
        0xFFF2C230.toInt(), 0xFFF2C230.toInt(), 0xFFF2C230.toInt(), 0xFFC1443B.toInt(), 0xFFC1443B.toInt(),
    )

    /** The landed gift's shadow. */
    private const val SHADOW = 0x2E000000

    /** The thinnest piece of a gift, the ribbon's and a stripe's width, in px: the scene's smallest detail. */
    const val MIN_DETAIL_PX = 2f

    private fun hash(f: Float, salt: Int): Int {
        var h = java.lang.Float.floatToRawIntBits(f) * -0x61c88647 + salt * 0x27d4eb2d
        h = h xor (h ushr 15)
        h *= 0x2c1b3c6d
        h = h xor (h ushr 12)
        return h and 0x7fffffff
    }

    private fun shade(c: Int, k: Float): Int {
        val r = (((c shr 16) and 0xFF) * k).toInt().coerceAtMost(255)
        val g = (((c shr 8) and 0xFF) * k).toInt().coerceAtMost(255)
        val b = ((c and 0xFF) * k).toInt().coerceAtMost(255)
        return (c and -0x1000000) or (r shl 16) or (g shl 8) or b
    }

    private fun faded(c: Int, a: Float): Int {
        val alpha = (((c ushr 24) and 0xFF) * a).toInt().coerceIn(0, 255)
        return (alpha shl 24) or (c and 0x00FFFFFF)
    }

    /** A box [w] x [hh] half sides about the origin: its under-paper, paper, stripes, lid, ribbon and bow. */
    private fun box(
        canvas: SceneCanvas, p: Paint, bow: SceneShape, w: Float, hh: Float, paper: Int, ribbon: Int, fade: Float,
        lid: Boolean, striped: Boolean, round: Boolean,
    ) {
        val r = maxOf(w * 0.2f, MIN_DETAIL_PX / 2f)
        val off = maxOf(MIN_DETAIL_PX, w * 0.12f)
        p.color = faded(shade(paper, 0.62f), fade)
        if (round) canvas.drawOval(-w + off, -hh + off, w + off, hh + off, p) else canvas.drawRect(-w + off, -hh + off, w + off, hh + off, p)
        p.color = faded(paper, fade)
        if (round) {
            canvas.drawRect(-w, -hh * 0.55f, w, hh, p)
            canvas.drawOval(-w, hh * 0.7f, w, hh * 1.25f, p)
        } else {
            canvas.drawRect(-w, -hh, w, hh, p)
        }
        if (striped) {
            p.color = faded(shade(paper, 1.18f), fade)
            val sw = maxOf(MIN_DETAIL_PX, w * 0.18f)
            canvas.drawRect(-w * 0.62f - sw / 2f, -hh, -w * 0.62f + sw / 2f, hh, p)
            canvas.drawRect(w * 0.62f - sw / 2f, -hh, w * 0.62f + sw / 2f, hh, p)
        }
        if (lid || round) {
            p.color = faded(shade(paper, 0.82f), fade)
            if (round) canvas.drawOval(-w * 1.06f, -hh, w * 1.06f, -hh * 0.3f, p)
            else canvas.drawRect(-w * 1.08f, -hh * 1.06f, w * 1.08f, -hh + hh * 0.36f, p)
        }
        p.color = faded(ribbon, fade)
        canvas.drawRect(-r, -hh, r, hh, p)
        if (!round) canvas.drawRect(-w, -r, w, r, p)
        // The bow: two loops (triangles turned outwards) and a knot.
        val top = if (round) -hh * 0.7f else -hh
        val b = maxOf(w, hh) * 0.55f
        bow.reset(); bow.moveTo(0f, top); bow.lineTo(-b, top - b * 0.75f); bow.lineTo(-b * 0.9f, top + b * 0.05f); bow.close()
        canvas.drawShape(bow, p)
        bow.reset(); bow.moveTo(0f, top); bow.lineTo(b, top - b * 0.75f); bow.lineTo(b * 0.9f, top + b * 0.05f); bow.close()
        canvas.drawShape(bow, p)
        p.color = faded(shade(ribbon, 0.78f), fade)
        canvas.drawCircle(0f, top - b * 0.12f, maxOf(r * 1.1f, 1.2f), p)
    }

    /**
     * One gift at ([x], [y]) px: [half] its half side at the group's scale, [age] since it left the sack, [fall] its fall's
     * length, [colour] its colour draw, [vx] the speed across it left with (its way).
     */
    fun draw(canvas: SceneCanvas, p: Paint, bow: SceneShape, x: Float, y: Float, half: Float, age: Float, fall: Float, colour: Int, vx: Float) {
        val h = hash(fall, colour)
        val paperIdx = h % PAPERS.size
        val paper = PAPERS[paperIdx]
        val ribbon = RIBBONS[paperIdx]
        val size = 0.85f + ((h ushr 4) % 31) / 100f
        val way = if (vx >= 0f) 1f else -1f
        val shape = (h ushr 9) % 4
        val w = half * size * when (shape) { 1 -> 1.3f; 2 -> 0.8f; 3 -> 0.9f; else -> 0.95f }
        val hh = half * size * when (shape) { 1 -> 0.7f; 2 -> 1.25f; 3 -> 0.85f; else -> 0.95f }
        val striped = (h ushr 13) % 3 == 0
        val landed = age >= fall
        val sinceLand = age - fall
        // In quickly after the throw, out over the last half second of the rest.
        val fade = when {
            age < fall * 0.08f -> age / (fall * 0.08f)
            landed && sinceLand > REST_SECONDS - FADE_SECONDS -> ((REST_SECONDS - sinceLand) / FADE_SECONDS).coerceIn(0f, 1f)
            else -> 1f
        }
        canvas.save()
        if (!landed) {
            // Tumbling out of the sack, the turn dying away into a swing.
            val tumble = 220f * exp(-3.2f * age) * way
            val swing = sin(age * 5.2f) * 16f
            canvas.translate(x, y)
            canvas.rotate(tumble + swing * way)
            box(canvas, p, bow, w, hh, paper, ribbon, fade, lid = shape == 0, striped = striped, round = shape == 3)
        } else {
            // On the pavement: its foot on the landing point, a shadow under it, a squash at the landing.
            val squash = if (sinceLand < 0.25f) 1f - 0.18f * sin(sinceLand / 0.25f * 3.1416f) else 1f
            p.color = faded(SHADOW, fade)
            canvas.drawOval(x - w * 1.3f, y + hh - 2f, x + w * 1.3f, y + hh + 2.5f, p)
            canvas.translate(x, y + hh)
            canvas.scale(1f + (1f - squash) * 0.6f, squash)
            canvas.translate(0f, -hh)
            box(canvas, p, bow, w, hh, paper, ribbon, fade, lid = shape == 0, striped = striped, round = shape == 3)
        }
        canvas.restore()
    }
}
