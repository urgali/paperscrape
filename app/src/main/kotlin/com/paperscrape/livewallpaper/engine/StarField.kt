package com.paperscrape.livewallpaper.engine

import com.paperscrape.livewallpaper.R
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * What *# of Stars* means (`DESIGN_NOTES.md` §12, decision 120): every step of the slider multiplies the stars by the
 * same factor, from [FEWEST] just above 0 % to [MOST] at 100 %, so the slider is as useful for a handful of stars one
 * can count as for a full sky. 0 % is none. Every theme ships at [FACTORY_DENSITY], about [LEGACY_STARS_AT_FULL].
 *
 * A density written under the earlier linear meaning (at most [LEGACY_STARS_AT_FULL] stars, `floor(70 x density)`) is
 * read through [fromLegacy], which keeps the number of stars it drew; [legacyOf] writes the same number back in that
 * meaning beside the new one, so an older build reading a newer file draws the stars it can.
 */
object StarAmount {
    /** The fewest stars a density above 0 draws. */
    const val FEWEST = 4

    /** The stars at 100 %: the pool [StarField] holds. */
    const val MOST = 400

    /** Every theme's density out of the box: `ln(70 / 4) / ln(100)`, rounded to the slider's percent, 70 stars. */
    const val FACTORY_DENSITY = 0.62f

    /** The most stars the earlier linear meaning drew, at its 100 %. */
    const val LEGACY_STARS_AT_FULL = 70

    /** The density at which a stored legacy value of one to [FEWEST] stars lands: the first step, [FEWEST] stars. */
    const val LEGACY_FEW_DENSITY = 0.01f

    private val LN_RANGE = ln(MOST.toDouble() / FEWEST)

    /** How many stars [density] draws: 0 at or below 0, else `round(4 x 100^density)`, 4 to 400. */
    fun countFor(density: Float): Int {
        if (!(density > 0f)) return 0
        return (FEWEST * exp(LN_RANGE * density.coerceAtMost(1f).toDouble())).roundToInt().coerceIn(FEWEST, MOST)
    }

    /**
     * The density that draws as many stars as [legacy] drew under the linear meaning: none stays none (0, and every
     * value under 1/70, which drew no star), one to four stars become [FEWEST] at [LEGACY_FEW_DENSITY], and above
     * that the exact count, `ln(n / 4) / ln(100)`.
     */
    fun fromLegacy(legacy: Float): Float {
        if (!(legacy > 0f)) return 0f
        val n = (LEGACY_STARS_AT_FULL * legacy.coerceAtMost(1f)).toInt()
        if (n <= 0) return 0f
        if (n <= FEWEST) return LEGACY_FEW_DENSITY
        return (ln(n.toDouble() / FEWEST) / LN_RANGE).toFloat()
    }

    /**
     * [density] in the linear meaning: the same number of stars up to [LEGACY_STARS_AT_FULL], which is the most that
     * meaning can say. Half a star over the count, so `floor(70 x value)` lands on it whatever the rounding.
     */
    fun legacyOf(density: Float): Float {
        val n = countFor(density)
        if (n == 0) return 0f
        return min(1f, (n + 0.5f) / LEGACY_STARS_AT_FULL)
    }
}

/**
 * A theme's night sky (decision 120): where its stars stand, from [seed], and the four colours they are dealt from.
 * Data of the theme ([SceneTheme.starSky]), never a case in the drawing code; a random theme takes one of the built-in
 * themes' skies ([forRandom]).
 */
class StarSky(val seed: Int, val colours: IntArray) {
    init { require(colours.size == 4) { "a star sky has four colours" } }

    override fun equals(other: Any?): Boolean = other is StarSky && other.seed == seed && other.colours.contentEquals(colours)
    override fun hashCode(): Int = seed * 31 + colours.contentHashCode()

    /**
     * This sky with the salt of [skyNumber] ([SceneSalt.skySalt]): the same colours, its stars laid out from its seed with
     * the salt -- itself for 0. A new object: the renderer asks once a theme, not once a frame.
     */
    fun withSalt(skyNumber: Int): StarSky {
        val salt = SceneSalt.skySalt(skyNumber)
        return if (salt == 0) this else StarSky(seed xor salt, colours)
    }

    companion object {
        /** White, cream, a pale blue and a pale gold: the plain sky. */
        val PLAIN_COLOURS = intArrayOf(0xFFFFFFFF.toInt(), 0xFFFBF4E6.toInt(), 0xFFDDE9FF.toInt(), 0xFFFFEFC2.toInt())

        /** The winter skies: whites and ice blues. */
        val ICY_COLOURS = intArrayOf(0xFFFFFFFF.toInt(), 0xFFE4EEFF.toInt(), 0xFFCFE0FF.toInt(), 0xFFF2F6FF.toInt())

        /** The warm skies of the sea, the desert and the sunset: whites and warm creams. */
        val WARM_COLOURS = intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFF0CF.toInt(), 0xFFFFE2B0.toInt(), 0xFFFBF4E6.toInt())

        /** The gold sky of Halloween. */
        val GOLD_COLOURS = intArrayOf(0xFFFFF4D6.toInt(), 0xFFFFE08A.toInt(), 0xFFFFC870.toInt(), 0xFFFFFFFF.toInt())

        /** A built-in theme's sky: its own seed, from its id, and one of the four palettes. */
        fun of(themeId: String, colours: IntArray): StarSky = StarSky(5221 + themeId.hashCode() * 31, colours)

        /** A random theme's sky: one of the built-in themes', picked by its id. */
        fun forRandom(themeId: String, builtIns: List<SceneTheme>): StarSky =
            builtIns[Math.floorMod(themeId.hashCode(), builtIns.size)].starSky
    }
}

/**
 * The star field (decision 120): a pool of [StarAmount.MOST] stars laid out once per screen size and sky, in an order
 * fixed at the layout, of which a frame draws the first [StarAmount.countFor] -- so moving *# of Stars* adds or takes
 * away stars and never moves one. Three kinds of paper star: most are points ([DOT], one disc of the atlas), some
 * four-pointed crosses ([CROSS], two thin diamonds -- the drawing `star_paper_cross` -- and a centre disc), a few
 * five-pointed stars ([STAR5], the drawing `star_paper_five`), the drawings white masks tinted with the star's colour, each in one
 * of the sky's four colours, breathing between 44 % and 100 % and never going out. At dusk they come out one at a time,
 * the largest first; near a bright moon the small ones vanish and the large ones dim.
 *
 * Nothing is allocated per frame: the pool is primitive arrays, and each cross or five-pointed star is one quad of the
 * atlas, turned and sized by the canvas's transform.
 */
class StarField {

    companion object {
        const val DOT = 0
        const val CROSS = 1
        const val STAR5 = 2

        /** The paper stars' drawings: ten units to the star's radius, their canvas reaching 11 units from the centre. */
        const val SPRITE_PER_RADIUS = 0.1f
        const val SPRITE_REACH = 11f

        /** The sky band the stars stand in, a share of the screen's height from its top. */
        const val SKY_BAND_FRACTION = 0.55f

        /** The largest point's radius, in 720-px units: 1.5 + 0.9 (`build`). */
        const val STAR_DOT_MAX_UNITS = 2.4f

        /** The largest star's reach from its centre, in 720-px units: a cross of 6.4 + 2.8 (`build`). */
        const val STAR_REACH_MAX_UNITS = 9.2f

        /**
         * How far the largest star reaches left and right of its centre on a screen [width] px wide, a pixel more for
         * the soft edge: the tiled field's range is derived from it (decision 19), so a star crossing a seam is drawn
         * whole on both sides.
         */
        fun reachPx(width: Int): Float = STAR_REACH_MAX_UNITS * width / 720f + 1f

        /** The breath's middle: a star's alpha swings 0.28 either side of it, from 44 % to 100 %, never out ([breath]). */
        const val TWINKLE_MIDDLE = 0.72f

        /** A star's breath at a [sin] in [-1, 1]: [TWINKLE_MIDDLE] at 0, 44 % at -1, 100 % at 1 (decisions 120 and 155). */
        fun breath(sin: Float): Float = TWINKLE_MIDDLE + (1f - TWINKLE_MIDDLE) * sin

        /** How far from the moon a star feels its light, in moon radii. */
        const val MOON_REACH_RADII = 5f

        /** Stars smaller than this (720-px units) vanish near a bright moon; larger ones dim to [MOON_DIM_FLOOR]. */
        const val STAR_MOON_SMALL_UNITS = 1.6f
        const val MOON_DIM_FLOOR = 0.35f

        /** The dusk ramp: a star's visibility rises over this share of the sky's, after a wait set by its rank. */
        const val DUSK_RAMP = 0.25f
        const val DUSK_SPREAD = 0.75f

        /** How brightly the sky shows stars at [dayBlend]: none by day, all by night. */
        fun skyVisibility(dayBlend: Float): Float = (1f - dayBlend * 1.6f).coerceIn(0f, 1f)

        /** How bright the moon is for the stars at [phase] (0 new, 0.5 full, 1 new). */
        fun moonBrightness(phase: Float): Float = (1f - abs(phase - 0.5f) * 2f).coerceIn(0f, 1f)

        /**
         * What a star of [sizeUnits] at [distance] from a moon of [moonRadius] at [brightness] keeps of its light: 1
         * beyond [MOON_REACH_RADII] radii; nearer, a small star fades to nothing at the moon and a large one to
         * [MOON_DIM_FLOOR], both as much as the moon is bright.
         */
        fun moonKeep(sizeUnits: Float, distance: Float, moonRadius: Float, brightness: Float): Float {
            if (moonRadius <= 0f || brightness <= 0f) return 1f
            val reach = moonRadius * MOON_REACH_RADII
            if (distance >= reach) return 1f
            val k = distance / reach
            val keep = if (sizeUnits < STAR_MOON_SMALL_UNITS) k * k else MOON_DIM_FLOOR + (1f - MOON_DIM_FLOOR) * k
            return 1f - brightness * (1f - keep)
        }

        /** A star of [rank] (0 the largest) at the sky's [visibility]: 0 until its turn at dusk, then up over [DUSK_RAMP]. */
        fun duskVisibility(visibility: Float, rank: Float): Float =
            ((visibility - rank * DUSK_SPREAD) / DUSK_RAMP).coerceIn(0f, 1f)
    }

    private val x = FloatArray(StarAmount.MOST)
    private val y = FloatArray(StarAmount.MOST)
    private val size = FloatArray(StarAmount.MOST) // 720-px units
    private val kind = IntArray(StarAmount.MOST)
    private val colour = IntArray(StarAmount.MOST)
    private val phase = FloatArray(StarAmount.MOST)
    private val rate = FloatArray(StarAmount.MOST)
    private val rank = FloatArray(StarAmount.MOST)

    /**
     * Each star's turn ([turnOf]: a cross by four times its phase, a five-pointed star by nine) as the cosine and the sine
     * the canvas takes of it ([SceneTransform.cosOf]), laid out with the pool and kept until it is laid out again (a new
     * size or sky): the turn of a star never changes.
     */
    private val turnCos = FloatArray(StarAmount.MOST)
    private val turnSin = FloatArray(StarAmount.MOST)

    private var builtWidth = -1
    private var builtHeight = -1
    private var builtSky: StarSky? = null

    /** How many of the pool a frame draws. */
    var count = 0
        private set

    /** Lays the pool out again when the screen or the sky changed, and takes the count [density] asks for. */
    fun ensure(width: Int, height: Int, sky: StarSky, density: Float) {
        if (width != builtWidth || height != builtHeight || sky != builtSky) build(width, height, sky)
        count = StarAmount.countFor(density)
    }

    /** The kind, size (720-px units) and colour of star [i], for the tests. */
    internal fun kindOf(i: Int) = kind[i]
    internal fun sizeOf(i: Int) = size[i]
    internal fun colourOf(i: Int) = colour[i]
    internal fun xOf(i: Int) = x[i]
    internal fun yOf(i: Int) = y[i]
    internal fun rankOf(i: Int) = rank[i]
    internal fun phaseOf(i: Int) = phase[i]
    internal fun turnCosOf(i: Int) = turnCos[i]
    internal fun turnSinOf(i: Int) = turnSin[i]

    /** How far star [i] is turned, in degrees: a cross four times its phase, any other kind nine (a point draws unturned). */
    internal fun turnOf(i: Int): Float = if (kind[i] == CROSS) phase[i] * 4f else phase[i] * 9f

    private fun build(width: Int, height: Int, sky: StarSky) {
        builtWidth = width; builtHeight = height; builtSky = sky
        val rnd = Random(sky.seed)
        val band = height * SKY_BAND_FRACTION
        for (i in 0 until StarAmount.MOST) {
            x[i] = rnd.nextFloat() * width
            y[i] = rnd.nextFloat() * band
            phase[i] = rnd.nextFloat() * 6.28f
            val u = rnd.nextFloat()
            // One in eleven a five-pointed star, one in five or six a cross, the rest points.
            kind[i] = when { u < 0.09f -> STAR5; u < 0.27f -> CROSS; else -> DOT }
            size[i] = when (kind[i]) {
                STAR5 -> 6.2f + rnd.nextFloat() * 2.4f
                CROSS -> 6.4f + rnd.nextFloat() * 2.8f
                else -> 1.5f + rnd.nextFloat() * 0.9f
            }
            colour[i] = sky.colours[(rnd.nextFloat() * 4).toInt().coerceIn(0, 3)]
            rate[i] = 0.5f + rnd.nextFloat() * 0.6f
            // The larger, the sooner out at dusk; a fifth of it by chance, so the order is not by size alone.
            rank[i] = (1f - size[i] / 7f).coerceIn(0f, 1f) * 0.8f + rnd.nextFloat() * 0.2f
            turnCos[i] = SceneTransform.cosOf(turnOf(i))
            turnSin[i] = SceneTransform.sinOf(turnOf(i))
        }
    }

    /**
     * Draws the first [count] stars at the scene's [dayBlend]. [originX] is where the canvas's x = 0 stands on the
     * screen (a tile's shift), so the stars are measured against the moon where they are seen; [moonX], [moonY] and
     * [moonRadius] are the moon on the screen (radius 0 when no moon is drawn) and [moonPhase] its phase.
     */
    fun draw(
        canvas: SceneCanvas,
        sprites: SpriteBlitter,
        dayBlend: Float,
        time: SceneTime,
        originX: Float,
        moonX: Float,
        moonY: Float,
        moonRadius: Float,
        moonPhase: Float,
    ) {
        val base = skyVisibility(dayBlend)
        if (base <= 0f) return
        val unit = builtWidth / 720f
        val bright = if (moonRadius > 0f) moonBrightness(moonPhase) else 0f
        for (i in 0 until count) {
            val vis = duskVisibility(base, rank[i])
            if (vis <= 0f) continue
            var a = vis * breath(time.sinAt(rate[i], phase[i]))
            if (bright > 0f) {
                val dx = originX + x[i] - moonX
                val dy = y[i] - moonY
                a *= moonKeep(size[i], sqrt(dx * dx + dy * dy), moonRadius, bright)
            }
            val alpha = (255f * a).toInt()
            if (alpha <= 0) continue
            val s = size[i] * unit
            when (kind[i]) {
                DOT -> sprites.drawDisc(canvas, x[i], y[i], s, colour[i], alpha)
                CROSS -> {
                    canvas.save()
                    canvas.translate(x[i], y[i])
                    canvas.rotate(phase[i] * 4f, turnCos[i], turnSin[i])
                    canvas.scale(s * SPRITE_PER_RADIUS, s * SPRITE_PER_RADIUS)
                    sprites.drawTinted(canvas, R.drawable.star_paper_cross, -SPRITE_REACH, -SPRITE_REACH, SpriteScale.SCENE_UNITS, colour[i], alpha)
                    canvas.restore()
                    // A centre point, so the cross reads as a star and not two sticks.
                    sprites.drawDisc(canvas, x[i], y[i], max(1.1f, s * 0.22f), colour[i], alpha)
                }
                else -> {
                    canvas.save()
                    canvas.translate(x[i], y[i])
                    canvas.rotate(phase[i] * 9f, turnCos[i], turnSin[i])
                    canvas.scale(s * SPRITE_PER_RADIUS, s * SPRITE_PER_RADIUS)
                    sprites.drawTinted(canvas, R.drawable.star_paper_five, -SPRITE_REACH, -SPRITE_REACH, SpriteScale.SCENE_UNITS, colour[i], alpha)
                    canvas.restore()
                }
            }
        }
    }
}

/**
 * The shooting stars (decision 114): one in each period of [PERIOD_SECONDS] of scene time, at a moment of the period
 * dealt from the period's index, each with its own heading (12 to 50 degrees below the horizontal, left or right),
 * length, duration (0.6 to 1.5 s) and size; in three periods out of ten a second follows the first [SECOND_DELAY]
 * later. Every rule is a pure function of the scene clock, so a frame shows the same stars whenever it is drawn.
 */
object ShootingStars {
    /** One shooting star (or a pair) in each period this long, in seconds of scene time. */
    const val PERIOD_SECONDS = 180.0

    /** How much later the second of a pair sets off, in seconds. */
    const val SECOND_DELAY = 0.45

    /** The share of periods that have a second star. */
    const val PAIR_SHARE = 0.3f

    /** How many discs a trail holds, head first, and how far apart, in 720-px units. */
    const val TRAIL_DISCS = 36
    const val TRAIL_STEP = 3f

    /** The trail's colour: a warm white. */
    const val COLOUR = 0xFFFFFBEF.toInt()

    /** A number in 0..1 dealt from the period [p] and a [salt], the same on every device and run. */
    internal fun hash(p: Long, salt: Int): Float {
        var h = p * -0x61C8864680B583EBL + salt * 0x2545F4914F6CDD1DL
        h = h xor (h ushr 29)
        h *= -0x4B47D5E3A7AF6C6BL
        h = h xor (h ushr 32)
        return ((h ushr 11) and 0xFFFFF).toFloat() / 1048575f
    }

    /** Which period the scene clock [seconds] is in. */
    fun period(seconds: Double): Long = kotlin.math.floor(seconds / PERIOD_SECONDS).toLong()

    /** When the first star of [period] sets off: between 15 % and 75 % of the period. */
    fun startSeconds(period: Long): Double = period * PERIOD_SECONDS + PERIOD_SECONDS * (0.15 + 0.6 * hash(period, 1))

    /** Whether [period] has a second star. */
    fun hasSecond(period: Long): Boolean = hash(period, 9) < PAIR_SHARE

    /** How long star [n] (0 the first, 1 the second) of [period] takes, in seconds: 0.6 to 1.5. */
    fun durationSeconds(period: Long, n: Int): Float = 0.6f + 0.9f * hash(period, 2 + n * 10)

    /** Its heading below the horizontal, in degrees: 12 to 50. */
    fun headingDegrees(period: Long, n: Int): Float = 12f + 38f * hash(period, 3 + n * 10)

    /** Whether it heads left (else right). */
    fun leftward(period: Long, n: Int): Boolean = hash(period, 4 + n * 10) < 0.5f

    /** How far its head travels over its run, in 720-px units: 150 to 410. */
    fun travelUnits(period: Long, n: Int): Float = 150f + 260f * hash(period, 5 + n * 10)

    /** Where it sets off across a screen [width] wide (15 % to 85 %) and down one [height] tall (5 % to 30 %). */
    fun startX(period: Long, n: Int, width: Float): Float = width * (0.15f + 0.7f * hash(period, 6 + n * 10))
    fun startY(period: Long, n: Int, height: Float): Float = height * (0.05f + 0.25f * hash(period, 7 + n * 10))

    /** Its head's radius, in 720-px units, before the trail's taper: 1.8 to 2.8. */
    fun headUnits(period: Long, n: Int): Float = 1.8f + 1.0f * hash(period, 8 + n * 10)

    /** How far along its run star [n] of the clock's period is at [seconds], 0 to 1; -1 when it is not in the sky. */
    fun progress(seconds: Double, n: Int): Float {
        val p = period(seconds)
        if (n == 1 && !hasSecond(p)) return -1f
        val since = (seconds - startSeconds(p) - n * SECOND_DELAY).toFloat()
        val dur = durationSeconds(p, n)
        if (since < 0f || since > dur) return -1f
        return since / dur
    }

    /** How bright a star is at [progress] under [dayBlend]: rising and falling over its run, none by day. */
    fun fade(progress: Float, dayBlend: Float): Float {
        if (progress < 0f || progress > 1f) return 0f
        return kotlin.math.sin(Math.PI.toFloat() * progress).coerceIn(0f, 1f) * StarField.skyVisibility(dayBlend)
    }
}
