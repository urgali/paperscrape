package com.paperscrape.livewallpaper.engine

import kotlin.math.floor
import kotlin.math.sin

/**
 * The sea in bad weather (decision 125): small paper crests (`wave_crest_body`, `wave_crest_foam`) spread over the whole
 * water in [ROWS] rows down to the shore, one to each cell of a row so they cover it evenly and never pile up, smaller
 * toward the horizon; each grows, bobs and sinks over its life and comes up again elsewhere in its cell. **How many, how
 * big and how quick follow the weather** (the maintainer, 2026-11-26: *«una differenza concreta in frequenza e dimensione
 * in base a quanto c'è brutto tempo»*): with a little rain [FEWEST] small slow ones, with full rain 25 bigger and quicker,
 * in a thunderstorm all [POOL], the biggest and the most restless.
 *
 * Every rule is a pure function of the weather's strength and the scene clock; positions come from the crests' own
 * hashes, not `SceneRandom`, so nothing else in the scene is dealt differently. Nothing is allocated per frame: the order
 * the crests come in as the weather worsens is built once, with the class.
 */
internal object WaveCrests {
    /** The crests a row holds, far to near, and where each row stands as a share of the water down to the shore. */
    val ROWS = intArrayOf(7, 7, 6, 5, 5)
    val ROW_LANES = floatArrayOf(0.12f, 0.3f, 0.48f, 0.66f, 0.84f)

    /** Every crest the sea can show: the storm's. */
    val POOL: Int = ROWS.sum()

    /** The crests at the lightest rain. */
    const val FEWEST = 6

    /** A crest's canvas in scene units (40 x 14), its blit origin centring it on its foot, and the length it stands for. */
    const val UNITS_WIDE = 40f
    const val UNITS_TALL = 14f
    const val METRES_LONG = 8f / 3f

    /** The weather's strength: the rain's amount, 0 to 1, and a thunderstorm's, [STORM_STRENGTH]. */
    const val STORM_STRENGTH = 1.3f

    fun strength(rainAmount: Float, storm: Boolean): Float = if (storm) STORM_STRENGTH else rainAmount.coerceIn(0f, 1f)

    /** How many crests are on the sea at [strength]: 6 + 19 x rain, five more in a storm, never more than [POOL]. */
    fun count(strength: Float, storm: Boolean): Int {
        if (strength <= 0f) return 0
        return (FEWEST + 19f * minOf(strength, 1f) + (if (storm) 5f else 0f)).toInt().coerceAtMost(POOL)
    }

    /** Their size against the canvas's: 0.62 + 0.6 x strength (0.77 in a drizzle, 1.22 at full rain, 1.40 in a storm). */
    fun sizeFactor(strength: Float): Float = 0.62f + 0.6f * strength

    /** A crest's life, in seconds, before the hash's spread: 7.5 - 3 x strength. */
    fun lifeSeconds(strength: Float): Float = 7.5f - 3f * strength

    /** How far a crest bobs, in pixels of a 1440-px screen: 0.6 + 1.8 x strength. */
    fun bobPx(strength: Float): Float = 0.6f + 1.8f * strength

    /** The crests' order of coming as the weather worsens: [rank] of a crest id, fixed for good. */
    private val ranks = IntArray(ROWS.size * 16) { -1 }

    init {
        val ids = IntArray(POOL)
        val keys = FloatArray(POOL)
        var m = 0
        for (r in ROWS.indices) for (c in 0 until ROWS[r]) {
            ids[m] = r * 16 + c
            keys[m] = hash(ids[m], 0, 7)
            m++
        }
        // A stable insertion sort by the hash, on two primitive arrays.
        for (i in 1 until POOL) {
            val id = ids[i]
            val key = keys[i]
            var j = i - 1
            while (j >= 0 && keys[j] > key) {
                ids[j + 1] = ids[j]
                keys[j + 1] = keys[j]
                j--
            }
            ids[j + 1] = id
            keys[j + 1] = key
        }
        for (i in 0 until POOL) ranks[ids[i]] = i
    }

    /** Where crest [id] (row x 16 + column) comes in the order: the first [count] are on the sea. */
    fun rank(id: Int): Int = ranks[id]

    /** A number in 0..1 from three integers, the same on every device and run. */
    fun hash(a: Int, b: Int, c: Int): Float {
        var h = a * 374761393 + b * 668265263 + c * 2147483647 + 0x2F6B
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777216f
    }

    /** How risen a crest is at [u] of its life: it grows over the first 30 %, stands, and sinks over the last 30 %. */
    fun rise(u: Float): Float = when {
        u < 0.3f -> smooth(u / 0.3f)
        u > 0.7f -> smooth((1f - u) / 0.3f)
        else -> 1f
    }

    private fun smooth(x: Float): Float = x * x * (3f - 2f * x)

    /**
     * Lays this frame's crests into the lake pass's slots from [from], far to near as the boats are ([LakeLanes]), and
     * returns the slot after the last. [top] and [bandHeight] are the water band, [laneMax] the share of it down to the
     * shore the rows spread over, [base] a crest's scale at the canvas's size; [rise] receives each crest's height.
     */
    fun gather(
        from: Int, xs: FloatArray, ys: FloatArray, scales: FloatArray, rises: FloatArray, isDolphin: BooleanArray,
        isWave: BooleanArray, depths: FloatArray, top: Float, bandHeight: Float, laneMax: Float, screenWidth: Int,
        screenHeight: Int, base: Float, strength: Float, storm: Boolean, elapsed: SceneTime,
    ): Int {
        var slot = from
        val wanted = count(strength, storm)
        if (wanted == 0) return slot
        val t = elapsed.seconds
        val w = screenWidth.toFloat()
        val px = screenHeight / 1440f
        val size = sizeFactor(strength)
        val life = lifeSeconds(strength)
        val bob = bobPx(strength) * px
        for (r in ROWS.indices) {
            val cols = ROWS[r]
            val lane = laneMax * ROW_LANES[r]
            val cell = w / cols
            for (c in 0 until cols) {
                val id = r * 16 + c
                if (rank(id) >= wanted || slot >= xs.size) continue
                val period = life * (0.8f + 0.4f * hash(id, 0, 4))
                val clock = t / period + hash(id, 0, 5)
                val k = floor(clock).toInt()
                val u = (clock - k).toFloat()
                val x = (c + 0.15f + 0.7f * hash(id, k, 6)) * cell + 0.006f * w * u * period
                val y = top + bandHeight * (lane + 0.04f * (hash(id, k, 8) - 0.5f)) +
                    sin(t * (1.0 + 0.8 * strength) + id).toFloat() * bob
                xs[slot] = x
                ys[slot] = y
                scales[slot] = base * (0.5f + 0.75f * lane / laneMax) * size
                rises[slot] = rise(u)
                isDolphin[slot] = false
                isWave[slot] = true
                depths[slot] = LakeLanes.visibleWaterline(LakeLanes.Kind.WAVE, y, 0f, screenHeight.toFloat())
                slot++
            }
        }
        return slot
    }
}
