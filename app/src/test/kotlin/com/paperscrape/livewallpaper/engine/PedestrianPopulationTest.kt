package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The generative contract for the street's walking people.
 *
 * Every test here is seeded, so the suite is reproducible; the variety claims are made by sweeping
 * *many* seeds and asserting on the distribution, which is the only honest way to test a generator
 * -- a single seed can be lucky, and a system that hard-codes one lucky answer would pass a
 * single-seed test while shipping a street whose people never vary.
 */
class PedestrianPopulationTest {

    private val near = SceneSpace.PAVEMENT_NEAR_Y_FRACTION
    private val far = SceneSpace.PAVEMENT_FAR_Y_FRACTION

    private fun build(seed: Int, density: Float = 1f) =
        PedestrianPopulation.build(seed, density, near, far)

    /** Seeds derived the way the renderer derives them, from theme ids. */
    private fun seeds(n: Int) = (0 until n).map { "theme-$it".hashCode() }

    // ---------------------------------------------------------------- depth

    /**
     * Depth must come from the baseline, so a nearer figure always sorts later: the far figure is
     * drawn before the near one, and the members of one group among themselves too, since the sort
     * sees a flat list and consults `groupIndex` only as a tie-break.
     */
    @Test
    fun `a nearer figure is always drawn after a farther one`() {
        for (seed in seeds(200)) {
            val people = build(seed)
            for (i in 1 until people.size) {
                assertTrue(
                    "seed $seed: depth went backwards at $i",
                    people[i - 1].depth <= people[i].depth,
                )
            }
        }
    }

    // ---------------------------------------------------------------- groups

    /**
     * A pairing locked to one sex, named and forbidden.
     *
     * Pairs of an adult and a child must not be same-sex-locked: an adult male with a girl, and an
     * adult female with a boy, both have to be reachable.
     */
    @Test
    fun `an adult is not paired only with a child of the same sex`() {
        var maleAdultWithGirl = false
        var femaleAdultWithBoy = false
        for (seed in seeds(600)) {
            val people = build(seed)
            for (g in 0 until PedestrianPopulation.GROUP_COUNT) {
                val members = people.filter { it.groupIndex == g }
                val adults = members.filter { it.age == PersonAge.ADULT }
                val children = members.filter { it.age == PersonAge.CHILD }
                if (adults.isEmpty() || children.isEmpty()) continue
                if (adults.any { it.sex == PersonSex.MALE } && children.any { it.sex == PersonSex.FEMALE }) {
                    maleAdultWithGirl = true
                }
                if (adults.any { it.sex == PersonSex.FEMALE } && children.any { it.sex == PersonSex.MALE }) {
                    femaleAdultWithBoy = true
                }
            }
        }
        assertTrue("never produced a man with a girl", maleAdultWithGirl)
        assertTrue("never produced a woman with a boy", femaleAdultWithBoy)
    }

    // ------------------------------------------------- direction independence

    /**
     * `direction != composition`, measured.
     *
     * Every one of the four age/sex combinations has to appear walking both ways: a generator that
     * tied the kind to the direction, so that one direction could only ever be man-or-boy, fails it
     * outright.
     */
    @Test
    fun `every kind of person walks in both directions`() {
        val rightward = mutableSetOf<Pair<PersonAge, PersonSex>>()
        val leftward = mutableSetOf<Pair<PersonAge, PersonSex>>()
        for (seed in seeds(300)) {
            for (p in build(seed)) {
                if (p.direction > 0f) rightward += p.age to p.sex else leftward += p.age to p.sex
            }
        }
        assertEquals("rightward: $rightward", 4, rightward.size)
        assertEquals("leftward: $leftward", 4, leftward.size)
    }

    /** Group *size* must not follow the direction either. */
    @Test
    fun `groups of every size walk in both directions`() {
        val rightward = mutableSetOf<Int>()
        val leftward = mutableSetOf<Int>()
        for (seed in seeds(400)) {
            val people = build(seed)
            for (g in 0 until PedestrianPopulation.GROUP_COUNT) {
                val members = people.filter { it.groupIndex == g }
                if (members.isEmpty()) continue
                if (members.first().direction > 0f) rightward += members.size else leftward += members.size
            }
        }
        assertEquals(setOf(1, 2, 3), rightward)
        assertEquals(setOf(1, 2, 3), leftward)
    }

    /**
     * Direction must not predict sex statistically, not merely fail to determine it.
     *
     * Over a large sweep the share of males walking right and walking left must be close; a
     * generator that leaked direction into sex would show a wide gap here even if both directions
     * technically contained both sexes.
     */
    @Test
    fun `direction does not bias the sex, age or row of the people walking that way`() {
        var rightMale = 0; var rightTotal = 0
        var leftMale = 0; var leftTotal = 0
        var rightAdult = 0; var leftAdult = 0
        var rightNear = 0; var leftNear = 0
        for (seed in seeds(3000)) {
            for (p in build(seed)) {
                val isMale = p.sex == PersonSex.MALE
                val isAdult = p.age == PersonAge.ADULT
                val isNear = p.rowYFraction > (near + far) / 2f
                if (p.direction > 0f) {
                    rightTotal++; if (isMale) rightMale++; if (isAdult) rightAdult++; if (isNear) rightNear++
                } else {
                    leftTotal++; if (isMale) leftMale++; if (isAdult) leftAdult++; if (isNear) leftNear++
                }
            }
        }
        assertTrue("too few samples", rightTotal > 500 && leftTotal > 500)
        fun share(a: Int, b: Int) = a.toFloat() / b
        assertEquals("male share differs by direction", share(rightMale, rightTotal), share(leftMale, leftTotal), 0.05f)
        assertEquals("adult share differs by direction", share(rightAdult, rightTotal), share(leftAdult, leftTotal), 0.05f)
        assertEquals("row differs by direction", share(rightNear, rightTotal), share(leftNear, leftTotal), 0.05f)
    }

    /** Both directions must actually occur, in roughly equal measure. */
    @Test
    fun `both directions occur about equally often`() {
        var right = 0
        var total = 0
        for (seed in seeds(3000)) {
            for (p in build(seed)) { total++; if (p.direction > 0f) right++ }
        }
        assertEquals(0.5f, right.toFloat() / total, 0.05f)
    }

    // ---------------------------------------------------------------- skin

    /** Skin must be addressed on its own channel, never derived from direction. */
    @Test
    fun `skin is chosen independently of direction and stays in range`() {
        val rightward = mutableSetOf<Int>()
        val leftward = mutableSetOf<Int>()
        for (seed in seeds(500)) {
            for (p in build(seed)) {
                assertTrue(
                    "skin ${p.skinIndex} out of range",
                    p.skinIndex in 0 until PedestrianPopulation.SKIN_TONE_COUNT,
                )
                if (p.direction > 0f) rightward += p.skinIndex else leftward += p.skinIndex
            }
        }
        // Whatever the shipped palette can express must be reachable from both directions.
        assertEquals(rightward, leftward)
    }

    // ------------------------------------------------------------ determinism

    @Test
    fun `the same seed gives the same street`() {
        for (seed in seeds(50)) {
            assertEquals(build(seed), build(seed))
        }
    }

    @Test
    fun `different seeds give different streets`() {
        val streets = seeds(200).map { build(it) }
        assertTrue("all seeds produced the same street", streets.distinct().size > 100)
    }

    /**
     * Nothing may read the clock. Proved by the file naming none ([ClockFreeSource]) rather than
     * by two calls 5 ms apart, which a rule reading the clock by the second passes; that the same
     * arguments give the same street is `the same seed gives the same street`.
     */
    @Test
    fun `the population does not depend on anything but its arguments`() {
        assertEquals(emptyList<String>(), ClockFreeSource.clockReadsIn("engine/PedestrianPopulation.kt"))
    }

    // ---------------------------------------------------------------- density

    /**
     * Density's real meaning, pinned.
     *
     * It is the fraction of the group pool that is present -- not opacity, not scale, not speed.
     * The regression this guards is the parameter being ignored: 20% and 100% must not produce the
     * same street.
     */
    @Test
    fun `density selects how many groups are present, and 20 percent differs from 100 percent`() {
        for (seed in seeds(50)) {
            val sparse = build(seed, 0.2f)
            val full = build(seed, 1f)
            assertTrue("20% produced nobody", sparse.isNotEmpty())
            assertTrue(
                "20% (${sparse.size}) was not fewer than 100% (${full.size})",
                sparse.size < full.size,
            )
            assertNotEquals(sparse, full)
        }
    }

    @Test
    fun `zero density empties the street and density only ever adds`() {
        for (seed in seeds(50)) {
            assertTrue(build(seed, 0f).isEmpty())
            var previous = 0
            var d = 0.05f
            while (d <= 1f) {
                val n = build(seed, d).size
                assertTrue("density $d removed people", n >= previous)
                previous = n
                d += 0.05f
            }
        }
    }

    /**
     * A surviving group keeps its identity as density changes.
     *
     * This is [CandidateThreshold]'s stability contract, which the people system shares with
     * every other category: lowering the slider removes particular groups and leaves the rest
     * exactly as they were, rather than reshuffling the street.
     */
    @Test
    fun `lowering density leaves the surviving groups untouched`() {
        for (seed in seeds(50)) {
            val full = build(seed, 1f).groupBy { it.groupIndex }
            val sparse = build(seed, 0.4f).groupBy { it.groupIndex }
            for ((g, members) in sparse) {
                assertEquals("group $g changed when density fell", full[g], members)
            }
        }
    }

    /** Pedestrians share no other category's threshold offset, `MOUNTAINS_BACK`'s among them. */
    @Test
    fun `the threshold offset does not collide with another category's`() {
        for (ordinal in 0 until EffectId.COUNT) {
            val other = CandidateThreshold.offsetFor(ordinal)
            assertTrue(
                "pedestrians collide with effect $ordinal",
                kotlin.math.abs(other - PedestrianPopulation.THRESHOLD_OFFSET) > 0.02f,
            )
        }
    }

    // ---------------------------------------------------------------- the crowd kept between frames

    /**
     * [PedestrianPopulation.presentMask] names exactly the groups [PedestrianPopulation.build]
     * puts on the street, at every density -- the renderer rebuilds the crowd only when the mask
     * changes, so a mask that disagreed would leave a group on the street or off it.
     */
    @Test
    fun `the mask of present groups is the groups the population holds, at every density`() {
        var densities = 0
        for (seed in seeds(60)) {
            var density = 0f
            while (density <= 1.0001f) {
                val groups = build(seed, density).map { it.groupIndex }.toSet()
                val mask = PedestrianPopulation.presentMask(density)
                val fromMask = (0 until PedestrianPopulation.GROUP_COUNT).filter { mask and (1 shl it) != 0 }.toSet()
                assertEquals("seed $seed density $density", groups, fromMask)
                density += 0.01f
                densities++
            }
        }
        assertTrue(densities > 5_000)
        assertEquals("an empty street has no groups", 0, PedestrianPopulation.presentMask(0f))
        assertEquals(0, PedestrianPopulation.presentMask(-0.5f))
    }

    /**
     * One mask, one population: two densities that put the same groups on the street give the
     * same people in the same order, every field equal. That is what makes keeping the crowd
     * between frames draw what building it every frame drew.
     */
    @Test
    fun `two densities with the same groups present give the same population`() {
        var pairs = 0
        for (seed in seeds(60)) {
            val byMask = HashMap<Int, List<Pedestrian>>()
            var density = 0.005f
            while (density <= 1.0001f) {
                val mask = PedestrianPopulation.presentMask(density)
                val people = build(seed, density)
                val first = byMask.getOrPut(mask) { people }
                if (first !== people) {
                    assertEquals("seed $seed density $density, mask $mask", first, people)
                    pairs++
                }
                density += 0.005f
            }
        }
        assertTrue(pairs > 5_000)
    }
}
