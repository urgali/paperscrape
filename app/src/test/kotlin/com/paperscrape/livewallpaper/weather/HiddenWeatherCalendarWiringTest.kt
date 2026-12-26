package com.paperscrape.livewallpaper.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **The job and the engine keep the hidden hour's job in the calendar by its rules** (decision 163), held on their sources:
 * the job is a `JobService` and the engine a `WallpaperService` inner class, which the JVM cannot build (the reasoning
 * `ServiceWiringTest` gives). A run whose outcome takes the job out finishes first and posts the cancel behind the finish;
 * the engine takes the job out when applied settings stop Live Weather, and puts it back at its loop's first park after a
 * showing and when the screen goes off with no showing left to that loop, not as the picker's preview, only with Live
 * Weather on at the real time and only while PaperScrape is the wallpaper, read as the run reads it. Whole lines, trimmed,
 * comments taken off: a line changed fails here.
 */
class HiddenWeatherCalendarWiringTest {

    private val job: List<String> by lazy { codeLines(source("weather/HiddenWeatherJobService.kt")) }
    private val engine: List<String> by lazy { codeLines(source("engine/PaperWallpaperService.kt")) }

    /**
     * A cancel while it runs would have the phone stop a run whose work is done, and the log say "stopped by the phone"; the
     * phone is told of the finish from the main thread, so the cancel is posted there after `jobFinished`. What the run
     * decided is recorded where it is decided, from nothing at the start of each run.
     */
    @Test
    fun `a run that takes the job out finishes first and posts the cancel behind the finish`() {
        val finished = job.indexOf("jobFinished(params, false)")
        assertTrue("the run finishes", finished > 0)
        assertEquals(
            listOf(
                "jobFinished(params, false)",
                "val decided = outcome",
                "if (decided != null && HiddenWeather.cancelsTheJob(decided)) main.post { HiddenWeatherJobService.cancel(applicationContext, \"after \$decided\") }",
                "}",
                "return true",
            ),
            job.subList(finished, minOf(job.size, finished + 5)),
        )
        assertEquals("one cancel in the job", 1, job.count { it.contains("HiddenWeatherJobService.cancel(") })
        assertTrue("the main thread's handler", "private val main = Handler(Looper.getMainLooper())" in job)
        val launch = job.indexOf("run = scope.launch {")
        assertEquals("each run starts with nothing decided", listOf("outcome = null", "try {"), job.subList(launch + 1, launch + 3))
        val decision = job.indexOf("val decision = decide()")
        assertTrue("the run decides", decision > launch)
        assertEquals("and records what it decided", "outcome = decision.outcome", job[decision + 1])
        assertEquals("and again once no other request is under way", "outcome = now.outcome", job[job.indexOf("val now = decide()") + 1])
        assertEquals("written nowhere else", 3, job.count { it.startsWith("outcome = ") })
    }

    /** The cancel takes out the job's id, says so, and a scheduler that refuses is written in the log, never a crash. */
    @Test
    fun `the cancel takes the job out and a refusal is only logged`() {
        val at = job.indexOf("fun cancel(context: Context, why: String) {")
        assertTrue("the job has a cancel", at > 0)
        assertEquals(
            listOf(
                "fun cancel(context: Context, why: String) {",
                "val scheduler = context.getSystemService(JobScheduler::class.java) ?: return",
                "try {",
                "scheduler.cancel(HiddenWeather.JOB_ID)",
                "Log.i(TAG, \"job: cancelled, \$why\")",
                "} catch (refused: RuntimeException) {",
                "Log.i(TAG, \"job: not cancelled, \${refused.javaClass.simpleName}\")",
                "}",
                "}",
            ),
            job.subList(at, minOf(job.size, at + 9)),
        )
        assertEquals("the scheduler is asked to cancel there alone", 1, job.count { it.contains("scheduler.cancel(") })
    }

    /**
     * **Put back once before the loop's first park after a showing**, after the showing's pass, so its request has its
     * answer kept before the job's run, due at once, reads it: only by an engine that is not the picker's preview, with its
     * first settings applied and Live Weather on at the real time, and only as the wallpaper (`onlyAsTheWallpaper`, the
     * last test). The engine's one place that puts it back is called from there and from the screen going off (the next
     * test); the service's start puts it in too, without reading the wallpaper.
     */
    @Test
    fun `the engine puts the job back at its first park after a showing, not as a preview, with Live Weather on at the real time`() {
        val park = engine.indexOf("if (!onScreen) {")
        assertTrue("the loop parks", park > 0)
        assertEquals(
            listOf(
                "scope.launch {",
                "while (true) {",
                "if (!onScreen && showingsAtPark != showings) {",
                "showingsAtPark = showings",
                "putHiddenWeatherBack()",
                "}",
                "if (!onScreen) {",
                "showingRefresh.offScreen()",
                "weatherWakeUp.receive()",
                "continue",
                "}",
            ),
            engine.subList(maxOf(0, park - 6), minOf(engine.size, park + 5)),
        )
        assertTrue("the count is the engine's, from nothing", "private var showingsAtPark = 0" in engine)
        assertEquals("set there alone", 1, engine.count { it.startsWith("showingsAtPark = ") })
        val putBack = "if (!isPreview && settingsApplied && HiddenWeather.wanted(settings)) " +
            "HiddenWeatherJobService.reconcile(applicationContext, onlyAsTheWallpaper = true)"
        val at = engine.indexOf("private fun putHiddenWeatherBack() {")
        assertTrue("the engine puts the job back in one place", at > 0)
        assertEquals(listOf(putBack, "}"), engine.subList(at + 1, at + 3))
        assertEquals(
            "put back by the service's start and by the engine's one place, nowhere else",
            listOf("HiddenWeatherJobService.reconcile(applicationContext)", putBack),
            engine.filter { it.contains("HiddenWeatherJobService.reconcile(") },
        )
        assertEquals(
            "called by the screen going off and by the loop's park",
            listOf("if (showingsAtPark == showings) putHiddenWeatherBack()", "private fun putHiddenWeatherBack() {", "putHiddenWeatherBack()"),
            engine.filter { it.contains("putHiddenWeatherBack") },
        )
    }

    /**
     * **The screen going off puts the job back** for an engine not on screen since its loop's last park: Live Weather turned
     * on, or the fixed hour taken off, on the settings screen, which hides the wallpaper, and the screen turned off from
     * there. An engine shown since leaves it to its loop's park, after the showing's request. The service's receiver, for
     * every engine, registered with the date's and let go with it.
     */
    @Test
    fun `the screen going off puts the job back for an engine with no showing left to its loop`() {
        val at = engine.indexOf("fun onScreenOff() {")
        assertTrue("the engine hears the screen go off", at > 0)
        assertEquals(listOf("if (showingsAtPark == showings) putHiddenWeatherBack()", "}"), engine.subList(at + 1, at + 3))
        val receiver = engine.indexOf("private val screenOffReceiver = object : BroadcastReceiver() {")
        assertTrue("the service has the receiver", receiver > 0)
        assertEquals(
            listOf("override fun onReceive(context: Context?, intent: Intent?) {", "for (engine in engines) engine.onScreenOff()", "}", "}"),
            engine.subList(receiver + 1, receiver + 5),
        )
        val created = engine.indexOf("override fun onCreate() {")
        val register = "ContextCompat.registerReceiver(this, screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)"
        assertEquals("registered once", 1, engine.count { it == register })
        assertTrue("in the service's onCreate", engine.indexOf(register) in created until engine.indexOf("HiddenWeatherJobService.reconcile(applicationContext)"))
        val destroyed = engine.indexOf("override fun onDestroy() {")
        assertEquals(
            "let go in the service's onDestroy, after the date's",
            "val _ = runCatching { unregisterReceiver(screenOffReceiver) }",
            engine[engine.indexOf("val _ = runCatching { unregisterReceiver(dateReceiver) }") + 1],
        )
        assertTrue(engine.indexOf("val _ = runCatching { unregisterReceiver(screenOffReceiver) }") in destroyed until engine.indexOf("override fun onCreateEngine(): Engine = PaperEngine().also { engines.add(it) }"))
        assertEquals("the screen going off is heard nowhere else", 1, engine.count { it.contains("Intent.ACTION_SCREEN_OFF") })
    }

    /**
     * **Taken out when applied settings stop Live Weather** -- turned off, or a fixed hour picked -- and not by an engine's
     * first settings, which "change" everything from the defaults, nor by any other change.
     */
    @Test
    fun `the engine takes the job out when applied settings turn Live Weather off or pick a fixed hour`() {
        val collect = engine.indexOf("prefs.settingsFlow.collect { newSettings ->")
        val at = engine.indexOf("if (settingsApplied && HiddenWeather.wanted(previousSettings) && !HiddenWeather.wanted(newSettings)) {")
        assertTrue("in the settings collector", collect in 0 until at)
        assertEquals("on the settings just published", listOf("val previousSettings = settings", "settings = newSettings"), engine.subList(at - 2, at))
        assertEquals(
            listOf("HiddenWeatherJobService.cancel(applicationContext, \"Live Weather off or at a fixed hour\")", "}"),
            engine.subList(at + 1, at + 3),
        )
        assertTrue("before the engine marks its settings applied", at < engine.indexOf("settingsApplied = true"))
        assertEquals("one cancel in the engine", 1, engine.count { it.contains("HiddenWeatherJobService.cancel(") })
    }

    /**
     * **The engine puts the job back only while PaperScrape is the wallpaper, read as the run reads it**: one function reads
     * it for the run and for the engine's put-back, so an engine of the lock screen alone, with another wallpaper on the home
     * screen the phone's wallpaper manager names, never puts in a job whose run finds another wallpaper and takes it out
     * again. Read only when the job is not there, after the pending check; the service's start puts it in without it.
     */
    @Test
    fun `the engine puts the job back only as the wallpaper, read as the run reads it`() {
        val read = job.indexOf("fun isTheWallpaper(context: Context): Boolean =")
        assertTrue("one reading of the wallpaper", read > 0)
        assertEquals(
            "runCatching { WallpaperManager.getInstance(context).wallpaperInfo }.getOrNull()?.packageName == context.packageName",
            job[read + 1],
        )
        assertEquals("read there alone", 1, job.count { it.contains("wallpaperInfo") })
        assertEquals("the run reads it", 1, job.count { it == "val isTheWallpaper = isTheWallpaper(context)" })
        assertEquals("and decides on it", 1, job.count { it.startsWith("fun decide() = HiddenWeather.skip(settings, isTheWallpaper, ") })
        val at = job.indexOf("fun reconcile(context: Context, onlyAsTheWallpaper: Boolean = false) {")
        assertTrue("the put-back reads it", at > 0)
        assertEquals(
            listOf(
                "val pending = scheduler.getPendingJob(HiddenWeather.JOB_ID)",
                "if (pending != null && pending.intervalMillis == HiddenWeather.PERIOD_MILLIS) return",
                "if (onlyAsTheWallpaper && !isTheWallpaper(context)) return",
                "val job = JobInfo.Builder(HiddenWeather.JOB_ID, ComponentName(context, HiddenWeatherJobService::class.java))",
            ),
            job.subList(at + 3, at + 7),
        )
        assertEquals("the reading, the run and the put-back", 3, job.count { it.contains("isTheWallpaper(") })
        assertTrue("the engine reads no wallpaper of its own", engine.none { it.contains("wallpaperInfo") || it.contains("WallpaperManager") })
    }

    /** [text]'s lines, trimmed, without comments: a line comment cut off, a KDoc or block comment line dropped. */
    private fun codeLines(text: String): List<String> =
        text.lines().map { it.trim() }
            .filterNot { it.startsWith("*") || it.startsWith("/*") || it.startsWith("//") }
            .map { it.substringBefore(" //").trim() }
            .filter { it.isNotEmpty() }

    private fun source(path: String): String {
        val suffix = "src/main/kotlin/com/paperscrape/livewallpaper/$path"
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val f = File(dir, "$prefix$suffix")
                if (f.isFile) return f.readText()
            }
            dir = dir.parentFile
        }
        error("source not found: $suffix")
    }
}
