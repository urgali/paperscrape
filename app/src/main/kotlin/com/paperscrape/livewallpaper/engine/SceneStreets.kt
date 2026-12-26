package com.paperscrape.livewallpaper.engine

import com.paperscrape.livewallpaper.prefs.BoundedImport
import java.io.File

/**
 * **The buildings of the streets, kept beside the scene's place** ([SceneState], decisions 60, 146, 148 and 169). Which shape a
 * house has, which building stands in a place and which crown a tower wears are the dice's ([BuildingDice]), and a roll
 * depends on what stood around it and on how many came before: rolled again from the same seed, a street comes out another.
 * So the values the dice holds are kept, those of each of the last [THEMES] themes drawn, and a new dice of a theme starts
 * from its own: the phone started again, the app updated, another theme and back show the buildings they showed.
 *
 * In memory they are the process's; in a file of the app's own ([FILE], in `files/`) they are the next one's. The file is
 * read once a process ([load], off the frame) and written by [SceneState]'s writer, only when a building has changed. It
 * begins with the scene's seed: one of another seed is another scene's, and is not read. It is in no backup and in no
 * theme's file, as the scene's place is not.
 *
 * The drawing thread hands the values over ([remember]) every 30 s of scene, when the wallpaper is hidden and when the theme
 * changes: into arrays made with the street, nothing allocated.
 */
internal object SceneStreets {
    /** The file, in the app's `files/`: `seed=<int>`, then a line a theme, the last drawn first: `<key>=<slot,copy,population,value;...>`. */
    const val FILE = "scene_streets.txt"

    /** How many themes' streets are kept. */
    const val THEMES = 16

    /** How many buildings of a theme are kept: four stretches (`EndlessStreet.RING`) of 64, both rows. */
    const val BUILDINGS = 256

    private const val SPARE = 2

    /** The numbers a building is kept in: its slot in the dice, its copy (the stretch), its population and its value. */
    const val NUMBERS = 4

    /** The longest file read: [THEMES] full streets, with room. */
    private const val LIMIT = 200_000

    /** A theme's buildings: [data] holds [count] of them, [NUMBERS] numbers each. */
    private class Street(val key: Int) {
        val data = IntArray(BUILDINGS * NUMBERS)
        var count = 0
    }

    /**
     * The streets, the last made or kept first, [SPARE] more than are written: a theme's street made and never drawn (an engine
     * is born with the default theme's) puts none of the others out. With [changed], read and changed under [lock].
     */
    private val streets = ArrayList<Street>()
    private var changed = false
    private val lock = Any()

    @Volatile private var dir: File? = null
    @Volatile private var loaded = false

    /** The drawing thread's hand-over ([remember]), made once. */
    private val scratch = IntArray(BUILDINGS * NUMBERS)

    /** A theme's key: its id's hash, whose value the Java language specifies. */
    private fun keyOf(themeId: String): Int = themeId.hashCode()

    /**
     * Reads the file, once a process, after [SceneState.load]. With the seed fixed ([SceneRandom.sceneSeed], the instrumented
     * tests) nothing is read or kept: a street starts from an empty dice, whatever was drawn before it.
     */
    fun load(context: android.content.Context) {
        if (loaded || SceneRandom.sceneSeed != null) return
        loadFrom(context.filesDir)
    }

    /** [load] from the folder [files] (the app's `files/`): the tests give a folder of their own. */
    fun loadFrom(files: File) {
        synchronized(lock) {
            if (loaded) return
            val text = runCatching {
                File(files, FILE).takeIf { it.isFile }?.bufferedReader()?.use { BoundedImport.readBounded(it, limit = LIMIT) }
            }.getOrNull()
            streets.clear()
            if (text != null) parse(text, SceneState.seed, streets)
            changed = false
            dir = files
            loaded = true
        }
    }

    /** Gives [dice], new and drawn by nobody yet, the buildings theme [themeId]'s street had. Allocates: a street is being made. */
    fun recall(themeId: String, dice: BuildingDice) {
        if (!loaded) return
        synchronized(lock) {
            val s = streetOf(keyOf(themeId))
            dice.take(s.data, s.count)
        }
    }

    /** Keeps the buildings [dice] holds as theme [themeId]'s. On the drawing thread: nothing allocated for a street [recall] made. */
    fun remember(themeId: String, dice: BuildingDice) {
        if (!loaded) return
        synchronized(lock) {
            val n = dice.keep(scratch)
            if (n == 0) return
            val s = streetOf(keyOf(themeId))
            var same = n == s.count
            var i = 0
            while (same && i < n * NUMBERS) {
                same = s.data[i] == scratch[i]
                i++
            }
            if (same) return
            System.arraycopy(scratch, 0, s.data, 0, n * NUMBERS)
            s.count = n
            changed = true
        }
    }

    /** The street of [key], first in the list from now; a new one puts the one drawn longest ago out. Under [lock]. */
    private fun streetOf(key: Int): Street {
        for (i in 0 until streets.size) {
            val s = streets[i]
            if (s.key != key) continue
            if (i > 0) {
                streets.removeAt(i)
                streets.add(0, s)
            }
            return s
        }
        while (streets.size >= THEMES + SPARE) streets.removeAt(streets.size - 1)
        return Street(key).also { streets.add(0, it) }
    }

    /**
     * Writes the file when a building has changed since it was read or written: whole to a temporary one, then renamed. On
     * [SceneState]'s writer. A write that fails is tried again at the next change of place saved.
     */
    fun write() {
        val d = dir ?: return
        val text = synchronized(lock) {
            if (!changed) return
            changed = false
            contents(SceneState.seed)
        }
        val written = runCatching {
            val tmp = File(d, "$FILE.tmp")
            tmp.writeText(text)
            tmp.renameTo(File(d, FILE))
        }.getOrDefault(false)
        if (!written) synchronized(lock) { changed = true }
    }

    /** The file's text. Under [lock]. */
    private fun contents(seed: Int): String = buildString {
        append("seed=").append(seed).append('\n')
        for (s in streets.filter { it.count > 0 }.take(THEMES)) {
            append(s.key).append('=')
            for (i in 0 until s.count * NUMBERS) {
                if (i > 0) append(if (i % NUMBERS == 0) ';' else ',')
                append(s.data[i])
            }
            append('\n')
        }
    }

    /** Adds to [into] the streets of a file's [text] for the scene of [seed]; a line that does not read is left out. */
    private fun parse(text: String, seed: Int, into: MutableList<Street>) {
        val lines = text.lines()
        if (lines.first().trim() != "seed=$seed") return
        for (line in lines.drop(1)) {
            if (into.size >= THEMES) return
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val key = line.substring(0, eq).toIntOrNull() ?: continue
            val numbers = line.substring(eq + 1).split(';', ',').map { it.toIntOrNull() }
            if (numbers.size % NUMBERS != 0 || numbers.size > BUILDINGS * NUMBERS || numbers.any { it == null } || into.any { it.key == key }) continue
            into += Street(key).also { s ->
                for (i in numbers.indices) s.data[i] = numbers[i]!!
                s.count = numbers.size / NUMBERS
            }
        }
    }

    /** For the tests: as a new process, nothing read yet and nothing kept. */
    fun forgetForTest() {
        synchronized(lock) {
            loaded = false
            dir = null
            streets.clear()
            changed = false
        }
    }
}
