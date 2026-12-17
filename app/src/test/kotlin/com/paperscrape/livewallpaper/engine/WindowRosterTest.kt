package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **Half the windows of a house lit at night, and the lights and the people changing one at a time**, the people
 * coming and going (`DESIGN_NOTES.md` §12, decisions 54 and 55; [WindowRoster]). Asked of every
 * house of the twelve built-in streets and of the seven buildings among the houses of each, as the renderer
 * builds their rosters.
 */
class WindowRosterTest {

    private class Building(val theme: String, val spec: StaticSceneObject, val family: BuildingFamily, val deal: NeighbourhoodComposer.Deal, val plan: WindowRoster.Plan) {
        val layout = WindowWalk.layoutOf(deal, open = family.kind != WindowBuildingKind.HOUSE)
    }

    /**
     * Every house of the twelve streets with its roster, as `SceneObjectRenderer.giveRoster` makes one, and the
     * seven buildings among the houses of every street with theirs, as the renderer makes them
     * (`SceneObjectRenderer.storefronts`: each from its identity, dealt by `dealStorefront`); a place itself
     * has no roster.
     */
    private val buildings: List<Building> by lazy {
        val out = mutableListOf<Building>()
        for (theme in ThemeCatalog.ALL) {
            val seed = theme.id.hashCode()
            fun add(spec: StaticSceneObject, family: BuildingFamily, deal: NeighbourhoodComposer.Deal) {
                val buildingSeed = SceneObjectRenderer.buildingSeedOf(spec)
                val people = WindowRoster.neverEmpty(
                    WindowOccupants.occupantCount(seed, buildingSeed, deal.peopleWindows, family.kind), deal.peopleWindows, family.kind,
                )
                val plan = WindowRoster.plan(seed, buildingSeed, deal.windowCount, deal.paneCount, people, family.kind == WindowBuildingKind.HOUSE)
                out += Building(theme.id, spec, family, deal, plan)
            }
            val layout = SceneObjectCatalog.layoutFor(theme.id, theme.accentColor)
            for (spec in layout.staticObjects) {
                if (spec.type != SceneObjectType.HOUSE && spec.type != SceneObjectType.SKYSCRAPER) continue
                if (StorefrontStreet.isPlace(spec)) continue
                val family = NeighbourhoodTable.FAMILIES[SceneObjectRenderer.variantFor(spec)] ?: continue
                if (family.kind == WindowBuildingKind.SKYSCRAPER) continue
                val deal = NeighbourhoodComposer.Deal()
                NeighbourhoodComposer.deal(family, spec, deal)
                add(spec, family, deal)
            }
            val identities = StorefrontStreet.identities(layout, theme.id)!!
            for ((k, storefront) in Storefront.ALL.withIndex()) {
                val deal = NeighbourhoodComposer.Deal()
                SceneObjectRenderer.dealStorefront(storefront.family, storefront, identities[k], deal)
                add(identities[k], storefront.family, deal)
            }
        }
        out
    }

    private fun houses() = buildings.filter { it.family.kind == WindowBuildingKind.HOUSE }
    private fun shops() = buildings.filter { it.family.kind != WindowBuildingKind.HOUSE }

    @Test
    fun `the twelve streets give enough houses and shops to test, each within a state's 32 windows`() {
        assertTrue("houses: ${houses().size}", houses().size > 60)
        assertEquals("the seven buildings among the houses of every street", Storefront.ALL.size * ThemeCatalog.ALL.size, shops().size)
        assertEquals(
            "the shop, the two stations and the hospital among them",
            4 * ThemeCatalog.ALL.size,
            shops().count { it.family === NeighbourhoodTable.STOREFRONTS.getValue(Storefront.SHOP) || it.family.kind == WindowBuildingKind.STATION },
        )
        // Every building fits a state's two halves.
        for (b in buildings) assertTrue(b.deal.windowCount <= WindowRoster.MAX_PANES && b.deal.paneCount <= WindowRoster.MAX_PANES)
    }

    @Test
    fun `a house lights half its windows at night, every one somebody stands at among them`() {
        assertEquals(2, WindowRoster.litCount(4, 1))
        assertEquals(3, WindowRoster.litCount(5, 0)) // a half rounded up
        assertEquals(3, WindowRoster.litCount(4, 3)) // more people than half: all of theirs
        for (b in houses()) {
            val p = b.plan
            assertEquals("${b.theme}: panes", b.deal.paneCount, p.panes)
            assertEquals("${b.theme}: lit", maxOf((p.panes + 1) / 2, p.people), p.lit)
            for (state in p.states) {
                val lit = WindowRoster.litMask(state)
                val people = WindowRoster.peopleMask(state)
                assertEquals("${b.theme}: the same number lit in every state", p.lit, Integer.bitCount(lit))
                // The people come and go (decision 55): one person at most is in the room, away from the glass.
                assertTrue("${b.theme}: everybody at the windows, or all but one", Integer.bitCount(people) in (p.people - 1).coerceAtLeast(0)..p.people)
                assertEquals("${b.theme}: nobody at dark glass", people, people and lit)
                assertEquals("${b.theme}: people only at windows", 0, people ushr p.windows)
                assertEquals("${b.theme}: only its own panes lit", 0, if (p.panes >= 32) 0 else lit ushr p.panes)
            }
        }
    }

    /**
     * **The people come and go** (decision 55) and **the floors' revision 2** (decision 54): in a house one person at a
     * time walks into the room and comes back, and its people go first to the windows nobody has stood at, so every
     * window of a house with somebody in it has somebody at it within the walk -- every storey now and then. And nobody
     * is dealt to no window: a house, a station or a hospital dealt nobody has one person.
     */
    @Test
    fun `a house's people come and go, and every window has somebody at it now and then`() {
        var housesWithRoom = 0
        var lit = 0
        for (b in houses()) {
            val p = b.plan
            if (p.people == 0) continue
            var inside = false
            for (s in 0..WindowRoster.STEPS) {
                val away = (0 until p.people).count { p.seat(s, it) == WindowRoster.INSIDE }
                assertTrue("${b.theme}: one person in the room at most", away <= 1)
                if (away == 1) inside = true
                assertEquals("${b.theme}: the seats are the occupied windows",
                    WindowRoster.peopleMask(p.states[s]), (0 until p.people).map { p.seat(s, it) }.filter { it >= 0 }.fold(0) { m, w -> m or (1 shl w) })
            }
            if (inside) housesWithRoom++
            var seen = 0
            for (state in p.states) seen = seen or WindowRoster.peopleMask(state)
            assertEquals("${b.theme}: every window of the house reached in the walk", (1 shl p.windows) - 1, seen)
            lit++
        }
        assertTrue("houses whose people walk into the room: $housesWithRoom of $lit", housesWithRoom * 10 >= lit * 9)
        // The round: a person who changes window goes to one nobody has stood at since the round began, while there is one;
        // once every window has had somebody, the round starts again from where they stand.
        var tourMoves = 0
        for (b in houses()) {
            val p = b.plan
            if (p.people == 0) continue
            val all = (1 shl p.windows) - 1
            var visited = WindowRoster.peopleMask(p.states[0])
            for (s in 1..WindowRoster.STEPS) {
                val before = WindowRoster.peopleMask(p.states[s - 1])
                val after = WindowRoster.peopleMask(p.states[s])
                val came = after and before.inv()
                if (came == 0) continue
                val mover = WindowRoster.moverBetween(p, s - 1, s)
                val fromWindow = mover >= 0 && p.seat(s - 1, mover) >= 0
                if (fromWindow) {
                    val unseen = all and before.inv() and visited.inv()
                    if (unseen != 0) {
                        assertTrue("${b.theme} step $s: to a window nobody has stood at in the round", came and unseen != 0)
                        tourMoves++
                    }
                }
                visited = visited or came
                if (fromWindow && visited and all == all) visited = after
            }
        }
        assertTrue("moves to a window not yet reached in the round: $tourMoves", tourMoves > 500)
        assertEquals(1, WindowRoster.neverEmpty(0, 4, WindowBuildingKind.HOUSE))
        assertEquals(1, WindowRoster.neverEmpty(0, 4, WindowBuildingKind.STATION))
        assertEquals(0, WindowRoster.neverEmpty(0, 0, WindowBuildingKind.HOUSE))
        assertEquals(0, WindowRoster.neverEmpty(0, 4, WindowBuildingKind.COMMERCIAL))
        assertEquals(0, WindowRoster.neverEmpty(0, 4, WindowBuildingKind.SKYSCRAPER))
        assertEquals(3, WindowRoster.neverEmpty(3, 4, WindowBuildingKind.HOUSE))
        assertTrue("no house of the streets with windows and nobody", houses().none { it.plan.windows > 0 && it.plan.people == 0 })
        assertTrue("no station or hospital with windows and nobody",
            shops().filter { it.family.kind == WindowBuildingKind.STATION }.none { it.plan.windows > 0 && it.plan.people == 0 })
    }

    @Test
    fun `a shop's and the school's people keep their number, at their windows`() {
        for (b in shops()) {
            for (state in b.plan.states) {
                val people = WindowRoster.peopleMask(state)
                assertEquals("${b.theme}: the same number of people", b.plan.people, Integer.bitCount(people))
                assertEquals("${b.theme}: at its windows", 0, people ushr b.plan.windows)
                assertEquals("${b.theme}: no lit mask: all its glass lights together", 0, WindowRoster.litMask(state))
            }
        }
    }

    /** What changed between two states: lights turned off, on; people who left, came. */
    private fun changes(a: Long, b: Long): IntArray {
        val litA = WindowRoster.litMask(a); val litB = WindowRoster.litMask(b)
        val pA = WindowRoster.peopleMask(a); val pB = WindowRoster.peopleMask(b)
        return intArrayOf(
            Integer.bitCount(litA and litB.inv()), Integer.bitCount(litB and litA.inv()),
            Integer.bitCount(pA and pB.inv()), Integer.bitCount(pB and pA.inv()),
        )
    }

    @Test
    fun `one thing changes at a time, and never two at once`() {
        for (b in buildings) {
            val p = b.plan
            // Through the whole walk, forward and back: tick by tick the two states shown.
            for (tick in 1L..(4L * WindowRoster.STEPS)) {
                val before = p.states[WindowRoster.stateIndex(tick - 1)]
                val after = p.states[WindowRoster.stateIndex(tick)]
                val (off, on, left, came) = changes(before, after).toList()
                val lightOnly = off == 1 && on == 1 && left == 0 && came == 0
                val personOnly = off == 0 && on == 0 && left == 1 && came == 1
                // A person who takes the light with them: the window left goes dark as the one come to lights.
                val carried = off == 1 && on == 1 && left == 1 && came == 1 &&
                    WindowRoster.litMask(before) and WindowRoster.litMask(after).inv() == WindowRoster.peopleMask(before) and WindowRoster.peopleMask(after).inv()
                val nothing = off == 0 && on == 0 && left == 0 && came == 0
                // In a house: a person who walks into the room, or comes back from it, the lights as they were.
                val room = b.family.kind == WindowBuildingKind.HOUSE && off == 0 && on == 0 && left + came == 1
                assertTrue("${b.theme} at tick $tick: off $off on $on left $left came $came", lightOnly || personOnly || carried || nothing || room)
            }
        }
    }

    @Test
    fun `the lights and the people do change, at any window`() {
        var housesWithChangingLights = 0
        var buildingsWithMovingPeople = 0
        val reachedByPiece = HashMap<BuildingPiece, MutableSet<Int>>()
        for (b in buildings) {
            val p = b.plan
            val everLit = p.states.fold(0) { acc, s -> acc or WindowRoster.litMask(s) }
            val everOccupied = p.states.fold(0) { acc, s -> acc or WindowRoster.peopleMask(s) }
            if (b.family.kind == WindowBuildingKind.HOUSE && p.panes > p.lit && Integer.bitCount(everLit) > p.lit) housesWithChangingLights++
            if (p.people in 1 until p.windows && Integer.bitCount(everOccupied) > p.people) buildingsWithMovingPeople++
            for (index in 0 until b.deal.size) {
                val placed = b.deal[index]
                val set = reachedByPiece.getOrPut(placed.piece) { HashSet() }
                for (w in placed.piece.windows.indices) if (everOccupied and (1 shl (placed.firstWindow + w)) != 0) set += w
            }
        }
        val houseCandidates = houses().count { it.plan.panes > it.plan.lit }
        val movers = buildings.count { it.plan.people in 1 until it.plan.windows }
        assertTrue("lights change in $housesWithChangingLights of $houseCandidates houses", housesWithChangingLights >= houseCandidates * 9 / 10)
        assertTrue("people move in $buildingsWithMovingPeople of $movers buildings", buildingsWithMovingPeople >= movers * 9 / 10)
        // Every window of every piece that has windows has somebody at it in
        // some state of some building: the people may stand at any of them.
        for ((piece, reached) in reachedByPiece) {
            if (piece.windows.isEmpty()) continue
            assertEquals("a piece of ${piece.windows.size} windows: reached $reached", piece.windows.indices.toSet(), reached)
        }
    }

    @Test
    fun `the first state places the people where the rule of before does, over every window`() {
        for (b in buildings) {
            val theme = b.theme.hashCode()
            val seed = SceneObjectRenderer.buildingSeedOf(b.spec)
            val people = WindowRoster.peopleMask(b.plan.states[0])
            val dealt = WindowOccupants.occupantCount(theme, seed, b.deal.peopleWindows, b.family.kind)
            for (w in 0 until b.plan.windows) {
                // Dealt nobody, the one person ([WindowRoster.neverEmpty]) stands at the window ranked first.
                val before = if (dealt == 0) WindowOccupants.rankOf(theme, seed, w, b.plan.windows) == 0
                else WindowOccupants.isOccupied(theme, seed, w, b.deal.windowCount, b.family.kind, 1f, b.deal.peopleWindows)
                assertEquals("${b.theme} window $w", before, people and (1 shl w) != 0)
            }
        }
    }

    @Test
    fun `the clock walks forward, then back, and never jumps`() {
        assertEquals(0, WindowRoster.stateIndex(0))
        assertEquals(WindowRoster.STEPS, WindowRoster.stateIndex(WindowRoster.STEPS.toLong()))
        assertEquals(WindowRoster.STEPS - 1, WindowRoster.stateIndex(WindowRoster.STEPS + 1L))
        assertEquals(0, WindowRoster.stateIndex(2L * WindowRoster.STEPS))
        for (tick in 1L..10_000L) assertEquals(1, kotlin.math.abs(WindowRoster.stateIndex(tick) - WindowRoster.stateIndex(tick - 1)))
        // Days of scene time later it is still a state of the walk, read the same way.
        val p = houses().first().plan
        val late = SceneTime(86_400.0 * 30 + 17.5)
        assertEquals(p.states[WindowRoster.stateIndex(WindowRoster.tickAt(p, late))], WindowRoster.stateAt(p, late))
    }

    @Test
    fun `a change every half minute to a minute, and a light's fade of two seconds`() {
        for (b in buildings) {
            assertTrue(b.plan.period >= WindowRoster.TICK_MIN_SECONDS && b.plan.period <= WindowRoster.TICK_MAX_SECONDS)
            assertTrue(b.plan.phase >= 0.0 && b.plan.phase < b.plan.period)
            // The rhythm itself, not the constants (every 30 to 60 s somebody changes window, decision 55): nobody
            // stands at one window for minutes, and no building changes more often than every half minute.
            assertTrue("${b.theme}: a change every ${b.plan.period} s", b.plan.period in 30.0..60.0)
        }
        assertTrue(WindowRoster.FADE_SECONDS < WindowRoster.TICK_MIN_SECONDS)
        // Two buildings of a street do not change in step.
        val periods = houses().filter { it.theme == "autumn" }.map { it.plan.period }.toSet()
        assertTrue("autumn's houses keep clocks of their own: $periods", periods.size > 3)
        // A light fades, it does not blink: across a change it goes through the values in between. A
        // light alone, the first change of a house that swaps one -- one step in three (a light a walker takes along waits
        // for them to be out: `WindowWalkTest`).
        val b = houses().first { h ->
            (1..WindowRoster.STEPS).any { WindowRoster.litMask(h.plan.states[it - 1]) != WindowRoster.litMask(h.plan.states[it]) && WindowRoster.moverBetween(h.plan, it - 1, it) < 0 }
        }
        val p = b.plan
        val step = (1..WindowRoster.STEPS).first { WindowRoster.litMask(p.states[it - 1]) != WindowRoster.litMask(p.states[it]) && WindowRoster.moverBetween(p, it - 1, it) < 0 }
        val change = WindowRoster.tickTime(p, step.toLong())
        val off = WindowRoster.litMask(p.states[step - 1]) and WindowRoster.litMask(p.states[step]).inv()
        val pane = Integer.numberOfTrailingZeros(off)
        val amounts = (0..20).map { i -> WindowWalk.litAmount(p, b.layout, SceneTime(change + i * 0.1), pane) }
        assertEquals("lit just before the change", 1f, WindowWalk.litAmount(p, b.layout, SceneTime(change - 0.01), pane), 0f)
        for (i in 1 until amounts.size) assertTrue("fades out monotonically: $amounts", amounts[i] <= amounts[i - 1])
        assertTrue("through the values in between: $amounts", amounts.any { it > 0.2f && it < 0.8f })
        assertEquals("dark when done", 0f, amounts.last(), 0f)
    }

    /**
     * Who is in, before anybody has moved: open, every person, at the windows they stand at in the first state --
     * exactly the windows [WindowOccupants.isOccupied] fills; shut, nobody (the hours kept to the minute,
     * [BusinessHours]). How they walk out and in, one at a time in their windows' order, is
     * `WindowWalkTest`'s.
     */
    @Test
    fun `open, the people stand where the rule of before puts them, and shut nobody does`() {
        for (b in shops().filter { it.plan.people >= 2 }) {
            val p = b.plan
            val theme = b.theme.hashCode()
            val seed = SceneObjectRenderer.buildingSeedOf(b.spec)
            for (openness in floatArrayOf(1f, 0f)) {
                val n = if (openness >= 1f) p.people else 0
                var set = 0
                for (person in 0 until n) set = set or (1 shl p.seat(0, person))
                for (w in 0 until p.windows) {
                    assertEquals(
                        "${b.theme} window $w at openness $openness",
                        WindowOccupants.isOccupied(theme, seed, w, b.deal.windowCount, b.family.kind, openness, b.deal.peopleWindows),
                        set and (1 shl w) != 0,
                    )
                }
            }
            // Person p is the one whose window ranked p: the order they leave in.
            for (person in 0 until p.people) assertEquals(person, p.ranks[p.origin(person)])
        }
    }

    @Test
    fun `the same seeds give the same roster`() {
        val b = houses()[3]
        val again = WindowRoster.plan(b.theme.hashCode(), SceneObjectRenderer.buildingSeedOf(b.spec), b.deal.windowCount, b.deal.paneCount, b.plan.people, true)
        assertTrue(b.plan.states.contentEquals(again.states))
        assertEquals(b.plan.period, again.period, 0.0)
        assertEquals(b.plan.phase, again.phase, 0.0)
    }
}
