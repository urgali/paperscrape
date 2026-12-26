package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The places' fronts stay free on the endless street, across the seams too** (decisions 102 and 144: a front covered for
 * at most 40 % by what stands nearer). For each place of the middle stretch of three in a row, the share of its fronts
 * ([SceneObjectCatalog.frontRects]) covered by everything nearer in all three stretches -- the neighbours' moved by a
 * stretch, never folded back -- with each tree's crown as it is drawn ([SceneObjectCatalog.drawnOccluderBoxes]) and with the
 * other species the *Palms* switch can put in its place: 120 stretches of every built-in theme and of a random one, built
 * once a process ([EndlessTestStretches]).
 *
 * And a stretch whose twelve tries all fail is not silent: it is counted ([EndlessStreets.fallbacks]) and said
 * ([EndlessStreets.lastFallback]), on the thread that built it: a build on another thread leaves that reading alone.
 */
class EndlessFrontsTest {

    private val tilePx = EndlessStreets.TILE_REF

    private fun shifted(b: FloatArray, dx: Float) = floatArrayOf(b[0] + dx, b[1], b[2] + dx, b[3])

    /**
     * The share of front [f] that [boxes] cover where they stand. [SceneObjectCatalog.coveredShare] moves each box to its copy
     * nearest the front, as on the repeating street a plan is made for, and would fold the neighbours' objects back onto the
     * middle stretch: here each box is clipped as it is, and the union's area is swept slab by slab.
     */
    private fun coveredWhereTheyStand(f: FloatArray, boxes: List<FloatArray>): Float {
        val clipped = boxes.mapNotNull { b ->
            val l = maxOf(b[0], f[0]); val t = maxOf(b[1], f[1]); val r = minOf(b[2], f[2]); val bo = minOf(b[3], f[3])
            if (r > l && bo > t) floatArrayOf(l, t, r, bo) else null
        }
        val xs = clipped.flatMap { listOf(it[0], it[2]) }.distinct().sorted()
        var area = 0f
        for (k in 0 until xs.size - 1) {
            val spans = clipped.filter { it[0] <= xs[k] && it[2] >= xs[k + 1] }.map { it[1] to it[3] }.sortedBy { it.first }
            var covered = 0f; var top = -Float.MAX_VALUE; var bottom = -Float.MAX_VALUE
            for ((a, b) in spans) {
                if (a > bottom) { covered += bottom - top; top = a; bottom = b } else bottom = maxOf(bottom, b)
            }
            covered += bottom - top
            area += covered * (xs[k + 1] - xs[k])
        }
        return area / ((f[2] - f[0]) * (f[3] - f[1]))
    }

    private fun swapped(o: StaticSceneObject): StaticSceneObject = when (o.type) {
        SceneObjectType.TREE -> o.copy(type = SceneObjectType.PALM_TREE)
        SceneObjectType.PALM_TREE -> o.copy(type = SceneObjectType.TREE)
        else -> o
    }

    private val themes = EndlessTestStretches.themes

    private fun accentOf(id: String) = EndlessTestStretches.accentOf(id)

    /** Stretch [k] of theme [id]'s street, built once a process ([EndlessTestStretches]). */
    private fun stretch(id: String, k: Int) = EndlessTestStretches.stretch(id, k)

    @Test
    fun `no place's front is covered past 40 per cent, across the seams, with either species of tree`() {
        var fallbacks = 0
        var counted = 0
        for (id in themes) {
            for (run in 0 until RUNS) {
                val stretches = (0..2).map {
                    val built = stretch(id, run * 3 + it)
                    if (built.fallback) fallbacks++
                    counted += built.counted
                    built.objects
                }
                val middle = SceneObjectLayout(stretches[1], emptyList())
                for (shop in StorefrontStreet.places(middle)) {
                    for (palms in listOf(false, true)) {
                        val boxes = ArrayList<FloatArray>()
                        for ((j, objs) in stretches.withIndex()) for (o in objs) {
                            if (o === shop || o.depthFraction <= shop.depthFraction) continue
                            for (b in SceneObjectCatalog.drawnOccluderBoxes(if (palms) swapped(o) else o)) boxes += shifted(b, (j - 1) * tilePx)
                        }
                        val share = SceneObjectCatalog.frontRects(shop).maxOf { coveredWhereTheyStand(it, boxes) }
                        assertTrue("$id run $run: a front covered ${"%.0f".format(share * 100)} %, palms $palms", share <= 0.40f)
                    }
                }
            }
        }
        assertEquals("every stretch on its least covered try is counted", fallbacks, counted)
    }

    /**
     * Decision 102's second rule: no trunk across a place's front, the trees as they stand and the other species the *Palms*
     * switch can put there, the neighbours' trunks moved by a stretch -- measured on the plan's front ([SceneObjectCatalog.frontRect])
     * and the trunk's box ([SceneObjectCatalog.verticalMemberBox]), as the built-in streets' plan is held.
     */
    @Test
    fun `no trunk stands across a place's front, across the seams, with either species of tree`() {
        var checked = 0
        for (id in themes) {
            for (run in 0 until RUNS) {
                val stretches = (0..2).map { stretch(id, run * 3 + it).objects }
                for (shop in StorefrontStreet.places(SceneObjectLayout(stretches[1], emptyList()))) {
                    checked++
                    val f = SceneObjectCatalog.frontRect(shop)
                    for ((j, objs) in stretches.withIndex()) for (o in objs) {
                        if (o === shop || o.depthFraction <= shop.depthFraction) continue
                        for (palms in listOf(false, true)) {
                            val b = SceneObjectCatalog.verticalMemberBox(if (palms) swapped(o) else o)?.let { shifted(it, (j - 1) * tilePx) } ?: continue
                            assertTrue("$id run $run: a trunk across a front, palms $palms", !(b[2] > f[0] && b[0] < f[2] && b[3] > f[1] && b[1] < f[3]))
                        }
                    }
                }
            }
        }
        assertTrue("places checked: $checked", checked >= themes.size * RUNS * 4)
    }

    /**
     * **Every object of a stretch's street keeps 0.01 of the stretch from its ends**, after the places' frontages are kept apart
     * too: the margin the seams are measured with ([EndlessStreets] `seamMargin`) counts on it.
     */
    @Test
    fun `every object of a stretch keeps clear of its ends`() {
        var objects = 0
        for (id in themes) for (k in 0 until 200) {
            for (o in stretch(id, k).objects) {
                objects++
                assertTrue("$id stretch $k: a ${o.type} at ${o.tileFractionX}", o.tileFractionX in 0.01f..0.99f)
            }
        }
        assertTrue("objects measured: $objects", objects > 10_000)
    }

    @Test
    fun `the fallback is counted and said`() {
        // A limit no street can meet: every try fails, the least covered stands, and the count goes up by one.
        val before = EndlessStreets.fallbacks.get()
        val l = EndlessStreets.layoutWithin("sunset", accentOf("sunset"), 0x1234, limit = -1f)
        assertTrue(EndlessStreets.lastFallback)
        assertEquals(EndlessStreets.FRONT_TRIES, EndlessStreets.lastTries)
        assertEquals(before + 1, EndlessStreets.fallbacks.get())
        assertTrue(l.staticObjects.isNotEmpty())
    }

    @Test
    fun `each thread reads its own last stretch`() {
        // The stretches' thread and the drawing thread can build a stretch at once, and each logs its own: a build on another
        // thread leaves this thread's reading as it was.
        EndlessStreets.layoutWithin("sunset", accentOf("sunset"), 0x1234, limit = -1f)
        assertTrue(EndlessStreets.lastFallback)
        var otherFallback = true
        var otherTries = 0
        val other = Thread {
            // A share above 1 is never broken: the first try stands.
            EndlessStreets.layoutWithin("sunset", accentOf("sunset"), 0x1234, limit = 2f)
            otherFallback = EndlessStreets.lastFallback
            otherTries = EndlessStreets.lastTries
        }
        other.start()
        other.join()
        assertFalse("the other thread read a fallback it did not have", otherFallback)
        assertEquals(1, otherTries)
        assertTrue("a build on another thread changed this thread's reading", EndlessStreets.lastFallback)
        assertEquals(EndlessStreets.FRONT_TRIES, EndlessStreets.lastTries)
    }

    companion object {
        const val RUNS = 40
    }
}
