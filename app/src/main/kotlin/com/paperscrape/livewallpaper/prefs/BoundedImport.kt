package com.paperscrape.livewallpaper.prefs

import android.content.Context
import android.net.Uri
import com.paperscrape.livewallpaper.readAtMost
import java.io.Reader

/**
 * Reads a user-picked document, and stops if it turns out not to be one.
 *
 * Both import paths, a backup's and a theme file's, read through [readText] a `Uri` the user picks from
 * any provider on the device. A backup is a few hundred kilobytes of JSON; read without a bound, a
 * multi-gigabyte file would be pulled into a `String` first and found not to be JSON afterwards: an
 * `OutOfMemoryError` on the settings screen, which needs no hostile intent, only the wrong file picked
 * from a downloads folder.
 *
 * The bound is deliberately far above anything the app writes. A full backup carries the
 * preferences plus every saved custom theme: colours, densities and a layout of on the order of a
 * hundred objects each, which measures in the low hundreds of kilobytes for a heavily used install.
 * [MAX_IMPORT_CHARS] is 4 million characters, so a real backup has more than an order of magnitude
 * of headroom and a file that exceeds it is not one.
 *
 * Refusing is the whole behaviour: an over-long file reads as `null`, which both callers already
 * treat as "this is not a document I can parse" and report to the user. Nothing new to handle.
 */
internal object BoundedImport {

    /**
     * The largest document [readText] will read. See the class comment for why this size.
     *
     * It holds for the bytes a backup restore applies too: Restore imports the text the preview read,
     * never the file read a second time.
     */
    const val MAX_IMPORT_CHARS = 4_000_000

    /**
     * The document's text, or `null` if it cannot be opened or is longer than [MAX_IMPORT_CHARS].
     *
     * A file of exactly the limit is accepted and one character more is refused:
     * [com.paperscrape.livewallpaper.readAtMost] reads in 8 KiB chunks and refuses before appending
     * past the limit.
     */
    fun readText(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { readBounded(it) }
    }.getOrNull()

    /**
     * The bounded read itself, without a `ContentResolver`: for the importers through [readText], for the
     * scene's own file (`SceneState`, with a limit of its own) and for the tests.
     *
     * The reading is [com.paperscrape.livewallpaper.readAtMost], shared with the HTTP bodies: one
     * implementation of "how much of a document or an answer will this app hold", not two that can drift
     * apart.
     */
    internal fun readBounded(reader: Reader, limit: Int = MAX_IMPORT_CHARS): String? =
        reader.readAtMost(limit)
}
