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
 * silently report "no update" forever. These are the cases that have to work, one for each shape a
 * comparison can get wrong, plus the ones that have to keep failing.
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
        // The case a naive parse gets wrong: 2 + 0 is less than 1 + 9 as a sum. Only comparing the
        // fields in order works. The case text gets wrong is the next test's, 5.19 against 5.9.
        assertTrue(v("2.0") > v("1.9"))
        assertTrue(v("1.9") < v("2.0"))
    }

    /** The minor is a number, not text: as text "5.19" sorts before "5.9". */
    @Test
    fun `the minor is a number, so 5 dot 19 is newer than 5 dot 18, 5 dot 9 and 5 dot 1`() {
        assertTrue(v("5.19") > v("5.18"))
        assertTrue(v("5.19") > v("5.9"))
        assertTrue(v("5.9") < v("5.19"))
        assertTrue(v("5.19") > v("5.1"))
        assertTrue(v("v5.19") > v("v5.18"))
        assertEquals(19, v("v5.19").minor)
    }

    /**
     * **5.20 is not 5.2**: a minor that ends in zero is its own number, so 5.20 is newer than 5.19, 5.9 and the 5.2
     * (`release-notes/v5.2.md`), and "5.20" prints back as itself -- not as 5.2, which a tag read as a decimal number
     * would give.
     */
    @Test
    fun `a minor ending in zero is its own number, so 5 dot 20 is newer than 5 dot 19, 5 dot 9 and 5 dot 2`() {
        assertTrue(v("5.20") > v("5.19"))
        assertTrue(v("5.20") > v("5.9"))
        assertTrue(v("5.20") > v("5.2"))
        assertTrue(v("v5.20") > v("v5.2"))
        assertTrue(v("5.2") < v("5.20"))
        assertTrue(v("5.20") != v("5.2"))
        assertEquals(20, v("5.20").minor)
        assertEquals("5.20", v("v5.20").toString())
    }

    /**
     * **6.1 follows 6.0**: a first minor after a major that ends in zero. It is newer than the 6.0 and than every 5.x, two-digit
     * minors included, and the 6.0 is no update for whoever has the 6.1.
     */
    @Test
    fun `6 dot 1 is newer than 6 dot 0, 5 dot 23 and 5 dot 9, and 6 dot 0 is not newer than it`() {
        assertTrue(v("v6.1") > v("6.0"))
        assertTrue(v("6.1") > v("5.23"))
        assertTrue(v("6.1") > v("5.9"))
        assertTrue(v("v6.0") < v("6.1"))
        assertTrue(v("6.1") != v("6.0"))
        assertEquals("6.1", v("v6.1").toString())
    }

    @Test
    fun `a tag that is not MAJOR dot MINOR is ignored`() {
        // Bare integers matter most here. The repository holds tags older than the release scheme
        // -- `v73`, `v74` -- and reading one as major 73 would offer every user an "update" to a
        // build that predates the release scheme entirely.
        assertNull(AppVersion.parse("v73"))
        assertNull(AppVersion.parse("74"))
        assertNull(AppVersion.parse("v1"))
        assertNull(AppVersion.parse("v1.1.2"))
        assertNull(AppVersion.parse("v1.1-beta.1"))
        assertNull(AppVersion.parse("nightly"))
        assertNull(AppVersion.parse(""))
        assertNull(AppVersion.parse("v1.x"))
        // A prefix other than `v` is not stripped, so the tag is not two numbers.
        assertNull(AppVersion.parse("release-2.11"))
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
     * both minors there are single digits, so a parser that read a version as `major * 10 + minor`
     * still orders them correctly. Here it does not: 5.0 reads 50 and 4.31 reads 71, so such a
     * parser, or one that added its fields, would call 5.0 **older** than 4.31 and every installed
     * user would be told there was nothing to update to.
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
}
