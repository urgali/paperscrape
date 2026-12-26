package com.paperscrape.livewallpaper.engine

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Every sprite the built-in themes draw still fits in **one** atlas, with the people in layers.
 *
 * ### What this is guarding
 *
 * Everything the twelve-theme walk draws is packed into one page ([GlTextureAtlas.TALL_HEIGHT]), with no
 * standalone texture. That is what makes the people's
 * layers cost nothing -- [GlSceneTarget] ends a batch only when the texture changes, and with no
 * standalone texture left it never changes, so a person drawn in five layers is five sets of six
 * vertices in the batch that was already open (`GlDrawCallTest` counts that).
 *
 * The layers add their region masks to the set, and the obvious risk is that they
 * push something out of the atlas and quietly put the standalone textures back. They do not, and the
 * reason is that `GlTextureCache` crops the transparent
 * border away **after** the reduction, so a mask occupies the rectangle its ink occupies rather than
 * its whole canvas.
 *
 * ### Why a theme sweep and not one scene
 *
 * No frame draws the whole set, and the atlas accumulates across everything its engine
 * has drawn. Sweeping the built-in themes in one context is the closest a
 * test can get to what a wallpaper left running on the device does. The sweep has the distant
 * houses on, at 100 % on every mountain, and the
 * mountains on where a theme ships them off: their twelve drawings are in the atlas too.
 * It also draws what its frames never have: Santa's sleigh held in flight, by day and at night, and the
 * Halloween moon with its light at night -- the sleigh in two frames a pose apart, so the
 * reindeer's four poses are all in the atlas (one frame puts two of them there). And
 * Halloween with all of its own -- the Horseman in flight through his four poses (his rider in three
 * pieces, throwing), the moon laughing, the scarecrows and the decorations -- at night and at noon under the night by day.
 *
 * ### Why four screens and a long use as well
 *
 * The sweep draws one frame a theme at 360 x 800, and a sprite is uploaded at the level its drawn size asks for: a larger
 * screen, other stretches of the street, the night and the themes one after the other fill far more of the page
 * ([GlGolden.longUse]). A gate at the harness's own size saw none of what a 1080 x 2340 phone left outside the page.
 */
@RunWith(AndroidJUnit4::class)
class GlAtlasOccupancyTest {

    @Test
    fun theWholeThemeSweepPacksIntoOneAtlas() {
        val counted = GlGolden.sweepThemes(ThemeCatalog.ALL.map { theme -> theme.id })
        println(
            "GlAtlasOccupancyTest: ${counted.entries} sprite-and-level entries, " +
                "${counted.standalone} standalone, ${counted.rowsUsed}/${GlTextureAtlas.TALL_HEIGHT} atlas rows used",
        )
        assertEquals(
            "the theme sweep needed ${counted.standalone} textures outside the atlas. Every one of " +
                "them ends the batch wherever the draw order crosses it, a cost the one atlas " +
                "avoids and the people's layers would then pay for",
            0,
            counted.standalone,
        )
        assertEquals("the sleigh and the reindeer's four poses in the sweep's atlas", 5, counted.sleighPiecesHeld)
        assertEquals(
            "the drawings of Halloween's things in the sweep's atlas: the Horseman's four poses, his rider's three pieces and " +
                "cape, the laughing moon, the scarecrows, the decorations",
            GlGolden.HALLOWEEN_PIECES.size, counted.halloweenPiecesHeld,
        )
    }

    @Test
    fun aLongUseLeavesNothingOutsideThePageAt360() = aLongUseLeavesNothingOutsideThePage(GlGolden.WIDTH, GlGolden.HEIGHT)

    @Test
    fun aLongUseLeavesNothingOutsideThePageAt720() = aLongUseLeavesNothingOutsideThePage(720, 1440)

    @Test
    fun aLongUseLeavesNothingOutsideThePageAt1080() = aLongUseLeavesNothingOutsideThePage(1080, 2340)

    @Test
    fun aLongUseLeavesNothingOutsideThePageAt1440() = aLongUseLeavesNothingOutsideThePage(1440, 3200)

    private fun aLongUseLeavesNothingOutsideThePage(width: Int, height: Int) {
        val rows = GlTextureAtlas.TALL_HEIGHT
        // The device's own limit, not the page it got: a page that stayed square where it need not is what this finds.
        assumeTrue("this device keeps the square page", GlGolden.takesTheTallPage())
        val used = GlGolden.longUse("christmas", ThemeCatalog.ALL.map { it.id }, width, height)
        val line = "$width x $height: one theme ${used.afterOneTheme.entries} entries, ${used.afterOneTheme.standalone} standalone, " +
            "${used.afterOneTheme.rowsUsed} rows; twelve themes ${used.afterAll.entries} entries, ${used.afterAll.standalone} standalone, " +
            "${used.afterAll.rowsUsed}/$rows rows; at most ${used.mostDrawCalls} draw calls (${used.busiest})"
        Log.i("ATLASUSE", line)
        assertEquals("drawings outside the page after a long use, $line", 0, used.afterAll.standalone)
    }
}
