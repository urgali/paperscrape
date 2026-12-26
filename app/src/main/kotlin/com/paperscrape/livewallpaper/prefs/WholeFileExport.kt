package com.paperscrape.livewallpaper.prefs

import android.content.Context
import android.net.Uri
import java.io.FileNotFoundException
import java.io.OutputStream

/**
 * Writes a document the user is exporting into the file they chose, a backup's and a theme file's alike.
 *
 * The file may be one that exists, longer than the new text: it is emptied first ("wt"), or on some phones the end of the
 * old text would stay after the new -- a file that no longer reads, and an old backup's tail can hold a weather key. A
 * provider that does not know "wt" is asked with "w", which most of them empty the file on.
 */
internal object WholeFileExport {

    /** Writes [text] as the whole of [uri]'s document, or throws. */
    fun write(context: Context, uri: Uri, text: String) =
        write(text) { mode -> context.contentResolver.openOutputStream(uri, mode) }

    /** The writing itself, [open] opening the file in a mode: for the tests, without a `ContentResolver`. */
    internal fun write(text: String, open: (mode: String) -> OutputStream?) {
        val stream = try {
            open("wt")
        } catch (_: IllegalArgumentException) {
            open("w")
        } catch (_: UnsupportedOperationException) {
            open("w")
        } catch (_: FileNotFoundException) {
            open("w")
        }
        (stream ?: error("could not open the chosen file for writing")).use { it.write(text.toByteArray()) }
    }
}
