package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The GL lifecycle rules, driven as a state machine rather than watched on a device.
 *
 * A wallpaper surface is destroyed and recreated at the framework's discretion, and the sequence
 * that exposes both defects these rules prevent -- destroy, create, destroy, create -- is one no gesture on
 * an emulator reliably produces. Driving the decision directly is what makes "after N cycles
 * nothing has grown" a statement a test can make at all.
 *
 * No thread is started and no clock is read: these are pure functions, so the whole cycle is
 * arithmetic.
 */
class GlLifecyclePolicyTest {

    /**
     * A stand-in for the engine's own bookkeeping: how many render threads it has built, and
     * whether one is currently live. Exactly the two facts the one-thread-per-engine rule is about.
     */
    private class EngineModel(var canvasFallback: Boolean = false) {
        var threadsCreated = 0
        var hasThread = false
        var surfacesAttached = 0

        fun surfaceCreated() {
            when (GlLifecyclePolicy.surfaceCreated(hasThread, canvasFallback)) {
                GlLifecyclePolicy.SurfaceAction.START_THREAD -> {
                    threadsCreated++
                    hasThread = true
                    surfacesAttached++
                }
                GlLifecyclePolicy.SurfaceAction.REUSE_THREAD -> surfacesAttached++
                GlLifecyclePolicy.SurfaceAction.NO_GL -> Unit
            }
        }

        /** The surface goes; the thread does not: only the engine's destruction, or GL given up ([glGivenUp]), ends its life. */
        fun surfaceDestroyed() = Unit

        /** GL is over for this engine: the thread is shut down and never replaced. */
        fun glGivenUp() {
            hasThread = false
            canvasFallback = true
        }
    }

    /**
     * The render thread's own view of its EGL surface, driven the way the loop drives it.
     *
     * The holder is deliberately *not* what decides reuse here, because that is exactly the
     * mistake: the render thread reads a holder, not a history, and a replacement that arrived
     * while it was busy looks identical to the window it was already drawing into.
     */
    private class EglModel {
        var hasEglSurface = false
        var stale = false
        var surfacesBuilt = 0

        /** The engine, on the main thread: the window is going away. */
        fun windowDestroyed() {
            stale = true
        }

        /** One pass of `ensureEglSurface`. */
        fun ensureSurface() {
            if (!GlLifecyclePolicy.mayReuseEglSurface(hasEglSurface, stale)) destroySurface()
            if (hasEglSurface) return
            hasEglSurface = true
            surfacesBuilt++
        }

        /** `destroyEglSurface`, which clears the flag whether or not there was a surface. */
        fun destroySurface() {
            stale = false
            hasEglSurface = false
        }
    }

    // ------------------------------------------------------------------ one render thread per engine

    /**
     * The defect, stated as the thing that must not happen: one render thread per *surface*.
     *
     * A destroy/create cycle that built another `GlRenderThread`, with nothing stopping the
     * previous one, would abandon a thread, an EGL context and every uploaded texture per
     * cycle, for the life of the process. Growth is what the leak looks like, so the count is
     * held after 1, 5, 20, 50 and 100 cycles, not only at one endpoint.
     */
    @Test
    fun `repeated surface cycles build exactly one render thread`() {
        for (cycles in listOf(1, 5, 20, 50, 100)) {
            val engine = EngineModel()
            engine.surfaceCreated()
            repeat(cycles) {
                engine.surfaceDestroyed()
                engine.surfaceCreated()
            }
            assertEquals("after $cycles cycles: a surface cycle must not cost a render thread", 1, engine.threadsCreated)
            assertEquals("after $cycles cycles: every surface must still be attached to it", cycles + 1, engine.surfacesAttached)
            assertTrue(engine.hasThread)
        }
    }

    @Test
    fun `the first surface is what starts the thread`() {
        assertEquals(
            GlLifecyclePolicy.SurfaceAction.START_THREAD,
            GlLifecyclePolicy.surfaceCreated(hasThread = false, canvasFallback = false),
        )
    }

    @Test
    fun `a later surface reuses the thread that already owns this engine's GL`() {
        assertEquals(
            GlLifecyclePolicy.SurfaceAction.REUSE_THREAD,
            GlLifecyclePolicy.surfaceCreated(hasThread = true, canvasFallback = false),
        )
    }

    /** Once GL is out of the picture the Canvas loop owns drawing, and no thread is built. */
    @Test
    fun `in canvas fallback no render thread is ever started`() {
        val engine = EngineModel(canvasFallback = true)
        repeat(10) {
            engine.surfaceCreated()
            engine.surfaceDestroyed()
        }
        assertEquals(0, engine.threadsCreated)
        assertFalse(engine.hasThread)
        assertEquals(
            GlLifecyclePolicy.SurfaceAction.NO_GL,
            GlLifecyclePolicy.surfaceCreated(hasThread = false, canvasFallback = true),
        )
        // Even with a thread still around, the fallback decision wins: it is the one that stopped GL.
        assertEquals(
            GlLifecyclePolicy.SurfaceAction.NO_GL,
            GlLifecyclePolicy.surfaceCreated(hasThread = true, canvasFallback = true),
        )
    }

    // ------------------------------------------------------------------ context rebuilds

    /**
     * A device that never managed a frame ends GL at its first failure, with no rebuild.
     *
     * A failure after a frame is worth a rebuild, up to the bound below: latching the engine into the
     * Canvas fallback at the first of them would end GL over one unlucky frame.
     */
    @Test
    fun `a context that never worked is not rebuilt`() {
        assertFalse(GlLifecyclePolicy.shouldRebuildContext(hadWorkingContext = false, rebuildsSoFar = 0))
        assertFalse(GlLifecyclePolicy.shouldRebuildContext(hadWorkingContext = false, rebuildsSoFar = 2))
    }

    /**
     * **Four incidents days apart do not end GL; four in a row still do.**
     *
     * An engine lives as long as the wallpaper stays set -- days -- and has one render thread for all of it: a rotation,
     * an unlock or the wallpaper picker gives the thread a new surface ([GlLifecyclePolicy.SurfaceAction.REUSE_THREAD])
     * and builds no engine. A budget never given back would make the fourth GL incident of the wallpaper's whole
     * life -- a driver reset, a window gone the instant before `onSurfaceDestroyed` -- the end of GL, and the wallpaper
     * would draw on the Canvas fallback, which costs more, until it is set again. Giving it back needs no timer: a count
     * of the frames drawn since the last rebuild does it, and a GPU that fails at every frame never draws them.
     */
    @Test
    fun `four incidents days apart do not end GL, four in a row still do`() {
        val apart = GlLifecyclePolicy.RebuildBudget()
        repeat(10) { incident ->
            assertTrue("incident ${incident + 1}, ten minutes after the one before, ended GL", apart.rebuildAfterFailure(hadWorkingContext = true))
            repeat(18_000) { apart.frameDrawn() }
        }
        assertEquals(0, apart.rebuilds)

        val inARow = GlLifecyclePolicy.RebuildBudget()
        repeat(GlLifecyclePolicy.MAX_CONTEXT_REBUILDS) {
            assertTrue(inARow.rebuildAfterFailure(hadWorkingContext = true))
            repeat(GlLifecyclePolicy.FRAMES_THAT_RESTORE_THE_BUDGET - 1) { inARow.frameDrawn() }
        }
        assertFalse("a GPU that fails again within the stretch is rebuilt for ever", inARow.rebuildAfterFailure(hadWorkingContext = true))

        val everyFrame = GlLifecyclePolicy.RebuildBudget()
        var rebuilt = 0
        repeat(100) { if (everyFrame.rebuildAfterFailure(hadWorkingContext = true)) rebuilt++ }
        assertEquals("a GPU that fails at every frame", GlLifecyclePolicy.MAX_CONTEXT_REBUILDS, rebuilt)

        assertFalse("a context that never worked", GlLifecyclePolicy.RebuildBudget().rebuildAfterFailure(hadWorkingContext = false))
    }

    /** The stretch is counted from the last rebuild, so it is given back exactly when the stretch is complete. */
    @Test
    fun `the budget comes back after the stretch of frames and not a frame before`() {
        val budget = GlLifecyclePolicy.RebuildBudget()
        assertTrue(budget.rebuildAfterFailure(hadWorkingContext = true))
        assertTrue(budget.rebuildAfterFailure(hadWorkingContext = true))
        repeat(GlLifecyclePolicy.FRAMES_THAT_RESTORE_THE_BUDGET - 1) { budget.frameDrawn() }
        assertEquals(2, budget.rebuilds)
        budget.frameDrawn()
        assertEquals(0, budget.rebuilds)
        assertTrue("the stretch is longer than a GPU that keeps failing lasts", GlLifecyclePolicy.FRAMES_THAT_RESTORE_THE_BUDGET >= 100)
    }

    /** The surface's size travels in one value, so a width is never read with another surface's height. */
    @Test
    fun `a surface size is read back as it was written`() {
        for (width in intArrayOf(0, 1, 360, 720, 1080, 1440, 4096, Int.MAX_VALUE)) {
            for (height in intArrayOf(0, 1, 800, 1440, 2424, 3200, 8192, Int.MAX_VALUE)) {
                val size = GlLifecyclePolicy.surfaceSize(width, height)
                assertEquals(width, GlLifecyclePolicy.surfaceWidth(size))
                assertEquals(height, GlLifecyclePolicy.surfaceHeight(size))
            }
        }
        assertEquals(0L, GlLifecyclePolicy.surfaceSize(0, 0))
    }

    /** A context that has drawn is worth rebuilding: the hardware has already proved it can. */
    @Test
    fun `a context that worked is rebuilt, up to the bound`() {
        for (attempt in 0 until GlLifecyclePolicy.MAX_CONTEXT_REBUILDS) {
            assertTrue(
                "rebuild $attempt should be allowed",
                GlLifecyclePolicy.shouldRebuildContext(hadWorkingContext = true, rebuildsSoFar = attempt),
            )
        }
    }

    /** And bounded: a GPU that is not coming back must not keep a render thread spinning. */
    @Test
    fun `rebuilding gives up after the bound`() {
        assertFalse(
            GlLifecyclePolicy.shouldRebuildContext(
                hadWorkingContext = true,
                rebuildsSoFar = GlLifecyclePolicy.MAX_CONTEXT_REBUILDS,
            ),
        )
        assertFalse(GlLifecyclePolicy.shouldRebuildContext(hadWorkingContext = true, rebuildsSoFar = 99))
        assertTrue("the bound has to actually allow retries", GlLifecyclePolicy.MAX_CONTEXT_REBUILDS > 0)
    }

    // ------------------------------------------------------------------ memory trim

    /**
     * A trim must not touch GL without a current context -- the defect, stated as the rule.
     *
     * Queued as a Runnable, it would run where the loop drains queued work, at the top: before any
     * context is current, and in the surface-gone branch immediately after the context has been
     * unbound. This drives the rule through the loop's passes in their order: two with no window,
     * where the loop leaves the request pending and the rule, asked, says no; then a prepared frame,
     * where the loop asks it with framePrepared true.
     */
    @Test
    fun `a trim asked for with no surface does not run, and is not lost`() {
        var pending = true
        var trimsRun = 0

        // Pass 1 and 2: no window, so no current context and no prepared frame: asked with framePrepared false, the rule says no.
        repeat(2) {
            if (GlLifecyclePolicy.mayApplyTrim(pending, framePrepared = false)) {
                pending = false
                trimsRun++
            }
        }
        assertEquals("a trim ran with no context", 0, trimsRun)
        assertTrue("the request must survive until it can be honoured", pending)

        // Pass 3: a surface is back and a frame prepared, so the context is current.
        if (GlLifecyclePolicy.mayApplyTrim(pending, framePrepared = true)) {
            pending = false
            trimsRun++
        }
        assertEquals(1, trimsRun)

        // And it does not run again on later frames.
        repeat(5) {
            if (GlLifecyclePolicy.mayApplyTrim(pending, framePrepared = true)) trimsRun++
        }
        assertEquals("a consumed trim must not repeat", 1, trimsRun)
    }

    @Test
    fun `no trim requested means no work, with or without a prepared frame`() {
        assertFalse(GlLifecyclePolicy.mayApplyTrim(trimRequested = false, framePrepared = true))
        assertFalse(GlLifecyclePolicy.mayApplyTrim(trimRequested = false, framePrepared = false))
    }

    // ------------------------------------------------------------------ EGL surface ownership

    /**
     * The defect, written as the interleaving that produces it.
     *
     * The engine delivers destroy and create back to back. If the render thread is mid-frame or
     * parked it never runs in between, so it never observes the null holder and the loop's
     * surface-gone branch -- without the ownership check, the only thing that releases the EGL surface
     * on a window swap -- is simply skipped. An `ensureEglSurface` that asked only "do I have a surface?"
     * would say yes, and keep drawing into the window that has gone away.
     */
    @Test
    fun `a window replaced while the render thread was busy does not reuse its EGL surface`() {
        val egl = EglModel()

        // A window, and a frame drawn into it.
        egl.ensureSurface()
        assertEquals(1, egl.surfacesBuilt)

        // Main thread: destroy, then create, with no loop pass in between.
        egl.windowDestroyed()

        // The render thread finally looks. The holder it reads is the *new* one.
        egl.ensureSurface()

        assertEquals("the EGL surface must be rebuilt for the new window", 2, egl.surfacesBuilt)
        assertFalse("and must no longer be marked stale", egl.stale)
    }

    /** The ordinary case must not be spoiled by the ownership check: a live window keeps its surface. */
    @Test
    fun `a window that is still there keeps the surface it already has`() {
        val egl = EglModel()
        egl.ensureSurface()
        repeat(10) { egl.ensureSurface() }
        assertEquals("frames must not rebuild the EGL surface", 1, egl.surfacesBuilt)
    }

    /** N replacements cost exactly N surfaces -- one each, never zero and never accumulating. */
    @Test
    fun `each window replacement costs exactly one EGL surface`() {
        val egl = EglModel()
        egl.ensureSurface()
        repeat(20) {
            egl.windowDestroyed()
            egl.ensureSurface()
        }
        assertEquals(21, egl.surfacesBuilt)
        assertTrue(egl.hasEglSurface)
        assertFalse(egl.stale)
    }

    @Test
    fun `an EGL surface is never reused once its window is gone`() {
        assertFalse(GlLifecyclePolicy.mayReuseEglSurface(hasEglSurface = true, surfaceStale = true))
        assertTrue(GlLifecyclePolicy.mayReuseEglSurface(hasEglSurface = true, surfaceStale = false))
        assertFalse(GlLifecyclePolicy.mayReuseEglSurface(hasEglSurface = false, surfaceStale = false))
    }

    // ------------------------------------------------------------------ teardown

    /**
     * Once GL ownership ends it never restarts: no thread, no work, for the rest of the engine.
     *
     * The two ends are the same one -- `switchToCanvasFallback` and `onDestroy` both shut the
     * thread down and null the field -- and what makes "no ownership remains active" true is that
     * the policy can no longer answer anything but `NO_GL`. Asserted across the transition rather
     * than from a fallback engine that never had a thread, which is what the other fallback test
     * already covers.
     */
    @Test
    fun `once GL ownership ends no later surface can start it again`() {
        val engine = EngineModel()
        engine.surfaceCreated()
        repeat(5) {
            engine.surfaceDestroyed()
            engine.surfaceCreated()
        }
        assertEquals(1, engine.threadsCreated)

        engine.glGivenUp()

        repeat(20) {
            engine.surfaceDestroyed()
            engine.surfaceCreated()
        }
        assertEquals("no thread may be built after GL has been given up", 1, engine.threadsCreated)
        assertFalse("and none may be left owning anything", engine.hasThread)
        assertEquals(
            "every later surface is the Canvas loop's",
            GlLifecyclePolicy.SurfaceAction.NO_GL,
            GlLifecyclePolicy.surfaceCreated(hasThread = false, canvasFallback = true),
        )
    }

    /**
     * **The render loop gives the budget back as it shows frames, and only then.** The budget above comes back only
     * through [GlLifecyclePolicy.RebuildBudget.frameDrawn], so the loop must call it for every frame it swaps to the
     * surface, and for no frame whose `eglSwapBuffers` failed: such a frame showed nothing, and a GPU that failed at
     * every swap would earn its rebuilds back by failing. Read off `GlRenderThread.kt`, comments taken off, whole lines
     * compared: the one call is made on `drawFrame`'s answer, and `drawFrame` answers true only from a swap that went
     * through.
     */
    @Test
    fun `the render loop counts toward the budget only the frames it swapped`() {
        val lines = glRenderThreadSource()
        assertEquals(
            "the one call that gives the budget back, made on the frame's answer",
            listOf("if (drawFrame(frameTime, anchorTickNanos)) rebuildBudget.frameDrawn()"),
            codeOf(lines).filter { it.contains("rebuildBudget.frameDrawn()") },
        )
        val start = lines.indexOfFirst { it.startsWith("    private fun drawFrame(") }
        assertTrue("GlRenderThread draws its frames in drawFrame", start >= 0)
        val drawFrame = codeOf(lines.subList(start, (start until lines.size).first { lines[it] == "    }" } + 1))
        assertEquals("private fun drawFrame(frameTimeNanos: Long, frameTickNanos: Long): Boolean {", drawFrame.first())
        assertEquals(
            "drawFrame answers true for a swap that went through, false after one that failed, and nothing else",
            listOf("if (EGL14.eglSwapBuffers(eglDisplay, eglSurface)) return true", "return false"),
            drawFrame.filter { it.contains("return") },
        )
    }

    /**
     * **A window that goes away while its frame is being prepared is no failure of the GPU's.** On an engine's first frame,
     * with no context that ever worked, counting it would put the wallpaper on the `Canvas` for good; and a rotation takes a
     * window and gives another before the loop looks again, so the holder alone does not tell. The loop reads the count of
     * changes before the holder.
     */
    @Test
    fun `a frame that fails because its window went away or changed is not a failure of the GPU's`() {
        assertTrue("gone", GlLifecyclePolicy.windowChangedMeanwhile(holderGone = true, changed = true))
        assertTrue("gone, the count not seen to move yet", GlLifecyclePolicy.windowChangedMeanwhile(holderGone = true, changed = false))
        assertTrue("replaced by another already", GlLifecyclePolicy.windowChangedMeanwhile(holderGone = false, changed = true))
        assertFalse("the same window: the GPU failed", GlLifecyclePolicy.windowChangedMeanwhile(holderGone = false, changed = false))
        val code = codeOf(glRenderThreadSource())
        val count = code.indexOf("val changesSeen = surfaceChanges")
        assertTrue("the count is read before the holder", count >= 0 && code[count + 1] == "val currentHolder = holder")
        val failed = code.indexOfFirst { it.startsWith("if (!prepareFrame(currentHolder, ") }
        assertEquals(
            listOf(
                "if (GlLifecyclePolicy.windowChangedMeanwhile(holderGone = holder == null, changed = surfaceChanges != changesSeen)) continue",
                "if (!recoverFromFrameFailure()) reportUnavailable()",
            ),
            code.subList(failed + 1, failed + 3),
        )
        assertEquals("a surface given and a surface taken, each counted", 2, code.count { it == "surfaceChanges++" })
    }

    @Test
    fun `a context lost at the swap is a rebuild the budget counts`() {
        // The swap that reports the context lost drops it, and the next pass builds a new one: that is a rebuild like one
        // after a failed prepareFrame, and without the budget a GPU losing its context at every swap would rebuild forever.
        val lines = glRenderThreadSource()
        val start = lines.indexOfFirst { it.trim() == "EGL14.EGL_CONTEXT_LOST -> {" }
        assertTrue("drawFrame handles a lost context", start >= 0)
        val branch = codeOf(lines.subList(start, (start until lines.size).first { lines[it].trim() == "}" } + 1))
        assertEquals(
            "the lost context's branch",
            listOf(
                "EGL14.EGL_CONTEXT_LOST -> {",
                "target.onContextLost()",
                "releaseEgl()",
                "if (!rebuildBudget.rebuildAfterFailure(hadWorkingContext)) reportUnavailable()",
                "}",
            ),
            branch,
        )
    }

    /** `GlRenderThread.kt`, line by line. */
    private fun glRenderThreadSource(): List<String> {
        var dir: java.io.File? = java.io.File(".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val f = java.io.File(dir, prefix + "src/main/kotlin/com/paperscrape/livewallpaper/engine/GlRenderThread.kt")
                if (f.isFile) return f.readLines()
            }
            dir = dir.parentFile
        }
        error("GlRenderThread.kt not found")
    }

    /** [lines] trimmed, with every comment taken off: a line comment cut, a KDoc or block comment line dropped. */
    private fun codeOf(lines: List<String>): List<String> =
        lines.map { it.substringBefore("//").trim() }
            .filterNot { it.startsWith("*") || it.startsWith("/*") }
            .filter { it.isNotEmpty() }
}
