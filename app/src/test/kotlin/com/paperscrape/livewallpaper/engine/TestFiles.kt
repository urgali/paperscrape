package com.paperscrape.livewallpaper.engine

import com.paperscrape.livewallpaper.R
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/**
 * The files the JVM tests read from the tree: the app module's sources and sprites, and the repository's `tools/`.
 *
 * Gradle runs the unit tests with the module directory as the working directory, but that is a default rather than a
 * guarantee, so [locate] walks up from wherever the run started, trying each directory and its `app/`, instead of assuming
 * a fixed depth. A module path is written from the module (`src/main/...`), a repository path from its root (`tools/...`).
 */
internal object TestFiles {

    /** The file or folder at [path], under the working directory or one of its parents, or under its or their `app/`. */
    fun locate(path: String): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, prefix + path)
                if (candidate.exists()) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("could not locate $path from ${File(".").absolutePath}")
    }

    /** The shipped sprites, `src/main/res/drawable-nodpi`. */
    val drawableDir: File by lazy { locate("src/main/res/drawable-nodpi") }

    /** Every Kotlin source of the app, under `src/main/kotlin`. */
    fun mainSources(): List<File> = locate("src/main/kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    /** A folder of its own under the system's temporary one, gone when the tests' process ends: a store is bound to its first. */
    fun temporaryFolder(name: String): File =
        kotlin.io.path.createTempDirectory(name).toFile().also { dir -> Runtime.getRuntime().addShutdownHook(Thread { dir.deleteRecursively() }) }

    /** Every `R.drawable` id to its name, read by reflection: a drawing reported by its file name. */
    val drawableNames: Map<Int, String> by lazy {
        R.drawable::class.java.fields
            .filter { it.type == Int::class.javaPrimitiveType }
            .associate { it.getInt(null) to it.name }
    }

    /**
     * Width and height of the sprite [name], straight out of its PNG's IHDR chunk: bytes 16..19 and 20..23, big-endian, after
     * the 8-byte signature and the chunk's own length and type. No Android or image library is involved, and nothing is
     * decoded.
     */
    fun pngSize(name: String): Pair<Int, Int> {
        val file = File(drawableDir, "$name.png")
        assertTrue("${file.path} does not exist", file.isFile)
        val header = file.inputStream().use { input ->
            val buffer = ByteArray(24)
            assertEquals("${file.name} is too short to be a PNG", 24, input.read(buffer))
            buffer
        }
        fun intAt(offset: Int) = (0 until 4).fold(0) { acc, i ->
            (acc shl 8) or (header[offset + i].toInt() and 0xFF)
        }
        // 0x89504E47 does not fit in a signed Int, so the literal is a Long and has to be narrowed before it can be compared
        // with the four bytes read.
        assertEquals("${file.name} is not a PNG", 0x89504E47.toInt(), intAt(0))
        return intAt(16) to intAt(20)
    }
}
