package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The disc keeps the atlas entry it was last drawn from (`GlSceneTarget.drawDisc`) for the next disc at the same level. The
 * entry must be found again whenever it may have stopped naming the same sprite: another drawing, another level, or the
 * texture cache having taken entries away or numbered them again -- which every function of [GlTextureCache] that does so
 * says by moving its generation. GL does not run on the JVM, so the rule is held on the source.
 */
class DiscEntryKeptTest {

    private val cache = codeLines(source("engine/GlTextureCache.kt"))
    private val target = codeLines(source("engine/GlSceneTarget.kt"))

    @Test
    fun `whatever takes entries away or numbers them again moves the generation`() {
        for (header in listOf("fun clear() {", "fun clearStandalone() {", "fun invalidate() {")) {
            val body = block(cache, header)
            val moved = body.indexOf("generation++")
            assertTrue("$header moves the generation", moved >= 0)
            val cleared = body.indexOfLast { it == "index.clear()" || it.startsWith("for (i in 0 until count) index.add(") }
            assertTrue("$header moves it after the entries change", moved > cleared)
        }
        assertEquals("nothing else moves it", 3, cache.count { it == "generation++" })
        assertTrue("register only adds", !block(cache, "fun register(resId: Int, level: Int, bitmap: Bitmap): Int {").any { it.contains("index.clear()") })
    }

    @Test
    fun `the disc uses the kept entry only for the same drawing, level and generation`() {
        val disc = block(target, "override fun drawDisc(")
        val change = disc.indexOf("if (resId != discRes) {")
        assertTrue("a new drawing forgets the kept level", disc.subList(change, change + 5).contains("discLevel = -1"))
        assertTrue("the kept entry asks the level and the generation",
            disc.contains("if (level == discLevel && textures.generation == discGeneration) {"))
        val found = disc.indexOf("index = textures.find(resId, level)")
        val kept = disc.subList(found, disc.size)
        for (line in listOf("discLevel = level", "discIndex = index", "discGeneration = textures.generation")) {
            assertTrue("an entry found is kept with its level and generation ($line)", kept.contains(line))
        }
    }

    /** [lines] from the one that is [header] to the brace that closes it. */
    private fun block(lines: List<String>, header: String): List<String> {
        val start = lines.indexOf(header)
        assertTrue("$header is gone", start >= 0)
        var depth = 0
        var opened = false
        for (i in start until lines.size) {
            depth += braces(lines[i])
            if (lines[i].contains("{")) opened = true
            if (opened && depth <= 0) return lines.subList(start, i + 1)
        }
        return lines.subList(start, lines.size)
    }

    /** Braces opened less braces closed on [line]. */
    private fun braces(line: String): Int = line.split("{").size - line.split("}").size

    /** [text]'s lines, trimmed, without comments: a line comment cut off, a KDoc or block comment line dropped. */
    private fun codeLines(text: String): List<String> =
        text.lines().map { it.trim() }
            .filterNot { it.startsWith("*") || it.startsWith("/*") || it.startsWith("//") }
            .map { it.substringBefore(" //").trim() }
            .filter { it.isNotEmpty() }

    private fun source(path: String): String {
        val suffix = "src/main/kotlin/com/paperscrape/livewallpaper/$path"
        var dir: java.io.File? = java.io.File(".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val f = java.io.File(dir, "$prefix$suffix")
                if (f.isFile) return f.readText()
            }
            dir = dir.parentFile
        }
        error("$path not found")
    }
}
