package com.paperscrape.livewallpaper.engine

/**
 * **The tables outside the bar** (`DESIGN_NOTES.md` §12, decision 136): two round café tables before its shop window, a
 * chair each side, the people drawn sitting side on ([PeopleLayerTable.SEAT]), now and then lifting the cup, and the customers
 * who stand inside at the shop window while their table is empty.
 *
 * Decision 136: round tables outside, people sitting at them now and then, at random; no switch of their own, they follow
 * *Show Shops*; shut, they stay out empty; the bar's own people at its first floor's windows ([upperFloors]); the shop
 * window: a table both of whose chairs are empty has its customer at the window before it, in
 * the rain one at each, shut dark and empty; and the seated get up and walk back in when it starts to rain or the bar closes
 * or to snow.
 *
 * Everything is in the bar's own units (0.085417 m each, its foot at y = 0, its middle at x = 0), drawn right after the bar,
 * so the pavement's walkers pass in front.
 *
 * ### The chairs' clocks
 *
 * Each chair has its own clock from the bar's seed ([CandidateNoise], channels 541-545): a customer sits [SIT_MIN] to
 * [SIT_MAX] seconds, then the chair stays empty [EMPTY_MIN] to [EMPTY_MAX], and who comes next is dealt again (families 40 /
 * 40 / 10 / 10 %, the people's order). **Nobody appears or disappears** (decision 59): a customer comes out of the bar's door
 * and walks to the chair, and walks back in when they leave.
 *
 * The terrace is **in use** while the bar has its people (`SceneCustomization.peopleFor`: open, but for the minute before
 * the closing, when the people walk out) and it neither rains nor snows. The renderer keeps when that last changed ([Flips]); a
 * customer who was out when it stopped gets up and walks back in from where they were; after it starts again the chairs are
 * taken only by rounds that begin [RESUME_SECONDS] or more after it, the time a customer at the window takes to walk back to
 * the door first. A jump of the hour is a cut: nobody walks ([Flips.update] with `cut`).
 *
 * ### The shop window
 *
 * A table whose two chairs are both empty has one customer standing inside at the ground-floor window nearest it: the one
 * who walked in last from it, walking from the door to the window, and back to the door before the table's next customer
 * comes out ([customer]). In the rain and in the snow the chairs stay empty, so a customer stands at each table's window; whoever
 * was walking to the door when it began turns back, and the one at the glass is the same when it ends. The window follows
 * the bar's own hours ([Flips] of the bar's people): at the closing minute the customers walk to the door; shut, the glass is
 * dark and nobody stands there (decision 68).
 *
 * Pure arithmetic on the clocks and the flips, nothing allocated: the answers and the scratch are a renderer's own ([Reading]).
 */
internal object BarTerrace {

    /**
     * When a state last changed, in scene seconds: the last [CHANGES] changes, -infinity where there was none since the engine
     * started or since a cut. So many because whoever went in last before the rain is still at the window when it has rained,
     * stopped and rained again before anybody came out ([Reading.customer]).
     */
    class Flips {
        @JvmField var on = false
        private val changes = DoubleArray(CHANGES) { Double.NEGATIVE_INFINITY }
        private var started = false

        /** When it last changed. */
        val since: Double get() = changes[0]

        /** The state at [t]: a change is written at [t]; the first frame and a [cut] write none. */
        fun update(state: Boolean, t: Double, cut: Boolean) {
            if (!started || cut) {
                started = true
                on = state
                changes.fill(Double.NEGATIVE_INFINITY)
                return
            }
            if (state == on) return
            on = state
            for (i in CHANGES - 1 downTo 1) changes[i] = changes[i - 1]
            changes[0] = t
        }

        /**
         * The stretches of use, `[startOf(i), endOf(i))`, the latest first ([i] from 0 until [STRETCHES]): the latest ends at
         * +infinity while in use now. An empty one ends at or before its start.
         */
        fun startOf(i: Int): Double = at(if (on) 2 * i else 2 * i + 1)
        fun endOf(i: Int): Double = if (on && i == 0) Double.POSITIVE_INFINITY else at(if (on) 2 * i - 1 else 2 * i)

        private fun at(change: Int): Double = if (change < CHANGES) changes[change] else Double.NEGATIVE_INFINITY
    }

    /** How many changes [Flips] remembers, and the stretches of use they bound. */
    private const val CHANGES = 16
    const val STRETCHES = CHANGES / 2

    /** A person's drawing units (80 to 1.75 m) in the bar's units (0.0854 m). */
    const val SPRITE_TO_PIECE = 0.021875f / 0.085417f

    /** Walking pace, the bar's units a second (0.8 m/s), outside and inside. */
    const val PACE = 9.4

    /** Standing up from a chair, or turning at the door: added to a walk. */
    const val TURN_SECONDS = 0.6

    /** After the terrace comes back into use, how long before a round may begin: a customer at the window walks back first. */
    const val RESUME_SECONDS = 6.0

    const val SIT_MIN = 150.0
    const val SIT_MAX = 420.0
    const val EMPTY_MIN = 60.0
    const val EMPTY_MAX = 210.0

    /** How often a sitter may lift the cup, and the share of those moments they do. */
    const val CUP_PERIOD_SECONDS = 9.0
    const val CUP_SHARE = 0.3f

    private const val CH_SIT = 541
    private const val CH_EMPTY = 542
    private const val CH_PHASE = 543
    private const val CH_WHO = 544
    private const val CH_CUP = 545

    /** Just before a change: a state asked "as it was" at the change. */
    private const val CLOSING_EPSILON = 1e-6

    /** Tables and chairs: two tables, a chair each side. */
    const val TABLES = 2
    const val CHAIRS = 4

    /** The nearer table's distance from the door's edge, the second's from the first, a chair's from its table. */
    const val FIRST_TABLE_FROM_DOOR = 11f
    const val TABLE_GAP = 22f
    const val CHAIR_FROM_TABLE = 7.5f

    /** The papers, as lit by day ([shade] darkens them by night: no light of their own). */
    const val CHAIR_COLOUR = 0xFF8C5A38.toInt()
    const val TABLE_FOOT_COLOUR = 0xFF4A4A52.toInt()
    const val TABLE_TOP_COLOUR = 0xFFF4F1EA.toInt()
    const val CUP_COLOUR = 0xFFFFFFFF.toInt()

    // ------------------------------------------------------------------ where the tables are

    /** Table [k]'s x before a door whose middle is at [door] and whose width is [doorW]: on the side of the wall. */
    fun tableX(k: Int, door: Float, doorW: Float): Float {
        val side = if (door >= 0f) -1f else 1f
        return door + side * (doorW * 0.5f + FIRST_TABLE_FROM_DOOR + k * TABLE_GAP)
    }

    /** Chair [c]'s x: chair 2k on the left of table k, facing right; 2k + 1 on its right, facing left. */
    fun chairX(c: Int, door: Float, doorW: Float): Float =
        tableX(c / 2, door, doorW) + if (c % 2 == 0) -CHAIR_FROM_TABLE else CHAIR_FROM_TABLE

    /** +1 when chair [c]'s sitter faces right (the drawings face +x), -1 mirrored. */
    fun chairFacing(c: Int): Int = if (c % 2 == 0) 1 else -1

    // ------------------------------------------------------------------ a chair's clock

    /** What [chair] found at the time asked: nobody, someone walking (out to the chair or back in), or someone sitting. */
    const val NOBODY = 0
    const val WALKING = 1
    const val SITTING = 2

    private fun address(seed: Int, c: Int): Int = seed * 31 + c

    private fun sitOf(seed: Int, c: Int): Double = SIT_MIN + (SIT_MAX - SIT_MIN) * CandidateNoise.value(seed, address(seed, c), CH_SIT)

    private fun cycleOf(seed: Int, c: Int): Double =
        sitOf(seed, c) + EMPTY_MIN + (EMPTY_MAX - EMPTY_MIN) * CandidateNoise.value(seed, address(seed, c), CH_EMPTY)

    private fun phaseOf(seed: Int, c: Int): Double = cycleOf(seed, c) * CandidateNoise.value(seed, address(seed, c), CH_PHASE)

    /** The round of chair [c] that has begun by [t], the latest. */
    private fun roundAt(seed: Int, c: Int, t: Double): Long = kotlin.math.floor((t + phaseOf(seed, c)) / cycleOf(seed, c)).toLong()

    /** When round [r] of chair [c] begins: its customer comes out of the door. */
    private fun startOf(seed: Int, c: Int, r: Long): Double = r * cycleOf(seed, c) - phaseOf(seed, c)

    /** The walk between the door and [x], the bar's units, in seconds. */
    fun walkSeconds(x: Float, door: Float): Double = kotlin.math.abs(x - door) / PACE + TURN_SECONDS

    /** Whether round [r] of chair [c] is taken in the stretch of use beginning at [useStart] and ending at [useEnd]. */
    private fun taken(seed: Int, c: Int, r: Long, useStart: Double, useEnd: Double): Boolean {
        val start = startOf(seed, c, r)
        return start >= useStart + RESUME_SECONDS && start < useEnd
    }

    /** When chair [c], empty at [t], is next taken in the stretch of use beginning at [useStart], were it to go on. */
    private fun nextStart(seed: Int, c: Int, t: Double, useStart: Double): Double {
        var next = roundAt(seed, c, t) + 1
        while (!taken(seed, c, next, useStart, Double.POSITIVE_INFINITY)) next++
        return startOf(seed, c, next)
    }

    /**
     * One renderer's reading of the bar's chairs and window ([chair], [customer]): its answers and its scratch. Each renderer
     * keeps its own, since two engines (the wallpaper and a preview) draw on two threads at once.
     */
    class Reading {
        /** [chair]'s answer: [NOBODY], [WALKING] or [SITTING]. */
        @JvmField var state = NOBODY

        /** The person's x (the bar's units), +1 / -1 the way they walk or face, and who they are (an address for the colours). */
        @JvmField var x = 0f
        @JvmField var facing = 1
        @JvmField var who = 0

        /** Their family, 0 man, 1 woman, 2 boy, 3 girl (the people's order), and whether a sitter has the cup at the mouth. */
        @JvmField var family = 0
        @JvmField var cup = false

        /**
         * When the chair was last left empty (its customer back inside, or -infinity: empty for longer than is known) and when it
         * is next taken, were the terrace to stay in use (+infinity while it is out of use), with [vacatedBy] the customer who left it last. Set by
         * [chair] when it returns [NOBODY].
         */
        @JvmField var freeSince = Double.NEGATIVE_INFINITY
        @JvmField var freeUntil = Double.POSITIVE_INFINITY
        @JvmField var vacatedBy = 0

        /** Scratch of [placeAt]: where a round's customer is, which way, and whether walking. */
        private var atX = 0f
        private var atWalking = false
        private var atFacing = 1

        /** Where the customer of a round [u] seconds in ([u] in 0 until [sit]) is, for the chair at [cx] and the door at [door]. */
        private fun placeAt(u: Double, sit: Double, cx: Float, door: Float, facing: Int) {
            val walk = walkSeconds(cx, door)
            when {
                u < walk -> {
                    atX = door + (cx - door) * (u / walk).toFloat()
                    atWalking = true
                    atFacing = if (cx >= door) 1 else -1
                }
                u > sit - walk -> {
                    atX = door + (cx - door) * ((sit - u) / walk).toFloat()
                    atWalking = true
                    atFacing = if (cx >= door) -1 else 1
                }
                else -> {
                    atX = cx
                    atWalking = false
                    atFacing = facing
                }
            }
        }

        /**
         * The walk back in of the customer out at chair [c] when the stretch of use [useStart] .. [useEnd] ended: the seconds it
         * takes (0 when nobody was out), its start at [atX], and the round in [backRound].
         */
        private fun walkBack(seed: Int, c: Int, cx: Float, door: Float, sit: Double, useStart: Double, useEnd: Double): Double {
            if (useEnd <= useStart || useEnd == Double.POSITIVE_INFINITY) return 0.0
            val r0 = roundAt(seed, c, useEnd)
            val u0 = useEnd - startOf(seed, c, r0)
            if (u0 >= sit || !taken(seed, c, r0, useStart, useEnd)) return 0.0
            placeAt(u0, sit, cx, door, chairFacing(c))
            backRound = r0
            return kotlin.math.abs(atX - door) / PACE + if (atWalking) 0.0 else TURN_SECONDS
        }

        private var backRound = 0L

        /**
         * When chair [c]'s last customer of the stretch of use [useStart] .. [useEnd] went back in, by [t]: its round's end if it
         * was not cut short, the latest such; -infinity if none (the last two rounds are enough: a round is minutes long).
         */
        private fun lastWentIn(seed: Int, c: Int, sit: Double, useStart: Double, useEnd: Double, t: Double): Double {
            val until = minOf(t, useEnd)
            if (until <= useStart) return Double.NEGATIVE_INFINITY
            val r = roundAt(seed, c, until)
            for (k in 0..1) {
                val round = r - k
                val end = startOf(seed, c, round) + sit
                if (end <= until && end <= useEnd && taken(seed, c, round, useStart, useEnd)) {
                    lastRound = round
                    return end
                }
            }
            return Double.NEGATIVE_INFINITY
        }

        private var lastRound = 0L

        /**
         * Chair [c] of the bar seeded [seed] at [t]: fills [state], [x], [facing], [who], [family], [cup], and while nobody is
         * there [freeSince], [freeUntil], [vacatedBy]. [door] and [doorW] are the bar's door ([tableX]); [flips] the terrace's use.
         */
        fun chair(t: Double, seed: Int, c: Int, door: Float, doorW: Float, flips: Flips): Int {
            val cx = chairX(c, door, doorW)
            val sit = sitOf(seed, c)
            freeSince = Double.NEGATIVE_INFINITY
            freeUntil = Double.POSITIVE_INFINITY
            vacatedBy = 0
            // The stretch of use [t] falls in, or the latest one ended by [t] (whose walks back may still be going on).
            var i = 0
            while (i < STRETCHES && (t < flips.startOf(i) || flips.endOf(i) <= flips.startOf(i))) i++
            state = NOBODY
            if (i == STRETCHES) return state
            val useStart = flips.startOf(i)
            val inUse = t < flips.endOf(i)
            // The walk back in from the latest stretch ended, if it is still going on.
            var ended = if (inUse) i + 1 else i
            if (ended < STRETCHES) {
                val back = walkBack(seed, c, cx, door, sit, flips.startOf(ended), flips.endOf(ended))
                if (t < flips.endOf(ended) + back) return walking(seed, c, t, flips.endOf(ended), back, door)
            }
            if (inUse) {
                val r = roundAt(seed, c, t)
                val u = t - startOf(seed, c, r)
                if (u < sit && taken(seed, c, r, useStart, flips.endOf(i))) {
                    placeAt(u, sit, cx, door, chairFacing(c))
                    x = atX
                    facing = atFacing
                    setWho(seed, c, r)
                    cup = !atWalking && CandidateNoise.value(seed, who + (t / CUP_PERIOD_SECONDS).toLong().toInt(), CH_CUP) < CUP_SHARE
                    state = if (atWalking) WALKING else SITTING
                    return state
                }
                freeUntil = nextStart(seed, c, t, useStart)
                freeSince = lastWentIn(seed, c, sit, useStart, flips.endOf(i), t)
                vacatedBy = (lastRound and 0x7FFFFFFF).toInt()
            }
            // Nobody has come in this stretch: the last to go in did in one before, at its end or by then.
            while (freeSince == Double.NEGATIVE_INFINITY && ended < STRETCHES) {
                val back = walkBack(seed, c, cx, door, sit, flips.startOf(ended), flips.endOf(ended))
                freeSince = if (back > 0.0) flips.endOf(ended) + back else lastWentIn(seed, c, sit, flips.startOf(ended), flips.endOf(ended), t)
                vacatedBy = ((if (back > 0.0) backRound else lastRound) and 0x7FFFFFFF).toInt()
                ended++
            }
            if (freeSince == Double.NEGATIVE_INFINITY) vacatedBy = 0
            return state
        }

        /** The customer of [backRound] walking back in, [t] - [from] seconds into a walk of [back] that began at [atX]. */
        private fun walking(seed: Int, c: Int, t: Double, from: Double, back: Double, door: Float): Int {
            val x0 = atX
            x = x0 + (door - x0) * ((t - from) / back).toFloat()
            facing = if (door >= x0) 1 else -1
            setWho(seed, c, backRound)
            state = WALKING
            return state
        }

        private fun setWho(seed: Int, c: Int, r: Long) {
            val round = (r and 0x7FFFFFFF).toInt()
            val a = address(seed, c)
            val draw = CandidateNoise.value(seed, a * 131 + round, CH_WHO)
            family = when {
                draw < 0.40f -> 0
                draw < 0.80f -> 1
                draw < 0.90f -> 2
                else -> 3
            }
            who = a * 977 + round
            cup = false
        }

        // ------------------------------------------------------------------ the customers at the shop window

        /** [customer]'s answer: the x (the bar's units), +1 / -1, whether standing (drawn whole) or walking (cut to the glass), and the look. */
        @JvmField var windowX = 0f
        @JvmField var windowFacing = 1
        @JvmField var standing = false
        @JvmField var look = 0

        /**
         * Table [k]'s customer at its window at [t]: true with [windowX], [windowFacing], [standing] and [look] set, false when
         * nobody stands for it. [spot] is the middle of the window nearest the table, [door] the door's middle, [doorW] its width;
         * [terrace] the terrace's use, [hours] the bar's people (open but for the minute before the closing).
         */
        fun customer(k: Int, t: Double, seed: Int, spot: Float, door: Float, doorW: Float, terrace: Flips, hours: Flips): Boolean {
            // The table's free while: both chairs empty, from the later going in to the earlier coming out.
            var start = Double.NEGATIVE_INFINITY
            var end = Double.POSITIVE_INFINITY
            var last = 0
            // Asked now while open; while shut, just before the closing, where the customer then was.
            val asked = if (hours.on) t else hours.since - CLOSING_EPSILON
            for (c in 2 * k..2 * k + 1) {
                if (chair(asked, seed, c, door, doorW, terrace) != NOBODY) return false
                if (freeSince > start) { start = freeSince; last = vacatedBy }
                if (freeUntil < end) end = freeUntil
            }
            val walk = walkSeconds(spot, door)
            // The bar opened after the table went free: its customer walks in at the opening.
            if (hours.startOf(0) > start) start = hours.startOf(0)
            // Whoever was on the way to the door for the table's next customer when the terrace went out of use turns back from
            // where they were: as if they had begun to walk in that much before. And one who came to the glass while nobody was
            // to come out stays, if only to turn halfway, when the terrace is in use again.
            var changed = false
            for (i in STRETCHES - 1 downTo 0) {
                val from = terrace.startOf(i)
                val to = terrace.endOf(i)
                if (from > start && from <= asked) changed = true
                if (to <= start || to > asked || to <= from) continue
                val out = minOf(nextStart(seed, 2 * k, to, from), nextStart(seed, 2 * k + 1, to, from))
                start = to - if (changed || out - start >= 2 * walk) minOf(to - start, out - to, walk) else 0.0
                changed = true
            }
            // Too short a while to come to the glass and go back: nobody does.
            if (!changed && end - start < 2 * walk) return false
            look = 1000 + k * 97 + Math.floorMod(last, 50)
            if (!hours.on) {
                // Shut, or in the minute before the closing: the one at the window walks to the door from where they were.
                val shut = hours.since
                if (shut < start || shut == Double.NEGATIVE_INFINITY) return false
                val from = place(shut, start, end, spot, door, walk)
                val back = kotlin.math.abs(from - door) / PACE + (if (standing) TURN_SECONDS else 0.0)
                if (t >= shut + back) return false
                windowX = from + (door - from) * ((t - shut) / back).toFloat()
                windowFacing = if (door >= from) 1 else -1
                standing = false
                return true
            }
            windowX = place(t, start, end, spot, door, walk)
            return true
        }

        /** The window customer's x at [t] within the free while [start] .. [end]; sets [windowFacing] and [standing]. */
        private fun place(t: Double, start: Double, end: Double, spot: Float, door: Float, walk: Double): Float {
            val sinceIn = t - start
            val untilOut = end - t
            return when {
                sinceIn < walk && sinceIn <= untilOut -> {
                    windowFacing = if (spot >= door) 1 else -1
                    standing = false
                    door + (spot - door) * (sinceIn / walk).toFloat()
                }
                untilOut < walk -> {
                    windowFacing = if (spot >= door) -1 else 1
                    standing = false
                    door + (spot - door) * (untilOut / walk).toFloat()
                }
                else -> {
                    windowFacing = 1
                    standing = true
                    spot
                }
            }
        }
    }


    // ------------------------------------------------------------------ the bar's first floor

    /**
     * The bar's people stand at its upper windows only ([upperFloors]): those of a piece standing above the ground, and in the
     * ground piece those above its door's top -- the bar is one piece, its first floor's two windows above the shop's.
     */
    fun isUpper(piece: BuildingPiece, baseY: Float, window: BuildingWindow): Boolean {
        if (baseY != 0f) return true
        val door = piece.door ?: return false
        return window.y < door.y
    }

    /**
     * [deal] with only its upper windows ([isUpper]), numbered from 0, into [out], for the bar's roster and its layout: its
     * people, as many as it has but no more than those windows, stand there and change window there (decision
     * 136, at most two people).
     */
    fun upperFloors(deal: NeighbourhoodComposer.Deal, out: NeighbourhoodComposer.Deal) {
        out.size = 0
        var windows = 0
        var people = 0
        for (i in 0 until deal.size) {
            val placed = deal[i]
            val upper = upperPiece(placed.piece, placed.baseY)
            if (upper.windows.isEmpty()) continue
            out.add(upper, placed.baseY, windows, 0)
            windows += upper.windows.size
            people += upper.people
        }
        out.windowCount = windows
        out.peopleWindows = people
        out.paneCount = 0
    }

    /** How many upper windows ([isUpper]) the pieces of [deal] before [index] have: where piece [index]'s are numbered from. */
    fun upperWindowsBefore(deal: NeighbourhoodComposer.Deal, index: Int): Int {
        var n = 0
        for (i in 0 until index) {
            val placed = deal[i]
            val windows = placed.piece.windows
            for (k in windows.indices) if (isUpper(placed.piece, placed.baseY, windows[k])) n++
        }
        return n
    }

    /** Each piece's upper windows, worked out once: read and filled by every renderer's thread, so a map safe on two. */
    private val upperPieces = java.util.concurrent.ConcurrentHashMap<BuildingPiece, BuildingPiece>()

    /** [piece] with only its upper windows and people for as many (no parts: read by the roster, never drawn). */
    private fun upperPiece(piece: BuildingPiece, baseY: Float): BuildingPiece {
        if (baseY != 0f) return piece
        return upperPieces.getOrPut(piece) {
            val windows = piece.windows.filter { isUpper(piece, 0f, it) }
            BuildingPiece(
                piece.height, emptyList(), windows, emptyList(), 0f, 0f, 0f, 0f,
                people = minOf(piece.people, windows.size),
            )
        }
    }

    /** A paper's colour by the hour: as lit by day, darker by night (no light of its own). */
    fun shade(color: Int, dayBlend: Float): Int {
        val f = 0.45f + 0.55f * dayBlend.coerceIn(0f, 1f)
        val r = ((color ushr 16 and 0xFF) * f).toInt()
        val g = ((color ushr 8 and 0xFF) * f).toInt()
        val b = ((color and 0xFF) * f).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
