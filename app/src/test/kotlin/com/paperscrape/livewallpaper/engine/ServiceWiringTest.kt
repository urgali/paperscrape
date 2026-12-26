package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **The wallpaper's service and the update job call the rules below**, held on their sources.
 *
 * The rules are pure and tested on their own (`SamePlaceFetchTest`, `MissingKeyAsksNoPositionTest`,
 * `MoonAcrossTheClockChangeTest`, `UpdateJobStopTest`); what is held here is that the service's weather loop, its
 * frame, its date receiver and the update job reach them. The engine is a `WallpaperService` inner class and the job a
 * `JobService`, which the JVM cannot build -- the reasoning `WeatherLoopVisibilityTest` and
 * `FixedHourIgnoresLocationTest` give. Reads only the sources, their lines trimmed and comments taken off, save two absences
 * looked for in the whole text, comments included: each test fails on its assertion when a line it forbids is there, or a
 * line it needs is not.
 */
class ServiceWiringTest {

    private val engine: String by lazy { source("engine/PaperWallpaperService.kt") }

    /** The body of [declaration], to the closing brace at its own indentation. */
    private fun body(text: String, declaration: String): String {
        val start = text.indexOf(declaration)
        require(start >= 0) { "$declaration is gone" }
        val indent = text.substring(text.lastIndexOf('\n', start) + 1).takeWhile { it == ' ' }
        val end = text.indexOf("\n$indent}", start)
        return text.substring(start, if (end < 0) text.length else end)
    }

    /**
     * A request outside the hour only for another place, not for any fix that differs by a bit, or for a showing
     * ([com.paperscrape.livewallpaper.weather.ShowingRefresh]); and each reason asks alone: the hour up at the same place,
     * another place within the hour, a showing an hour after the last success or its quick retry. Whole lines, comments
     * taken off.
     */
    @Test
    fun `the loop asks for new conditions for another place, when the hour is up, or at a showing`() {
        val lines = codeLines(engine)
        assertFalse("the bit-for-bit comparison", engine.contains("fix != lastWeatherFetchLocation"))
        assertTrue("val movedSinceLastFetch = LiveWeatherSchedule.movedToAnotherPlace(fix, lastWeatherFetchLocation, written)" in lines)
        // Every pass reads the position the phone holds, without a request, and takes it when fresh and moved (decision 101).
        val held = lines.indexOf("locationProvider().heldFix(kind)?.let { held ->")
        assertTrue("the held position read on the pass", held >= 0)
        assertEquals(
            listOf(
                "if (LiveWeatherSchedule.takesHeldPosition(held.fix, held.ageMillis, lastLocationFix)) {",
                "updateSunTimesFromLocation(held.fix, deviceFixAgeMillis = held.ageMillis)",
            ),
            lines.subList(held + 1, held + 3),
        )
        assertTrue("only with the position allowed, and not at a fixed hour", "if (kind != null && deviceAccess?.mayUsePosition == true && settings.syncWithRealTime) {" in lines)
        assertTrue(
            "val timerExpired = LiveWeatherSchedule.isAttemptDue(SystemClock.elapsedRealtime() - lastWeatherFetchElapsed, attemptDelay)" in lines,
        )
        val ask = lines.indexOf("if (liveWeatherRuns && inputsUnchanged && fix != null && (movedSinceLastFetch || timerExpired || (forShowing && result == null))) {")
        assertTrue("the request is asked for any of the three reasons, each alone: another place, the timer, a showing", ask >= 0)
        assertEquals(
            "what the request is asked under",
            listOf("lastWeatherFetchElapsed = SystemClock.elapsedRealtime()", "lastWeatherFetchLocation = fix", "val fetched = WeatherRepository.fetchCurrentConditions("),
            lines.subList(ask + 1, ask + 4),
        )
        assertEquals("one request in the loop", 1, lines.count { it.contains("WeatherRepository.fetchCurrentConditions(") })
    }

    /**
     * **What is known is drawn before the phone is asked where it is** (a search of up to 20 s): the sun times of a day or an
     * offset that is over worked out from the position held, and the answer kept for that position taken and settled, both
     * before the pass's wait; the phone is asked all the same, on the reasons read before them; and with the position not
     * allowed, or at a fixed hour, neither is done.
     */
    @Test
    fun `the day and the kept answer come before the wait for the position`() {
        val lines = codeLines(engine)
        fun at(line: String) = lines.indexOf(line).also { assertTrue(line, it >= 0) }
        val stale = at("val dayIsStale = solarDayIsStale()")
        val due = at("val attemptDue = LiveWeatherSchedule.isAttemptDue(SystemClock.elapsedRealtime() - lastWeatherFetchElapsed, attemptDelay)")
        val here = at("val here = lastLocationFix?.takeIf { written || deviceAccess?.mayUsePosition == true }")
        val wait = at("SolarDaySchedule.Action.ASK_DEVICE -> refreshDeviceFix(source)")
        assertTrue(stale < here && due < here && here < wait)
        assertEquals("if (here != null && settings.syncWithRealTime) {", lines[here + 1])
        assertEquals("if (!written && solarDay.hasFix && dayIsStale) updateSunTimesFromLocation(here)", lines[here + 2])
        val block = lines.subList(here, wait)
        val kept = block.indexOf("val kept = WeatherRepository.kept(")
        assertTrue("the kept answer, read before the wait", kept > 0)
        assertTrue("for a request due or a showing after a refusal", block.subList(0, kept).any { it.contains("forShowing || attemptDue || showingRefresh.shownAfterRefusal ||") })
        val taken = block.indexOf("takeWeather(kept, here, forShowing, generationAtStart)")
        assertEquals("settled at once, before the wait", "settleWeather(liveWeatherRuns, hasLocation = true, result = result)", block[taken + 1])
        assertTrue("the phone is asked on the day read before", "dayIsStale = dayIsStale," in block)
        assertTrue("and on the request due before", "weatherAttemptDue = forShowing || attemptDue," in block)
    }

    /** The age of a forecast is read on a clock nobody moves: the wall clock as it was when the forecast came, carried on. */
    @Test
    fun `a clock moved by hand does not age the forecast`() {
        val take = codeLines(body(engine, "private fun takeWeather("))
        assertTrue("if (snapshot != null) weatherWallOffset = System.currentTimeMillis() - SystemClock.elapsedRealtime()" in take)
        val settle = codeLines(body(engine, "private fun settleWeather("))
        assertTrue("nowMillis = SystemClock.elapsedRealtime() + weatherWallOffset," in settle)
        assertEquals("one decision in the engine", 1, codeLines(engine).count { "LiveWeatherSchedule.decide(" in it })
    }

    /**
     * **A request the user asked for asks the provider** (decision 111): *Update weather now*, and a new key or provider,
     * set the loop's [weatherKeptSince][PaperWallpaperService] where they make a request due, so an answer kept before
     * (`HeldWeatherStore`) is not handed back, not even to a second try; one that came after is, and so is any to an engine's
     * first request (its first settings "turn on" Live Weather from the defaults). A refusal sets it too. The age of a held
     * answer comes back with it, the request's own, never a value shared by the engines.
     */
    @Test
    fun `update weather now and a new key ask the provider, not the hidden hour's answer`() {
        val lines = codeLines(engine)
        val due = lines.indices.filter { lines[it] == "lastWeatherFetchElapsed = Long.MIN_VALUE / 4" && lines.getOrNull(it + 1)?.contains("weatherKeptSince = ") == true }
        assertEquals("set where a new key or provider, and where Update weather now, make a request due", 2, due.size)
        assertTrue("after a new key or provider", lines.subList(maxOf(0, due[0] - 3), due[0]).contains("if (LiveWeatherInputs.changed(previousSettings, newSettings)) {"))
        // The engine's own start "turns on" Live Weather from the defaults: its first request may take the held answer.
        assertEquals("a new key or provider, once the engine's first settings are applied", "if (settingsApplied) weatherKeptSince = System.currentTimeMillis()", lines[due[0] + 1])
        assertTrue("after Update weather now", lines.subList(maxOf(0, due[1] - 9), due[1]).contains("if (settingsApplied && newSettings.refreshAskedAtMillis != previousSettings.refreshAskedAtMillis) {"))
        assertEquals("Update weather now", "weatherKeptSince = System.currentTimeMillis()", lines[due[1] + 1])
        assertTrue("and by a refusal", "if (LiveWeatherSchedule.isRefusal(fetched.result)) weatherKeptSince = System.currentTimeMillis()" in lines)
        assertEquals("the declaration and the three", 4, lines.count { it.contains("weatherKeptSince = ") })
        assertTrue("the request passes it", "keptSinceMillis = weatherKeptSince," in lines)
        assertTrue("so does the look before the wait", lines.any { it.endsWith("settings.apiKeyForWeatherProvider, weatherKeptSince,") })
        assertTrue("its own answer's age", "lastWeatherFetchElapsed -= fetched.heldAgeMillis" in lines)
        val repository = codeLines(source("weather/WeatherRepository.kt"))
        assertTrue("the kept answer only from the moment given on", "return if (at >= sinceMillis || sinceMillis > now) Fetched(held, now - at) else null" in repository)
        assertEquals("a request and the job's look, ask and keep one at a time", 2, repository.count { "oneAtATime.withLock {" in it })
        assertFalse("no age kept in the store", source("weather/HeldWeatherStore.kt").contains("takenAge"))
    }

    /** A refresh is a reason to ask the phone only if it would be sent. */
    @Test
    fun `the loop asks the phone for a refresh only if the refresh would be sent`() {
        val lines = codeLines(engine)
        assertFalse("Live Weather running alone", lines.any { it.contains("liveWeatherEnabled = liveWeatherRuns,") })
        assertTrue(
            "liveWeatherEnabled = LiveWeatherSchedule.wouldFetch(liveWeatherRuns, settings.weatherProvider, settings.apiKeyForWeatherProvider)," in lines,
        )
    }

    /**
     * The frame's hour is read on the offset of the times it draws with, from the same read of them, and the
     * turn of a minute onto another day or offset wakes the loop.
     */
    @Test
    fun `the frame reads its hour on the offset of its sun times`() {
        val render = codeLines(body(engine, "private fun renderScene("))
        assertTrue("val held = sunTimes" in render)
        assertTrue("sceneHourNow(held)" in render)
        val hour = codeLines(body(engine, "private fun sceneHourNow("))
        assertTrue("sceneHourValue = SolarDaySchedule.sceneHour(now, held, zone)" in hour)
        assertTrue("if (SolarDaySchedule.workedOutForAnotherDay(held, now, zone)) weatherWakeUp.trySend(Unit)" in hour)
        assertTrue("again at once when new times are published", "if (minute != sceneHourMinute || held !== sceneHourHeld) {" in hour)
    }

    /** Midnight with the wallpaper on screen chooses the theme by date again. */
    @Test
    fun `the date changing chooses the theme again on every engine`() {
        val onCreate = codeLines(body(engine, "    override fun onCreate() {"))
        val register = onCreate.indexOf("ContextCompat.registerReceiver(")
        assertTrue("the date's receiver is registered", register >= 0 && onCreate.subList(register + 1, register + 3) == listOf("this,", "dateReceiver,"))
        for (action in listOf("Intent.ACTION_DATE_CHANGED", "Intent.ACTION_TIME_CHANGED", "Intent.ACTION_TIMEZONE_CHANGED")) {
            assertTrue("$action is not listened to", "addAction($action)" in onCreate)
        }
        assertTrue("for (engine in engines) engine.onDateChanged()" in codeLines(engine))
        val onDateChanged = codeLines(body(engine, "fun onDateChanged()"))
        assertTrue("onRenderThread { if (applyEffectiveTheme()) requestRedraw() }" in onDateChanged)
        assertTrue("and the sunrise and sunset are worked out for the new day", "weatherWakeUp.trySend(Unit)" in onDateChanged)
        assertTrue(
            "and let go with the service",
            "val _ = runCatching { unregisterReceiver(dateReceiver) }" in codeLines(body(engine, "    override fun onDestroy() {")),
        )
    }

    /**
     * **One receiver for the date in the process, and it changes the launcher icon and every engine's theme
     * together.** The icon's controller is made in the service's `onCreate`, where the receiver is registered, and
     * stopped in its `onDestroy`, where the receiver is let go of: the two live alike, so a receiver of the
     * controller's own would only be a second one for the same broadcasts. Counted over every main source, its
     * comments taken off, whole lines compared.
     */
    @Test
    fun `one receiver for the date changes the icon and every engine's theme`() {
        val registrations = mainSources().sumOf { file -> codeLines(file.readText()).count { it == "addAction(Intent.ACTION_DATE_CHANGED)" } }
        assertEquals("receivers for the date in the app", 1, registrations)
        val onReceive = codeLines(body(engine, "private val dateReceiver = object : BroadcastReceiver() {"))
        assertTrue("the icon is not put right when the date moves", "iconController?.refresh()" in onReceive)
        assertTrue("the theme is not chosen again when the date moves", "for (engine in engines) engine.onDateChanged()" in onReceive)
        assertTrue(codeLines(body(engine, "    override fun onCreate() {")).contains("iconController = SeasonalIconController(applicationContext)"))
        assertTrue(codeLines(body(engine, "    override fun onDestroy() {")).contains("iconController?.stop()"))
    }

    /** The day, the offset and the stamp of a working-out come from one reading of the clock. */
    @Test
    fun `the sunrise and sunset are worked out for one reading of the clock`() {
        val update = codeLines(body(engine, "private fun updateSunTimesFromLocation("))
        assertEquals("one reading", 1, update.sumOf { Regex("""System\.currentTimeMillis\(\)""").findAll(it).count() })
        assertFalse(update.any { it.contains("Calendar.getInstance(") })
        assertFalse("the stamp read again after the times", update.any { it.contains("currentSolarStamp()") })
        assertTrue("val at = SolarDaySchedule.civilDayAt(System.currentTimeMillis(), TimeZone.getDefault())" in update)
    }

    /** The phone stopping one job cancels that job's run, not the last one started. */
    @Test
    fun `the update job stops the run of the job the phone stops`() {
        val job = source("update/UpdateCheckJobService.kt")
        assertFalse("one run for the whole service", codeLines(job).any { it.contains("running?.cancel()") })
        assertTrue("running.stop(params.jobId)" in codeLines(body(job, "override fun onStopJob(")))
        assertTrue("running.started(jobId, run)" in codeLines(body(job, "override fun onStartJob(")))
    }

    /**
     * **The showing reads and keeps the hidden hour's answer from its process's start** (decision 99): the wallpaper's service
     * gives `HeldWeatherStore` its context when it is created, before any engine asks, so a process the job has not run in
     * takes an answer under an hour old instead of asking again, and keeps its own answers for the job.
     */
    @Test
    fun `the wallpaper's service gives the held weather its context when it starts`() {
        val created = codeLines(body(engine, "override fun onCreate()"))
        assertTrue("attached in onCreate", "HeldWeatherStore.attach(applicationContext)" in created)
        assertTrue("before the job is put back", created.indexOf("HeldWeatherStore.attach(applicationContext)") < created.indexOf("HiddenWeatherJobService.reconcile(applicationContext)"))
    }

    /** [text]'s lines, trimmed, without comments: a line comment cut off, a KDoc or block comment line dropped. */
    private fun codeLines(text: String): List<String> =
        text.lines().map { it.trim() }
            .filterNot { it.startsWith("*") || it.startsWith("/*") || it.startsWith("//") }
            .map { it.substringBefore(" //").trim() }
            .filter { it.isNotEmpty() }

    /** Every Kotlin file of the app's main sources. */
    private fun mainSources(): List<File> {
        val suffix = "src/main/kotlin/com/paperscrape/livewallpaper"
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val root = File(dir, "$prefix$suffix")
                if (root.isDirectory) return root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
            }
            dir = dir.parentFile
        }
        error("main sources not found: $suffix")
    }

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
