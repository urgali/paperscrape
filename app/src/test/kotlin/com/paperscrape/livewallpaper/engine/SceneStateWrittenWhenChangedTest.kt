package com.paperscrape.livewallpaper.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * **The scene's file is written only when it changes** (decision 148): the renderer hands the position to the writer
 * every 30 s of scene and whenever the wallpaper is hidden, and the writer writes the file only when
 * the seed or the bits of the position differ from what it last wrote or read. A scene that does not move (Scroll speed 0)
 * leaves the file as it is.
 *
 * A write is seen by deleting the file between two saves: the file is there again when it was written, missing when it was
 * not. The saves go through [SceneState.writeNowForTest], the writer's own write on the test's thread; [SceneState.save]
 * would wake the writer's thread, whose write could land at any moment of the test.
 */
class SceneStateWrittenWhenChangedTest {
    private lateinit var dir: File
    private val file get() = File(dir, SceneState.FILE)

    @Before
    fun setUp() {
        dir = java.nio.file.Files.createTempDirectory("scene-state-written").toFile()
        SceneState.forgetForTest()
    }

    @After
    fun tearDown() {
        SceneState.forgetForTest()
        dir.deleteRecursively()
    }

    /** Keeps [position] for [seed] as the writer does; true when the file was written. */
    private fun keep(seed: Int, position: Double): Boolean {
        file.delete()
        SceneState.setForTest(seed, position)
        SceneState.writeNowForTest()
        return file.isFile
    }

    @Test
    fun `the same position saved twice is written once, another position is written`() {
        file.writeText("seed=4242\nposition=10.5\n")
        SceneState.loadFrom(dir)
        assertTrue("a new position is written", keep(4242, 12.25))
        assertEquals(4242 to 12.25, SceneState.parse(file))
        assertFalse("the same position again is not written", keep(4242, 12.25))
        assertTrue("another position is written", keep(4242, 12.5))
        assertEquals(4242 to 12.5, SceneState.parse(file))
        assertTrue("another seed at the same position is written", keep(77, 12.5))
        assertEquals(77 to 12.5, SceneState.parse(file))
        assertFalse("and once only", keep(77, 12.5))
        // An hour at Scroll speed 0: 120 saves of the same position, none written.
        var written = 0
        repeat(120) { if (keep(77, 12.5)) written++ }
        assertEquals("writes in an hour of a scene that does not move", 0, written)
    }

    @Test
    fun `a position read from the file is not written again, a file not as the writer writes it is`() {
        file.writeText("seed=4242\nposition=1234.5\n")
        SceneState.loadFrom(dir)
        assertEquals(4242 to 1234.5, SceneState.seed to SceneState.position)
        assertFalse("the position read, saved, is not written", keep(4242, 1234.5))
        // Files that read as the same scene, but hold other text: the first save writes the writer's own text.
        for (text in listOf("seed=9\nposition=NaN\n", "seed=9\nposition=0.00\n", "seed=9\n", "position=0.0\nseed=9\n", "seed=9\nposition=0.0\nx=1\n")) {
            SceneState.forgetForTest()
            file.writeText(text)
            SceneState.loadFrom(dir)
            assertEquals(text, 9 to 0.0, SceneState.seed to SceneState.position)
            assertTrue("$text: written on the first save", keep(9, 0.0))
            assertEquals("seed=9\nposition=0.0\n", file.readText())
            assertFalse("$text: then no more", keep(9, 0.0))
        }
        // A first start writes its new seed at once, and saving it again writes nothing.
        SceneState.forgetForTest()
        file.delete()
        SceneState.loadFrom(dir)
        assertTrue("a first start writes its seed", file.isFile)
        assertFalse(keep(SceneState.seed, 0.0))
    }

    @Test
    fun `a write that fails is not counted, the next one writes`() {
        file.writeText("seed=4242\nposition=1.0\n")
        SceneState.loadFrom(dir)
        // The temporary file cannot be written while a folder stands in its place.
        val tmp = File(dir, SceneState.FILE + ".tmp")
        assertTrue(tmp.mkdir())
        assertFalse("a write that fails", keep(4242, 2.0))
        assertTrue(tmp.delete())
        assertTrue("the same position, once the file can be written, is written", keep(4242, 2.0))
        assertEquals(4242 to 2.0, SceneState.parse(file))
        assertFalse("and then no more", keep(4242, 2.0))
        // A failed write of the position the file still holds: the next save writes it again.
        assertTrue(tmp.mkdir())
        assertFalse(keep(4242, 3.0))
        assertTrue(tmp.delete())
        assertTrue("after a failure nothing is taken as written", keep(4242, 2.0))
        assertEquals(4242 to 2.0, SceneState.parse(file))
        // The file cannot be replaced while a folder that is not empty stands in its place: the rename fails.
        assertTrue(file.delete() && file.mkdir() && File(file, "x").createNewFile())
        assertFalse("a rename that fails", keep(4242, 4.0))
        assertTrue(File(file, "x").delete() && file.delete())
        assertTrue("the same position, once the file can be replaced, is written", keep(4242, 4.0))
        assertEquals(4242 to 4.0, SceneState.parse(file))
    }

    @Test
    fun `what is remembered is what was written, not where the scene has gone since`() {
        file.writeText("seed=4242\nposition=1.0\n")
        SceneState.loadFrom(dir)
        // The writer takes the seed and the position, then writes them; the scene moves on meanwhile.
        SceneState.setForTest(4242, 6.0)
        file.delete()
        SceneState.writeNowForTest(4242, 5.0)
        assertEquals(4242 to 5.0, SceneState.parse(file))
        assertTrue("the scene's position, not the one written, is written", keep(4242, 6.0))
        assertEquals(4242 to 6.0, SceneState.parse(file))
        assertFalse("and then no more", keep(4242, 6.0))
        // The same with the seed.
        SceneState.setForTest(4242, 7.0)
        file.delete()
        SceneState.writeNowForTest(77, 7.0)
        assertEquals(77 to 7.0, SceneState.parse(file))
        assertTrue("the scene's seed, not the one written, is written", keep(4242, 7.0))
        assertEquals(4242 to 7.0, SceneState.parse(file))
        assertFalse("and then no more, with the seed", keep(4242, 7.0))
    }

    /**
     * A change of *Parallax strength* rescales the position so nothing moves, and saves it at once: the one kept was drifted
     * under the old strength, and a renderer born before the next save would take it as drifted under the new one, another
     * stretch. Read off the setter: a renderer needs a device.
     */
    @Test
    fun `the position rescaled for a new parallax strength is saved at once`() {
        val lines = TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/engine/PaperRenderer.kt").readLines().map { it.trim() }
        val rescaled = lines.indexOf("continuousScrollAccum = driftKeptAcross(continuousScrollAccum, swipe, field, value)")
        assertTrue("the setter rescales the drift", rescaled > 0)
        val next = lines.drop(rescaled + 1).first { !it.startsWith("//") }
        assertEquals("keepScene()", next)
    }

    @Test
    fun `positions are compared by their bits`() {
        file.writeText("seed=4242\nposition=0.0\n")
        SceneState.loadFrom(dir)
        assertFalse("0.0 as read", keep(4242, 0.0))
        assertTrue("-0.0 is not 0.0: its text differs", keep(4242, -0.0))
        assertEquals("seed=4242\nposition=-0.0\n", file.readText())
        assertFalse("-0.0 again", keep(4242, -0.0))
        assertTrue("0.0 after -0.0", keep(4242, 0.0))
        assertTrue("a position one bit away", keep(4242, Math.nextUp(0.0)))
        assertTrue("NaN", keep(4242, Double.NaN))
        assertFalse("every NaN writes the same text", keep(4242, Double.fromBits(0x7ff8_0000_0000_0001L)))
    }
}
