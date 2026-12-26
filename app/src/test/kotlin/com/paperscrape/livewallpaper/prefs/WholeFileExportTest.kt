package com.paperscrape.livewallpaper.prefs

import com.paperscrape.livewallpaper.engine.TestFiles
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **An export over a file that exists leaves nothing of the old one** ([WholeFileExport]): the file is asked for emptied
 * ("wt"), which "w" alone does not promise, and both exports write through it.
 */
class WholeFileExportTest {

    /** A provider as some phones' are: "w" writes over the start of the file, only "wt" empties it. */
    private fun provider(file: File): (String) -> OutputStream? = { mode ->
        if (mode == "wt") FileOutputStream(file)
        else object : OutputStream() {
            val over = RandomAccessFile(file, "rw")
            override fun write(b: Int) = over.write(b)
            override fun close() = over.close()
        }
    }

    @Test
    fun `a shorter export over a longer file is the whole file`() {
        val file = File(TestFiles.temporaryFolder("paperscrape-export"), "backup.json")
        file.writeText("the old backup, longer, with a key at its end")
        WholeFileExport.write("new", provider(file))
        assertEquals("new", file.readText())
    }

    @Test
    fun `a provider that does not know wt is asked with w`() {
        for (refusal in listOf(IllegalArgumentException(), UnsupportedOperationException(), FileNotFoundException())) {
            val asked = mutableListOf<String>()
            val written = ByteArrayOutputStream()
            WholeFileExport.write("text") { mode -> asked += mode; if (mode == "wt") throw refusal else written }
            assertEquals("$refusal", listOf("wt", "w"), asked)
            assertEquals("text", written.toString())
        }
        assertThrows("a file that cannot be opened is said", IllegalStateException::class.java) { WholeFileExport.write("text") { null } }
        assertThrows(FileNotFoundException::class.java) { WholeFileExport.write("text") { throw FileNotFoundException() } }
    }

    @Test
    fun `both exports write through it`() {
        for (page in listOf("AdvancedScreen", "ThemeGalleryScreen")) {
            val code = TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/ui/$page.kt").readText()
            assertEquals(page, 1, Regex("WholeFileExport\\.write\\(context, uri, text\\)").findAll(code).count())
            assertTrue(page, "openOutputStream" !in code)
        }
    }
}
