package com.paperscrape.livewallpaper.update

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

/**
 * **Every release between the installed one and the newest, whole** -- the maintainer's words of
 * 2026-09-30 on row 16: *«deve scaricare tutto il changelog di diff tra la versione installata e
 * l'ultima disponibile come fix, non solo l'ultima»* (inventory I-290).
 *
 * Nothing cuts the combined notes (`release-notes/v5.8.md` alone is 7 186 characters), and every page
 * of the release list is read -- GitHub gives 30 releases a page -- so a user many releases behind
 * sees the oldest of theirs. The dialog shows each release's short part and the long one whole behind
 * a line that opens it ([ReleaseNoteParts], decision 131); a note written before the short form, its
 * version and that line, closed.
 *
 * The bodies here are the repository's own `release-notes/vMAJOR.MINOR.md` files (declared as an input of the unit
 * tests in `app/build.gradle.kts`, so a change to them runs this again) followed by a footer of the workflow's
 * shape -- a `---` rule and one line about the APK's checksum -- whose wording is this test's, not the workflow's.
 */
class UpdateNotesWholeTest {

    private var server: HttpServer? = null

    @After
    fun stop() {
        server?.stop(0)
        server = null
    }

    private fun notes(tag: String): String = repoFile("release-notes/$tag.md").readText().trim()

    /** A release body shaped as GitHub returns it: the note, then a stand-in for the verification footer. */
    private fun body(tag: String, note: String = notes(tag)) =
        "$note\n\n---\nSHA-256 of PaperScrape-$tag.apk: see PaperScrape-$tag.apk.sha256 attached below."

    private fun release(tag: String, body: String) = JSONObject()
        .put("tag_name", tag)
        .put("html_url", "https://github.com/urgali/paperscrape/releases/tag/$tag")
        .put("body", body)
        .put("assets", JSONArray())

    /** Serves [pages] in order, each with a `Link` to the next as GitHub does; counts requests. */
    private fun serve(pages: List<List<JSONObject>>, requests: AtomicInteger = AtomicInteger()): String {
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/releases") { exchange ->
            requests.incrementAndGet()
            val page = exchange.requestURI.query?.substringAfter("page=")?.toIntOrNull() ?: 1
            val bytes = JSONArray(pages[page - 1]).toString().toByteArray()
            if (page < pages.size) {
                val port = http.address.port
                exchange.responseHeaders.add(
                    "Link",
                    "<http://127.0.0.1:$port/releases?page=${page + 1}>; rel=\"next\", <http://127.0.0.1:$port/releases?page=${pages.size}>; rel=\"last\"",
                )
            }
            exchange.responseHeaders.add("ETag", "W/\"p$page\"")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        http.start()
        server = http
        return "http://127.0.0.1:${http.address.port}/releases"
    }

    private fun notesFor(installed: String, url: String): String =
        ((runBlocking { UpdateChecker.checkForUpdate(installed, null, url) }) as UpdateCheckResult.Available).info.releaseNotes!!

    @Test
    fun `from 5_7 the notes of 5_9 and 5_8 come whole, newest first`() {
        val v58 = notes("v5.8")
        assertEquals("the note that was cut: 7 186 characters on its own", 7186, repoFile("release-notes/v5.8.md").readText().length)
        val url = serve(listOf(listOf(release("v5.9", body("v5.9")), release("v5.8", body("v5.8")), release("v5.7", body("v5.7")))))

        val shown = notesFor("5.7", url)

        assertTrue("5.9's note, whole", shown.contains(body("v5.9")))
        assertTrue("5.8's note, whole -- it ended past 6 000 characters", shown.contains(body("v5.8")))
        assertTrue("newest first", shown.indexOf("v5.9\n") < shown.indexOf("v5.8\n"))
        assertFalse("not the user's own release", shown.contains(body("v5.7")))
        assertTrue("longer than the old cut", shown.length > 6000)
        assertTrue("and the end of 5.8's note is there", shown.contains(v58.takeLast(200)))
    }

    @Test
    fun `from 5_8 only 5_9's note comes, whole`() {
        val url = serve(listOf(listOf(release("v5.9", body("v5.9")), release("v5.8", body("v5.8")))))
        assertEquals("v5.9\n" + body("v5.9"), notesFor("5.8", url))
    }

    @Test
    fun `a user many releases behind gets every release's note, across pages`() {
        // 69 releases, newest first, thirty a page, as GitHub listed them on 2026-10-03.
        val tags = (9 downTo 0).map { "v5.$it" } + (31 downTo 0).map { "v4.$it" } + (26 downTo 0).map { "v3.$it" }
        assertEquals(69, tags.size)
        val releases = tags.map { release(it, "what changed in $it, " + "x".repeat(400)) }
        val pages = releases.chunked(30)
        assertEquals(3, pages.size)
        val requests = AtomicInteger()
        val url = serve(pages, requests)

        val oldest = tags.last()
        val installed = oldest.removePrefix("v")
        val shown = notesFor(installed, url)

        for (tag in tags.dropLast(1)) assertTrue("$tag's note is missing", shown.contains("what changed in $tag,"))
        assertFalse(shown.contains("what changed in $oldest,"))
        assertEquals("all three pages read", 3, requests.get())
    }

    @Test
    fun `older pages are read only until the installed version appears`() {
        val tags = (40 downTo 0).map { "v4.$it" }
        val pages = tags.map { release(it, "notes $it") }.chunked(30)
        val requests = AtomicInteger()
        val url = serve(pages, requests)

        val shown = notesFor("4.20", url)

        assertEquals("4.20 is on the first page: the second is not asked for", 1, requests.get())
        assertTrue(shown.contains("notes v4.21") && shown.contains("notes v4.40"))
        assertFalse(shown.contains("notes v4.20"))
    }

    @Test
    fun `the pages read are bounded`() {
        // A reply that names a next page for ever stops at MAX_PAGES, and answers from what it read.
        val requests = AtomicInteger()
        val pages = (0 until 50).map { listOf(release("v9.${100 - it}", "notes $it")) }
        val url = serve(pages, requests)
        notesFor("1.0", url)
        assertEquals(UpdateChecker.MAX_PAGES, requests.get())
    }

    @Test
    fun `the Link header's next page is read, and the last page has none`() {
        assertEquals(
            "https://api.github.com/repositories/1339749702/releases?page=2",
            UpdateChecker.nextPageUrl(
                "<https://api.github.com/repositories/1339749702/releases?page=2>; rel=\"next\", " +
                    "<https://api.github.com/repositories/1339749702/releases?page=3>; rel=\"last\"",
            ),
        )
        assertEquals(
            null,
            UpdateChecker.nextPageUrl(
                "<https://api.github.com/repositories/1339749702/releases?page=1>; rel=\"prev\", " +
                    "<https://api.github.com/repositories/1339749702/releases?page=1>; rel=\"first\"",
            ),
        )
        assertEquals(null, UpdateChecker.nextPageUrl(null))
    }

    @Test
    fun `nothing in the update dialog cuts the notes, and it scrolls`() {
        val checker = source("update/UpdateChecker.kt")
        assertFalse("the old cap", checker.contains("MAX_COMBINED_NOTES_CHARS"))
        assertFalse("no .take( on the notes", Regex("""joinToString\("\\n\\n"\)\s*\n\s*\.take\(""").containsMatchIn(checker))
        val dialog = codeLines(source("ui/SettingsScreen.kt"))
        val notesAt = dialog.indexOf("val notes = update.releaseNotes")
        assertTrue(notesAt > 0)
        val block = dialog.subList(notesAt, notesAt + 12)
        // One block per release in a lazy list, so 211 558 characters do not freeze the phone.
        assertTrue("the blocks are the notes, cut by release", "val blocks = remember(notes) { UpdateChecker.notesByRelease(notes) }" in block)
        assertTrue("in a scrolling lazy list of bounded height", "LazyColumn(modifier = Modifier.heightIn(max = 340.dp)) {" in block)
        assertTrue("each release its own block", "items(blocks) { block -> ReleaseNoteBlock(block) }" in block)
    }

    /**
     * **Each release's block: its version, its short part, and the long part whole behind a line that opens it**
     * ([ReleaseNoteParts], `ReleaseNoteBlock` in the dialog). Read off the block's own lines: the version is the block's
     * first line; the short part is shown as it is; the long one is shown whole, as [ReleaseNoteParts.split] gives it,
     * only once opened; every block starts closed, an old note's (no short part) behind
     * "Show this version's notes", a two-part note's behind "Show all the changes".
     */
    @Test
    fun `each release shows its short part, and the long one whole behind the line that opens it`() {
        val composable = codeLines(source("ui/SettingsScreen.kt").substringAfter("private fun ReleaseNoteBlock(").substringBefore("\n}\n"))
        for (line in listOf(
            "val tag = block.substringBefore('\\n')",
            "val parts = remember(block) { ReleaseNoteParts.split(block.substringAfter('\\n', \"\")) }",
            "var open by remember(block) { mutableStateOf(false) }",
            "Text(tag, style = MaterialTheme.typography.titleSmall)",
            "parts.short?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }",
            "parts.short == null && open -> HIDE_OLD_NOTES",
            "parts.short == null -> SHOW_OLD_NOTES",
            "open -> HIDE_ALL_CHANGES",
            "else -> SHOW_ALL_CHANGES",
            "if (open) Text(parts.long, style = MaterialTheme.typography.bodyMedium)",
        )) assertTrue("ReleaseNoteBlock no longer says: $line", line in composable)
        assertEquals("Show all the changes", com.paperscrape.livewallpaper.ui.SHOW_ALL_CHANGES)
        assertEquals("Show this version's notes", com.paperscrape.livewallpaper.ui.SHOW_OLD_NOTES)

        // Two two-part notes and an old one, from 5.21: every version between the installed one and the newest.
        val twoPart = { tag: String ->
            "What's new in $tag, in short.\nA second short line.\n\n<details>\n<summary>All the changes in $tag</summary>\n\n" +
                "## The whole note of $tag\n\n" + "- a change of $tag\n".repeat(400) + "\nThe last line of $tag.\n\n</details>"
        }
        val url = serve(listOf(listOf(
            release("v5.24", body("v5.24", twoPart("v5.24"))),
            release("v5.23", body("v5.23", twoPart("v5.23"))),
            release("v5.22", body("v5.22", notes("v5.21"))),
            release("v5.21", body("v5.21")),
        )))
        val blocks = UpdateChecker.notesByRelease(notesFor("5.21", url))
        assertEquals("every version newer than the installed one, newest first", listOf("v5.24", "v5.23", "v5.22"), blocks.map { it.substringBefore('\n') })
        for (block in blocks) {
            val tag = block.substringBefore('\n')
            val parts = ReleaseNoteParts.split(block.substringAfter('\n', ""))
            if (tag == "v5.22") {
                // A note written before the form: no short part, the whole of it behind the opening line, closed.
                assertEquals("$tag: an old note has no short part", null, parts.short)
                val whole = body("v5.22", notes("v5.21"))
                assertEquals("$tag: the old note whole", ReleaseNoteParts.withoutMarkup(whole), parts.long)
                assertEquals("$tag: nothing lost", whole.lines().filter { it.isNotBlank() }, parts.long.lines().filter { it.isNotBlank() })
                continue
            }
            assertEquals("$tag: the short part", "What's new in $tag, in short.\nA second short line.", parts.short)
            assertTrue("$tag: the long part starts at the whole note", parts.long.startsWith("## The whole note of $tag"))
            assertEquals("$tag: every line of the long part", 400, parts.long.lines().count { it == "- a change of $tag" })
            assertTrue("$tag: the long part ends whole, with the footer after it", parts.long.contains("The last line of $tag.\n\n---\nSHA-256 of PaperScrape-$tag.apk"))
            assertFalse("$tag: no markup shown", parts.long.contains("<details>") || parts.long.contains("<summary>") || parts.long.contains("</details>"))
            assertFalse("$tag: the summary's words are markup, not shown", parts.long.contains("All the changes in $tag"))
            assertTrue("$tag: a short part is short", parts.short!!.lines().size <= ReleaseNoteParts.SHORT_MAX_LINES)
        }
        // Every real note shipped so far is written before the form, and comes whole behind its opening line.
        for (file in repoFile("release-notes/v5.21.md").parentFile!!.listFiles()!!.filter { it.name.endsWith(".md") }) {
            val note = file.readText().trim()
            if (note.contains(ReleaseNoteParts.DETAILS_OPEN)) continue
            val parts = ReleaseNoteParts.split(note)
            assertEquals("${file.name}: no short part", null, parts.short)
            assertEquals("${file.name}: the note whole", ReleaseNoteParts.withoutMarkup(note), parts.long)
            assertEquals("${file.name}: nothing lost", note.lines().filter { it.isNotBlank() }, parts.long.lines().filter { it.isNotBlank() })
        }
    }

    /** [text]'s lines, trimmed, without comments: a line comment cut off, a KDoc or block comment line dropped. */
    private fun codeLines(text: String): List<String> =
        text.lines().map { it.trim() }
            .filterNot { it.startsWith("*") || it.startsWith("/*") || it.startsWith("//") }
            .map { it.substringBefore(" //").trim() }
            .filter { it.isNotEmpty() }

    @Test
    fun `the dialog's blocks are the releases, and together they are the notes whole`() {
        val tags = (9 downTo 0).map { "v5.$it" } + (31 downTo 0).map { "v4.$it" }
        val releases = tags.map { release(it, body(it, note = "## $it\n\nFirst paragraph.\n\nv9.9 is not a header here, it is mid-line.\n\n- a list")) }
        val url = serve(releases.chunked(30))
        val notes = notesFor("4.0", url)
        val blocks = UpdateChecker.notesByRelease(notes)
        assertEquals("one block per release newer than 4.0", tags.size - 1, blocks.size)
        assertEquals("lossless", notes, blocks.joinToString("\n\n"))
        for ((i, b) in blocks.withIndex()) assertTrue("block $i starts at its tag", b.startsWith(tags[i] + "\n"))
        // The real notes from 5.7 are two blocks, 5.9's and 5.8's, each whole.
        val real = UpdateChecker.notesByRelease("v5.9\n" + body("v5.9") + "\n\nv5.8\n" + body("v5.8"))
        assertEquals(listOf("v5.9\n" + body("v5.9"), "v5.8\n" + body("v5.8")), real)
    }

    private fun repoFile(path: String): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val f = File(dir, path)
            if (f.isFile) return f
            dir = dir.parentFile
        }
        error("not found: $path")
    }

    private fun source(path: String): String =
        repoFile("app/src/main/kotlin/com/paperscrape/livewallpaper/$path").takeIf { it.isFile }?.readText()
            ?: error("source not found: $path")
}
