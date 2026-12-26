package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [SceneTransform.reset] starts a frame from nothing (`GlSceneTarget` resets its transform at each frame's start): saves
 * dropped past the stack's depth and never restored in one frame leave the next frame's restores their own.
 */
class SceneTransformResetTest {

    @Test
    fun `a reset forgets the saves an earlier frame dropped`() {
        val t = SceneTransform(maxDepth = 1)
        t.save()
        t.save() // dropped past the depth
        t.save() // dropped too
        t.reset()
        t.translate(100f, 0f)
        t.save()
        t.translate(10f, 0f)
        t.restore()
        assertEquals("the restore pops the save of its own frame", 100f, t.mapX(0f, 0f), 0f)
        assertEquals(0, t.saveDepth)
    }
}
