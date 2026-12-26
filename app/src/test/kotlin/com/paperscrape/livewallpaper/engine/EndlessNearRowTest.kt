package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The row below the road, planned with the street, keeps decision 105's things and levels and its places' fronts free**
 * (`DESIGN_NOTES.md` §12, decisions 102, 105, 141 and 147). Over the twelve built-in themes and a random one, 120 stretches each,
 * the row [EndlessNearRow.planTogether] makes against the one decision 105 makes ([SceneObjectCatalog.nearRowOf]):
 * - the same things, kind by kind, at the same depths (decision 119's levels), none left out;
 * - nothing nearer than a place below across its front, measured on each tree's crown as drawn and on the palm the *Palms*
 *   switch can put there ([SceneObjectCatalog.drawnNearExtent]): no overlap at all, so rule 102's 40 % holds whole; and each
 *   place's front inside its stretch by the widest reach, so no neighbour's thing crosses it at a seam;
 * - no house covering another for more than half of the narrower (decision 105), across the seam with the next stretch's
 *   houses too: each house is drawn wholly inside its stretch;
 * - the meadow at the factory amounts covered at most [MEADOW_POINTS] points more than with 105's copy (decision 147).
 * Measured at the row's plan size, as decision 105 plans.
 */
class EndlessNearRowTest {

    private val tilePx = EndlessNearRow.TILE_PX

    private fun extent(o: StaticSceneObject) = SceneObjectCatalog.drawnNearExtent(o) ?: floatArrayOf(0f, 0f)

    /** The share of the stretch the row's drawings cover, folded across the seam (a grid of 1 px of the plan). */
    private fun covered(xs: List<Pair<Float, FloatArray>>): Float {
        val hit = BooleanArray(tilePx.toInt())
        for ((x, e) in xs) {
            var p = (x * tilePx + e[0]).toInt()
            val end = (x * tilePx + e[1]).toInt()
            while (p < end) { hit[Math.floorMod(p, hit.size)] = true; p++ }
        }
        return hit.count { it }.toFloat() / hit.size
    }

    @Test
    fun `the near row planned with the street keeps decision 105's things, levels and free fronts`() {
        val ids = SceneObjectCatalog.BUILT_IN_STREETS.map { it.first } + "random:127"
        var seams = 0
        for (id in ids) {
            val accent = if (id.startsWith("random:")) 0xFF336699.toInt() else ThemeCatalog.byId(id).accentColor
            val custom = if (id.startsWith("random:")) defaultCustomizationFor(id, ThemeCatalog.byId("autumn").copy(id = id))
                else defaultCustomizationFor(id)
            var coverToday = 0.0
            var coverNew = 0.0
            var before: List<SceneObjectCatalog.NearRowEntry> = emptyList()
            for (k in 0 until STRETCHES) {
                val top = EndlessStreets.layoutFor(id, accent, SceneSalt.stretchSalt(SEED, SceneSalt.LAYER_STREET, k))
                val base = SceneObjectCatalog.nearRowOf(top)
                val plan = EndlessNearRow.planTogether(top, SceneSalt.stretchSalt(SEED, SceneSalt.LAYER_NEAR, k))
                assertEquals("$id stretch $k: things left out", 0, EndlessNearRow.lastDropped)
                assertEquals("$id stretch $k: kinds", base.objects.groupingBy { it.spec.type }.eachCount(), plan.objects.groupingBy { it.spec.type }.eachCount())
                assertEquals("$id stretch $k: places", base.shops.size, plan.shops.size)
                assertEquals(
                    "$id stretch $k: depths",
                    base.objects.map { it.spec.depthFraction }.sorted(), plan.objects.map { it.spec.depthFraction }.sorted(),
                )
                var reach = 0f
                for (e in plan.objects) { val x = extent(e.spec); reach = maxOf(reach, -x[0], x[1]) }
                for (s in plan.shops) { val x = extent(s); reach = maxOf(reach, -x[0], x[1]) }
                for (s in plan.shops) {
                    val f = extent(s)
                    val lo = s.tileFractionX * tilePx + f[0]
                    val hi = s.tileFractionX * tilePx + f[1]
                    assertTrue("$id stretch $k: a place's front near the stretch's end", lo >= reach - 0.5f && hi <= tilePx - reach + 0.5f)
                    for (e in plan.objects) {
                        if (e.spec.depthFraction <= s.depthFraction) continue
                        val x = extent(e.spec)
                        val over = EndlessNearRow.overlap(e.spec.tileFractionX * tilePx + x[0], e.spec.tileFractionX * tilePx + x[1], lo, hi)
                        assertTrue("$id stretch $k: a ${e.spec.type} across a place's front below the road", over <= 0f)
                    }
                }
                val houses = plan.objects.filter { it.spec.type == SceneObjectType.HOUSE }
                for (i in houses.indices) for (j in i + 1 until houses.size) {
                    val a = extent(houses[i].spec)
                    val b = extent(houses[j].spec)
                    val narrower = minOf(a[1] - a[0], b[1] - b[0])
                    val ov = EndlessNearRow.overlap(
                        houses[i].spec.tileFractionX * tilePx + a[0], houses[i].spec.tileFractionX * tilePx + a[1],
                        houses[j].spec.tileFractionX * tilePx + b[0], houses[j].spec.tileFractionX * tilePx + b[1],
                    )
                    assertTrue("$id stretch $k: two houses hide each other past half", ov <= narrower / 2f + 0.5f)
                }
                // The next stretch's houses are not known when a stretch is planned: each house stays inside its own, and the
                // houses either side of the seam, measured where they stand (stretch k's at 1 + x), never cover each other.
                for (h in houses) {
                    val e = extent(h.spec)
                    assertTrue("$id stretch $k: a house past its stretch's end", h.spec.tileFractionX * tilePx + e[0] >= -0.5f && h.spec.tileFractionX * tilePx + e[1] <= tilePx + 0.5f)
                }
                for (a in before) for (b in houses) {
                    val ea = extent(a.spec)
                    val eb = extent(b.spec)
                    val ax = a.spec.tileFractionX * tilePx
                    val bx = tilePx + b.spec.tileFractionX * tilePx
                    val ov = minOf(ax + ea[1], bx + eb[1]) - maxOf(ax + ea[0], bx + eb[0])
                    assertTrue("$id stretches ${k - 1} and $k: two houses hide each other past half across the seam", ov <= minOf(ea[1] - ea[0], eb[1] - eb[0]) / 2f + 0.5f)
                }
                if (before.isNotEmpty() && houses.isNotEmpty()) seams++
                before = houses
                val keep = { src: StaticSceneObject -> custom.keepCandidate(src, top.densityScheme) }
                coverToday += covered(
                    base.objects.filter { keep(it.source) }.map { it.spec.tileFractionX to extent(it.spec) } +
                        base.shops.indices.filter { keep(base.shopSources[it]) }.map { base.shops[it].tileFractionX to extent(base.shops[it]) },
                )
                coverNew += covered(
                    plan.objects.filter { keep(it.source) }.map { it.spec.tileFractionX to extent(it.spec) } +
                        plan.shops.indices.filter { keep(plan.shopSources[it]) }.map { plan.shops[it].tileFractionX to extent(plan.shops[it]) },
                )
            }
            val more = (coverNew - coverToday) / STRETCHES * 100
            assertTrue("$id: the meadow covered ${"%.1f".format(more)} points more than with 105's copy", more <= MEADOW_POINTS)
        }
        assertTrue("seams with houses either side measured: $seams", seams >= STRETCHES)
    }

    companion object {
        const val STRETCHES = 120
        const val SEED = 4242
        const val MEADOW_POINTS = 7.0
    }
}
