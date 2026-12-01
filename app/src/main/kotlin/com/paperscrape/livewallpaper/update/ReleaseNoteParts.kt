package com.paperscrape.livewallpaper.update

/**
 * A release note in two parts (decision 131): a **short** one, a few plain lines of what is new, and the **long** one, the
 * whole write-up, closed under it. One file a release, `release-notes/vMAJOR.MINOR.md`, the long part inside an HTML
 * `<details>` block whose `<summary>` is its title: GitHub's release page shows the short part and the summary, the long
 * part opened on a click; the update dialog shows the short part and a line that opens the long one. A note written
 * before the form (up to the 5.21) has no short part: the dialog shows its version and the line that opens it whole.
 *
 * The markup is never shown (decision 95): the `<details>`, `<summary>` and `</details>` lines are taken out of what the
 * dialog shows, the summary's words with them.
 */
object ReleaseNoteParts {
    /** The most lines and characters a short part holds: the rule for whoever writes a note (`ReleaseNoteFormTest`). */
    const val SHORT_MAX_LINES = 6
    const val SHORT_MAX_CHARS = 500

    /** The first release whose note is in two parts. */
    const val FIRST_TWO_PART_MAJOR = 5
    const val FIRST_TWO_PART_MINOR = 22

    /**
     * Whether a note's file [text] is in the two-part form a release from [FIRST_TWO_PART_MAJOR].[FIRST_TWO_PART_MINOR] on
     * needs: the four markup lines, and a short part before them of at most [SHORT_MAX_LINES] lines with words and
     * [SHORT_MAX_CHARS] characters. The release workflow checks the same before the signed build.
     */
    fun inTwoParts(text: String): Boolean {
        if (listOf(DETAILS_OPEN, "<summary>", SUMMARY_CLOSE, DETAILS_CLOSE).any { it !in text }) return false
        val short = text.substringBefore(DETAILS_OPEN)
        return short.lines().count { it.isNotBlank() } <= SHORT_MAX_LINES && short.trimEnd('\n').length <= SHORT_MAX_CHARS
    }

    /** Whether the release [major].[minor] is one whose note must be in two parts. */
    fun needsTwoParts(major: Int, minor: Int): Boolean =
        major > FIRST_TWO_PART_MAJOR || (major == FIRST_TWO_PART_MAJOR && minor >= FIRST_TWO_PART_MINOR)

    /** A note's two parts: [short] null for a note written before the form; [long] the whole rest, markup taken out. */
    data class Parts(val short: String?, val long: String)

    fun split(body: String): Parts {
        val open = body.indexOf(DETAILS_OPEN)
        val summaryEnd = if (open < 0) -1 else body.indexOf(SUMMARY_CLOSE, open)
        val close = if (open < 0) -1 else body.indexOf(DETAILS_CLOSE, open)
        if (open < 0 || summaryEnd < 0 || close < summaryEnd) return Parts(null, withoutMarkup(body))
        val short = withoutMarkup(body.substring(0, open)).ifBlank { null }
        val inside = body.substring(summaryEnd + SUMMARY_CLOSE.length, close)
        val after = body.substring(close + DETAILS_CLOSE.length)
        return Parts(short, withoutMarkup(inside + "\n\n" + after))
    }

    /** [text] without the two-part markup's lines and with no run of more than one blank line. */
    fun withoutMarkup(text: String): String =
        text.lines()
            .filterNot { line ->
                val t = line.trim()
                t.startsWith(DETAILS_OPEN) || t.startsWith(DETAILS_CLOSE) || t.startsWith("<summary>")
            }
            .joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()

    const val DETAILS_OPEN = "<details>"
    const val DETAILS_CLOSE = "</details>"
    const val SUMMARY_CLOSE = "</summary>"
}
