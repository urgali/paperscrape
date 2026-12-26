package com.paperscrape.livewallpaper.ui

import com.paperscrape.livewallpaper.engine.TestFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **An update download outlives what a user does on the settings screen, and not the screen.**
 *
 * The download is launched into `SettingsScreen`'s `rememberCoroutineScope()`, and two things could
 * break it:
 *
 *  - **a configuration change that recreates the Activity**, which cancels that scope.
 *    `SettingsActivity` declares the changes it handles itself, which is what a Compose screen is
 *    built to do, so nothing is destroyed and the scope stays: `SettingsActivityConfigChangesTest`
 *    holds the list;
 *  - **the state it reports to living one level further down**, `remember`ed inside
 *    `AdvancedScreen`: walking back to the settings home mid-transfer would leave the job running
 *    with nowhere to report, and returning would show `Idle` for a download already sitting in the
 *    cache. The state is held by the composable that owns the scope, so the job and the thing it
 *    writes to have one lifetime.
 *
 * What is deliberately *not* done: a `Service`, or a scope that outlives the Activity. The download is
 * cancelled when the Activity is destroyed (Back up to Android 11, or the system), and goes on while it
 * is only in the background (Back from Android 12).
 *
 * ### Why this reads the sources
 *
 * The subject is a lifetime relationship between declarations: where a scope is created, and where
 * the state it feeds is remembered. No unit test of any one of them can see it, and the project has
 * no Compose UI suite. Same reasoning as `IndoorClothingTest` and `WeatherLoopVisibilityTest`.
 */
class UpdateDownloadLifetimeTest {

    private val settingsScreen: String by lazy {
        TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/ui/SettingsScreen.kt").readText()
    }
    private val advancedScreen: String by lazy {
        TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/ui/AdvancedScreen.kt").readText()
    }

    @Test
    fun `the download state is owned by the composable that owns the scope`() {
        assertTrue(
            "SettingsScreen must hold the update state beside the scope it launches into",
            Regex("""val updateState = remember \{ mutableStateOf<UpdateUiState>""")
                .containsMatchIn(settingsScreen),
        )
        assertTrue(
            "and must pass it down",
            settingsScreen.contains("updateState = updateState"),
        )
        assertEquals(
            "AdvancedScreen must not remember an update state of its own -- the job would outlive the state it reports to",
            0,
            Regex("""remember \{ mutableStateOf<UpdateUiState>""").findAll(advancedScreen).count(),
        )
        assertTrue(
            "AdvancedScreen must take it as a parameter",
            advancedScreen.contains("updateState: MutableState<UpdateUiState>"),
        )
    }

    @Test
    fun `the scope is the screen's, not a process-wide one`() {
        // Nothing may outlive the Activity: a download the user has genuinely walked away from must
        // be cancelled.
        assertTrue(
            "SettingsScreen must use rememberCoroutineScope",
            settingsScreen.contains("val scope = rememberCoroutineScope()"),
        )
        for (forbidden in listOf("GlobalScope", "ProcessLifecycleOwner", "CoroutineScope(SupervisorJob")) {
            assertEquals(
                "$forbidden would give the download a lifetime longer than the screen",
                0,
                Regex(Regex.escape(forbidden)).findAll(settingsScreen + advancedScreen).count(),
            )
        }
    }

    @Test
    fun `a cancelled download leaves the screen somewhere the user can act`() {
        // Whatever cancels the job, the state goes back to something with a button on it rather
        // than a frozen "Downloading...".
        val body = advancedScreen.substring(
            advancedScreen.indexOf("suspend fun runDownload("),
            advancedScreen.indexOf("\n    /**", advancedScreen.indexOf("suspend fun runDownload(")),
        )
        assertTrue("runDownload must catch cancellation:\n" + body, body.contains("CancellationException"))
        assertTrue("and restore a usable state", body.contains("UpdateUiState.Available(info)"))
        assertTrue("and rethrow it", body.contains("throw cancellation"))
    }
}
