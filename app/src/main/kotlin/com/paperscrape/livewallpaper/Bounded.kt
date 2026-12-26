package com.paperscrape.livewallpaper

import java.io.Reader

/**
 * Reads at most [limit] characters, or returns `null` if the source has more.
 *
 * **The shared helper for how much of a document or an answer this app will hold.** It reads the
 * documents the two importers open from a `Uri` the user picks from any provider on the device and the
 * scene's own file (both through `prefs.BoundedImport`), and the HTTP bodies: the release list, the
 * release checksum file, the geocoder's places, the weather providers' conditions and, with a cap of
 * its own, a weather provider's error body. None of them is ever legitimately large. A wrong file
 * picked from a downloads folder, or a server answering with something other than JSON, would otherwise
 * be an `OutOfMemoryError` on the settings screen or in the wallpaper process.
 *
 * Returning `null` rather than truncating is deliberate: a truncated JSON document is a *parse*
 * failure whose message would blame the syntax, and every caller already has a "this is not
 * something I can read" path. Over-long means refused, not partially believed.
 *
 * Reads never hold more than [limit] characters: the check happens before each chunk is appended.
 */
internal fun Reader.readAtMost(limit: Int): String? {
    val buffer = CharArray(8 * 1024)
    val out = StringBuilder()
    while (true) {
        val read = read(buffer)
        if (read < 0) return out.toString()
        if (out.length + read > limit) return null
        out.appendRange(buffer, 0, read)
    }
}

/**
 * The cap for the HTTP bodies this app reads into memory through [readAtMost]: the release list, the
 * release checksum file, the geocoder's places and the weather providers' conditions.
 *
 * The largest is the releases page: GitHub's thirty releases a page read 252 KB, and a release adds
 * about 8 KB. A megabyte is past any of them and far below a problem; the update check reads the list a
 * page at a time, and a page that ever outgrew it would read as "GitHub didn't answer", not as a
 * crash.
 */
internal const val MAX_HTTP_BODY_CHARS = 1_000_000
