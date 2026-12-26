package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **A destroyed engine's street asks the stretches' builder for nothing more.** One builder serves every street of the
 * process ([EndlessStreet]) and holds them weakly: a street not retired ([EndlessStreet.retire]) stays on its list, and the
 * stretches it asked for are built, until the collector takes its renderer. The engine is a `WallpaperService` inner class
 * the JVM cannot build, so this reads the sources, whole lines with the comments taken off.
 */
class EngineDestroyRetiresStreetTest {

    /** The engine's `onDestroy` retires its renderer's street, once the render thread is told to stop. */
    @Test
    fun `the engine retires its street when it is destroyed`() {
        val text = source("engine/PaperWallpaperService.kt")
        val bodies = Regex("""\n *override fun onDestroy\(\) \{""").findAll(text)
            .map { body(text, it.value.removePrefix("\n")) }
            .filter { "WallpaperEngineCensus.engineDestroyed" in it }
            .toList()
        assertEquals("the engine's onDestroy, the one that leaves the census", 1, bodies.size)
        val destroy = codeLines(bodies.single())
        val stopped = destroy.indexOf("glThread = null")
        assertTrue("the render thread is told to stop and let go", stopped >= 0)
        assertEquals("the street retired, once", 1, destroy.count { it == "renderer?.retireStreet()" })
        assertTrue("after the render thread is told to stop", destroy.indexOf("renderer?.retireStreet()") > stopped)
    }

    /** The renderer's `retireStreet` retires the scene's street and does nothing else. */
    @Test
    fun `the renderer retires the street it draws`() {
        val text = source("engine/PaperRenderer.kt")
        assertEquals(listOf("objectRenderer.endless?.retire()"), codeLines(body(text, "    fun retireStreet() {")).drop(1))
    }

    /** The body of [declaration], to the closing brace at its own indentation. */
    private fun body(text: String, declaration: String): String {
        val start = text.indexOf(declaration)
        require(start >= 0) { "$declaration is gone" }
        val indent = text.substring(text.lastIndexOf('\n', start) + 1).takeWhile { it == ' ' }
        val end = text.indexOf("\n$indent}", start)
        return text.substring(start, if (end < 0) text.length else end)
    }

    /** [text]'s lines, trimmed, without comments: a line comment cut off, a KDoc or block comment line dropped. */
    private fun codeLines(text: String): List<String> =
        text.lines().map { it.trim() }
            .filterNot { it.startsWith("*") || it.startsWith("/*") || it.startsWith("//") }
            .map { it.substringBefore(" //").trim() }
            .filter { it.isNotEmpty() }

    private fun source(path: String): String {
        val suffix = "src/main/kotlin/com/paperscrape/livewallpaper/$path"
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val f = File(dir, "$prefix$suffix")
                if (f.isFile) return f.readText()
            }
            dir = dir.parentFile
        }
        error("source not found: $suffix")
    }
}
