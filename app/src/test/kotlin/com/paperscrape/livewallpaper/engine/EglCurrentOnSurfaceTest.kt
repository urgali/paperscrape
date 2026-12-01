package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The render thread makes its context current on its surface only when it is not current there already
 * (`GlRenderThread.currentOnSurface`): on the PowerVR driver a needless `eglMakeCurrent` re-reads the drawable every
 * frame. What is kept from one frame to the next must be dropped whenever it stops being true -- the
 * surface destroyed, the context released or lost, a swap that failed -- or the next frame draws into a surface that is
 * not current, or a failing `eglMakeCurrent` never reaches the rebuild. EGL does not run on the JVM, so the rule is held
 * on the source, lines compared whole with the comments taken off.
 */
class EglCurrentOnSurfaceTest {

    private val thread = codeLines(source("engine/GlRenderThread.kt"))

    @Test
    fun `a frame makes the context current only when it is not, and remembers it`() {
        val prepare = block(thread, "private fun prepareFrame(holder: SurfaceHolder, width: Int, height: Int): Boolean {")
        val guard = prepare.indexOf("if (!currentOnSurface) {")
        assertTrue("prepareFrame asks first whether the pair is current", guard >= 0)
        assertEquals(
            "then makes it current, and only then says so",
            listOf(
                "if (!currentOnSurface) {",
                "if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return false",
                "currentOnSurface = true",
                "}",
            ),
            prepare.subList(guard, guard + 4),
        )
        assertEquals(
            "prepareFrame's one eglMakeCurrent is the guarded one",
            1, prepare.count { it.contains("EGL14.eglMakeCurrent(") },
        )
        val surface = prepare.indexOf("if (!ensureEglSurface(holder)) return false")
        assertTrue("the surface is ensured first: a new surface is never current", surface in 0 until guard)
        val resized = prepare.indexOf(
            "if (width > 0 && height > 0 && (width != currentWidth || height != currentHeight)) currentOnSurface = false",
        )
        assertTrue("a new size of the surface makes it current again, before the guard", resized in surface until guard)
    }

    @Test
    fun `whatever takes the surface or the context away forgets that it was current`() {
        for (header in listOf(
            "private fun destroyEglSurface() {",
            "private fun releaseEglContextOnly() {",
            "private fun releaseEgl() {",
        )) {
            val body = block(thread, header)
            assertEquals("$header forgets the pair first", "currentOnSurface = false", body.firstOrNull { it.startsWith("currentOnSurface") })
            assertTrue(
                "$header forgets it before it can return",
                body.indexOf("currentOnSurface = false") < body.indexOfFirst { it.contains("return") }.let { if (it < 0) Int.MAX_VALUE else it },
            )
        }
    }

    @Test
    fun `a swap that failed makes the next frame make the context current again`() {
        val draw = block(thread, "private fun drawFrame(frameTimeNanos: Long, frameTickNanos: Long): Boolean {")
        val swap = draw.indexOf("if (EGL14.eglSwapBuffers(eglDisplay, eglSurface)) return true")
        assertTrue("drawFrame swaps", swap >= 0)
        assertEquals("the line after a failed swap forgets the pair", "currentOnSurface = false", draw[swap + 1])
    }

    @Test
    fun `the trim while hidden reuses the pair when it is current`() {
        val hidden = block(thread, "private fun makeCurrentWhileHidden(holder: SurfaceHolder): Boolean {")
        val ensure = hidden.indexOf("if (!ensureEglSurface(holder)) return false")
        val shortcut = hidden.indexOf("if (currentOnSurface) return true")
        val make = hidden.indexOf("currentOnSurface = EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)")
        assertTrue("surface first, then the shortcut, then the call that records its own outcome", ensure in 0 until shortcut && shortcut < make)
    }

    @Test
    fun `nothing else sets it`() {
        val sets = thread.filter { it.startsWith("currentOnSurface = ") }
        assertEquals(
            "the writes of currentOnSurface, in the file's order",
            listOf(
                "currentOnSurface = EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)",
                "currentOnSurface = true",
                "currentOnSurface = false",
                "currentOnSurface = false",
                "currentOnSurface = false",
                "currentOnSurface = false",
            ),
            sets,
        )
    }

    /** [lines] from the one that is [header] to the brace that closes it. */
    private fun block(lines: List<String>, header: String): List<String> {
        val start = lines.indexOf(header)
        assertTrue("$header is gone", start >= 0)
        var depth = 0
        for (i in start until lines.size) {
            depth += braces(lines[i])
            if (depth <= 0) return lines.subList(start, i + 1)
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
