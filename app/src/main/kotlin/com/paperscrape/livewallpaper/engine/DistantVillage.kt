package com.paperscrape.livewallpaper.engine

import android.graphics.Paint

/**
 * The distant houses (decision 52): **a village on each mountain**, set into the slope of the round mountain
 * ([DistantHouses.surfaceY], the arch [PaperMountain] draws), two to six houses by *Distant houses*' amount around a
 * point of the slope dealt by the mountain's seed.
 *
 * - **Two rows**: the front row (even houses) half a house lower down the slope, the houses 0.8 of a house apart, so they
 *   overlap like a village and do not stand in a line.
 * - **Each house its own**: 0.6 to 1 house wide, one storey or two (three in ten), a roof in one of three colours (tile,
 *   slate, brown) hazed with the mountain's colour, a chimney on one in two; walls in Color 1 or Color 2 by the house's
 *   coin (decision 135) -- the houses' pairs a shade darker ([HOUSE_SHADE], as their drawing shows them) while *Same
 *   colours as Houses* is on, else the village's own -- at the hour's blend of day and night, with a fifth of the
 *   mountain's colour; windows by day (glass two pixels and more, two on a wide house) and a door on the front row.
 * - **The church** (from three houses up, the back-row house nearest the middle): a nave under one gable roof with two
 *   windows, its bell tower standing from the ground **at one end** (left or right by the seed), rising past the ridge,
 *   a dark belfry slot and a spire, the door at the tower's foot (decision 52).
 * - **Every top inside the slope**: a house whose ridge, chimney or spire would come within [INSIDE_PX] of the mountain's
 *   outline is set lower until it does not.
 * - **Far to near**: the houses are laid out first and drawn by their feet, higher first, so a house lower down the slope
 *   always covers those above it, the church included.
 * - **At night** the walls the pairs' night colours, the roofs darker, warm windows in every house (the church's in four
 *   churches in five, as its seed says); **under the
 *   winter palette** snow on the top [SNOW_CAP] of every roof (and of the spire, [SPIRE_SNOW_CAP]) in the frame's snow
 *   colour, the rest of the roof its own (decision 135); **at Christmas** three still bulbs on every roof, at the eaves,
 *   the ridge and the other eaves, [PaperRenderer.DISTANT_BULB_PX] across (decision 52).
 *
 * Drawn with flat shapes (no sprite); nothing is allocated per frame: the layout lives in fixed arrays, one shape and
 * one paint are reused.
 */
class DistantVillage {

    companion object {
        /** The most houses a village holds, and the fewest. */
        const val MOST = 6
        const val FEWEST = 2

        /** The snow colour handed to [draw] without the winter palette: transparent, which no snow is. */
        const val NO_SNOW = 0

        /** A house's size unit on a 1 440-px-tall screen: the distant houses' 14 px. */
        const val UNIT_PX = 14f

        /** How far under the mountain's outline the highest point of a house stays, in pixels of a 1 440-px screen. */
        const val INSIDE_PX = 2f

        /** The cream the glass is mixed from, the roofs' three colours, the warm window light. */
        const val WALL_CREAM = 0xFFF4EBDD.toInt()

        /** How much darker than the houses' pair the walls are with *Same colours as Houses* on: their drawing's shade. */
        const val HOUSE_SHADE = 0.18f

        /** How far down a roof the snow reaches from its ridge, and down the church's spire, under the winter palette. */
        const val SNOW_CAP = 0.5f
        const val SPIRE_SNOW_CAP = 0.35f
        val ROOF_COLOURS = intArrayOf(0xFFB5583A.toInt(), 0xFF6E6A73.toInt(), 0xFF7A5238.toInt())
        const val CHURCH_ROOF = 0xFF6E6A73.toInt()
        const val WARM_WINDOW = 0xFFFFD27A.toInt()
        const val GLASS_INK = 0xFF56606C.toInt()

        /** How many houses a village of [seed] holds at *Distant houses*' [density]: two to six. */
        fun houseCount(density: Float, seed: Int): Int = (FEWEST + (density * 4f + hash(seed, 0, 1)).toInt()).coerceIn(FEWEST, MOST)

        /** Which house is the church: none under three houses, else the back-row house nearest the middle. */
        fun churchOf(n: Int): Int = if (n < 3) -1 else if ((n / 2) % 2 == 1) n / 2 else n / 2 - 1

        /** A number in 0..1 from three integers, the same on every device and run. */
        fun hash(a: Int, b: Int, c: Int): Float {
            var h = a * 374761393 + b * 668265263 + c * 1103515245 + 0x51ED
            h = (h xor (h ushr 13)) * 1274126177
            h = h xor (h ushr 16)
            return (h and 0xFFFFFF) / 16777216f
        }
    }

    private val x = FloatArray(MOST)
    private val foot = FloatArray(MOST)
    private val apexX = FloatArray(MOST)
    private val w = FloatArray(MOST)
    private val h = FloatArray(MOST)
    private val roofH = FloatArray(MOST)
    private val order = IntArray(MOST)

    /** The houses of the last [layout]: how many, their order of drawing (far to near), and each one's foot. */
    var count = 0
        private set
    internal fun drawOrder(i: Int) = order[i]
    internal fun footOf(k: Int) = foot[k]
    internal fun xOf(k: Int) = x[k]

    /** Where house [k]'s highest point stands across: its middle, or the church's spire over its bell tower. */
    internal fun apexXOf(k: Int) = apexX[k]
    internal fun widthOf(k: Int) = w[k]
    internal fun topOf(k: Int, unit: Float): Float = foot[k] - reach(k, unit)

    private val shape = SceneShape(8)
    private var paintOrNull: Paint? = null
    private val paint: Paint
        get() = paintOrNull ?: Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }.also { paintOrNull = it }

    private fun reach(k: Int, unit: Float): Float =
        if (k == church) h[k] + roofH[k] + unit * 0.3f + unit * 0.5f else h[k] + roofH[k]

    /** Where the church [k]'s bell tower stands across, its spire's x: at the nave's left or right end by the seed. */
    private fun towerCentreX(seed: Int, k: Int, unit: Float, px: Float): Float {
        val dp = maxOf(1f, unit / UNIT_PX)
        val tw = maxOf(3f * px, unit * 0.3f)
        val left = hash(seed, k, 11) < 0.5f
        val tl = if (left) x[k] - w[k] / 2 - dp else x[k] + w[k] / 2 - tw + dp
        return tl + tw / 2
    }

    private var church = -1

    /**
     * Lays out the village of a mountain at [cx] on [baseY], [width] wide and [height] tall, for [n] houses: [unit] is a
     * house's size and [px] a pixel, in the canvas's units ([UNIT_PX] and 1 on a 1 440-px-tall screen).
     */
    fun layout(cx: Float, baseY: Float, width: Float, height: Float, seed: Int, n: Int, unit: Float, px: Float) {
        count = n
        church = churchOf(n)
        val halfWidth = width / 2f
        val centre = (hash(seed, 0, 2) - 0.5f) * 0.9f
        for (k in 0 until n) {
            val front = k % 2 == 0
            val off = (k - (n - 1) / 2f) * 0.8f + (hash(seed, k, 3) - 0.5f) * 0.2f
            x[k] = cx + centre * halfWidth + off * unit
            val along = ((x[k] - cx) / halfWidth).coerceIn(-0.95f, 0.95f)
            val surface = DistantHouses.surfaceY(baseY, height, along)
            val slopeDrop = DistantHouses.slope(height, halfWidth, along) * unit * 0.6f
            val isChurch = k == church
            val tall = !isChurch && hash(seed, k, 6) < 0.3f
            w[k] = unit * (if (isChurch) 1.25f else 0.6f + 0.4f * hash(seed, k, 5))
            h[k] = unit * (if (isChurch) 0.5f else if (tall) 0.72f else 0.46f + 0.1f * hash(seed, k, 6))
            roofH[k] = unit * (if (isChurch) 0.34f else 0.3f)
            var footY = surface + unit * (1.0f + 0.2f * hash(seed, k, 4)) + slopeDrop + (if (front) unit * 0.5f else 0f)
            // The highest point is held inside the outline where it stands: a house's ridge over its middle, the church's
            // spire over its bell tower, at the end of the nave its seed picks (as [drawChurch] draws it), where a slope
            // drops the outline lower than over the middle.
            apexX[k] = if (isChurch) towerCentreX(seed, k, unit, px) else x[k]
            val apexAlong = ((apexX[k] - cx) / halfWidth).coerceIn(-0.95f, 0.95f)
            val outline = maxOf(surface, DistantHouses.surfaceY(baseY, height, apexAlong))
            val top = footY - reach(k, unit)
            if (top < outline + INSIDE_PX * px) footY += outline + INSIDE_PX * px - top
            foot[k] = footY
            order[k] = k
        }
        // Far to near: the house standing higher on the slope first, so a nearer one is never cut by one behind it.
        for (a in 1 until n) {
            val k = order[a]
            var b = a - 1
            while (b >= 0 && foot[order[b]] > foot[k]) { order[b + 1] = order[b]; b-- }
            order[b + 1] = k
        }
    }

    /**
     * Draws the village of the last [layout]. [mountain] is the mountain's colour this frame, [night] 0 by day to 1 at
     * night, [snow] the frame's snow colour or [NO_SNOW] without the winter palette (an `Int`, never boxed: this runs on
     * every frame), [christmas] whether the bulbs hang; [walls] says whose colours the walls wear, [houses] the houses'
     * pairs (decision 135). Nothing is allocated: the two wall colours are worked out as two `Int`s.
     */
    fun draw(
        canvas: SceneCanvas, sprites: SpriteBlitter, seed: Int, unit: Float, px: Float, mountain: Int, night: Float,
        snow: Int, christmas: Boolean, walls: DistantHousesConfig, houses: ObjectVariantConfig,
        bulbRadius: Float = PaperRenderer.DISTANT_BULB_PX / 2f * px,
    ) {
        this.bulbRadius = bulbRadius
        palette(mountain, night, snow, wallPair(walls, houses, 0, night), wallPair(walls, houses, 1, night))
        for (a in 0 until count) {
            val k = order[a]
            if (k == church) drawChurch(canvas, sprites, k, unit, px, seed, night, christmas)
            else drawHouse(canvas, sprites, k, unit, px, seed, night, christmas)
        }
    }

    /**
     * Color [variant] + 1 of the walls at [night] (decision 135), before the mountain's haze: the houses' pair a shade
     * darker while *Same colours as Houses* is on, else the village's own; each blended from day to night as a house's.
     */
    internal fun wallPair(walls: DistantHousesConfig, houses: ObjectVariantConfig, variant: Int, night: Float): Int {
        val dayBlend = 1f - night
        return if (walls.coloursFromHouses) SceneColour.blendArgb(houses.colorAt(variant, dayBlend), 0xFF000000.toInt(), HOUSE_SHADE)
        else walls.colours.colorAt(variant, dayBlend)
    }

    /** A wall of colour [pair] ([wallPair]) far away: a fifth of the mountain's colour over it. */
    private fun wallOf(pair: Int, mountain: Int): Int = SceneColour.blendArgb(pair, mountain, 0.20f)

    private fun glassOf(mountain: Int, night: Float): Int = SceneColour.blendArgb(
        SceneColour.blendArgb(SceneColour.blendArgb(WALL_CREAM, mountain, 0.20f), GLASS_INK, 0.6f),
        SceneColour.blendArgb(SceneColour.blendArgb(mountain, 0xFF000000.toInt(), 0.18f), 0xFF000000.toInt(), 0.3f),
        night,
    )

    private fun roofOf(paper: Int, mountain: Int, night: Float): Int =
        SceneColour.blendArgb(SceneColour.blendArgb(paper, mountain, 0.35f), 0xFF000000.toInt(), 0.5f * night)

    private fun litAlpha(night: Float): Int = (255 * ((night - 0.3f) / 0.4f).coerceIn(0f, 1f)).toInt()

    /**
     * The village's colours for one mountain colour, night, snow and pair of wall colours -- the two walls and their
     * under-papers, the glass, the lit windows' alpha, the three roofs and their doors, the church's roof and door, the
     * snow on the roofs -- worked out again only when one of the five changes ([palette]): the same for every house of a
     * layer, of its copies and, at a fixed hour, of every frame.
     */
    private var paletteMountain = 0
    private var paletteNight = Float.NaN
    private var paletteSnow = NO_SNOW
    private var paletteWall1 = 0
    private var paletteWall2 = 0
    private val wallColour = IntArray(2)
    private val underColour = IntArray(2)
    private var glassColour = 0
    private var litWindowAlpha = 0
    private val houseRoofColour = IntArray(ROOF_COLOURS.size)
    private val houseDoorColour = IntArray(ROOF_COLOURS.size)
    private var churchRoofColour = 0
    private var churchDoorColour = 0

    internal fun palette(mountain: Int, night: Float, snow: Int, wall1: Int, wall2: Int) {
        if (mountain == paletteMountain && night == paletteNight && snow == paletteSnow && wall1 == paletteWall1 && wall2 == paletteWall2) return
        paletteMountain = mountain
        paletteNight = night
        paletteSnow = snow
        paletteWall1 = wall1
        paletteWall2 = wall2
        wallColour[0] = wallOf(wall1, mountain)
        wallColour[1] = wallOf(wall2, mountain)
        for (v in 0..1) underColour[v] = SceneColour.blendArgb(wallColour[v], 0xFF000000.toInt(), 0.25f)
        glassColour = glassOf(mountain, night)
        litWindowAlpha = litAlpha(night)
        for (i in ROOF_COLOURS.indices) {
            houseRoofColour[i] = roofOf(ROOF_COLOURS[i], mountain, night)
            houseDoorColour[i] = SceneColour.blendArgb(houseRoofColour[i], 0xFF000000.toInt(), 0.2f)
        }
        churchRoofColour = roofOf(CHURCH_ROOF, mountain, night)
        churchDoorColour = SceneColour.blendArgb(churchRoofColour, 0xFF000000.toInt(), 0.2f)
    }

    /** The walls' Color [variant] + 1 that [palette] holds, for the tests. */
    internal fun wallColourNow(variant: Int) = wallColour[variant]

    /** Which of the two wall colours house [k] of a village of [seed] wears: its own coin. */
    internal fun wallVariantOf(seed: Int, k: Int): Int = if (hash(seed, k, 12) < 0.5f) 1 else 0

    /** The colour [palette] holds for the roofs of paper [paper] (an index of [ROOF_COLOURS]), for the tests. */
    internal fun roofColourNow(paper: Int) = houseRoofColour[paper]

    private fun drawHouse(
        canvas: SceneCanvas, sprites: SpriteBlitter, k: Int, unit: Float, px: Float, seed: Int, night: Float, christmas: Boolean,
    ) {
        val variant = wallVariantOf(seed, k)
        val wall = wallColour[variant]
        val paper = (hash(seed, k, 10) * 3f).toInt().coerceIn(0, 2)
        val roof = houseRoofColour[paper]
        val dp = maxOf(1f, unit / UNIT_PX)
        val l = x[k] - w[k] / 2; val r = x[k] + w[k] / 2; val t = foot[k] - h[k]
        // The under-paper, the walls, the chimney, the roof and the snow on its top.
        rect(canvas, l + dp, t + dp, r + dp, foot[k] + dp, underColour[variant])
        rect(canvas, l, t, r, foot[k], wall)
        if (hash(seed, k, 9) < 0.5f) {
            val cxh = x[k] + w[k] * 0.22f
            rect(canvas, cxh - px, t - roofH[k] * 0.95f, cxh + px, t - roofH[k] * 0.3f, roof)
        }
        tri(canvas, l - dp, t, r + dp, t, x[k], t - roofH[k], roof)
        snowCap(canvas, l - dp, r + dp, t, x[k], t - roofH[k], SNOW_CAP)
        // Windows: glass by day, warm at night in every house (decision 52); a door on the front row.
        val ws = maxOf(2f * px, unit * 0.15f)
        val wy = t + h[k] * 0.28f
        val two = w[k] > unit * 0.78f
        val lit = night > 0.3f
        val glass = glassColour
        for (i in 0 until if (two) 2 else 1) {
            val wx = if (two) x[k] + (if (i == 0) -0.22f else 0.22f) * w[k] else x[k] - 0.18f * w[k]
            rect(canvas, wx - ws / 2, wy, wx + ws / 2, wy + ws, glass)
            if (lit) rect(canvas, wx - ws / 2, wy, wx + ws / 2, wy + ws, WARM_WINDOW, litWindowAlpha)
        }
        if (k % 2 == 0 && h[k] > ws * 2.6f) {
            val dx = if (two) x[k] else x[k] + 0.2f * w[k]
            rect(canvas, dx - px, foot[k] - ws * 1.5f, dx + px, foot[k], houseDoorColour[paper])
        }
        if (christmas) bulbs(canvas, sprites, l - dp * 0.5f, x[k], r + dp * 0.5f, t, t - roofH[k], k)
    }

    private fun drawChurch(
        canvas: SceneCanvas, sprites: SpriteBlitter, k: Int, unit: Float, px: Float, seed: Int, night: Float, christmas: Boolean,
    ) {
        val variant = wallVariantOf(seed, k)
        val wall = wallColour[variant]
        val under = underColour[variant]
        val roof = churchRoofColour
        val dark = glassColour
        val dp = maxOf(1f, unit / UNIT_PX)
        val left = hash(seed, k, 11) < 0.5f // the same end [towerCentreX] reads
        val tw = maxOf(3f * px, unit * 0.3f)
        val l = x[k] - w[k] / 2; val r = x[k] + w[k] / 2; val t = foot[k] - h[k]
        // The nave: under-paper, walls, gable roof and the snow on its top, two windows.
        rect(canvas, l + dp, t + dp, r + dp, foot[k] + dp, under)
        rect(canvas, l, t, r, foot[k], wall)
        tri(canvas, l - dp, t, r + dp, t, x[k], t - roofH[k], roof)
        snowCap(canvas, l - dp, r + dp, t, x[k], t - roofH[k], SNOW_CAP)
        val ws = maxOf(2f * px, unit * 0.15f)
        val lit = night > 0.3f && hash(seed, k, 7) < 0.8f
        val naveFrom = if (left) l + tw else l
        val naveTo = if (left) r else r - tw
        for (i in 0..1) {
            val wx = naveFrom + (naveTo - naveFrom) * (if (i == 0) 0.33f else 0.67f)
            rect(canvas, wx - ws / 2, t + h[k] * 0.25f, wx + ws / 2, t + h[k] * 0.25f + ws * 1.5f, dark)
            if (lit) rect(canvas, wx - ws / 2, t + h[k] * 0.25f, wx + ws / 2, t + h[k] * 0.25f + ws * 1.5f, WARM_WINDOW, litWindowAlpha)
        }
        // The bell tower at one end, from the ground up past the ridge, its belfry slot, its spire and the snow on its tip,
        // the door at its foot.
        val tl = if (left) l - dp else r - tw + dp
        val towerTop = t - roofH[k] - unit * 0.3f
        rect(canvas, tl + dp, towerTop + dp, tl + tw + dp, foot[k] + dp, under)
        rect(canvas, tl, towerTop, tl + tw, foot[k], wall)
        rect(canvas, tl + tw / 2 - px * 0.6f, towerTop + unit * 0.12f, tl + tw / 2 + px * 0.6f, towerTop + unit * 0.12f + ws * 1.4f, dark)
        tri(canvas, tl - dp * 0.5f, towerTop, tl + tw + dp * 0.5f, towerTop, tl + tw / 2, towerTop - unit * 0.5f, roof)
        snowCap(canvas, tl - dp * 0.5f, tl + tw + dp * 0.5f, towerTop, tl + tw / 2, towerTop - unit * 0.5f, SPIRE_SNOW_CAP)
        rect(canvas, tl + tw / 2 - px, foot[k] - ws * 1.6f, tl + tw / 2 + px, foot[k], churchDoorColour)
        if (christmas) bulbs(canvas, sprites, l - dp * 0.5f, x[k], r + dp * 0.5f, t, t - roofH[k], k)
    }

    /**
     * Under the winter palette, the snow on a roof from ([l]..[r], [base]) up to its ridge ([rx], [ry]): the top [share]
     * of it, a triangle like the roof's, in the frame's snow colour (decision 135). Nothing without the palette.
     */
    private fun snowCap(canvas: SceneCanvas, l: Float, r: Float, base: Float, rx: Float, ry: Float, share: Float) {
        if (paletteSnow == NO_SNOW) return
        val y = capEdge(ry, base, share)
        tri(canvas, capEdge(rx, l, share), y, capEdge(rx, r, share), y, rx, ry, paletteSnow)
    }

    /** Where the snow's edge stands between a ridge's coordinate [ridge] and an eave's [eave] (across or down): [share] of the way. */
    internal fun capEdge(ridge: Float, eave: Float, share: Float): Float = ridge + (eave - ridge) * share

    private var bulbRadius = PaperRenderer.DISTANT_BULB_PX / 2f

    private fun bulbs(canvas: SceneCanvas, sprites: SpriteBlitter, eaveL: Float, ridgeX: Float, eaveR: Float, eaveY: Float, ridgeY: Float, k: Int) {
        val radius = bulbRadius
        val colours = SceneObjectRenderer.CHRISTMAS_LIGHT_COLOURS
        sprites.drawDisc(canvas, eaveL, eaveY, radius, colours[(k * 3) % colours.size])
        sprites.drawDisc(canvas, ridgeX, ridgeY, radius, colours[(k * 3 + 1) % colours.size])
        sprites.drawDisc(canvas, eaveR, eaveY, radius, colours[(k * 3 + 2) % colours.size])
    }

    /**
     * A rectangle of [colour]. On the GPU drawn as a rectangle: the same four corners and the same two triangles (0, 1, 2) and
     * (0, 2, 3) as the shape's fan, without building the shape. The Canvas keeps the path:
     * its anti-aliasing of a rectangle and of a path differ by up to 19 levels at the edges.
     */
    private fun rect(canvas: SceneCanvas, l: Float, t: Float, r: Float, b: Float, colour: Int, alpha: Int = 255) {
        paint.setColourWithAlpha(colour, alpha)
        if (canvas is GlSceneTarget) {
            canvas.drawRect(l, t, r, b, paint)
            return
        }
        shape.reset(); shape.moveTo(l, t); shape.lineTo(r, t); shape.lineTo(r, b); shape.lineTo(l, b); shape.close()
        canvas.drawShape(shape, paint)
    }

    private fun tri(canvas: SceneCanvas, x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, colour: Int) {
        shape.reset(); shape.moveTo(x0, y0); shape.lineTo(x1, y1); shape.lineTo(x2, y2); shape.close()
        paint.setColourWithAlpha(colour, 255)
        canvas.drawShape(shape, paint)
    }
}
