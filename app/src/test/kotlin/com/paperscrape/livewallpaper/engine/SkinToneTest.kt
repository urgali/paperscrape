package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Skin tone: that it varies, and that it varies *independently*. That nobody can choose it is
 * `SkinToneAssetsTest`'s.
 *
 * The claims are made against distributions over many seeds rather than against a single lucky
 * one. A generator can technically reach every tone while still being heavily biased, and a
 * single-seed test would pass against a hard-coded table.
 *
 * ### The base, and what a figure wears
 *
 * `Pedestrian.skinIndex` is the **base** of a walker's tone, not the whole of it: the
 * renderer rotates it by the walker's crossing (`PeopleColours.toneIndex`), so the street re-deals
 * itself as it goes. The walker tests below hold the base -- a stratified deal
 * that reaches every tone without bias is exactly what makes a rotation of it worth having, because
 * a rotation is a bijection and cannot improve a deal that was already poor.
 *
 * That the base's deal reads no clock is `PedestrianPopulationTest`'s `the population does not
 * depend on anything but its arguments` (the file that deals it names no clock, [ClockFreeSource]);
 * that one seed gives one deal is `the same seed gives the same person the same skin` below. The tone
 * a figure wears *does* move with the clock, deliberately, and `PeopleColoursTest` is where that lives.
 */
class SkinToneTest {

    private val near = SceneSpace.PAVEMENT_NEAR_Y_FRACTION
    private val far = SceneSpace.PAVEMENT_FAR_Y_FRACTION

    private fun build(seed: Int, density: Float = 1f) =
        PedestrianPopulation.build(seed, density, near, far)

    private fun seeds(n: Int) = (0 until n).map { "theme-$it".hashCode() }

    // ---------------------------------------------------------------- count

    @Test
    fun `there is more than one skin tone`() {
        assertTrue(
            "SKIN_TONE_COUNT is ${PedestrianPopulation.SKIN_TONE_COUNT}",
            PedestrianPopulation.SKIN_TONE_COUNT > 1,
        )
        // At least three real skin variants per character.
        assertTrue(PedestrianPopulation.SKIN_TONE_COUNT >= 3)
    }

    // ------------------------------------------------------- determinism

    @Test
    fun `the same seed gives the same person the same skin`() {
        for (seed in seeds(60)) {
            val first = build(seed)
            val second = build(seed)
            assertEquals(first.map { it.skinIndex }, second.map { it.skinIndex })
            for ((a, b) in first.zip(second)) {
                assertEquals(a.groupIndex to a.memberIndex, b.groupIndex to b.memberIndex)
                assertEquals(a.skinIndex, b.skinIndex)
            }
        }
    }

    // ------------------------------------------------------ reachability

    @Test
    fun `every skin tone is reachable, and no tone dominates`() {
        val counts = IntArray(PedestrianPopulation.SKIN_TONE_COUNT)
        var total = 0
        for (seed in seeds(1500)) {
            for (p in build(seed)) { counts[p.skinIndex]++; total++ }
        }
        assertTrue("too few samples", total > 1000)
        for (tone in counts.indices) {
            assertTrue("tone $tone never appeared", counts[tone] > 0)
            assertEquals(
                "tone $tone share",
                1f / PedestrianPopulation.SKIN_TONE_COUNT,
                counts[tone].toFloat() / total,
                0.05f,
            )
        }
    }

    @Test
    fun `different seeds produce different skins for the same slot`() {
        val firstPersonTones = seeds(400).mapNotNull { build(it).firstOrNull()?.skinIndex }.toSet()
        assertTrue("the leading figure was always tone $firstPersonTones", firstPersonTones.size > 1)
    }

    // ----------------------------------------------- direction independence

    /** Reachability is weak on its own: the *distribution* must not shift with direction either. */
    @Test
    fun `direction does not bias the skin distribution`() {
        val right = IntArray(PedestrianPopulation.SKIN_TONE_COUNT)
        val left = IntArray(PedestrianPopulation.SKIN_TONE_COUNT)
        for (seed in seeds(3000)) {
            for (p in build(seed)) {
                if (p.direction > 0f) right[p.skinIndex]++ else left[p.skinIndex]++
            }
        }
        val rightTotal = right.sum().toFloat()
        val leftTotal = left.sum().toFloat()
        for (tone in right.indices) {
            assertEquals(
                "tone $tone share differs by direction",
                right[tone] / rightTotal,
                left[tone] / leftTotal,
                0.05f,
            )
        }
    }

    // --------------------------------------------- age and sex independence

    /** No `male -> tone A` rule may exist, even a statistical one. */
    @Test
    fun `age and sex do not bias the skin distribution`() {
        val counts = mutableMapOf<Pair<PersonAge, PersonSex>, IntArray>()
        for (seed in seeds(4000)) {
            for (p in build(seed)) {
                counts.getOrPut(p.age to p.sex) { IntArray(PedestrianPopulation.SKIN_TONE_COUNT) }[p.skinIndex]++
            }
        }
        assertEquals("not every kind of person appeared", 4, counts.size)
        for ((who, tones) in counts) {
            val total = tones.sum().toFloat()
            assertTrue("too few samples for $who", total > 200)
            for (tone in tones.indices) {
                assertEquals(
                    "$who leans towards tone $tone",
                    1f / PedestrianPopulation.SKIN_TONE_COUNT,
                    tones[tone] / total,
                    0.06f,
                )
            }
        }
    }

    /** The whole point, in one assertion: an adult and a child walking together, skinned differently. */
    @Test
    fun `an adult and a child in one group can have different skins`() {
        var found = false
        for (seed in seeds(600)) {
            val people = build(seed)
            for (g in 0 until PedestrianPopulation.GROUP_COUNT) {
                val members = people.filter { it.groupIndex == g }
                val adult = members.firstOrNull { it.age == PersonAge.ADULT } ?: continue
                val child = members.firstOrNull { it.age == PersonAge.CHILD } ?: continue
                if (adult.skinIndex != child.skinIndex) { found = true; break }
            }
            if (found) break
        }
        assertTrue("an adult and a child always shared a skin tone", found)
    }

    // ------------------------------------------------ group independence

    @Test
    fun `two members of one group can have different skins`() {
        var differing = 0
        var groups = 0
        for (seed in seeds(600)) {
            val people = build(seed)
            for (g in 0 until PedestrianPopulation.GROUP_COUNT) {
                val members = people.filter { it.groupIndex == g }
                if (members.size < 2) continue
                groups++
                if (members.map { it.skinIndex }.distinct().size > 1) differing++
            }
        }
        assertTrue("no multi-person groups were produced", groups > 100)
        assertTrue("every group was single-skinned", differing > 0)
        // Not a family rule in disguise: more than two in five of the multi-person groups differ.
        assertTrue("groups shared a skin suspiciously often", differing.toFloat() / groups > 0.4f)
    }

    @Test
    fun `group size does not bias the skin distribution`() {
        val bySize = mutableMapOf<Int, MutableSet<Int>>()
        for (seed in seeds(800)) {
            val people = build(seed)
            for (g in 0 until PedestrianPopulation.GROUP_COUNT) {
                val members = people.filter { it.groupIndex == g }
                if (members.isEmpty()) continue
                bySize.getOrPut(members.size) { mutableSetOf() } += members.map { it.skinIndex }
            }
        }
        val all = (0 until PedestrianPopulation.SKIN_TONE_COUNT).toSet()
        assertEquals(setOf(1, 2, 3), bySize.keys)
        for ((size, tones) in bySize) assertEquals("groups of $size", all, tones)
    }

    // ----------------------------------------------- window independence

    @Test
    fun `window occupants use every skin tone, in every building kind`() {
        val all = (0 until PedestrianPopulation.SKIN_TONE_COUNT).toSet()
        for (kind in WindowBuildingKind.entries) {
            val tones = mutableSetOf<Int>()
            for (seed in seeds(200)) {
                for (b in 0 until 40) {
                    val buildingSeed = b * 100_003
                    for (w in 0 until 8) {
                        if (WindowOccupants.isOccupied(seed, buildingSeed, w, 8, kind)) {
                            // The kind is passed: it reaches the occupant, and a sweep that
                            // dropped it would be asserting about a house once per kind.
                            tones += WindowOccupants.occupantAt(seed, buildingSeed, w, kind).skinIndex
                        }
                    }
                }
            }
            assertEquals("$kind window tones", all, tones)
        }
    }

    @Test
    fun `window skin does not depend on presence or window index`() {
        val byWindow = mutableMapOf<Int, IntArray>()
        val occupiedOnly = IntArray(PedestrianPopulation.SKIN_TONE_COUNT)
        val everyWindow = IntArray(PedestrianPopulation.SKIN_TONE_COUNT)
        for (seed in seeds(600)) {
            for (b in 0 until 20) {
                val bs = b * 100_003
                for (w in 0 until 8) {
                    val tone = WindowOccupants.occupantAt(seed, bs, w).skinIndex
                    byWindow.getOrPut(w) { IntArray(PedestrianPopulation.SKIN_TONE_COUNT) }[tone]++
                    everyWindow[tone]++
                    if (WindowOccupants.isOccupied(seed, bs, w, 8, WindowBuildingKind.HOUSE)) {
                        occupiedOnly[tone]++
                    }
                }
            }
        }
        val expected = 1f / PedestrianPopulation.SKIN_TONE_COUNT
        for ((w, tones) in byWindow) {
            val total = tones.sum().toFloat()
            for (tone in tones.indices) {
                assertEquals("window $w leans to tone $tone", expected, tones[tone] / total, 0.05f)
            }
        }
        val occupiedTotal = occupiedOnly.sum().toFloat()
        val everyTotal = everyWindow.sum().toFloat()
        for (tone in occupiedOnly.indices) {
            assertEquals(
                "the presence gate shifted tone $tone",
                everyWindow[tone] / everyTotal,
                occupiedOnly[tone] / occupiedTotal,
                0.05f,
            )
        }
    }
}
