package com.paperscrape.livewallpaper.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Version comparison for the update check.
 *
 * A release tag read with `tagName.removePrefix("v").toIntOrNull()` is correct only for a bare
 * integer and returns `null` for every tag the semver scheme produces — so the updater would
 * silently report "no update" forever. These are the cases that have to work, plus the ones that
 * have to keep failing.
 */
class AppVersionTest {

    private fun v(raw: String) = requireNotNull(AppVersion.parse(raw)) { "expected $raw to parse" }

    @Test
    fun `a newer minor is an update`() {
        assertTrue(v("1.1") > v("1.0"))
    }

    @Test
    fun `the same version is not an update`() {
        assertEquals(v("1.1"), v("1.1"))
        assertTrue(v("1.1") <= v("1.1"))
    }

    @Test
    fun `a newer major is an update`() {
        assertTrue(v("2.0") > v("1.1"))
    }

    @Test
    fun `major beats minor, so 2 dot 0 is newer than 1 dot 9`() {
        // The case a string comparison or a naive parse gets wrong: "2.0" sorts before "1.9" as
        // text, and 2 + 0 is less than 1 + 9 as a sum. Only comparing the fields in order works.
        assertTrue(v("2.0") > v("1.9"))
        assertTrue(v("1.9") < v("2.0"))
    }

    @Test
    fun `the minor is a number, so 5 dot 19 is newer than 5 dot 18, 5 dot 9 and 5 dot 1`() {
        assertTrue(v("5.19") > v("5.18"))
        assertTrue(v("5.19") > v("5.9"))
        assertTrue(v("5.19") > v("5.1"))
        assertTrue(v("v5.19") > v("v5.18"))
    }

    /**
     * **5.20 to 5.23 are not 5.2**: the minor is the number, so the 5.23 is newer than the 5.22 installed, than 5.3 and
     * 5.2, the 5.22 newer than the 5.21, the 5.21 newer than the 5.20, all newer than 5.19, 5.9 and the 5.2 of 2026
     * (`release-notes/v5.2.md`), and "5.20" to "5.23" print back as themselves, not as 5.2.
     */
    @Test
    fun `5 dot 23 is newer than 5 dot 22, 5 dot 21, 5 dot 20, 5 dot 9, 5 dot 3 and 5 dot 2, and none is 5 dot 2`() {
        assertTrue(v("5.23") > v("5.22"))
        assertTrue(v("v5.23") > v("v5.22"))
        assertTrue(v("5.23") > v("5.2"))
        assertTrue(v("5.23") > v("5.3"))
        assertTrue(v("5.2") < v("5.23"))
        assertTrue(v("5.23") != v("5.2"))
        assertEquals(23, v("5.23").minor)
        assertEquals("5.23", v("v5.23").toString())
        assertTrue(v("5.22") > v("5.21"))
        assertTrue(v("v5.22") > v("v5.21"))
        assertTrue(v("5.22") > v("5.2"))
        assertTrue(v("5.22") > v("5.9"))
        assertTrue(v("5.21") < v("5.22"))
        assertTrue(v("5.2") < v("5.22"))
        assertTrue(v("5.22") != v("5.2"))
        assertEquals(22, v("5.22").minor)
        assertEquals("5.22", v("v5.22").toString())
        assertTrue(v("5.21") > v("5.20"))
        assertTrue(v("v5.21") > v("v5.20"))
        assertTrue(v("5.21") > v("5.2"))
        assertTrue(v("5.21") > v("5.9"))
        assertTrue(v("5.20") < v("5.21"))
        assertTrue(v("5.2") < v("5.21"))
        assertTrue(v("5.20") > v("5.19"))
        assertTrue(v("5.20") > v("5.9"))
        assertTrue(v("5.20") > v("5.2"))
        assertTrue(v("5.20") != v("5.2"))
        assertTrue(v("5.21") != v("5.2"))
        assertEquals(21, v("5.21").minor)
        assertEquals("5.20", v("v5.20").toString())
        assertEquals("5.21", v("v5.21").toString())
    }

    /**
     * **6.0 after 5.23**: a
     * major bump out of a two-digit minor, as 5.0 after 4.31. The 5.23 installed reads the 6.0 as newer, and the 6.0
     * installed reads none of 5.23, 5.9 and 5.2 as newer; "6.0" prints back as itself.
     */
    @Test
    fun `6 dot 0 is newer than 5 dot 23, 5 dot 9 and 5 dot 2, and none of them is newer than 6 dot 0`() {
        assertTrue(v("6.0") > v("5.23"))
        assertTrue(v("v6.0") > v("v5.23"))
        assertTrue(v("6.0") > v("5.9"))
        assertTrue(v("6.0") > v("5.2"))
        assertTrue(v("5.23") < v("6.0"))
        assertTrue(v("5.9") < v("6.0"))
        assertTrue(v("5.2") < v("6.0"))
        assertTrue(v("6.0") != v("5.23"))
        assertEquals(6, v("6.0").major)
        assertEquals(0, v("6.0").minor)
        assertEquals("6.0", v("v6.0").toString())
    }

    @Test
    fun `an older release is not an update`() {
        assertTrue(v("1.9") <= v("2.0"))
    }

    @Test
    fun `a tag that is not MAJOR dot MINOR is ignored`() {
        // Bare integers matter most here. This repository's pre-release history used them --
        // `v73`, `v74` -- and reading one as major 73 would offer every user an "update" to a
        // build that predates the release scheme entirely.
        assertNull(AppVersion.parse("v73"))
        assertNull(AppVersion.parse("v1"))
        assertNull(AppVersion.parse("v1.1.2"))
        assertNull(AppVersion.parse("v1.1-beta.1"))
        assertNull(AppVersion.parse("nightly"))
        assertNull(AppVersion.parse(""))
        assertNull(AppVersion.parse("v1.x"))
    }

    @Test
    fun `the same parser reads a tag and a versionName`() {
        // One parser for both sides of the comparison: the tag arrives from GitHub with a `v` and
        // the installed version from BuildConfig without one, and the two must agree.
        assertEquals(AppVersion.parse("v1.0"), AppVersion.parse("1.0"))
        assertEquals("1.0", v("v1.0").toString())
    }

    /**
     * The major bump out of a two-digit minor: **v4.31 -> v5.0**.
     *
     * This is the shape no other case here covers. `2.0 > 1.9` already pins "major beats minor", but
     * both sides there are single digits and the *sum* of the fields still happens to order them
     * correctly. Here it does not: 5 + 0 is five and 4 + 31 is thirty-five, so a parser that added
     * its fields, or weighted the minor at all, would call 5.0 **older** than 4.31 and every
     * installed user would be told there was nothing to update to.
     *
     * `versionCode` is deliberately not in this test: it is none of this parser's business -- see
     * `AppVersion`'s own KDoc.
     */
    @Test
    fun `five dot zero is newer than four dot thirty-one`() {
        assertTrue(v("5.0") > v("4.31"))
        assertTrue(v("4.31") < v("5.0"))
        assertEquals(v("5.0"), AppVersion.parse("v5.0"))
        assertEquals("5.0", v("v5.0").toString())
        assertEquals(5, v("5.0").major)
        assertEquals(0, v("5.0").minor)
    }

    /**
     * The first release whose minor number is two digits. `AppVersion` compares parsed integers
     * rather than strings, so 2.10 is correctly newer than 2.9 -- a string comparison would
     * read "2.10" as older than "2.9" and silently stop offering updates.
     */
    @Test
    fun `a two-digit minor is newer than a single-digit one`() {
        val v29 = AppVersion.parse("2.9")!!
        val v210 = AppVersion.parse("v2.10")!!
        assertTrue(v210 > v29)
        assertTrue(v29 < v210)
        assertEquals(10, v210.minor)
    }
}
