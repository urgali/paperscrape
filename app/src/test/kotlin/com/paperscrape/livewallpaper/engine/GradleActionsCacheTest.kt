package com.paperscrape.livewallpaper.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **Every `gradle/actions` step of the CI keeps the Gradle state with the open-source cache, `cache-provider: basic`**
 * (decision 168). The action's default cache is a commercial component under Gradle's own Terms of Use; the basic one is
 * MIT-licensed, built on GitHub Actions' own cache, and with it the commercial component is not loaded. So every step that
 * uses `gradle/actions/...` -- `setup-gradle` in the build workflow's jobs, `dependency-submission` in its own workflow --
 * names `cache-provider: basic`, and none names another provider, or `cache-disabled`, which turns the cache off.
 *
 * **The unit tests always run, every one**: that cache (decision 168) also brings back Gradle's local build cache, and with
 * `org.gradle.caching=true` a test task whose inputs match an entry would be taken from it instead of running. So the Gradle
 * command of the build workflow's `test` job, and only that one, carries `--no-build-cache`, and nothing on it turns the build
 * cache back on (`--build-cache`, `org.gradle.caching`); the other jobs keep the build cache, and the libraries stay cached in
 * every job.
 *
 * The workflows are read as text, a step at a time (a `      - ` item and the lines indented under it), with the comments
 * taken out, because no YAML parser is on the unit tests' classpath; `.github/workflows` is an input of the unit tests (the
 * bottom of `app/build.gradle.kts`), so an edit to a workflow runs this again.
 */
class GradleActionsCacheTest {

    @Test
    fun `every gradle actions step keeps the basic cache and no other cache setting`() {
        val found = workflows().flatMap { file -> gradleSteps(file).map { (job, step) -> "${file.name}, job $job" to step } }
        for (name in listOf("android-build.yml", "dependency-submission.yml")) {
            assertTrue(
                "$name has no gradle/actions step; the check would pass over it (found: ${found.map { it.first }})",
                found.any { it.first.startsWith("$name,") },
            )
        }
        val wrong = found.mapNotNull { (where, step) ->
            val providers = values(step, "cache-provider")
            val disabled = values(step, "cache-disabled")
            if (providers == listOf("basic") && disabled.isEmpty()) null
            else "$where: cache-provider $providers, cache-disabled $disabled"
        }
        assertEquals(
            "these gradle/actions steps do not keep the open-source cache alone (cache-provider: basic, no cache-disabled)",
            emptyList<String>(), wrong,
        )
    }

    @Test
    fun `the unit tests job alone runs Gradle without the build cache`() {
        val file = workflows().single { it.name == "android-build.yml" }
        val commands = gradleCommands(file)
        assertEquals(
            "the jobs that run Gradle in ${file.name}",
            listOf("lint", "test", "debug-apk", "release"), commands.keys.toList(),
        )
        val withFlag = commands.mapValues { (_, list) -> list.map { NO_BUILD_CACHE in it.split(Regex("\\s+")) } }
        assertEquals(
            "--no-build-cache on the Gradle command of the test job only (${commands})",
            mapOf(
                "lint" to listOf(false), "test" to listOf(true), "debug-apk" to listOf(false), "release" to listOf(false),
            ),
            withFlag,
        )
        val turnedBackOn = commands.getValue("test").flatMap { it.split(Regex("\\s+")) }
            .filter { it == BUILD_CACHE || it.contains("org.gradle.caching") }
        assertEquals(
            "the test job's Gradle command turns the build cache back on (${commands.getValue("test")})",
            emptyList<String>(), turnedBackOn,
        )
        val elsewhere = workflows().flatMap { other ->
            val lines = other.readLines().map { uncommented(it) }
            lines.filter { it.contains(NO_BUILD_CACHE) && !(other == file && it in commands.getValue("test")) }
                .map { "${other.name}: ${it.trim()}" }
        }
        assertEquals("--no-build-cache outside the test job's Gradle command", emptyList<String>(), elsewhere)
    }

    /**
     * The Gradle commands of [file] (a line with `./gradlew`, its comment taken out), by job, in the order of the jobs; a job
     * that runs no Gradle command is left out.
     */
    private fun gradleCommands(file: File): Map<String, List<String>> {
        val lines = file.readLines().map { uncommented(it) }
        val start = lines.indexOf("jobs:")
        assertTrue("${file.name} has no jobs", start >= 0)
        val result = linkedMapOf<String, MutableList<String>>()
        var job = ""
        for (line in lines.drop(start + 1)) {
            val header = JOB_HEADER.find(line)
            if (header != null) job = header.groupValues[1]
            else if (line.contains("./gradlew")) result.getOrPut(job) { mutableListOf() } += line
        }
        return result
    }

    /**
     * The steps of [file] that use `gradle/actions/...`, each with its job: the step's lines with the comments taken out.
     * A job is a key two spaces in under `jobs:`; a step runs from its `      - ` line through the blank lines and the
     * lines indented under it.
     */
    private fun gradleSteps(file: File): List<Pair<String, List<String>>> {
        val lines = file.readLines().map { uncommented(it) }
        val start = lines.indexOf("jobs:")
        assertTrue("${file.name} has no jobs", start >= 0)
        val result = mutableListOf<Pair<String, List<String>>>()
        var job = ""
        var step: MutableList<String>? = null
        fun close() {
            val done = step
            if (done != null && done.any { USES_GRADLE_ACTIONS.containsMatchIn(it) }) result += job to done
            step = null
        }
        for (line in lines.drop(start + 1)) {
            val header = JOB_HEADER.find(line)
            val open = step
            when {
                header != null -> {
                    close()
                    job = header.groupValues[1]
                }
                line.startsWith("      - ") -> {
                    close()
                    step = mutableListOf(line)
                }
                open != null && (line.isBlank() || line.startsWith("       ")) -> open.add(line)
                else -> close()
            }
        }
        close()
        return result
    }

    /** [line] without its comment: a line that is only a comment becomes empty, a ` #` and what follows it are cut. */
    private fun uncommented(line: String): String =
        if (line.trimStart().startsWith("#")) "" else line.replace(TRAILING_COMMENT, "").trimEnd()

    /** The values [key] is set to in [step], one per line that sets it, quotes taken off. */
    private fun values(step: List<String>, key: String): List<String> {
        val setting = Regex("""^\s*${Regex.escape(key)}:\s*(.*)$""")
        return step.mapNotNull { setting.find(it)?.groupValues?.get(1) }
            .map { it.trim().removeSurrounding("'").removeSurrounding("\"") }
    }

    private fun workflows(): List<File> {
        val found = TestFiles.locate(".github/workflows").listFiles()
            ?.filter { it.name.endsWith(".yml") || it.name.endsWith(".yaml") }
            ?.sortedBy { it.name }
            ?: emptyList()
        assertTrue("no workflow files found; every assertion here would pass over nothing", found.isNotEmpty())
        return found
    }

    private companion object {
        /** A step's `uses:` naming one of the `gradle/actions` actions, on the step's `- ` line or under it. */
        val USES_GRADLE_ACTIONS = Regex("""^\s*(- )?uses:\s*["']?gradle/actions/""")

        /** A job's key: two spaces in, alone on its line. */
        val JOB_HEADER = Regex("""^  ([A-Za-z0-9_-]+):$""")

        /** Gradle's option that leaves its build cache unused for the run. */
        const val NO_BUILD_CACHE = "--no-build-cache"

        /** Gradle's option that turns its build cache on for the run, over `--no-build-cache` when it comes after it. */
        const val BUILD_CACHE = "--build-cache"

        /** A YAML comment after a value: a `#` after white space, to the end of the line. */
        val TRAILING_COMMENT = Regex("""\s+#.*$""")
    }
}
