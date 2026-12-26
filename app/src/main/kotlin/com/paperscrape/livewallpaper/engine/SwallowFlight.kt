package com.paperscrape.livewallpaper.engine

import com.paperscrape.livewallpaper.R
import kotlin.math.floor

/**
 * How the swallows fly (`DESIGN_NOTES.md` §12, decision 107):
 * a swallow seen from the side, its wings beating above and below the body in the six drawings of
 * `tools/assets/birds/build_birds.py` ([POSES]), in bursts of quick beats and then a glide on wings held out, swooping up and
 * down. What holds for them as for every bird setting:
 *
 * - the six candidates and the amount (decisions 9, 10, 12): [CandidateThreshold], so the same birds stand at every amount
 *   and at least one above 0 %;
 * - the upper sky, from the top to 0.30 of the screen (decision 96);
 * - the colour from *Bird Colors* ([BirdsConfig.pickColor], the same pick), the alpha of *Night Birds*.
 *
 * And **a new route at every crossing** -- a bird's crossings are numbered, and each draws its height and its
 * way (left or right) from the birds' seed, which the scene's sky salt changes (`SceneSalt.skySalt`), and that number; each crossing
 * starts and ends wholly beyond the screen's edges ([MARGIN_PX]), so nothing appears or vanishes on screen. One drawing a
 * pose, facing right, the canvas mirrored for a bird flying left. [place] allocates nothing.
 */
internal object SwallowFlight {

    /** The six drawings, `bird_swallow_<k>`: 0 to 4 the beat from wings up to wings down, 5 the glide. */
    val POSES = intArrayOf(
        R.drawable.bird_swallow_0, R.drawable.bird_swallow_1, R.drawable.bird_swallow_2,
        R.drawable.bird_swallow_3, R.drawable.bird_swallow_4, R.drawable.bird_swallow_5,
    )

    /** Each drawing's canvas, in px ([SpriteScale.CANVAS_PIXELS]), the bird's middle at the canvas's middle. */
    const val CANVAS_W_PX = 57f
    const val CANVAS_H_PX = 54f

    /** How far beyond each edge a crossing starts and ends, in px: more than the drawing's half. */
    const val MARGIN_PX = 60f

    /** The pose held while gliding. */
    const val GLIDE_POSE = 5

    /** One wing-beat: up, down through level, down, and back up. */
    private val BEAT = intArrayOf(0, 1, 2, 3, 4, 3, 2, 1)

    /** Beats a second while beating; a burst-and-glide cycle's length in s and the part of it spent beating. */
    const val BEATS_PER_SECOND = 3.4
    const val CYCLE_SECONDS = 2.2
    const val BEATING_PART = 0.6f

    /** Crossings a second, a bird's own between these, from the seed. */
    const val SPEED_MIN = 0.030f
    const val SPEED_MAX = 0.050f

    /** The height of a crossing, as a fraction of the screen's height (decision 96: within the top 0.30). */
    const val LANE_TOP = 0.03f
    const val LANE_BOTTOM = 0.28f

    /** The swoop: how far up and down, in px, its rate in radians a second, and how far the bird leans with it in degrees. */
    const val SWOOP_PX = 9f
    const val SWOOP_RATE = 1.1f
    const val SWOOP_LEAN_DEGREES = 7f

    /**
     * Where a bird is, filled by [place]: its middle in px, its pose, its lean (degrees the canvas turns, clockwise on
     * screen, for a bird facing right: + nose down; mirrored for a bird flying left) and its way.
     */
    class Flight {
        var x = 0f
        var y = 0f
        var pose = 0
        var leanDegrees = 0f
        var leftward = false
        /** The crossing's number, counted from scene time 0. */
        var crossing = 0
    }

    /** Fills [out] with bird [i]'s flight at scene time [t] on a screen [screenWidth] x [screenHeight], from [seed]. */
    fun place(out: Flight, seed: Int, i: Int, t: SceneTime, screenWidth: Int, screenHeight: Int) {
        val phase = CandidateNoise.value(seed, i, CandidateNoise.CH_PHASE)
        val speed = CandidateNoise.range(seed, i, CandidateNoise.CH_SPEED, SPEED_MIN, SPEED_MAX)
        val run = t.seconds * speed + phase
        val crossing = floor(run).toInt()
        val f = (run - crossing).toFloat()
        // This crossing's own height and way, from the seed and the crossing's number.
        val crossingSeed = seed xor (crossing * -0x61c88647) xor (i * 0x2545F491)
        val lane = CandidateNoise.range(crossingSeed, i, CandidateNoise.CH_Y, LANE_TOP, LANE_BOTTOM)
        val leftward = CandidateNoise.value(crossingSeed, i, CandidateNoise.CH_VARIANCE) < 0.5f
        val w = screenWidth.toFloat()
        var x = f * (w + 2f * MARGIN_PX) - MARGIN_PX
        if (leftward) x = w - x
        // Bursts of quick beats, then a glide on wings held out, swooping up and down.
        val s = t.seconds + phase * 17.0
        val cycle = ((s / CYCLE_SECONDS) - floor(s / CYCLE_SECONDS)).toFloat()
        out.pose = if (cycle < BEATING_PART) BEAT[((s * BEATS_PER_SECOND * BEAT.size).toLong() % BEAT.size).toInt()] else GLIDE_POSE
        out.x = x
        out.y = screenHeight * lane + t.sinAt(SWOOP_RATE, phase * 6.28f) * SWOOP_PX
        out.leanDegrees = t.cosAt(SWOOP_RATE, phase * 6.28f) * -SWOOP_LEAN_DEGREES
        out.leftward = leftward
        out.crossing = crossing
    }
}
