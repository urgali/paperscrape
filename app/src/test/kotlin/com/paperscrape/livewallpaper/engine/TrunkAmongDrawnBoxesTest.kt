package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A tree's and a palm's trunk is one of the boxes it is measured by ([SceneObjectCatalog.drawnOccluderBoxes]). The endless
 * street moves a tree off a place's fronts by those boxes alone (`EndlessStreets.clearFronts`): this is what keeps its trunk
 * ([SceneObjectCatalog.verticalMemberBox], decision 102's second rule) off them too.
 */
class TrunkAmongDrawnBoxesTest {
    @Test
    fun `every trunk is inside one of the boxes its tree is measured by`() {
        var cases = 0
        val outside = ArrayList<String>()
        for (type in listOf(SceneObjectType.TREE, SceneObjectType.PALM_TREE)) for (d in 0..20) for (x in 1..99) for (s in 0..4) {
            val o = StaticSceneObject(type = type, depthFraction = d / 20f, tileFractionX = x / 100f, scale = 0.82f + s * 0.09f)
            val trunk = SceneObjectCatalog.verticalMemberBox(o) ?: continue
            cases++
            val inside = SceneObjectCatalog.drawnOccluderBoxes(o).any { b ->
                b[0] <= trunk[0] && b[1] <= trunk[1] && b[2] >= trunk[2] && b[3] >= trunk[3]
            }
            if (!inside) outside += "$type d=$d x=$x s=$s"
        }
        assertTrue("trees measured: $cases", cases > 20_000)
        assertEquals("trunks outside every box their tree is measured by", emptyList<String>(), outside.take(10))
    }
}
