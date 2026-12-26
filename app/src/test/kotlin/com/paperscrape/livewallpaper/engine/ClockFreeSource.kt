package com.paperscrape.livewallpaper.engine

import java.io.File

/**
 * Whether a source file can read a clock: what a "does not depend on the clock" test has to look at.
 *
 * Calling the rule, sleeping 5 ms and calling it again proves nothing: a rule that reads the clock
 * through anything coarser than 5 ms -- the second, the minute, the day, which is how a scene rule
 * would read it -- gives the same answer twice. The clock is an input the rule cannot have if its
 * file never names one, and the file's text can show that; so the tests read the file (comments
 * stripped, so a KDoc explaining why the rule is clock-free does not count against it).
 */
internal object ClockFreeSource {

    private val CLOCK = Regex(
        """currentTimeMillis|nanoTime|elapsedRealtime|uptimeMillis|SystemClock|\bCalendar\b|""" +
            """\bInstant\b|\bLocalDate|\bLocalTime|\bZonedDateTime\b|\bClock\.|java\.util\.Date""",
    )

    /** Every clock the file at [path] (under `livewallpaper/`) names outside its comments. */
    fun clockReadsIn(path: String): List<String> {
        val code = source(path)
            .replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), " ")
            .replace(Regex("""//[^\n]*"""), " ")
        return CLOCK.findAll(code).map { it.value }.toList()
    }

    private fun source(path: String): String {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/kotlin/com/paperscrape/livewallpaper/$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("could not locate $path")
    }
}
