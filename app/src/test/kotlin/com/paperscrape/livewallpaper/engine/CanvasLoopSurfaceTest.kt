package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **The `Canvas` loop runs only on an engine that has fallen back to `Canvas` and holds a surface.**
 *
 * The case it prevents: the picker's preview of a stopped package, left spinning in the picker's task, is bound once
 * the package can start again, to a window nobody shows -- an engine with no surface, ever, and no GL thread, since
 * that thread is born with the first surface. Visible, a `Canvas` loop started on `drawing` alone calls `lockCanvas`
 * on nothing ten times a second while the screen is on, each call held by Android up to 100 ms on the main thread:
 * about 4 % of a core, and every message of the main thread late by about 50 ms (measured on the BV6600). The rules
 * are [GlLifecyclePolicy]'s, pure; that the engine asks them where it starts and where it draws a `Canvas` frame is
 * held on its source, because the engine is a `WallpaperService.Engine` and cannot be built on the JVM.
 */
class CanvasLoopSurfaceTest {

    private val bools = listOf(true, false)

    @Test
    fun `the loop may run only with Canvas, a surface, no GL thread and the engine alive`() {
        for (canvas in bools) for (surface in bools) for (gl in bools) for (destroyed in bools) {
            assertEquals(
                "canvas=$canvas surface=$surface gl=$gl destroyed=$destroyed",
                canvas && surface && !gl && !destroyed,
                GlLifecyclePolicy.canvasLoopMayRun(canvas, surface, gl, destroyed),
            )
        }
    }

    @Test
    fun `the engine of 2026-10-17 - visible, no surface, no GL thread - runs no loop`() {
        assertFalse(GlLifecyclePolicy.canvasLoopMayRun(canvasFallback = false, hasSurface = false, hasGlThread = false, destroyed = false))
        // And it is not counted on screen, nor does its weather loop run.
        assertFalse(GlLifecyclePolicy.countsAsVisible(visible = true, hasSurface = false))
        assertTrue(GlLifecyclePolicy.countsAsVisible(visible = true, hasSurface = true))
        assertFalse(GlLifecyclePolicy.countsAsVisible(visible = false, hasSurface = true))
    }

    @Test
    fun `a switch to Canvas is made once, and never after the engine is destroyed`() {
        assertTrue(GlLifecyclePolicy.mayFallBackToCanvas(alreadyCanvas = false, destroyed = false))
        assertFalse(GlLifecyclePolicy.mayFallBackToCanvas(alreadyCanvas = true, destroyed = false))
        assertFalse("a switch posted from the render thread landing after onDestroy (I-915)", GlLifecyclePolicy.mayFallBackToCanvas(alreadyCanvas = false, destroyed = true))
    }

    // ------------------------------------------------------------------ the engine asks them

    private val engine: String by lazy {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val f = File(dir, "${prefix}src/main/kotlin/com/paperscrape/livewallpaper/engine/PaperWallpaperService.kt")
                if (f.isFile) return@lazy f.readText()
            }
            dir = dir.parentFile
        }
        error("PaperWallpaperService.kt not found")
    }

    private fun body(signature: String): String {
        val start = engine.indexOf(signature)
        require(start > 0) { "$signature is gone" }
        return engine.substring(start, engine.indexOf("\n        }", start))
    }

    @Test
    fun `every place that starts the Canvas loop asks the rule`() {
        assertTrue(engine.contains("GlLifecyclePolicy.canvasLoopMayRun(canvasFallback, hasSurface, hasGlThread = glThread != null, destroyed = destroyed)"))
        val starts = Regex("""handler\.post\(drawRunnable\)""").findAll(engine).count()
        val guarded = listOf(
            body("private fun onFirstFrameAllowed()").contains("drawing && renderer != null && canvasLoopMayRun()"),
            body("override fun onVisibilityChanged(").contains("if (drawing && canvasLoopMayRun()) {"),
            body("private fun switchToCanvasFallback()").contains("if (drawing && canvasLoopMayRun()) handler.post(drawRunnable)"),
            body("override fun onSurfaceCreated(").contains("if (drawing && canvasLoopMayRun()) {"),
        )
        assertTrue("an unguarded start of the Canvas loop: $guarded", guarded.all { it })
        assertEquals("the four starts, and no other", 4, starts)
    }

    /**
     * **What the render thread leaves in its queue is run before the `Canvas` draws.** The switch keeps the same renderer, so a
     * setting or a forecast queued for the render thread and not run yet would be lost to it, while the engine holds it as
     * applied. After [GlRenderThread.shutdown], from which that thread takes no more of them, and before the engine lets the
     * thread go: until then a redraw one of them asks for does nothing ([PaperWallpaperService]'s `requestRedraw`), so no
     * frame is drawn with only some of them applied, or at the old size.
     */
    @Test
    fun `the switch to Canvas runs what the render thread had left`() {
        val lines = body("private fun switchToCanvasFallback()").lines().map { it.trim() }
        val first = lines.indexOf("val gl = glThread")
        assertTrue("the thread is kept to be asked", first > 0)
        assertEquals(listOf("val gl = glThread", "gl?.shutdown()", "gl?.runWhatIsLeft()", "glThread = null"), lines.subList(first, first + 6).filter { !it.startsWith("//") })
        val thread = File("src/main/kotlin/com/paperscrape/livewallpaper/engine/GlRenderThread.kt").readText()
        assertTrue("the loop goes on taking events after the exit", thread.contains("while (leftBehind || !exitRequested) {"))
        assertTrue("what is left is not taken after the exit", thread.contains("fun runWhatIsLeft() = drainEvents(leftBehind = true)"))
    }

    /**
     * The platform hides and destroys an engine in one go when the wallpaper is taken away: the render thread, told to exit
     * before it came to the save the first queued, saves the scene's place and buildings on its way out. Only an engine
     * destroyed asks it: on a switch to `Canvas` the renderer goes on, on another thread.
     */
    @Test
    fun `an engine destroyed saves its scene as the render thread ends`() {
        assertTrue(engine.contains("glThread?.shutdown(last = { renderer?.saveScenePosition() })"))
        val thread = File("src/main/kotlin/com/paperscrape/livewallpaper/engine/GlRenderThread.kt").readLines().map { it.trim() }
        val loop = thread.indexOf("loop()")
        assertEquals("after the loop, before the context goes", listOf("try {", "loop()", "last?.run()", "} finally {"), thread.subList(loop - 1, loop + 3))
        val stop = thread.indexOf("fun shutdown(last: Runnable? = null) {")
        assertEquals("set before the exit is asked", listOf("this.last = last", "exitRequested = true", "wake()"), thread.subList(stop + 1, stop + 4))
    }

    @Test
    fun `a Canvas frame without a surface locks nothing and schedules no next one`() {
        val draw = body("private fun drawFrame()")
        val guard = draw.indexOf("if (!canvasLoopMayRun() || holder.surface?.isValid != true) {")
        assertTrue("the guard is missing", guard > 0)
        assertTrue("the guard comes before lockCanvas", guard < draw.indexOf("holder.lockCanvas()"))
        assertTrue(draw.substring(guard, draw.indexOf("}", guard)).contains("handler.removeCallbacks(drawRunnable)"))
    }

    @Test
    fun `GL taking the surface stops a Canvas loop started before it, and the surface keeps the count`() {
        assertTrue(body("private fun startGlThread(").contains("handler.removeCallbacks(drawRunnable)"))
        assertTrue(body("override fun onSurfaceCreated(").contains("changingOnScreen { hasSurface = true }"))
        assertTrue(body("override fun onSurfaceDestroyed(").contains("changingOnScreen { hasSurface = false }"))
        assertTrue(body("private fun switchToCanvasFallback()").contains("GlLifecyclePolicy.mayFallBackToCanvas(alreadyCanvas = canvasFallback, destroyed = destroyed)"))
    }
}
