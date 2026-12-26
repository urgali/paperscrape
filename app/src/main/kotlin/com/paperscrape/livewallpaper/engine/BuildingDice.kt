package com.paperscrape.livewallpaper.engine

/**
 * **The dice for the houses' shapes, the seven buildings in the places among the houses and the towers' crowns**
 * (`DESIGN_NOTES.md` §12, decisions 8 and 60: a die at every house, the saved themes included; never a shape repeated,
 * the street and the near row counted together, never a shape on the screen while one is free; two houses alike where
 * the shapes run out; the towers' crowns between their two shapes, two alike allowed). The vehicles keep their deck
 * ([VehicleDeck]).
 *
 * ### When a roll is made
 *
 * **When a copy of a slot comes into the draw loop**: the loop hands each copy it draws with its copy number
 * (`SceneObjectRenderer.copyOf`; on the endless street the stretch's number), where it stands and whether its paper is on
 * the screen; a slot not drawn in the last frame, or drawn with another copy number, has just come in at the loop's
 * extent -- the widest drawing's, so its paper is not yet on the screen -- and is rolled. **Nothing changes while it is
 * seen**: a copy whose paper is on the screen keeps what it has, and a copy not yet on it may roll again at the end of a
 * frame ([endFrame]). A hidden wallpaper draws nothing and its frames do not advance, so the screen turned on again and the
 * return from an app show the same houses. **A new dice starts from what its theme's street held** ([take], [SceneStreets]):
 * the process started again, or another theme and back, show the same ones too; one of a theme never drawn, or of a stretch
 * not among those kept, rolls on its first frame.
 *
 * **Scrolled back, a stretch of the endless street shows what it showed** ([keepOnReturn], decision 145), **as long as no
 * other stretch of its place in the ring has been drawn meanwhile**: the stretches whose numbers differ by
 * [EndlessStreet.RING], or by a multiple of it, roll in the same slots (`SceneObjectRenderer.endlessDiceBase`), and a slot
 * keeps only the roll of the copy last drawn in it. So once a stretch [EndlessStreet.RING] on or back has been drawn and
 * the street comes back, the stretch's houses' shapes, its places' buildings and its towers' crowns are rolled again where
 * that stretch rolled in their slots, as on a stretch new to the screen. Neither a swipe nor the drift alone gets there:
 * a finger moves the street by the home screens' offset, 0 to 1 (`PaperRenderer.homeScreenOffset`), times
 * `PaperRenderer.HILL_PARALLAX` and the *Parallax strength*, at most `WallpaperSettings.PARALLAX_STRENGTH_MAX`, of a
 * screen -- under a third of one, where a stretch is two -- and the drift never runs back: the *Scroll speed* is read from
 * the store and from a backup within `WallpaperSettings.SCROLL_SPEED_MIN`..`SCROLL_SPEED_MAX`, as its slider sets it
 * (extends decision 162). Swipes and *Parallax strength* changes in turn get there: a change keeps the street where it
 * stands (`PaperRenderer.driftKeptAcross`), so a swipe back at the strongest strength and one forward at the weakest leave
 * the street up to `HILL_PARALLAX` times the two strengths' difference (`PARALLAX_STRENGTH_MAX` less
 * `WallpaperSettings.PARALLAX_STRENGTH_MIN`) of a screen back, and repeated enough times they bring it back to a stretch
 * after the one [EndlessStreet.RING] on has been drawn. On a dice of its own (a renderer drawn alone) a copy that comes back
 * is rolled again.
 *
 * ### The roll
 *
 * One of the population's catalogue at random -- an integer hash of the street's seed (the theme's, with the stretch's salt
 * on the endless street), the slot, how many times it has come in and the copy, so the same history gives the same street,
 * which is what a test can hold -- **never one already on the screen** in the same population (the street's and the near
 * row's slots together, every stretch's on the endless street), and if it can, none another copy in the loop holds
 * either. Where the loop holds more of a population than its catalogue (two crowns; seven large houses of the
 * two rows on a street with six shapes), the one fewest copies on the screen show, then fewest in the loop, then the one
 * whose nearest copy stands farthest from this one. "On the screen" here is the drawing itself (`drawingShows`): a house of
 * which only the snow, a light or the smoke shows does not count, or one coming in could take the shape of one in full view;
 * what stands on it counts for keeping a copy unchanged (`onScreen`).
 *
 * A copy coming in and one going out can meet in one frame: at its roll the one going out was drawn in the frame before
 * and still counts. **So at the end of each frame a copy not on the screen that repeats one on it rolls again**, against
 * what this frame drew: the copy on the screen never changes, and the one that does is not seen.
 *
 * Plain arrays, sized once ([capacity] slots); nothing allocated in a frame.
 */
internal class BuildingDice(capacity: Int) {
    private val copyOf = IntArray(capacity) { NONE }
    private val value = IntArray(capacity) { -1 }
    private val seen = LongArray(capacity) { -10 }
    private val entries = IntArray(capacity)
    private val population = IntArray(capacity) { -1 }
    /**
     * Where each slot's copy was last drawn across the screen, in pixels; whether any of its paper could be on the screen
     * ([inside]: what stands on it too, so it never rolls again while seen); and whether its drawing itself is on it
     * ([shows]: what the screen is counted by when the dice chooses).
     */
    private val x = FloatArray(capacity)
    private val inside = BooleanArray(capacity)
    private val shows = BooleanArray(capacity)
    /** Each slot's catalogue and the seed of its roll, for a roll again at [endFrame]. */
    private val base = IntArray(capacity)
    private val size = IntArray(capacity)
    private val seedOf = IntArray(capacity)
    /** Each slot's faces the dice may give, a bit a face from its base ([ALL_FACES]: every one). */
    private val allowedOf = IntArray(capacity) { ALL_FACES }
    /** The slots drawn this frame and the last, in the order drawn, and how many. */
    private var drawn = IntArray(capacity)
    private var drawnCount = 0
    private var before = IntArray(capacity)
    private var beforeCount = 0
    private var frame = 0L

    /**
     * Whether a copy that comes back on the screen keeps what it showed (decision 145: scrolled back, a stretch shows the same
     * buildings and houses), or rolls again as a copy new to the screen does. The endless street's shared dice keeps
     * ([EndlessStreet]); a renderer's own dice rolls again. What a slot keeps is the roll of the copy last drawn in it: on
     * the endless street the copy is the stretch's number and the slots are its place's in the ring, so a stretch
     * [EndlessStreet.RING] on or back drawn meanwhile rolls in the slots of the houses, places' buildings and towers'
     * crowns it draws, and the stretch, coming back, rolls again in those.
     */
    var keepOnReturn = false

    /** How many rolls have been made, and of them how many again at a frame's end (the tests). */
    var rolls = 0
        private set
    var rolledAgain = 0
        private set

    /**
     * Whether this dice holds buildings [take] gave it and has drawn no frame yet: its first frame tells it where they stand
     * ([expect]) before it asks for any value.
     */
    var takenUndrawn = false
        private set

    /** Called once at the top of every frame drawn. */
    fun beginFrame() {
        frame++
        val t = before
        before = drawn
        beforeCount = drawnCount
        drawn = t
        drawnCount = 0
    }

    /**
     * The value slot [slot] of population [pop] shows for copy [copy] this frame: one of `base until base + size`. [seed]
     * is the street's seed (`SceneObjectRenderer.themeSeed`: the theme's, with the stretch's salt on the endless street),
     * [atX] where the copy stands across the screen, [onScreen] whether any of its paper is on it, [drawingShows] whether
     * its drawing itself is (snow, lights and smoke left out: a house whose drawing is off the screen does not count as
     * shown when another chooses). [allowed] is the faces the slot may show, bit `k` for `base + k` (a house in front of a
     * place, decision 141: only the shapes that leave every front behind it covered at most 40 %); the dice keeps to them.
     */
    fun valueFor(slot: Int, pop: Int, copy: Int, base: Int, size: Int, seed: Int, atX: Float, onScreen: Boolean, allowed: Int = ALL_FACES, drawingShows: Boolean = onScreen): Int {
        if (size <= 1) return base
        // A slot past the dice's own (a layout of more objects than it holds): the first face allowed, rolled by nobody.
        if (slot !in copyOf.indices) return base + Integer.numberOfTrailingZeros(allowed).coerceAtMost(size - 1)
        allowedOf[slot] = allowed
        if (seen[slot] != frame && drawnCount < drawn.size) drawn[drawnCount++] = slot
        x[slot] = atX
        inside[slot] = onScreen
        shows[slot] = drawingShows
        // Kept while the same copy is drawn frame after frame among the same faces, or comes back with [keepOnReturn]: a value
        // its faces do not allow (another house in the slot, the street's list built or sorted again for new settings,
        // decision 141) rolls again.
        if (this.size[slot] == TAKEN) {
            // Taken from another dice ([take]) and drawn now for the first time: this slot's own, if it is one of its faces.
            this.base[slot] = base
            this.size[slot] = if (value[slot] in base until base + size) size else 0
            seedOf[slot] = seed
        }
        if (copyOf[slot] == copy && (seen[slot] >= frame - 1 || keepOnReturn) && population[slot] == pop && this.base[slot] == base &&
            this.size[slot] == size && allowed and (1 shl (value[slot] - base)) != 0
        ) {
            seen[slot] = frame
            return value[slot]
        }
        population[slot] = pop
        this.base[slot] = base
        this.size[slot] = size
        seedOf[slot] = seed
        seen[slot] = frame
        copyOf[slot] = copy
        val chosen = roll(slot, now = false)
        value[slot] = chosen
        entries[slot]++
        rolls++
        return chosen
    }

    /**
     * In the first frame after [take], before any [valueFor]: copy [copy] of [slot] is about to be drawn at [atX]. If it is one
     * of the buildings taken it counts from now as drawn in this frame, so a slot rolled before its turn comes shows another:
     * a street scrolled on since its buildings were kept has some of them on the screen and some new to it.
     */
    fun expect(slot: Int, copy: Int, atX: Float, onScreen: Boolean, drawingShows: Boolean) {
        if (slot !in copyOf.indices || size[slot] != TAKEN || copyOf[slot] != copy) return
        if (seen[slot] != frame && drawnCount < drawn.size) drawn[drawnCount++] = slot
        seen[slot] = frame
        x[slot] = atX
        inside[slot] = onScreen
        shows[slot] = drawingShows
    }

    /**
     * Called once at the end of every frame drawn: each slot drawn this frame whose paper is not on the screen and that
     * shows a value a slot on the screen shows too rolls again, against this frame's slots alone, if that gives it a value
     * fewer on the screen show.
     */
    fun endFrame() {
        takenUndrawn = false
        for (k in 0 until drawnCount) {
            val slot = drawn[k]
            if (inside[slot] || seen[slot] != frame) continue
            val v = value[slot]
            val shown = holders(slot, population[slot], v, now = true, onScreenOnly = true)
            if (shown == 0) continue
            val again = roll(slot, now = true)
            if (holders(slot, population[slot], again, now = true, onScreenOnly = true) < shown) {
                value[slot] = again
                rolledAgain++
            }
        }
    }

    /**
     * How many other slots of [pop] show [v]: drawn this frame, or (not [now]) this frame or the last; with
     * [onScreenOnly], only those whose drawing was on the screen ([shows]).
     */
    private fun holders(slot: Int, pop: Int, v: Int, now: Boolean, onScreenOnly: Boolean): Int {
        var n = 0
        n += count(drawn, drawnCount, slot, pop, v, onScreenOnly, frame)
        if (!now) n += count(before, beforeCount, slot, pop, v, onScreenOnly, frame - 1)
        return n
    }

    /** Of the slots in [list] last drawn in frame [inFrame], how many other than [slot], of [pop], show [v]. */
    private fun count(list: IntArray, n: Int, slot: Int, pop: Int, v: Int, onScreenOnly: Boolean, inFrame: Long): Int {
        var c = 0
        for (k in 0 until n) {
            val s = list[k]
            if (s == slot || seen[s] != inFrame || population[s] != pop || value[s] != v) continue
            if (onScreenOnly && !shows[s]) continue
            c++
        }
        return c
    }

    /** How far across the screen the nearest other slot of [pop] showing [v] stands, of those [holders] counts. */
    private fun nearest(slot: Int, pop: Int, v: Int, now: Boolean): Float {
        var d = Float.MAX_VALUE
        for (k in 0 until drawnCount) d = nearestIn(drawn[k], frame, slot, pop, v, d)
        if (!now) for (k in 0 until beforeCount) d = nearestIn(before[k], frame - 1, slot, pop, v, d)
        return d
    }

    private fun nearestIn(s: Int, inFrame: Long, slot: Int, pop: Int, v: Int, d: Float): Float {
        if (s == slot || seen[s] != inFrame || population[s] != pop || value[s] != v) return d
        return minOf(d, kotlin.math.abs(x[s] - x[slot]))
    }

    /**
     * The die for [slot]: a seeded start, then the catalogue in a seeded step order from there; the first face no other
     * slot shows (drawn this frame or the last, or with [now] this frame alone, for [endFrame], after the roll counted the
     * slot's entry); failing one, the face fewest show on the screen, then fewest at all, then the farthest.
     */
    private fun roll(slot: Int, now: Boolean): Int {
        val pop = population[slot]
        val size = size[slot]
        val base = base[slot]
        val seed = seedOf[slot]
        val entry = if (now) entries[slot] - 1 else entries[slot]
        val h = CandidateNoise.value(seed, slot * 7919 + entry * 104_729 + copyOf[slot] * 31, CH_ROLL)
        val start = (h * size).toInt().coerceIn(0, size - 1)
        val step = stepFor(STEPS[(CandidateNoise.value(seed, slot * 131 + entry, CH_STEP) * STEPS.size).toInt().coerceIn(0, STEPS.size - 1)], size)
        val allowed = allowedOf[slot]
        var best = -1
        var bestShown = Int.MAX_VALUE
        var bestAll = Int.MAX_VALUE
        var bestDistance = -1f
        for (i in 0 until size) {
            val v = base + Math.floorMod(start + i * step, size)
            if (allowed and (1 shl (v - base)) == 0) continue
            val all = holders(slot, pop, v, now, onScreenOnly = false)
            if (all == 0) return v
            val shown = holders(slot, pop, v, now, onScreenOnly = true)
            if (shown > bestShown || (shown == bestShown && all > bestAll)) continue
            val distance = nearest(slot, pop, v, now)
            if (shown < bestShown || all < bestAll || distance > bestDistance) {
                best = v; bestShown = shown; bestAll = all; bestDistance = distance
            }
        }
        return if (best >= 0) best else base + Integer.numberOfTrailingZeros(allowed).coerceIn(0, size - 1)
    }

    /** A step coprime with [size] (1 when [size] is small), so the walk visits every face. */
    private fun stepFor(step: Int, size: Int): Int {
        var s = step % size
        if (s == 0) s = 1
        while (gcd(s, size) != 1) s++
        return s
    }

    private fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

    /**
     * Writes into [into] the buildings this dice holds, [SceneStreets.NUMBERS] numbers each -- the slot, its copy, its
     * population, its value -- as many as fit, and returns how many. Nothing allocated.
     */
    fun keep(into: IntArray): Int {
        var n = 0
        for (slot in copyOf.indices) {
            if (copyOf[slot] == NONE) continue
            if ((n + 1) * SceneStreets.NUMBERS > into.size) break
            val at = n * SceneStreets.NUMBERS
            into[at] = slot
            into[at + 1] = copyOf[slot]
            into[at + 2] = population[slot]
            into[at + 3] = value[slot]
            n++
        }
        return n
    }

    /**
     * Holds from now the first [count] buildings of [from], as [keep] wrote them: with [keepOnReturn], a copy drawn that is
     * one of them shows its value, no roll made. For a new dice, before its first frame.
     */
    fun take(from: IntArray, count: Int) {
        for (k in 0 until count) {
            val at = k * SceneStreets.NUMBERS
            val slot = from[at]
            if (slot !in copyOf.indices) continue
            copyOf[slot] = from[at + 1]
            population[slot] = from[at + 2]
            value[slot] = from[at + 3]
            size[slot] = TAKEN
            takenUndrawn = true
        }
    }

    /** The value [slot] shows now, or -1 (the tests). */
    fun current(slot: Int): Int = value[slot]

    companion object {
        private const val NONE = Int.MIN_VALUE

        /** A slot's size while it holds what [take] gave it and no frame has drawn it. */
        private const val TAKEN = -1

        /** Every face allowed ([valueFor]'s `allowed`). */
        const val ALL_FACES = -1

        /** Populations: the small and the large houses (the street's and the near row's together), the seven buildings of the places, the crowns. */
        const val POP_HOUSE_SMALL = 1
        const val POP_HOUSE_LARGE = 2
        const val POP_BUILDINGS = 3
        const val POP_CROWN = 4

        private const val CH_ROLL = 701
        private const val CH_STEP = 702
        private val STEPS = intArrayOf(1, 2, 3, 5, 7)
    }
}
