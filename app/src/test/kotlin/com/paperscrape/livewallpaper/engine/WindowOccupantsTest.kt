package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Who appears at a window, and how varied they are.
 *
 * Faces at the windows that all look the same are the defect these tests measure rather than
 * assert away: variety is checked by sweeping buildings and windows and counting what comes out,
 * and the independence claims are checked as *distributions*, because a generator can technically
 * produce every value while still being heavily biased.
 */
class WindowOccupantsTest {

    private fun seeds(n: Int) = (0 until n).map { "theme-$it".hashCode() }

    /**
     * A pane count for the rate sweep.
     *
     * Occupancy is a count dealt across a building's own windows, so how many a building has is an
     * input rather than an irrelevance: eight is a plain, kind-neutral pool that keeps the sweep
     * measuring the rate itself.
     */
    private companion object {
        const val WINDOWS = 8
    }

    /**
     * Everyone the sweep finds at a window of a building of this [kind].
     *
     * **The kind goes to `occupantAt` as well as to `isOccupied`.** A school shows children, so the
     * kind decides identity as well as presence, and a sampler that dropped the argument would make
     * every claim below a claim about a house.
     */
    private fun occupants(kind: WindowBuildingKind, windowsPerBuilding: Int, buildings: Int = 60) =
        buildList {
            for (seed in seeds(40)) {
                for (b in 0 until buildings) {
                    val buildingSeed = b * 100_003
                    for (w in 0 until windowsPerBuilding) {
                        if (WindowOccupants.isOccupied(seed, buildingSeed, w, windowsPerBuilding, kind)) {
                            add(WindowOccupants.occupantAt(seed, buildingSeed, w, kind))
                        }
                    }
                }
            }
        }

    // ------------------------------------------------------------- presence

    /** Every supported building kind must actually produce occupants. */
    @Test
    fun `houses, commercial buildings, skyscrapers and schools all get occupants`() {
        assertTrue(occupants(WindowBuildingKind.HOUSE, 4).isNotEmpty())
        assertTrue(occupants(WindowBuildingKind.COMMERCIAL, 3).isNotEmpty())
        assertTrue(occupants(WindowBuildingKind.SKYSCRAPER, 16).isNotEmpty())
        assertTrue(occupants(WindowBuildingKind.SCHOOL, 4).isNotEmpty())
    }

    /**
     * The rates have to be honoured, not merely declared.
     *
     * The defect guarded here is a gate that ignores its rate -- as a `seed % 3` does once the pool
     * changes underneath it.
     */
    @Test
    fun `the occupancy rate is the one each building kind declares`() {
        for (kind in WindowBuildingKind.entries) {
            var occupied = 0
            var total = 0
            for (seed in seeds(60)) {
                for (b in 0 until 200) {
                    for (w in 0 until WINDOWS) {
                        total++
                        if (WindowOccupants.isOccupied(seed, b * 100_003, w, WINDOWS, kind)) occupied++
                    }
                }
            }
            assertEquals(
                "$kind occupancy",
                WindowOccupants.rateFor(kind),
                occupied.toFloat() / total,
                0.03f,
            )
        }
    }

    /**
     * A tower's people stand at its entrance storey, at the rate of street-level glass (decision 51,
     * two windows by the door).
     *
     * A face in every pane up a tower reads as a doll's house. The drawing keeps that off: every bust
     * window of every body is in the hall, the six of it, and the grid above holds none; so the rate
     * is a shop's. Both halves are asserted, because the rate alone would let a later body put busts
     * up the grid at a shop's rate.
     */
    @Test
    fun `a tower's people stand in its hall, at the shops' rate`() {
        assertEquals(
            WindowOccupants.rateFor(WindowBuildingKind.COMMERCIAL),
            WindowOccupants.rateFor(WindowBuildingKind.SKYSCRAPER),
            0f,
        )
        val tower = NeighbourhoodTable.FAMILIES.getValue(SceneSpace.SceneVariant.TOWER)
        val bodies = tower.slots[0].heights.ifEmpty { tower.slots[0].options }
        assertEquals("three bodies", 3, bodies.size)
        for (body in bodies) {
            assertEquals("the hall's six windows", 6, body.windows.size)
            for (window in body.windows) {
                assertTrue("a bust window at y=${window.y} is above the 44-unit hall", window.y >= -44f)
            }
        }
        for (crown in tower.slots[1].options) assertTrue("a crown holds no bust", crown.windows.isEmpty())
    }

    // -------------------------------------------------------------- variety

    /**
     * The faces must not all be the same person.
     *
     * **The school and the stations are excluded, and they are the only exclusions.** They are the
     * kinds whose whole purpose is to *not* show all four -- a school shows children, a station adults
     * -- and the two halves each does show are asserted directly below, balanced against each
     * other. An exclusion with nothing in its place would be the shape of a rule quietly dropped.
     */
    @Test
    fun `all four kinds of person appear at windows of every building kind`() {
        for (kind in WindowBuildingKind.entries - WindowBuildingKind.SCHOOL - WindowBuildingKind.STATION) {
            val windows = if (kind == WindowBuildingKind.SKYSCRAPER) 16 else 4
            val seen = occupants(kind, windows).map { it.age to it.sex }.toSet()
            assertEquals("$kind produced only $seen", 4, seen.size)
        }
    }

    /**
     * **The fire station and the police station show adults only** (decision 62): the man and the woman, in roughly
     * equal numbers, at the shops' rate -- the school's rule turned the other way, the same one field changed.
     */
    @Test
    fun `a station shows both adults and never a child`() {
        val all = occupants(WindowBuildingKind.STATION, 4, buildings = 200)
        assertTrue("too few samples: ${all.size}", all.size > 200)
        val counts = all.groupingBy { it.kindIndex }.eachCount()
        assertEquals("a station must show the man and the woman and nobody else", setOf(0, 1), counts.keys)
        for ((kindIndex, n) in counts) assertEquals("kind $kindIndex share", 0.5f, n.toFloat() / all.size, 0.07f)
        assertEquals(WindowOccupants.COMMERCIAL_RATE, WindowOccupants.rateFor(WindowBuildingKind.STATION), 0f)
        // The draw path's reading agrees with the object's, window by window.
        for (building in 0 until 50) for (window in 0 until 6) {
            val o = WindowOccupants.occupantAt(7, building * 977, window, WindowBuildingKind.STATION)
            assertEquals(o.kindIndex, WindowOccupants.occupantKindIndexAt(7, building * 977, window, WindowBuildingKind.STATION))
            // Sex and skin are the address's whatever the kind: the same face, one age older.
            val house = WindowOccupants.occupantAt(7, building * 977, window, WindowBuildingKind.HOUSE)
            assertEquals(house.sex, o.sex)
            assertEquals(house.skinIndex, o.skinIndex)
        }
    }

    /** A school shows a boy and a girl, and shows them in roughly equal numbers. */
    @Test
    fun `a school shows both kinds of child and neither dominates`() {
        val all = occupants(WindowBuildingKind.SCHOOL, 4, buildings = 200)
        assertTrue("too few samples: ${all.size}", all.size > 400)
        val counts = all.groupingBy { it.kindIndex }.eachCount()
        assertEquals("a school must show the boy and the girl and nobody else", setOf(2, 3), counts.keys)
        for ((kindIndex, n) in counts) {
            assertEquals("kind $kindIndex share", 0.5f, n.toFloat() / all.size, 0.06f)
        }
    }

    /**
     * No kind of person may dominate: each of the four should be near a quarter of the total.
     *
     * Sampled over houses, which the school's age gate does not touch -- see `a school shows both
     * kinds of child and neither dominates` for the school's own half of this.
     */
    @Test
    fun `the four kinds of person appear in roughly equal numbers`() {
        val all = occupants(WindowBuildingKind.HOUSE, 4, buildings = 200)
        assertTrue("too few samples: ${all.size}", all.size > 400)
        val counts = all.groupingBy { it.kindIndex }.eachCount()
        assertEquals(4, counts.size)
        for ((kindIndex, n) in counts) {
            assertEquals("kind $kindIndex share", 0.25f, n.toFloat() / all.size, 0.06f)
        }
    }

    /** One building must be able to hold different people at different windows. */
    @Test
    fun `one building can hold different people at different windows`() {
        var found = false
        for (seed in seeds(200)) {
            for (b in 0 until 40) {
                val buildingSeed = b * 100_003
                val here = (0 until 16)
                    .filter { WindowOccupants.isOccupied(seed, buildingSeed, it, 16, WindowBuildingKind.SKYSCRAPER) }
                    .map { WindowOccupants.occupantAt(seed, buildingSeed, it).kindIndex }
                if (here.distinct().size > 1) { found = true; break }
            }
            if (found) break
        }
        assertTrue("every window of every building held the same person", found)
    }

    /** Two buildings of the same kind at different places must not be copies of each other. */
    @Test
    fun `two buildings of the same kind are populated differently`() {
        var differing = 0
        for (seed in seeds(100)) {
            val a = (0 until 4).map { WindowOccupants.occupantAt(seed, 1 * 100_003, it) }
            val b = (0 until 4).map { WindowOccupants.occupantAt(seed, 2 * 100_003, it) }
            if (a != b) differing++
        }
        assertTrue("buildings were identical for every seed", differing > 90)
    }

    // --------------------------------------------------------- independence

    /**
     * Who is at a window depends on the building only through the school's age gate.
     *
     * **Not a tautology.** `assertEquals(occupantAt(seed, b, w), occupantAt(seed, b, w))` under the
     * heading "the occupant does not depend on the building kind" is true of any pure function of
     * two arguments and says nothing about the third, the kind.
     *
     * So it compares the three kinds that must agree **with each other and with the answer of the
     * address alone** (`occupantAt` without a kind), at the same address, and then says exactly what
     * the school changes: the age, and nothing else. A house, a shop, a bar and a tower are bitwise
     * the address's answer.
     */
    @Test
    fun `the occupant depends on the kind only through the school's age gate`() {
        for (seed in seeds(50)) {
            for (w in 0 until 8) {
                val b = 7 * 100_003
                val legacy = WindowOccupants.occupantAt(seed, b, w)
                for (kind in listOf(
                    WindowBuildingKind.HOUSE,
                    WindowBuildingKind.COMMERCIAL,
                    WindowBuildingKind.SKYSCRAPER,
                )) {
                    assertEquals(
                        "$kind must be the person the address alone gives, as it was before v5.6",
                        legacy, WindowOccupants.occupantAt(seed, b, w, kind),
                    )
                }
                val pupil = WindowOccupants.occupantAt(seed, b, w, WindowBuildingKind.SCHOOL)
                assertEquals("a school changes the age", PersonAge.CHILD, pupil.age)
                assertEquals("and not the sex", legacy.sex, pupil.sex)
                assertEquals("and not the skin", legacy.skinIndex, pupil.skinIndex)
            }
        }
    }

    /**
     * **A school never shows an adult**, over four hundred seeds and forty buildings.
     *
     * The rule, stated as the thing that can fail: swept rather than
     * spot-checked, because the age is a coin at every other kind of window and a single sample
     * would pass half the time on a broken gate.
     */
    @Test
    fun `a school never shows an adult`() {
        var sampled = 0
        for (seed in seeds(400)) {
            for (b in 0 until 40) {
                for (w in 0 until 8) {
                    val who = WindowOccupants.occupantAt(seed, b * 100_003, w, WindowBuildingKind.SCHOOL)
                    assertEquals(
                        "an adult is at a school window: seed $seed, building $b, window $w",
                        PersonAge.CHILD, who.age,
                    )
                    sampled++
                }
            }
        }
        assertEquals("the sweep must actually have run", 400 * 40 * 8, sampled)
    }

    /**
     * **The restaurant and the bar are untouched**, and this is what says so rather than a golden.
     *
     * A golden moves with which building stands at which depth, so "the shops did not change" cannot
     * be read off a frame. It is read off the two things that decide a commercial occupant: the rate,
     * and the person.
     */
    @Test
    fun `the restaurant and the bar are exactly what they were`() {
        assertEquals(
            "the commercial rate is the one the two shops have had since v4.1",
            0.40f, WindowOccupants.rateFor(WindowBuildingKind.COMMERCIAL), 0.0001f,
        )
        for (seed in seeds(200)) {
            for (b in 0 until 20) {
                for (w in 0 until 6) {
                    val buildingSeed = b * 100_003
                    assertEquals(
                        "a commercial occupant moved",
                        WindowOccupants.occupantAt(seed, buildingSeed, w),
                        WindowOccupants.occupantAt(seed, buildingSeed, w, WindowBuildingKind.COMMERCIAL),
                    )
                    assertEquals(
                        "a commercial window changed hands",
                        WindowOccupants.isOccupied(seed, buildingSeed, w, 6, WindowBuildingKind.COMMERCIAL),
                        WindowOccupants.isOccupied(seed, buildingSeed, w, 6, WindowBuildingKind.COMMERCIAL, 1f),
                    )
                }
            }
        }
    }

    /**
     * The school's rate, and the count it deals over four panes.
     *
     * 0.60 rather than the commercial 0.40, and the reason is arithmetic: `windowCount * rate` over
     * **four** panes is 1.6 at the commercial rate, which measured across the shipped themes deals one
     * child in 13 of 24 samples and never more than two. At 0.60 it is 2.4, which deals two or three --
     * measured on all twelve shipped themes at the school's own position: two on six of them and three
     * on the other six, and never fewer.
     */
    @Test
    fun `a school of four windows shows two or three children`() {
        assertEquals("the school's rate", 0.60f, WindowOccupants.rateFor(WindowBuildingKind.SCHOOL), 0.0001f)
        val counts = mutableSetOf<Int>()
        for (seed in seeds(200)) {
            for (b in 0 until 40) {
                counts += WindowOccupants.occupantCount(seed, b * 100_003, 4, WindowBuildingKind.SCHOOL)
            }
        }
        assertEquals("four panes at 0.60 deal two or three occupants", setOf(2, 3), counts)
    }

    /** Window position must not bias who stands there: no "men on the ground floor" effect. */
    @Test
    fun `window index does not bias the occupant`() {
        val byWindow = mutableMapOf<Int, MutableList<WindowOccupant>>()
        for (seed in seeds(400)) {
            for (b in 0 until 20) {
                for (w in 0 until 4) {
                    byWindow.getOrPut(w) { mutableListOf() }
                        .add(WindowOccupants.occupantAt(seed, b * 100_003, w))
                }
            }
        }
        for ((w, list) in byWindow) {
            val adults = list.count { it.age == PersonAge.ADULT }.toFloat() / list.size
            val males = list.count { it.sex == PersonSex.MALE }.toFloat() / list.size
            assertEquals("window $w adult share", 0.5f, adults, 0.05f)
            assertEquals("window $w male share", 0.5f, males, 0.05f)
        }
    }

    /**
     * Presence and identity must be independent.
     *
     * Read from one number, who appears would be entangled with whether anyone appears.
     * Here the occupants of occupied windows must have the same kind distribution as the occupants
     * computed for *all* windows.
     */
    @Test
    fun `who appears is independent of whether anyone appears`() {
        val occupiedOnly = mutableListOf<Int>()
        val everyWindow = mutableListOf<Int>()
        for (seed in seeds(300)) {
            for (b in 0 until 20) {
                val bs = b * 100_003
                for (w in 0 until WINDOWS) {
                    everyWindow += WindowOccupants.occupantAt(seed, bs, w).kindIndex
                    if (WindowOccupants.isOccupied(seed, bs, w, WINDOWS, WindowBuildingKind.HOUSE)) {
                        occupiedOnly += WindowOccupants.occupantAt(seed, bs, w).kindIndex
                    }
                }
            }
        }
        for (kindIndex in 0 until 4) {
            val a = occupiedOnly.count { it == kindIndex }.toFloat() / occupiedOnly.size
            val b = everyWindow.count { it == kindIndex }.toFloat() / everyWindow.size
            assertEquals("kind $kindIndex distribution shifted by the presence gate", b, a, 0.05f)
        }
    }

    /** Skin stays in the range the shipped artwork can express. */
    @Test
    fun `skin index stays within the shipped palette`() {
        for (o in occupants(WindowBuildingKind.HOUSE, 4)) {
            assertTrue(o.skinIndex in 0 until PedestrianPopulation.SKIN_TONE_COUNT)
        }
    }

    // ----------------------------------------------------------- determinism

    @Test
    fun `the same seed puts the same people at the same windows`() {
        for (seed in seeds(50)) {
            for (w in 0 until WINDOWS) {
                assertEquals(
                    WindowOccupants.occupantAt(seed, 3 * 100_003, w),
                    WindowOccupants.occupantAt(seed, 3 * 100_003, w),
                )
                assertEquals(
                    WindowOccupants.isOccupied(seed, 3 * 100_003, w, WINDOWS, WindowBuildingKind.HOUSE),
                    WindowOccupants.isOccupied(seed, 3 * 100_003, w, WINDOWS, WindowBuildingKind.HOUSE),
                )
            }
        }
    }

    @Test
    fun `different themes populate the same building differently`() {
        val streets = seeds(200).map { seed ->
            (0 until 8).map { WindowOccupants.occupantAt(seed, 5 * 100_003, it) }
        }
        assertTrue("every theme gave the same building", streets.distinct().size > 100)
    }

    /**
     * Occupants must not depend on the clock, or a face would flicker between frames.
     *
     * A rule called, a sleep of 5 ms and the rule called again would pass a rule reading the clock by
     * the second or the minute. So the file itself names no clock -- see [ClockFreeSource] -- and the
     * same arguments give the same answer.
     */
    @Test
    fun `occupancy does not depend on the clock`() {
        assertEquals(emptyList<String>(), ClockFreeSource.clockReadsIn("engine/WindowOccupants.kt"))
        val before = (0 until 16).map {
            WindowOccupants.isOccupied(999, 100_003, it, 16, WindowBuildingKind.SKYSCRAPER)
        }
        val after = (0 until 16).map {
            WindowOccupants.isOccupied(999, 100_003, it, 16, WindowBuildingKind.SKYSCRAPER)
        }
        assertEquals(before, after)
    }

    // ---------------------------------------------------------------- business openness

    /** Openness 1 -- the default, and every house always -- is bitwise the answer without an openness. */
    @Test
    fun `full openness changes nothing about occupancy`() {
        for (seed in seeds(50)) {
            for (kind in WindowBuildingKind.entries) {
                for (window in 0 until 16) {
                    assertEquals(
                        WindowOccupants.isOccupied(seed, 100_003, window, 16, kind),
                        WindowOccupants.isOccupied(seed, 100_003, window, 16, kind, openness = 1f),
                    )
                }
            }
        }
    }

    @Test
    fun `zero openness empties every window`() {
        for (seed in seeds(50)) {
            for (window in 0 until 16) {
                assertFalse(
                    WindowOccupants.isOccupied(seed, 100_003, window, 16, WindowBuildingKind.SKYSCRAPER, openness = 0f),
                )
            }
        }
    }

    /**
     * Lowering the openness never seats anybody: the occupied set at any openness is a subset of the set at any
     * higher one -- the same nesting rule the car count keeps. A building is open (everybody) or shut
     * (nobody) by the minute ([BusinessHours]); the walk between, one at a time, is the doorway's (`WindowWalkTest`).
     */
    @Test
    fun `lowering the openness only ever removes occupants`() {
        for (seed in seeds(50)) {
            var previous: List<Boolean>? = null
            var openness = 1f
            while (openness >= 0f) {
                val now = (0 until 16).map {
                    WindowOccupants.isOccupied(seed, 100_003, it, 16, WindowBuildingKind.SKYSCRAPER, openness)
                }
                previous?.let { wider ->
                    for (i in now.indices) {
                        assertFalse(
                            "seed $seed openness $openness seated window $i that a more open hour had empty",
                            now[i] && !wider[i],
                        )
                    }
                }
                previous = now
                openness -= 0.05f
            }
        }
    }

    /**
     * The two integers the draw path reads are [WindowOccupants.occupantAt]'s own fields, for every
     * kind of building -- the renderer builds no [WindowOccupant] per lit window per frame, and must
     * seat the same person.
     */
    @Test
    fun `the occupant's kind and skin read as integers are the occupant's own`() {
        var checked = 0
        for (seed in seeds(80)) {
            for (b in 0 until 40) {
                val buildingSeed = b * 100_003 + 17
                for (w in 0 until 12) {
                    for (kind in WindowBuildingKind.values()) {
                        val occupant = WindowOccupants.occupantAt(seed, buildingSeed, w, kind)
                        assertEquals(occupant.kindIndex, WindowOccupants.occupantKindIndexAt(seed, buildingSeed, w, kind))
                        assertEquals(occupant.skinIndex, WindowOccupants.occupantSkinIndexAt(seed, buildingSeed, w))
                        checked++
                    }
                }
            }
        }
        assertTrue(checked > 100_000)
    }
}
