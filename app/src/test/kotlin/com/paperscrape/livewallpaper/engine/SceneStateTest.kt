package com.paperscrape.livewallpaper.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * **Where the scene resumes** (`DESIGN_NOTES.md` §12, decision 148): the scene's seed and position live in a file of the app's
 * own ([SceneState.FILE]), never in a backup or a theme's file. A first start -- a new install, a phone restored from a backup,
 * a user coming from 6.0, which had no such file -- draws a new seed at position 0 and writes it; a later start goes on from the
 * file; a file that does not read as a seed, or one too long, starts a new scene.
 */
class SceneStateTest {
    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = java.nio.file.Files.createTempDirectory("scene-state").toFile()
        SceneState.forgetForTest()
    }

    @After
    fun tearDown() {
        SceneState.forgetForTest()
        dir.deleteRecursively()
    }

    @Test
    fun `a first start draws a new seed at position 0 and keeps it`() {
        SceneState.loadFrom(dir)
        val first = SceneState.seed
        assertNotEquals(0, first)
        assertEquals(0.0, SceneState.position, 0.0)
        assertEquals(first to 0.0, SceneState.parse(File(dir, SceneState.FILE)))
        // Another process reads the same scene.
        SceneState.forgetForTest()
        SceneState.loadFrom(dir)
        assertEquals(first, SceneState.seed)
    }

    @Test
    fun `two first starts draw two scenes`() {
        val seeds = (0 until 20).map {
            File(dir, SceneState.FILE).delete()
            SceneState.forgetForTest()
            SceneState.loadFrom(dir)
            SceneState.seed
        }
        assertEquals(20, seeds.toSet().size)
    }

    @Test
    fun `a later start goes on from the position kept`() {
        File(dir, SceneState.FILE).writeText("seed=4242\nposition=1234.5\n")
        SceneState.loadFrom(dir)
        assertEquals(4242, SceneState.seed)
        assertEquals(1234.5, SceneState.position, 0.0)
        SceneState.save(2000.25)
        SceneState.writeNowForTest()
        assertEquals(4242 to 2000.25, SceneState.parse(File(dir, SceneState.FILE)))
    }

    @Test
    fun `a file that is not a scene starts a new one, a position that is not a number starts at 0`() {
        for (text in listOf("", "seed=0\nposition=3\n", "seed=abc\n", "position=12\n", "x".repeat(5000), "seed=7\nposition=" + "9".repeat(4100))) {
            File(dir, SceneState.FILE).writeText(text)
            assertNull(text.take(20), SceneState.parse(File(dir, SceneState.FILE)))
        }
        for (bad in listOf("NaN", "Infinity", "-Infinity", "x")) {
            File(dir, SceneState.FILE).writeText("seed=9\nposition=$bad\n")
            assertEquals(9 to 0.0, SceneState.parse(File(dir, SceneState.FILE)))
        }
    }

    @Test
    fun `the seed fixed by the instrumented tests reads and writes no file`() {
        SceneRandom.sceneSeed = 61_200
        try {
            SceneState.loadFrom(dir)
            assertEquals(61_200, SceneState.seed)
            assertEquals(0.0, SceneState.position, 0.0)
            assertFalse(File(dir, SceneState.FILE).exists())
        } finally {
            SceneRandom.sceneSeed = null
        }
    }

    /** Never in a backup or a theme's file: no code that writes one names the scene's state. */
    @Test
    fun `the scene's state is in no backup and no theme file`() {
        val root = listOf(File("src/main/kotlin/com/paperscrape/livewallpaper"), File("app/src/main/kotlin/com/paperscrape/livewallpaper")).first { it.isDirectory }
        for (f in listOf("prefs/AppBackup.kt", "engine/CustomThemeData.kt", "prefs/WallpaperPrefs.kt")) {
            val text = File(root, f).readText()
            for (word in listOf("SceneState", "scene_state", "sceneSeed", "SceneStreets", "scene_streets")) assertFalse("$f names $word", text.contains(word))
        }
        // The file is written in the app's own folder, read once.
        val state = File(root, "engine/SceneState.kt").readText()
        assertTrue(state.contains("loadFrom(context.filesDir)"))
    }

    /**
     * The gallery's card reads the file off the main thread (`ui/ThemePreview.kt`): the first card composed in a process where
     * the wallpaper has not read it yet reads it, and writes a new seed when there is none, on the thread that works the card's
     * street out, never while the screen is composed. The only line of the card's code that reads it comes first in that
     * thread's block, whole lines compared, comments taken out.
     */
    @Test
    fun `the gallery's card reads the scene's file off the main thread`() {
        val root = listOf(File("src/main/kotlin/com/paperscrape/livewallpaper"), File("app/src/main/kotlin/com/paperscrape/livewallpaper")).first { it.isDirectory }
        val code = File(root, "ui/ThemePreview.kt").readLines().map { it.substringBefore("//").trim() }.filter { it.isNotEmpty() }
        val reads = code.indices.filter { code[it].contains("SceneState.load(") }
        assertEquals("lines of the card's code that read the scene's file", 1, reads.size)
        assertEquals("value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {", code[reads[0] - 1])
        assertEquals("SceneState.load(context)", code[reads[0]])
    }
}
