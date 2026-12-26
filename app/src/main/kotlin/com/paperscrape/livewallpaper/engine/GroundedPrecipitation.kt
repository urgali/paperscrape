package com.paperscrape.livewallpaper.engine

import android.graphics.Paint

/**
 * **Rain and snow that stop on the ground** (`DESIGN_NOTES.md` §12, decision 138), everywhere in the scene: each drop on the
 * ground of its own distance, a splash where rain strikes the ground, a ring where it strikes the lake, a flake lying a
 * moment where it fell. The blood rain falls and splashes the same way.
 *
 * **Where a drop lands.** Each of the pool's candidates is dealt, once, a place on the ground (its own noise channel
 * [CH_LAND]): somewhere between the top of the ground where it falls -- the hill's crest above its x, or the lake's top where
 * there is water -- and the bottom of the screen, as many landing per screen row. The far share lands on the hills or the
 * lake ([landsFar]), above the street's band, worked out per frame because the crest scrolls; the near share has a fixed
 * line ([landPx]) and is sorted by it once ([order]). A drop is as long and as fast as a drop of the whole fall at the
 * reference line and shorter, slower and lighter the farther it lands ([SceneSpace.perspectiveScaleAt], not under
 * [MIN_SCALE] nor over 1).
 *
 * **In front and behind, with no extra layer.** Every drop is drawn once, in the scene's own order: the far ones after the
 * hills and before the street ([beginFrame]), the near ones as the street is drawn back to front ([drawUpTo], called by
 * `SceneObjectRenderer` before each object of the street and of the near row, before the road and before the near row) and
 * the rest at the end ([endFrame]). A drop that lands behind a house is drawn before the house, which hides it.
 *
 * **Stateless.** A drop's fall is a function of the scene's time: a cycle as long as its nominal fall plus its rest; its
 * head falls at its speed from the clouds' middle, and when it reaches its ground it leaves a splash or a ring for
 * [SPLASH_SECONDS] or [RING_SECONDS], or, for snow, lies [SNOW_REST_SECONDS] before it goes (a flake on the water goes at
 * once). The nominal fall of a far drop is to the street's top line, the lowest its ground can be, and over the lake its rest is
 * the longer of the water's and the ground's, so a crest that scrolls never moves the cycle: the drop only lands a little
 * sooner, or on the other ground, and waits out the rest of its cycle unseen.
 *
 * Nothing is allocated per frame: the arrays are made with the object and filled when the seed, the size or the lake change.
 */
internal class GroundedPrecipitation {
    // ---- What each candidate is, worked out when the seed, the size or the lake change ----
    private val xFraction = FloatArray(POOL)
    private val speedVar = FloatArray(POOL)
    private val phase = FloatArray(POOL)
    private val landU = FloatArray(POOL)
    private val landsFar = BooleanArray(POOL)
    private val landPx = FloatArray(POOL)
    private val order = IntArray(POOL)
    private var nearCount = 0
    private var farShare = 0f
    private var builtSeed = Int.MIN_VALUE
    private var builtHeight = -1
    private var builtWidth = -1
    private var builtLakeTop = Float.NaN

    // ---- The frame ----
    private var active = false
    private var cursor = 0
    private var canvas: SceneCanvas? = null
    private lateinit var paint: Paint
    private lateinit var sprites: SpriteBlitter
    private lateinit var coverage: CloudCoverage
    private var isRain = true
    private var intensity = 0f
    private var effectOffset = 0f
    private var fallbackIndex = 0
    private var seed = 0
    private var fallStartY = 0f
    private var metrePx = 0f
    private var screenW = 0f
    private var screenH = 0f
    private var elapsed = SceneTime(0.0)
    private var baseSpeedPx = 0f
    private var lengthMin = 0f
    private var lengthMax = 0f
    private var radiusMin = 0f
    private var radiusMax = 0f
    private var sway = 0f
    private var snowColour = 0
    private var rainAlpha = 190
    private var snowAlpha = 220
    private var shift = 0f
    private var tileWidth = 0f
    private var hillsVariation = 1f
    private var scrollTileBias = 0
    private var sceneSeed = 1
    private var lakeTopPx = Float.NaN
    private var bandTopPx = 0f

    /** The rings on the water: the rain's colour carried [RING_WHITEN] of the way to white, like the waves' foam. */
    private val ringPaint: Paint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.SQUARE } }

    /**
     * No precipitation this frame: the hooks draw nothing. Called by `PaperRenderer` every frame before its precipitation,
     * so the rings' paint is made on the first frame drawn and not on the first frame of rain.
     */
    fun idle() {
        active = false
        canvas = null
        if (!ringReady) { ringPaint.color = WHITE; ringReady = true }
    }
    private var ringReady = false

    /**
     * The frame's precipitation, worked out by `PaperRenderer.drawPrecipitation` (what falls, how hard, its colour, where
     * the clouds are), handed over here; the far drops are drawn now, after the hills. [wholeFallPx] is the fall of a drop
     * from [fallStartY] past the screen's bottom, whose speed a drop landing on the reference line keeps. [lakeTopPx] is the
     * water's top on the screen, NaN with no lake.
     */
    fun beginFrame(
        canvas: SceneCanvas, paint: Paint, sprites: SpriteBlitter, coverage: CloudCoverage,
        isRain: Boolean, intensity: Float, effectOffset: Float, fallbackIndex: Int, seed: Int,
        fallStartY: Float, fallSpeed: Float, metrePx: Float, screenW: Float, screenH: Float,
        elapsed: SceneTime, wholeFallPx: Float,
        lengthMin: Float, lengthMax: Float, radiusMin: Float, radiusMax: Float, sway: Float, snowColour: Int,
        rainAlpha: Int, snowAlpha: Int,
        shift: Float, tileWidth: Float, scrollTileBias: Int, sceneSeed: Int, hillsVariation: Float, lakeTopPx: Float,
    ) {
        this.canvas = canvas; this.paint = paint; this.sprites = sprites; this.coverage = coverage
        this.isRain = isRain; this.intensity = intensity; this.effectOffset = effectOffset
        this.fallbackIndex = fallbackIndex; this.seed = seed; this.fallStartY = fallStartY; this.metrePx = metrePx
        this.screenW = screenW; this.screenH = screenH; this.elapsed = elapsed
        this.baseSpeedPx = fallSpeed * wholeFallPx
        this.lengthMin = lengthMin; this.lengthMax = lengthMax; this.radiusMin = radiusMin; this.radiusMax = radiusMax
        this.sway = sway; this.snowColour = snowColour; this.rainAlpha = rainAlpha; this.snowAlpha = snowAlpha
        this.shift = shift; this.tileWidth = tileWidth; this.hillsVariation = hillsVariation
        this.scrollTileBias = scrollTileBias; this.sceneSeed = sceneSeed
        this.lakeTopPx = lakeTopPx
        this.bandTopPx = screenH * SceneSpace.OBJECT_BAND_TOP_Y_FRACTION
        build(seed, screenW.toInt(), screenH.toInt(), lakeTopPx)
        if (isRain) {
            // One colour for every ring of the frame, worked out once.
            ringPaint.color = SceneColour.blendArgb(paint.color or OPAQUE, WHITE, RING_WHITEN)
            ringPaint.strokeWidth = paint.strokeWidth
        }
        active = true
        cursor = 0
        // Asked here too, before the landing is worked out: without a lake it is six sines of the crest a drop.
        for (i in 0 until POOL) {
            if (landsFar[i] && !CandidateThreshold.absentUpTo(i, intensity, effectOffset, fallbackIndex)) drawCandidate(i, farLandingPx(i))
        }
    }

    /** The near drops that land above [yLimitPx], in order, not yet drawn: called before the things that stand there. */
    fun drawUpTo(yLimitPx: Float) {
        if (!active) return
        while (cursor < nearCount) {
            val i = order[cursor]
            if (landPx[i] > yLimitPx) return
            cursor++
            drawCandidate(i, landPx[i])
        }
    }

    /** The rest, in front of everything: the near meadow and the screen's bottom. */
    fun endFrame() {
        drawUpTo(Float.MAX_VALUE)
        idle()
    }

    /**
     * Deals every candidate its ground for the seed, the screen and the lake: the far share is the far ground's share of the
     * screen's ground rows, from the water's top or the crest's middle down to the street's top line, over the same down
     * to [BOTTOM_FRACTION]. Internal for the tests.
     */
    internal fun build(seed: Int, w: Int, h: Int, lakeTop: Float) {
        val lakeSame = (lakeTop.isNaN() && builtLakeTop.isNaN()) || lakeTop == builtLakeTop
        if (seed == builtSeed && w == builtWidth && h == builtHeight && lakeSame) return
        builtSeed = seed; builtWidth = w; builtHeight = h; builtLakeTop = lakeTop
        val hf = h.toFloat()
        val groundTop = if (lakeTop.isNaN()) {
            SceneSpace.HILL_LAYER_TOP_FRACTION + SceneSpace.HILL_LAYER_HEIGHT_FRACTION * SceneSpace.HILL_CREST_CENTRE_FRACTION
        } else lakeTop / hf
        val bandTop = SceneSpace.OBJECT_BAND_TOP_Y_FRACTION
        farShare = ((bandTop - groundTop) / (BOTTOM_FRACTION - groundTop)).coerceIn(0f, 1f)
        var n = 0
        for (i in 0 until POOL) {
            xFraction[i] = CandidateNoise.value(seed, i, CandidateNoise.CH_X)
            speedVar[i] = CandidateNoise.range(seed, i, CandidateNoise.CH_VARIANCE, 0.7f, 1.3f)
            phase[i] = CandidateNoise.value(seed, i, CandidateNoise.CH_PHASE)
            val u = CandidateNoise.value(seed, i, CH_LAND)
            landU[i] = u
            landsFar[i] = u < farShare
            if (!landsFar[i]) {
                val t = (u - farShare) / (1f - farShare)
                landPx[i] = hf * (bandTop + t * (BOTTOM_FRACTION - bandTop))
                order[n++] = i
            } else {
                landPx[i] = Float.NaN
            }
        }
        nearCount = n
        // Insertion sort by the landing line: 240 at most, once per seed, size or lake.
        for (a in 1 until n) {
            val key = order[a]
            var b = a - 1
            while (b >= 0 && landPx[order[b]] > landPx[key]) { order[b + 1] = order[b]; b-- }
            order[b + 1] = key
        }
    }

    /** How many candidates land on the far ground, and the near ones' lines in the order they are drawn: for the tests. */
    internal fun farCount(): Int = landsFar.count { it }
    internal fun nearLines(): FloatArray = FloatArray(nearCount) { landPx[order[it]] }

    /** Where far drop [i] lands this frame: between its ground's top (the lake's, or the crest above its x) and the street's top. */
    private fun farLandingPx(i: Int): Float {
        val x = xFraction[i] * screenW
        val top = if (!lakeTopPx.isNaN()) lakeTopPx else crestPx(x)
        val t = if (farShare > 0f) landU[i] / farShare else 0f
        return top + t * (bandTopPx - top)
    }

    /**
     * The hill's crest above screen x [x] this frame, as `PaperRenderer` draws the hills: the endless crest
     * ([EndlessHills.crestYFraction]) of the street copy under [x], numbered by the scroll as the street's are.
     */
    private fun crestPx(x: Float): Float {
        if (tileWidth <= 0f) return bandTopPx
        val f = (x - shift) / tileWidth
        val whole = kotlin.math.floor(f)
        return screenH * EndlessHills.crestYFraction(sceneSeed, whole.toInt() - scrollTileBias, f - whole, hillsVariation)
    }

    private fun drawCandidate(i: Int, landY: Float) {
        val canvas = canvas ?: return
        if (landY.isNaN()) return
        if (CandidateThreshold.absentUpTo(i, intensity, effectOffset, fallbackIndex)) return
        val xf = xFraction[i]
        // No drop falls over open sky (decision 13): the candidate against `intensity x coverage(x)`, at the base x.
        val localDensity = intensity * coverage.at(xf * screenW, screenW)
        if (localDensity <= 0f) return
        if (!CandidateThreshold.isPresent(i, localDensity, effectOffset, fallbackIndex)) return

        // The farther it lands, the smaller, slower and lighter: the projection at its ground, not under MIN_SCALE.
        val s = SceneSpace.perspectiveScaleAt(landY / screenH).coerceIn(MIN_SCALE, 1f)
        val speed = baseSpeedPx * speedVar[i] * s
        if (speed <= 0f) return
        // The nominal fall: a near drop's own line, a far drop's the street's top, the lowest its ground can be.
        val nominalLand = if (landsFar[i]) bandTopPx else landY
        val nominalFall = (nominalLand - fallStartY) / speed
        if (nominalFall <= 0f) return
        val onWater = landsFar[i] && !lakeTopPx.isNaN() && landY < crestPx(xf * screenW)
        val rest = restSeconds(isRain, onWater)
        val period = nominalFall + cycleRestSeconds(isRain, farOverLake = landsFar[i] && !lakeTopPx.isNaN(), onWater = onWater)
        val t = elapsed.cycle(1f / period, phase[i]) * period
        val head = fallStartY + speed * t
        val baseX = xf * screenW
        // Out of the cloud, not out of nowhere: faded in over the first tenth of the fall.
        val fadeIn = (t / (nominalFall * 0.1f)).coerceIn(0f, 1f)
        val far = FAR_ALPHA + (1f - FAR_ALPHA) * (s - MIN_SCALE) / (1f - MIN_SCALE)
        if (isRain) {
            val len = CandidateNoise.range(seed, i, CandidateNoise.CH_LENGTH, lengthMin, lengthMax) * s
            if (head < landY) {
                // Falling: the streak's head at [head], cut at the ground.
                paint.setAlphaWithoutAllocating((rainAlpha * fadeIn * far).toInt())
                canvas.drawLine(baseX, head - len, baseX - len * 0.25f, head, paint)
                return
            }
            val landedAt = (landY - fallStartY) / speed
            val age = (t - landedAt) / rest
            if (age < 0f || age >= 1f) return
            val hx = baseX - len * 0.25f
            if (onWater) {
                // A ring on the water, flat, widening and fading: six straight sides.
                ringPaint.setAlphaWithoutAllocating((rainAlpha * (1f - age) * far).toInt())
                val rx = metrePx * s * (RING_MIN_METRES + (RING_MAX_METRES - RING_MIN_METRES) * age)
                val ry = rx * RING_FLATNESS
                var px = hx + rx
                var py = landY
                for (k in 1..6) {
                    val a = k * (Math.PI.toFloat() / 3f)
                    val nx = hx + rx * kotlin.math.cos(a)
                    val ny = landY + ry * kotlin.math.sin(a)
                    canvas.drawLine(px, py, nx, ny, ringPaint)
                    px = nx; py = ny
                }
            } else {
                // A splash: two short strokes thrown up and out from where it struck, fading.
                paint.setAlphaWithoutAllocating((rainAlpha * (1f - age) * far).toInt())
                val l = metrePx * s * SPLASH_METRES * (0.6f + 0.4f * age)
                canvas.drawLine(hx, landY, hx - l * 0.7f, landY - l, paint)
                canvas.drawLine(hx, landY, hx + l * 0.7f, landY - l, paint)
            }
        } else {
            val r = CandidateNoise.range(seed, i, CandidateNoise.CH_WIDTH, radiusMin, radiusMax) * s
            if (head + r < landY) {
                val x = baseX + flakeSway(elapsed, phase[i], 0f) * sway * s
                sprites.drawDisc(canvas, x, head, r, snowColour, (snowAlpha * fadeIn * far).toInt())
                return
            }
            if (rest <= 0f) return
            val landedAt = (landY - r - fallStartY) / speed
            val age = (t - landedAt) / rest
            if (age < 0f || age >= 1f) return
            // Lies where it fell, its sway the one of the moment it struck, and fades.
            val x = baseX + flakeSway(elapsed, phase[i], t - landedAt) * sway * s
            sprites.drawDisc(canvas, x, landY - r, r, snowColour, (snowAlpha * (1f - age) * far).toInt())
        }
    }

    companion object {
        /** How long a landed drop shows: a ring on the water or a splash for rain; for snow, at once on the water, else lying. */
        internal fun restSeconds(isRain: Boolean, onWater: Boolean): Float =
            if (isRain) (if (onWater) RING_SECONDS else SPLASH_SECONDS) else if (onWater) 0f else SNOW_REST_SECONDS

        /**
         * The rest a drop's cycle is built on. Not always the one shown: a far drop over the lake ([farOverLake]) lands on the
         * water or on the crest as the crest scrolls past it, so its cycle keeps the longer of the two whichever it lands on,
         * and the shorter is waited out unseen. A rest that followed the ground would change the cycle's length on the frame
         * the crest crosses the drop, and the drop would jump.
         */
        internal fun cycleRestSeconds(isRain: Boolean, farOverLake: Boolean, onWater: Boolean): Float =
            if (farOverLake) maxOf(restSeconds(isRain, true), restSeconds(isRain, false)) else restSeconds(isRain, onWater)

        /** `PaperRenderer.PRECIPITATION_POOL_SIZE`. */
        const val POOL = 240

        /** The landing channel of [CandidateNoise], apart from every other channel. */
        const val CH_LAND = 9701

        /** The lowest line a drop lands on: the screen's bottom, a hair above the edge. */
        const val BOTTOM_FRACTION = 0.99f

        /** The smallest a far drop is drawn, against the reference line's: under it a drop is under 2 px. */
        const val MIN_SCALE = 0.45f

        /** How solid the farthest drop is against the nearest. */
        const val FAR_ALPHA = 0.6f

        /** How fast a falling flake sways, radians a second. */
        private const val SWAY_RATE = 1.3f

        /**
         * Where along its sway, -1 to 1, a flake of phase [phase] is at [elapsed], [sinceLanded] seconds after it struck: the
         * moment's own while it falls (0), the one it struck at from then on, so it lies still.
         */
        internal fun flakeSway(elapsed: SceneTime, phase: Float, sinceLanded: Float): Float =
            elapsed.sinAt(SWAY_RATE, phase * 6.28f - SWAY_RATE * sinceLanded)

        const val SPLASH_SECONDS = 0.18f
        const val SPLASH_METRES = 0.16f
        const val RING_SECONDS = 0.7f
        const val RING_MIN_METRES = 0.10f
        const val RING_MAX_METRES = 0.55f
        const val RING_FLATNESS = 0.28f
        const val RING_WHITEN = 0.55f
        const val SNOW_REST_SECONDS = 1.6f

        private const val OPAQUE = 0xFF000000.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()
    }
}
