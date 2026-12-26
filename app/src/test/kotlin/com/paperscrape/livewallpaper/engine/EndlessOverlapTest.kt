package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The endless street hides no more of its buildings than the street a theme is born with** (decision 144): freed places
 * and houses stand where they fall, so this counts, over three stretches in a row a theme (the seams included), the houses
 * and places whose body is covered for more than half by a nearer building ([SceneObjectCatalog.occluderBoxes], at the plan's
 * reference screen), against the same count on the street a theme is born with, three copies of it in a row. The towers
 * stand behind and are left out. The stretches are [EndlessFrontsTest]'s, built once a process ([EndlessTestStretches]).
 */
class EndlessOverlapTest {

    private fun buildings(objs: List<StaticSceneObject>, themeId: String, origin: Float): List<Pair<StaticSceneObject, FloatArray>> {
        val c = if (themeId.startsWith("random:")) defaultCustomizationFor(themeId, ThemeCatalog.byId("autumn").copy(id = themeId)) else defaultCustomizationFor(themeId)
        return objs.filter {
            (it.type == SceneObjectType.HOUSE || SceneObjectCatalog.isShop(it)) && c.keepCandidate(it)
        }.mapNotNull { o ->
            val boxes = SceneObjectCatalog.occluderBoxes(o)
            if (boxes.isEmpty()) null else o to floatArrayOf(
                boxes.minOf { it[0] } + origin, boxes.minOf { it[1] }, boxes.maxOf { it[2] } + origin, boxes.maxOf { it[3] },
            )
        }
    }

    private fun covered(targets: List<Pair<StaticSceneObject, FloatArray>>, list: List<Pair<StaticSceneObject, FloatArray>>): Int {
        var n = 0
        for ((o, b) in targets) {
            val area = (b[2] - b[0]) * (b[3] - b[1])
            val hiddenBy = list.any { (p, q) ->
                p !== o && p.depthFraction > o.depthFraction &&
                    maxOf(0f, minOf(b[2], q[2]) - maxOf(b[0], q[0])) * maxOf(0f, minOf(b[3], q[3]) - maxOf(b[1], q[1])) > 0.5f * area
            }
            if (hiddenBy) n++
        }
        return n
    }

    /** Hidden over buildings counted in the middle stretch of [runs] runs of three, the stretches made by [maker]. */
    private fun count(id: String, runs: Int, maker: (Int) -> List<StaticSceneObject>): Pair<Int, Int> {
        val tilePx = EndlessStreets.TILE_REF
        var hidden = 0
        var all = 0
        for (start in 0 until runs) {
            val list = (0..2).flatMap { j -> buildings(maker(start * 3 + j), id, j * tilePx) }
            val middle = list.filter { it.second[0] >= tilePx * 0.9f && it.second[2] <= tilePx * 2.1f }
            hidden += covered(middle, list)
            all += middle.size
        }
        return hidden to all
    }

    @Test
    fun `no more buildings more than half hidden than on the street a theme is born with`() {
        var endlessHidden = 0
        var endlessAll = 0
        var bornHidden = 0
        var bornAll = 0
        for (id in EndlessTestStretches.themes) {
            val born = SceneObjectCatalog.layoutFor(id, EndlessTestStretches.accentOf(id)).staticObjects
            val (bh, ba) = count(id, 1) { born }
            val (eh, ea) = count(id, RUNS) { k -> EndlessTestStretches.stretch(id, k).objects }
            bornHidden += bh
            bornAll += ba
            endlessHidden += eh
            endlessAll += ea
        }
        val endlessShare = endlessHidden.toFloat() / endlessAll
        val bornShare = bornHidden.toFloat() / bornAll
        assertTrue(
            "endless: $endlessHidden of $endlessAll hidden; born: $bornHidden of $bornAll",
            endlessShare <= bornShare,
        )
    }

    companion object {
        const val RUNS = 40
    }
}
