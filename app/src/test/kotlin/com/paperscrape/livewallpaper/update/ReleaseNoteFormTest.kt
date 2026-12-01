package com.paperscrape.livewallpaper.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **The release note in two parts, from the 5.22** (decision 131): a short part of at most six lines and 500 characters,
 * then the whole note inside `<details>` with a `<summary>`; the notes published before keep their form; the update window
 * never shows the markup. The release workflow refuses a note from v5.22 on without the form.
 */
class ReleaseNoteFormTest {

    private val notes = File("../release-notes").listFiles { f -> f.name.matches(Regex("""v\d+\.\d+\.md""")) }.orEmpty()

    private val twoParts = """
        Stars: from a handful to a full sky.
        Cars: a small car of two papers.

        <details>
        <summary>All the changes</summary>

        The whole note, first line.
        The whole note, second line.

        </details>
    """.trimIndent()

    @Test
    fun `every note from the 5_22 on is in two parts, and the older ones are left as published`() {
        assertTrue("the notes are read", notes.size > 10)
        for (f in notes) {
            val (major, minor) = f.name.removePrefix("v").removeSuffix(".md").split('.').map { it.toInt() }
            if (ReleaseNoteParts.needsTwoParts(major, minor)) {
                assertTrue("${f.name} is not in two parts", ReleaseNoteParts.inTwoParts(f.readText()))
            } else {
                assertFalse("${f.name} was published before the form and is not changed", f.readText().contains("<details>"))
            }
        }
        assertFalse(ReleaseNoteParts.needsTwoParts(5, 21))
        assertFalse("the 5.2 of 2026 is not the 5.22", ReleaseNoteParts.needsTwoParts(5, 2))
        assertTrue(ReleaseNoteParts.needsTwoParts(5, 22))
        assertTrue(ReleaseNoteParts.needsTwoParts(6, 0))
    }

    @Test
    fun `the short part holds six lines and 500 characters at most`() {
        assertTrue(ReleaseNoteParts.inTwoParts(twoParts))
        val sevenLines = (1..7).joinToString("\n") { "Line $it." } + "\n\n" + twoParts.substringAfter("\n\n")
        assertFalse("seven lines", ReleaseNoteParts.inTwoParts(sevenLines))
        val long = "x".repeat(501) + "\n\n" + twoParts.substringAfter("\n\n")
        assertFalse("501 characters", ReleaseNoteParts.inTwoParts(long))
        assertFalse("no details block", ReleaseNoteParts.inTwoParts("Just a note.\n"))
        assertEquals(6, ReleaseNoteParts.SHORT_MAX_LINES)
        assertEquals(500, ReleaseNoteParts.SHORT_MAX_CHARS)
    }

    @Test
    fun `the window shows the short part, the whole note behind it, and never the markup`() {
        val parts = ReleaseNoteParts.split(twoParts)
        assertEquals("Stars: from a handful to a full sky.\nCars: a small car of two papers.", parts.short)
        assertEquals("The whole note, first line.\nThe whole note, second line.", parts.long)
        for (mark in listOf("<details>", "<summary>", "</details>", "All the changes")) {
            assertFalse(mark, (parts.short + parts.long).contains(mark))
        }
        val old = ReleaseNoteParts.split("An old note.\n\nIts second paragraph.")
        assertNull(old.short)
        assertEquals("An old note.\n\nIts second paragraph.", old.long)
    }

    @Test
    fun `the workflow checks the same form before the signed build`() {
        val workflow = File("../.github/workflows/android-build.yml").readText()
        for (line in listOf(
            // The tag read into its two numbers: broken, the test of the next line would fail inside the `if` and skip the form.
            "MAJOR=\"\${TAG#v}\"; MAJOR=\"\${MAJOR%%.*}\"; MINOR=\"\${TAG##*.}\"",
            "if [ \"\$MAJOR\" -gt 5 ] || { [ \"\$MAJOR\" -eq 5 ] && [ \"\$MINOR\" -ge 22 ]; }; then",
            "for MARK in '<details>' '<summary>' '</summary>' '</details>'; do",
            "if [ \"\$LINES\" -gt 6 ] || [ \"\$CHARS\" -gt 500 ]; then",
        )) {
            assertTrue("the workflow lacks: $line", workflow.lines().any { it.trim() == line })
        }
    }
}
