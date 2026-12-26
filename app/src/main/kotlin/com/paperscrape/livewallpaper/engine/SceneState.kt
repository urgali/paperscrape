package com.paperscrape.livewallpaper.engine

/**
 * **The scene's seed and position, kept** (decisions 143 and 148). The seed is drawn at random the first time the scene is
 * drawn on a phone and never changes; every stretch of every layer is salted from it ([SceneSalt.stretchSalt]), so the scene
 * is not the same for everyone with a theme. The position is the scene's drift ([PaperRenderer]'s `continuousScrollAccum`):
 * saved every 30 s of scene and whenever the wallpaper is hidden, read by every new renderer, so the screen coming on,
 * another theme, a restart of the app or the phone and an update all go on from where the scene was (at most half a minute
 * of scene lost to a sudden end of the process).
 *
 * Both live in a file of the app's own ([FILE], in `files/`), never in the settings' store: so they are in no backup
 * (`AppBackup` writes the store's named settings) and in no theme's file. A phone restored from a backup, a first install
 * or an update from a release without such a file has none: its scene starts with a new seed at position 0.
 *
 * The file is read once a process ([load], off the frame), bounded ([com.paperscrape.livewallpaper.prefs.BoundedImport]); a
 * file that does not read as a seed starts a new scene. It is written by a thread of its own ([writer]), which the drawing
 * thread wakes ([save]): the drawing thread allocates nothing and touches no file. The file is written only when what it
 * would hold differs from what it was last written or read with: a scene that does not move (Scroll speed 0) leaves it as it is.
 * The buildings that stand at that place are kept beside it, in a file of their own that the same thread writes ([SceneStreets]).
 */
object SceneState {
    /** The file, in the app's `files/`: `seed=<int>` and `position=<double>`, a line each. */
    const val FILE = "scene_state.txt"

    @Volatile private var dir: java.io.File? = null

    /** The scene's seed: never 0 once [load] has run. */
    @Volatile var seed: Int = 1
        private set

    /** The scene's drift, in the units of `PaperRenderer.scrollProgress`, as last read or saved. */
    @Volatile var position: Double = 0.0
        private set

    @Volatile private var loaded = false

    /**
     * The street's stretch under the middle of the wallpaper's screen, written by the renderer each frame (an int, nothing
     * allocated), read by the gallery's cards (decision 149). Not kept in the file: after [load], the one under the middle at
     * the kept position and the parallax's default strength.
     */
    @Volatile var shownStretch: Int = 0

    /** The street's stretch under the middle of the screen at drift [position], the hills' parallax [parallax] (strength in). */
    fun stretchAt(position: Double, parallax: Double): Int = kotlin.math.floor((0.5 + position * parallax) / 2.0).toInt()

    /**
     * Reads the file, once a process; writes it with a new seed when there is none. With [SceneRandom.sceneSeed] set (the
     * instrumented tests) the seed is that one and the position 0, and no file is read or written.
     */
    fun load(context: android.content.Context) {
        if (loaded) return
        loadFrom(context.filesDir)
    }

    /** [load] from the folder [files] (the app's `files/`): the JVM tests give a folder of their own. */
    internal fun loadFrom(files: java.io.File) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val fixed = SceneRandom.sceneSeed
            if (fixed != null) {
                seed = fixed
                position = 0.0
                shownStretch = stretchAt(0.0, PaperRenderer.HILL_PARALLAX.toDouble())
                loaded = true
                return
            }
            dir = files
            val text = runCatching { readFile(java.io.File(files, FILE)) }.getOrNull()
            val read = text?.let { parseText(it) }
            if (read != null) {
                seed = read.first
                position = read.second
                // What the file holds, when it holds exactly what [write] would write for it: the same scene saved again
                // writes nothing.
                if (text == contents(read.first, read.second)) synchronized(writeLock) { remember(read.first, read.second) }
            } else {
                seed = SceneSalt.mix(java.security.SecureRandom().nextInt())
                position = 0.0
                write(seed, position)
            }
            shownStretch = stretchAt(position, PaperRenderer.HILL_PARALLAX.toDouble())
            loaded = true
            val _ = writer
        }
    }

    /**
     * The seed and the position in [f], or null when it is missing, longer than 4 096 characters, or holds no seed that is a
     * whole number other than 0 or a position that is a finite number.
     */
    internal fun parse(f: java.io.File): Pair<Int, Double>? = readFile(f)?.let { parseText(it) }

    /** The text of [f], or null when it is missing or longer than 4 096 characters. */
    private fun readFile(f: java.io.File): String? {
        if (!f.isFile) return null
        return f.bufferedReader().use { com.paperscrape.livewallpaper.prefs.BoundedImport.readBounded(it, limit = 4096) }
    }

    /** The seed and the position in a file's [text], as [parse]. */
    private fun parseText(text: String): Pair<Int, Double>? {
        var s: Int? = null
        var p: Double? = null
        for (line in text.lines()) {
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val value = line.substring(eq + 1).trim()
            when (line.substring(0, eq).trim()) {
                "seed" -> s = value.toIntOrNull()
                "position" -> p = value.toDoubleOrNull()
            }
        }
        val seedRead = s ?: return null
        if (seedRead == 0) return null
        val positionRead = p?.takeIf { it.isFinite() } ?: 0.0
        return seedRead to positionRead
    }

    /** For the tests (JVM and instrumented): a scene's seed and position, as a file would have given them. */
    internal fun setForTest(seed: Int, position: Double) {
        this.seed = seed
        this.position = position
        loaded = true
    }

    /** For the JVM tests: as a new process, nothing read yet, no folder and nothing known of the file. */
    internal fun forgetForTest() {
        synchronized(this) {
            loaded = false
            dir = null
            seed = 1
            position = 0.0
            synchronized(writeLock) { known = false }
        }
    }

    /**
     * For the JVM tests: the seed [s] and the position [p] (the scene's own, unless given) written now, on the caller's
     * thread, as the writer would.
     */
    internal fun writeNowForTest(s: Int = seed, p: Double = position) = write(s, p)

    /**
     * The scene's position [p] to keep. Called on the drawing thread: it sets the value and wakes the writer, nothing
     * allocated, no file touched.
     */
    fun save(p: Double) {
        position = p
        if (dir == null) return
        pending.set(true)
        java.util.concurrent.locks.LockSupport.unpark(writer)
    }

    private val pending = java.util.concurrent.atomic.AtomicBoolean(false)

    /** The writer: asleep until a position is to be written, then hands it to [write], which writes the file when it changes. */
    private val writer: Thread by lazy {
        Thread({
            while (true) {
                if (pending.getAndSet(false)) {
                    write(seed, position)
                    SceneStreets.write()
                } else {
                    java.util.concurrent.locks.LockSupport.park()
                }
            }
        }, "PaperScrapeSceneState").also { it.isDaemon = true; it.start() }
    }

    /**
     * Writes the file whole to a temporary one and renames it, unless the file already holds the seed [s] and the position
     * [p] (the same seed, the same bits of the position: `-0.0` is not `0.0`, as their texts differ; every NaN writes the
     * same text). One write at a time ([writeLock]): the writer's and another thread's (the first [load], a test) never
     * share the temporary file. A write that fails, or a temporary file not renamed, leaves nothing known: the next one
     * writes.
     */
    private fun write(s: Int, p: Double) {
        val d = dir ?: return
        synchronized(writeLock) {
            if (known && s == knownSeed && p.toBits() == knownPositionBits) return
            known = false
            val written = runCatching {
                val tmp = java.io.File(d, "$FILE.tmp")
                tmp.writeText(contents(s, p))
                tmp.renameTo(java.io.File(d, FILE))
            }.getOrDefault(false)
            if (written) remember(s, p)
        }
    }

    /** The file's text for the seed [s] and the position [p]. */
    private fun contents(s: Int, p: Double): String = "seed=$s\nposition=$p\n"

    /** The file holds the seed [s] and the position [p]. Under [writeLock]. */
    private fun remember(s: Int, p: Double) {
        knownSeed = s
        knownPositionBits = p.toBits()
        known = true
    }

    private val writeLock = Any()

    /** What the file holds, as last written or read ([known]); read and changed under [writeLock] only. */
    private var known = false
    private var knownSeed = 0
    private var knownPositionBits = 0L
}
