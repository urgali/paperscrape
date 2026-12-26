package com.paperscrape.livewallpaper.engine

import android.os.Debug

/**
 * Objects this thread allocated while [block] ran, as ART counts them. Inline, so the counting runs in the caller's own code
 * and loads no class of its own between the start of the count and its read.
 */
@Suppress("DEPRECATION")
internal inline fun allocationsDuring(block: () -> Unit): Int {
    Debug.startAllocCounting()
    Debug.resetThreadAllocCount()
    block()
    val count = Debug.getThreadAllocCount()
    Debug.stopAllocCounting()
    return count
}
