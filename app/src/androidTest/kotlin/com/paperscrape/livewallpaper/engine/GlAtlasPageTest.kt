package com.paperscrape.livewallpaper.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.GLES20
import android.util.Log
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The atlas's page on the device's own GPU ([GlTextureAtlas.TALL_HEIGHT]): tall where the device takes it, square where it
 * does not or where it refuses the memory, never none -- and a drawing packed in its lower half draws the same pixels.
 */
@RunWith(AndroidJUnit4::class)
class GlAtlasPageTest {

    private fun pageOf(atlas: GlTextureAtlas): Int {
        val bitmap = createBitmap(40, 30, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val uv = FloatArray(4)
        assertTrue("a page of ${atlas.pageHeight} rows took no drawing", atlas.add(bitmap, uv))
        assertEquals("the drawing's rows", 30f / atlas.pageHeight, uv[3] - uv[1], 1e-6f)
        assertEquals("a GL error left behind", GLES20.GL_NO_ERROR, GLES20.glGetError())
        val rows = atlas.pageHeight
        atlas.clear()
        return rows
    }

    @Test
    fun thePageIsTallWhereTheDeviceTakesIt() {
        val expected = if (GlGolden.takesTheTallPage()) GlTextureAtlas.TALL_HEIGHT else GlTextureAtlas.DEFAULT_SIZE
        GlGolden.countPrimitive { assertEquals(expected, pageOf(GlTextureAtlas())) }
    }

    /** An error an earlier call left unread is not a refusal of the page. */
    @Test
    fun anErrorLeftBehindIsNotARefusal() {
        assumeTrue(GlGolden.takesTheTallPage())
        GlGolden.countPrimitive {
            GLES20.glEnable(0)
            assertEquals("glEnable(0) leaves an error", GLES20.GL_INVALID_ENUM, GLES20.glGetError())
            GLES20.glEnable(0)
            assertEquals(GlTextureAtlas.TALL_HEIGHT, pageOf(GlTextureAtlas()))
        }
    }

    @Test
    fun aDeviceThatStopsAtTheSquareKeepsIt() {
        GlGolden.countPrimitive { assertEquals(GlTextureAtlas.DEFAULT_SIZE, pageOf(GlTextureAtlas(largestSide = { 2048 }))) }
    }

    /** A page the device says it can hold and then refuses: asked for beyond its real limit, GL answers with an error. */
    @Test
    fun aRefusedPageFallsBackToTheSquare() {
        val refused = GlGolden.maxTextureSize() * 2
        GlGolden.countPrimitive {
            val atlas = GlTextureAtlas(tallHeight = refused, largestSide = { refused })
            assertEquals(GlTextureAtlas.DEFAULT_SIZE, pageOf(atlas))
            // And again after the page was given back, as a trim does.
            assertEquals(GlTextureAtlas.DEFAULT_SIZE, pageOf(atlas))
        }
    }

    @Test
    fun aDrawingInTheLowerHalfDrawsTheSamePixels() {
        assumeTrue(GlGolden.takesTheTallPage())
        val scene = GoldenScene(name = "late", dayPhase = GoldenScene.day(), themeId = "easter")
        val drawn = GlGolden.freshAndLate(scene, filledRows = GlTextureAtlas.TALL_HEIGHT * 3 / 4)
        var different = 0
        var worst = 0
        for (y in 0 until drawn.fresh.height) for (x in 0 until drawn.fresh.width) {
            val a = drawn.fresh.getPixel(x, y)
            val b = drawn.late.getPixel(x, y)
            if (a == b) continue
            different++
            worst = maxOf(worst, abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)))
        }
        val line = "${drawn.freshEntries} entries in a page of its own, ${drawn.lateEntries} under the fillers from v ${drawn.leastV}, " +
            "${drawn.standalone} outside; $different pixels differ, by at most $worst"
        Log.i("ATLASUSE", line)
        assertEquals("the same drawings both times: $line", drawn.freshEntries, drawn.lateEntries)
        assertTrue("every drawing of the second frame is in the lower half: $line", drawn.leastV >= 0.5f && drawn.standalone == 0)
        assertTrue("a drawing from the page's lower half is not the same picture: $line", worst <= 2)
    }
}
