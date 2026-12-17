package com.paperscrape.livewallpaper.engine

/**
 * Who stands at a building's windows, and -- in a house -- which of its windows are lit at night, at
 * each moment of the scene's clock.
 *
 * ### What it promises
 *
 * `DESIGN_NOTES.md` §12, decisions 54, 55 and 59:
 *
 * - **A house lights half its windows at night** -- [litCount]: half its panes, a half rounded up,
 *   and every window somebody stands at among them, so a house whose people are more than half its
 *   windows lights all of theirs. The others stay dark glass (`SceneObjectRenderer.UNLIT_GLASS_NIGHT`).
 *   How many are lit does not change: **the light goes with the person** (decision 55).
 * - **The people come and go** (decision 55): every [TICK_MIN_SECONDS] to [TICK_MAX_SECONDS] -- a
 *   building's own interval, from its seed -- one thing changes in it, and in almost every change a person moves: to a lit
 *   window nobody stands at, or to a dark one taking the light along (the window left goes dark as the one reached lights);
 *   one step in three of a house moves a light instead (a lit pane nobody stands at goes dark as a dark one lights, over
 *   [FADE_SECONDS], a fade and not a flicker). In a house one person at a time may also walk away from the glass into the
 *   room, out of sight, its window left lit, and come back to a lit window later: so how many stand at a house's windows
 *   changes by one (decision 54). A house's people go first to a window nobody has stood at since the round began, a dark
 *   one lit as it is reached, then the round starts again: every storey has somebody at it now and then (decision 54,
 *   revision 2 of the floors). A tower's people move too. Never two changes at once in one building, and where there is a
 *   person the window is lit. **A person who leaves a window walks out of it, and walks into the next one** ([WindowWalk],
 *   decision 59) -- the same person, who keeps their look from window to window; nobody appears or disappears. A shop and
 *   the school (their glass all lights together) walk out one at a time at closing, and in at opening
 *   ([WindowWalk.Doorway]); a tower too.
 * - **A house, a fire station, a police station or a hospital with windows has somebody at them** ([neverEmpty]): dealt
 *   nobody, it has one person (decision 54); the gallery's cards count as dealt.
 *
 * ### How, and what it costs
 *
 * A building's whole future is worked out **once**, when the scene's objects are built ([plan]): its
 * first state -- the people placed by [WindowOccupants.rankOf] (the occupants' seed, channel and
 * address, ranked over all the windows the building has), the lights by a seeded order -- and then [STEPS]
 * states, each one change from the one before, chosen by the building's own seed. The scene's clock
 * picks which state shows ([stateAt]): a tick every [Plan.period] seconds from [Plan.phase], walking the
 * states forward and then back again, so that after [STEPS] changes the building retraces them one by
 * one -- two to four hours each way, 2.4 KB a building -- and the walk never ends and never jumps. So the picture is
 * a function of the scene's time and the seeds and of nothing else: the same moment is the same image
 * on every device, every run, every golden; a rebuilt list of objects picks up exactly where the old
 * one was; and a frame reads a few numbers from arrays and allocates nothing (`FrameAllocationTest`).
 *
 * A state is one `Long`: the lit panes in the low 32 bits (a house's only), the occupied windows in
 * the high 32. A house's window `k` is its pane `k` (`BuildingPiece.panes`). **Who** stands at each
 * occupied window is [Plan.seat]: person `p` is the one whose window ranked `p` in the first state --
 * [WindowOccupants.rankOf]'s order, in which the last leave first at closing -- and keeps the look dealt at that
 * first window ([Plan.origin]) wherever they go; [INSIDE] while in a house's room.
 */
internal object WindowRoster {

    /** The shortest and the longest time between two changes in one building, in seconds. */
    const val TICK_MIN_SECONDS = 30f
    const val TICK_MAX_SECONDS = 60f

    /** How many changes a building makes before it walks them back, one by one. */
    const val STEPS = 240

    /** [Plan.seat] of a person in a house's room, away from the glass and out of sight. */
    const val INSIDE = -1

    /** How long a window takes to go dark, or to light, in seconds of the scene's clock. */
    const val FADE_SECONDS = 2f

    /** The most windows or panes a building can have here: one bit each in half a `Long`. */
    const val MAX_PANES = 32

    // Channels of [CandidateNoise] of their own, beside the distant houses' 512-515.
    private const val CH_LIT_ORDER = 520
    private const val CH_TICK_PERIOD = 531
    private const val CH_TICK_PHASE = 532
    private const val CH_STEP_FROM = 533
    private const val CH_STEP_TO = 534
    private const val CH_STEP_KIND = 535
    private const val CH_CARRY = 536

    /** A building's roster: its counts, its clock and the [STEPS] + 1 states it walks through. */
    class Plan internal constructor(
        /** The windows a person may stand at; in a house, panes `0 until windows`. */
        val windows: Int,
        /** A house's panes of glass, every one a window its night lights or leaves dark; 0 for the others. */
        val panes: Int,
        /** How many people stand at the windows. */
        val people: Int,
        /** A house: how many of its panes are lit at night ([litCount]); 0 for the others. */
        val lit: Int,
        /** Seconds between two changes. */
        val period: Double,
        /** Where in its first interval the building's clock starts, in seconds. */
        val phase: Double,
        /** Each window's place in [WindowOccupants.rankOf]'s order: at closing the last leave first. */
        internal val ranks: IntArray,
        /** The states, [STEPS] + 1 of them; see [WindowRoster]. */
        internal val states: LongArray,
        /** The window person `p` stands at in state `s`: `seats[s * people + p]`; [INSIDE] in the room. */
        internal val seats: ByteArray,
        /** The window person `p` stood at in the first state, whose address deals their look. */
        internal val origins: IntArray,
    ) {
        /** The window person [person] stands at in state [stateIndex], or [INSIDE]. */
        fun seat(stateIndex: Int, person: Int): Int = seats[stateIndex * people + person].toInt()

        /** The window whose address deals [person]'s look: where they stood in the first state. */
        fun origin(person: Int): Int = origins[person]
    }

    /**
     * How many of a house's [panes] are lit at night: half, a half rounded up -- 2 of 4, 3 of 5 -- and
     * never fewer than its [people], every one of whom stands at a lit window.
     */
    fun litCount(panes: Int, people: Int): Int = maxOf((panes + 1) / 2, people).coerceAtMost(panes)

    /**
     * How many people stand at the windows of a building of [kind] with [windows] to stand at and [dealt] people dealt
     * (`WindowOccupants.occupantCount`): a house, a fire or police station or a hospital ([WindowBuildingKind.STATION])
     * dealt nobody has one. The street's rosters read it (`SceneObjectRenderer.giveRoster`); the gallery's cards count as
     * dealt.
     */
    fun neverEmpty(dealt: Int, windows: Int, kind: WindowBuildingKind): Int =
        if (dealt == 0 && windows > 0 && (kind == WindowBuildingKind.HOUSE || kind == WindowBuildingKind.STATION)) 1 else dealt

    /**
     * The roster of one building: [windows] a person may stand at, [panes] of glass (a house's; 0 for
     * any other building, whose glass lights all together), [people] at the windows, and whether it is
     * a [house] -- which alone lights some panes and not others, and has a room to walk into. [seed] and [buildingSeed]
     * are the occupants' own (the theme's and the building's, `WindowOccupants`).
     */
    fun plan(seed: Int, buildingSeed: Int, windows: Int, panes: Int, people: Int, house: Boolean): Plan {
        val w = windows.coerceIn(0, MAX_PANES)
        val p = if (house) panes.coerceIn(w, MAX_PANES) else 0
        val d = people.coerceIn(0, w)
        val lit = if (house) litCount(p, d) else 0
        val ranks = IntArray(w) { WindowOccupants.rankOf(seed, buildingSeed, it, w) }
        val states = LongArray(STEPS + 1)
        val seats = ByteArray((STEPS + 1) * d)
        val origins = IntArray(d)
        for (window in 0 until w) if (ranks[window] < d) origins[ranks[window]] = window
        states[0] = initialState(seed, buildingSeed, w, p, d, lit, ranks, house)
        for (person in 0 until d) seats[person] = origins[person].toByte()
        val all = maskOf(w)
        val room = house && d >= 1
        // The windows a house's people have stood at since the round began: they go first to one nobody has.
        var visited = peopleMask(states[0])
        for (step in 1..STEPS) {
            val prev = states[step - 1]
            val lights = litMask(prev)
            val occupied = peopleMask(prev)
            val address = buildingSeed * STEP_STRIDE + step
            val from = CandidateNoise.value(seed, address, CH_STEP_FROM)
            val to = CandidateNoise.value(seed, address, CH_STEP_TO)
            val kind = CandidateNoise.value(seed, address, CH_STEP_KIND)
            val rowPrev = (step - 1) * d
            val rowNow = step * d
            for (person in 0 until d) seats[rowNow + person] = seats[rowPrev + person]
            var inside = -1
            for (person in 0 until d) if (seats[rowPrev + person].toInt() == INSIDE) inside = person
            var nextLights = lights
            var nextPeople = occupied
            if (room && inside >= 0 && kind < 0.6f) {
                // Back from the room to a lit window nobody stands at (a house lights at least as many as its people).
                val free = all and occupied.inv() and lights
                if (free != 0) {
                    val coming = pick(free, to)
                    nextPeople = occupied or coming
                    seats[rowNow + inside] = Integer.numberOfTrailingZeros(coming).toByte()
                    visited = visited or coming
                }
            } else if (room && inside < 0 && kind < 0.3f && occupied != 0) {
                // Away from the glass into the room; the window stays lit (a room with its light on).
                val leaving = pick(occupied, from)
                nextPeople = occupied and leaving.inv()
                val at = Integer.numberOfTrailingZeros(leaving)
                for (person in 0 until d) if (seats[rowPrev + person].toInt() == at) seats[rowNow + person] = INSIDE.toByte()
            } else if (occupied != 0 && !(house && step % 3 == 0)) {
                // Window to window: to a free lit one, or to a dark one taking the light along (half the moves of a house, and
                // any of them with no lit window free); a house's people to a window nobody has stood at first.
                var free = if (house) all and occupied.inv() and lights else all and occupied.inv()
                var carry = false
                if (house) {
                    val dark = all and occupied.inv() and lights.inv()
                    if (dark != 0 && CandidateNoise.value(seed, address, CH_CARRY) < 0.5f) { free = dark; carry = true }
                    if (free == 0) { free = dark; carry = true }
                    val unseen = all and occupied.inv() and visited.inv()
                    if (unseen and lights != 0) { free = unseen and lights; carry = false } else if (unseen != 0) { free = unseen; carry = true }
                }
                if (free != 0) {
                    val leaving = pick(occupied, from)
                    val coming = pick(free, to)
                    nextPeople = occupied and leaving.inv() or coming
                    if (carry) nextLights = lights and leaving.inv() or coming
                    if (house) {
                        visited = visited or coming
                        if (visited and all == all) visited = nextPeople
                    }
                    val at = Integer.numberOfTrailingZeros(leaving)
                    val now = Integer.numberOfTrailingZeros(coming).toByte()
                    for (person in 0 until d) if (seats[rowPrev + person].toInt() == at) seats[rowNow + person] = now
                }
            }
            // A house where no person moved (one step in three, or nobody to move): a light changes.
            if (nextPeople == occupied && nextLights == lights && house && p > 0) {
                val off = lights and occupied.inv() and maskOf(p)
                val on = maskOf(p) and lights.inv()
                if (off != 0 && on != 0) nextLights = lights and pick(off, from).inv() or pick(on, to)
            }
            states[step] = pack(nextLights, nextPeople)
        }
        val period = TICK_MIN_SECONDS + (TICK_MAX_SECONDS - TICK_MIN_SECONDS) *
            CandidateNoise.value(seed, buildingSeed, CH_TICK_PERIOD).toDouble()
        val phase = period * CandidateNoise.value(seed, buildingSeed, CH_TICK_PHASE).toDouble()
        return Plan(w, p, d, lit, period, phase, ranks, states, seats, origins)
    }

    /**
     * The first state: the people at the windows whose rank is below their number, and, in a house,
     * their windows lit and as many more panes as it takes
     * to reach [lit], in an order the building's own seed deals.
     */
    private fun initialState(seed: Int, buildingSeed: Int, windows: Int, panes: Int, people: Int, lit: Int, ranks: IntArray, house: Boolean): Long {
        var occupied = 0
        for (w in 0 until windows) if (ranks[w] < people) occupied = occupied or (1 shl w)
        if (!house) return pack(0, occupied)
        var lights = occupied
        var count = Integer.bitCount(lights)
        while (count < lit) {
            var best = -1
            var lowest = Float.MAX_VALUE
            for (pane in 0 until panes) {
                if (lights and (1 shl pane) != 0) continue
                val key = CandidateNoise.value(seed, WindowOccupants.address(buildingSeed, pane), CH_LIT_ORDER)
                if (key < lowest) { lowest = key; best = pane }
            }
            if (best < 0) break
            lights = lights or (1 shl best)
            count++
        }
        return pack(lights, occupied)
    }

    /** The [u]-th share of [mask]'s set bits, as a mask of that one bit. */
    private fun pick(mask: Int, u: Float): Int {
        val n = Integer.bitCount(mask)
        var k = (u * n).toInt().coerceIn(0, n - 1)
        var m = mask
        while (true) {
            val low = m and -m
            if (k == 0) return low
            m = m and low.inv()
            k--
        }
    }

    private fun maskOf(count: Int): Int = if (count >= 32) -1 else (1 shl count) - 1

    private fun pack(lights: Int, people: Int): Long = (people.toLong() shl 32) or (lights.toLong() and 0xFFFFFFFFL)

    /** The lit panes of [state], one bit each. */
    fun litMask(state: Long): Int = state.toInt()

    /** The occupied windows of [state], one bit each. */
    fun peopleMask(state: Long): Int = (state ushr 32).toInt()

    /** How far apart two buildings' step addresses are. */
    private const val STEP_STRIDE = 977

    // ---------------------------------------------------------------- the clock

    /** Which tick of its clock [plan] is at [elapsed]: 0 until its first change, then one more each [Plan.period]. */
    fun tickAt(plan: Plan, elapsed: SceneTime): Long =
        kotlin.math.floor((elapsed.seconds + plan.phase) / plan.period).toLong().coerceAtLeast(0L)

    /** The scene time at which tick [tick] of [plan] happens: its change starts there. */
    fun tickTime(plan: Plan, tick: Long): Double = tick * plan.period - plan.phase

    /** The state shown at tick [tick]: forward through the [STEPS] states, then back, and again. */
    fun stateIndex(tick: Long): Int {
        val m = (tick % (2L * STEPS)).toInt()
        return if (m <= STEPS) m else 2 * STEPS - m
    }

    /** The state [plan] shows at [elapsed]. */
    fun stateAt(plan: Plan, elapsed: SceneTime): Long = plan.states[stateIndex(tickAt(plan, elapsed))]

    /** The state [plan] showed before its last change: the one its lights fade from, and its walker leaves. */
    fun previousStateAt(plan: Plan, elapsed: SceneTime): Long {
        val tick = tickAt(plan, elapsed)
        return plan.states[stateIndex(if (tick > 0L) tick - 1 else 0L)]
    }

    /**
     * The person whose window differs between state [before] and state [after] -- the one a change
     * moved -- or -1 when the change moved nobody. A change moves one person at most.
     */
    fun moverBetween(plan: Plan, before: Int, after: Int): Int {
        if (before == after) return -1
        for (person in 0 until plan.people) {
            if (plan.seat(before, person) != plan.seat(after, person)) return person
        }
        return -1
    }

    /**
     * How lit pane [pane] would be across a change from [previous] to [state] that has faded [fade]
     * of the way (0 just changed .. 1 done): lit in both 1, in neither 0, and between them the fade --
     * a window that goes dark as another lights, never a blink. When each pane's fade starts is
     * [WindowWalk.litAmount]'s business: a window somebody walks out of goes dark only once they are
     * out of it.
     */
    fun litAmount(state: Long, previous: Long, fade: Float, pane: Int): Float {
        val now = litMask(state) and (1 shl pane) != 0
        val before = litMask(previous) and (1 shl pane) != 0
        return when {
            now && before -> 1f
            now -> fade
            before -> 1f - fade
            else -> 0f
        }
    }

    /** [t] seconds into a fade of [FADE_SECONDS], 0 .. 1, eased: the curve every light here follows. */
    fun eased(t: Double): Float {
        val x = (t / FADE_SECONDS).toFloat().coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }
}
