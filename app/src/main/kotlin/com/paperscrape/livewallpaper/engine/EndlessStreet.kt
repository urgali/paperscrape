package com.paperscrape.livewallpaper.engine

import android.content.Context

/**
 * **The endless street** (decisions 143 to 147). Holds the street renderer of every stretch on the screen or scrolled off it
 * and kept until another stretch takes its slot ([keptOffScreen]) -- four at most in the ring, by stretch number modulo
 * [RING] -- and of the ones asked for, built ahead ([ready]): each with its stretch's street ([EndlessStreets]) and
 * the row below the road planned with it ([EndlessNearRow]), and the scene's dice shared by all
 * ([SceneObjectRenderer.endlessDice]): never two buildings alike on the screen, the stretches counted together (decision 60),
 * and a stretch scrolled back onto the screen shows what it showed ([BuildingDice.keepOnReturn], decision 145), unless a
 * stretch of the same slot has been drawn meanwhile, the dice's slots being the ring slot's ([build]). A stretch whose slot
 * another stretch has taken comes back built again: at its first frame its doorways take the hour's numbers,
 * nobody walking, and its bar's tables the hour's state (decision 154).
 *
 * **The next stretch is built before it is needed, on a thread of its own** ([builder], the lowest priority): its street, the
 * masks of the houses in front of its places, its windows and people. The drawing thread asks for a stretch by writing its
 * number and waking the thread ([LockSupport.unpark]), and takes the ready renderer (one reference): nothing allocated. A
 * stretch needed and not ready (the first frames, a jump) is built on the drawing thread and counted ([misses]); one the
 * builder is building at that moment is waited for, and the builder skips one the drawing thread is building: neither builds
 * a stretch the other is building. A street left behind for a new theme, or by a destroyed engine, asks for nothing more
 * ([retire]).
 *
 * **The first frame's stretches are asked for where the street's first frame starts** ([warm]): when the wallpaper starts or
 * the theme changes, the builder works on them while the drawing thread draws the sky, the hills and the artwork it uploads,
 * and the two threads build the two stretches side by side, the builder at the drawing thread's priority until the street's
 * first frame is drawn.
 */
class EndlessStreet(
    private val owner: SceneObjectRenderer,
    private val context: Context,
    private val themeId: String,
    private val accentColor: Int,
    @Volatile private var customization: SceneCustomization,
    private val seed: Int,
) {
    init {
        owner.endlessDice.keepOnReturn = true
    }

    private val ring = arrayOfNulls<SceneObjectRenderer>(RING)
    private val ringCopy = IntArray(RING) { Int.MIN_VALUE }
    /**
     * Each slot's renderer built ahead; it carries its own stretch ([SceneObjectRenderer.endlessStretch]): one reference, no
     * race. A renderer the ring has held is here only while the ring still holds it ([childFor]): out of the ring nothing
     * moves its doorways and tables on.
     */
    private val ready = java.util.concurrent.atomic.AtomicReferenceArray<SceneObjectRenderer?>(RING)
    /** The stretch each slot is asked for, written by the drawing thread, read by the builder's. */
    private val wanted = java.util.concurrent.atomic.AtomicIntegerArray(RING).also { for (i in 0 until RING) it.set(i, Int.MIN_VALUE) }
    private val asked = IntArray(RING) { Int.MIN_VALUE }

    /** This frame's stretches on the screen, left to right, and their renderers ([prepare]). */
    private val frameCopy = IntArray(RING)
    private val frameChild = arrayOfNulls<SceneObjectRenderer>(RING)

    /** The draw loop's cursor into each stretch's list (`SceneObjectRenderer.drawEndless`). */
    val cursor = IntArray(RING)

    /** How many stretches were built on the drawing thread because none was ready; how many in all. */
    @Volatile var misses = 0
        private set
    private val builtCount = java.util.concurrent.atomic.AtomicInteger()
    val built: Int get() = builtCount.get()

    /** How many stretches the last frame showed ([prepare]): [keptOffScreen]'s, and the instrumented tests'. */
    internal var shown = 0
        private set

    /** The first and the last stretch [warm] asked for, for the instrumented tests. */
    internal var warmedFirst = Int.MIN_VALUE
        private set
    internal var warmedLast = Int.MIN_VALUE
        private set

    /** Whether this street's first frame has been drawn ([prepare]): until then its stretches are built in a hurry. */
    @Volatile private var firstShown = false

    /** The stretch the builder's thread is building for this street now, [Int.MIN_VALUE] for none. */
    @Volatile private var building = Int.MIN_VALUE

    /** The stretch the drawing thread is building for itself now, [Int.MIN_VALUE] for none: the builder leaves it alone. */
    @Volatile private var buildingHere = Int.MIN_VALUE

    fun copy(j: Int): Int = frameCopy[j]
    fun child(j: Int): SceneObjectRenderer = frameChild[j]!!

    /**
     * The renderer in ring slot [s] when the frame [prepare] laid out does not show it, else null: a stretch scrolled off
     * the screen and kept for its return, whose doorways and bar's tables the scene's renderer moves on with the frame
     * (decision 154). On the drawing thread, after [prepare]. Nothing allocated.
     */
    fun keptOffScreen(s: Int): SceneObjectRenderer? {
        val r = ring[s] ?: return null
        for (j in 0 until shown) if (frameChild[j] === r) return null
        return r
    }

    /** A new customization: every stretch's renderer takes it (a settings change, not a frame). */
    fun onCustomization(value: SceneCustomization) {
        customization = value
        for (r in ring) r?.customization = value
    }

    /**
     * The stretches the screen can show this frame, each with its renderer, and the one after (in the scroll's direction)
     * and the one before asked for ahead of time. Returns how many there are.
     */
    fun prepare(geom: GroundGeometry, screenWidth: Float): Int {
        val t = geom.tileWidth
        if (t <= 0f) {
            shown = 0
            return 0
        }
        val first = firstOnScreen(geom.shiftXWrapped, t, geom.scrollTileBias, screenWidth)
        val last = lastOnScreen(geom.shiftXWrapped, t, geom.scrollTileBias, screenWidth)
        var n = 0
        var c = first
        // Those the builder is building now come last, so this thread builds the others meanwhile.
        while (c <= last && n < RING) {
            frameCopy[n] = c
            frameChild[n] = if (building == c) null else childFor(c)
            n++
            c++
        }
        for (j in 0 until n) if (frameChild[j] == null) frameChild[j] = childFor(frameCopy[j])
        shown = n
        firstShown = true
        // The one after always; the one before too while the ring has room for both.
        prefetch(last + 1)
        if (n + 2 <= RING) prefetch(first - 1)
        return n
    }

    /**
     * Asks the builder now for the stretches a frame with this ground ([prepare]'s numbers) will show: the street's first
     * frame finds them built or being built.
     */
    fun warm(shiftXWrapped: Float, tileWidth: Float, scrollTileBias: Int, screenWidth: Float) {
        if (tileWidth <= 0f) return
        val first = firstOnScreen(shiftXWrapped, tileWidth, scrollTileBias, screenWidth)
        val last = lastOnScreen(shiftXWrapped, tileWidth, scrollTileBias, screenWidth)
        warmedFirst = first
        warmedLast = last
        var c = first
        while (c <= last && c < first + RING) {
            prefetch(c)
            c++
        }
    }

    private fun childFor(c: Int): SceneObjectRenderer {
        val s = Math.floorMod(c, RING)
        if (ringCopy[s] == c) return ring[s]!!
        // The renderer this stretch puts out of the ring, null for none yet.
        val leaving = ring[s]
        // Written before the builder's stretch is read, as the builder writes its own before reading this one ([serveOnce]):
        // both fields volatile, at least one thread sees the other's, and the two never build one stretch.
        buildingHere = c
        try {
            // One the builder is building now is waited for: it is ready sooner than built again here.
            while (building == c && ready.get(s)?.endlessStretch != c) java.util.concurrent.locks.LockSupport.parkNanos(100_000L)
            val got = ready.get(s)
            if (got != null && got.endlessStretch == c) {
                got.customization = customization
                ring[s] = got
                ringCopy[s] = c
                return got
            }
            misses++
            val r = build(c)
            // Asked for and not started: put where the builder looks before this thread lets go of the stretch, so the
            // builder finds it ready and does not build it again.
            if (wanted.get(s) == c) ready.compareAndSet(s, ready.get(s), r)
            // Not asked for (a jump), the one put out of the ring leaves the renderers built ahead too, where it still is:
            // it comes back built again and takes the hour at its first frame (decision 154). Asked for, the line above
            // has put this one in its place already; and one the builder has just put there is a stretch asked for, never
            // moved on, and stays: the swap fails.
            if (leaving != null) {
                val _ = ready.compareAndSet(s, leaving, null)
                // Nor is it asked for any more, or the builder's next pass would build it again for nobody.
                if (wanted.compareAndSet(s, leaving.endlessStretch, Int.MIN_VALUE)) asked[s] = Int.MIN_VALUE
            }
            ring[s] = r
            ringCopy[s] = c
            return r
        } finally {
            buildingHere = Int.MIN_VALUE
        }
    }

    private fun prefetch(c: Int) {
        val s = Math.floorMod(c, RING)
        if (ringCopy[s] == c || ready.get(s)?.endlessStretch == c || asked[s] == c) return
        asked[s] = c
        wanted.set(s, c)
        java.util.concurrent.locks.LockSupport.unpark(builder)
    }

    /**
     * For the instrumented tests: waits, up to [timeoutMillis], until every stretch asked for ahead is built, as it is on the
     * phone long before the scroll reaches it (a stretch every two screens). Whether it is.
     */
    internal fun awaitReadyForTest(timeoutMillis: Long): Boolean {
        val until = System.nanoTime() + timeoutMillis * 1_000_000L
        while (true) {
            var all = true
            for (s in 0 until RING) {
                val c = wanted.get(s)
                if (c != Int.MIN_VALUE && ready.get(s)?.endlessStretch != c && ringCopy[s] != c) all = false
            }
            if (all) return true
            if (System.nanoTime() > until) return false
            Thread.sleep(1)
        }
    }

    /** For the instrumented tests: the renderer built ahead for stretch [c] ([ready]), or null. No frame calls it. */
    internal fun builtAheadForTest(c: Int): SceneObjectRenderer? = ready.get(Math.floorMod(c, RING))?.takeIf { it.endlessStretch == c }

    /** On the builder's thread: builds every stretch asked for and not ready. Whether it built one. */
    private fun serveOnce(): Boolean {
        var any = false
        for (s in 0 until RING) {
            val c = wanted.get(s)
            if (c == Int.MIN_VALUE || ready.get(s)?.endlessStretch == c) continue
            // Written before the drawing thread's stretch is read ([childFor]): one it is building, or has built, is its own.
            building = c
            try {
                if (buildingHere == c || ready.get(s)?.endlessStretch == c) continue
                // A first frame waits for it: at the drawing thread's priority, not the lowest, or the wait outlasts building it there.
                val hurry = !firstShown
                if (hurry) Thread.currentThread().priority = Thread.NORM_PRIORITY
                try {
                    ready.set(s, build(c))
                } finally {
                    if (hurry) Thread.currentThread().priority = Thread.MIN_PRIORITY
                }
                any = true
            } finally {
                building = Int.MIN_VALUE
            }
        }
        return any
    }

    /** Stretch [c]'s renderer: its street, the row below planned with it, its dice slots and meadow salt. */
    fun build(c: Int): SceneObjectRenderer {
        val salt = SceneSalt.stretchSalt(seed, SceneSalt.LAYER_STREET, c)
        val layout = EndlessStreets.layoutFor(themeId, accentColor, salt)
        if (EndlessStreets.lastFallback) {
            // A stretch whose places' fronts no try freed stands on its least covered try, said in the log.
            val _ = runCatching { android.util.Log.w(TAG, "stretch $c of $themeId: no try freed every front, the least covered stands") }
        }
        val r = SceneObjectRenderer(
            layout, customization, context, themeId,
            deckSeed = 1,
            stretchSalt = salt,
            diceOverride = owner.endlessDice,
            nearPlanOverride = EndlessNearRow.planTogether(layout, SceneSalt.stretchSalt(seed, SceneSalt.LAYER_NEAR, c)),
            endlessCopy = c,
            endlessSeed = seed,
            themePlantsPalms = owner.layoutPlantsPalms,
        )
        r.endlessDiceBase = Math.floorMod(c, RING) * SceneObjectRenderer.ENDLESS_DICE_HALF * 2
        r.endlessGroundSalt = SceneSalt.stretchSalt(seed, SceneSalt.LAYER_GROUND, c) and 0xFFFFF
        r.endlessWarm()
        builtCount.incrementAndGet()
        return r
    }

    /**
     * A street nobody draws any more (a new theme, or its engine destroyed): asks the builder for nothing more and leaves
     * its list, so the first stretches of a new theme's street are not built after the old one's.
     */
    fun retire() {
        for (i in 0 until RING) wanted.set(i, Int.MIN_VALUE)
        serving.removeIf { it.get() === this || it.get() == null }
    }

    // Last, every field above set: from here the builder can serve this street.
    init {
        serving.removeIf { it.get() == null }
        serving.add(java.lang.ref.WeakReference(this))
        java.util.concurrent.locks.LockSupport.unpark(builder)
    }

    companion object {
        const val RING = 4

        /** The first stretch a frame with this ground can show, with three tenths of a screen of margin on the left. */
        private fun firstOnScreen(shiftXWrapped: Float, t: Float, scrollTileBias: Int, screenWidth: Float): Int =
            kotlin.math.ceil((-screenWidth * 0.3f - t - shiftXWrapped) / t).toInt() - scrollTileBias

        /** The last stretch a frame with this ground can show, with three tenths of a screen of margin on the right. */
        private fun lastOnScreen(shiftXWrapped: Float, t: Float, scrollTileBias: Int, screenWidth: Float): Int =
            kotlin.math.floor((screenWidth + screenWidth * 0.3f - shiftXWrapped) / t).toInt() - scrollTileBias
        private const val TAG = "PaperScrapeStretch"

        /**
         * The streets the builder works for: every one alive and not retired (the wallpaper's, a system picker preview's),
         * held weakly so a street dropped without [retire] goes with its renderer.
         */
        private val serving = java.util.concurrent.CopyOnWriteArrayList<java.lang.ref.WeakReference<EndlessStreet>>()

        /** One thread for the scene's stretches, at the lowest priority, asleep until a stretch is asked for. */
        private val builder: Thread by lazy {
            Thread({
                while (true) {
                    var built = false
                    for (ref in serving) {
                        val e = ref.get() ?: continue
                        if (runCatching { e.serveOnce() }.getOrDefault(false)) built = true
                    }
                    if (!built) java.util.concurrent.locks.LockSupport.park()
                }
            }, "PaperScrapeStretches").also { it.isDaemon = true; it.priority = Thread.MIN_PRIORITY; it.start() }
        }
    }
}
