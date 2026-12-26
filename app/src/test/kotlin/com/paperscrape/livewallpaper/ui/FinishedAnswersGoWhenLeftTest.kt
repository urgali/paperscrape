package com.paperscrape.livewallpaper.ui

import com.paperscrape.livewallpaper.engine.TestFiles
import com.paperscrape.livewallpaper.update.UpdateCheckResult
import com.paperscrape.livewallpaper.update.UpdateInfo
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **An answer true when it was given does not wait for another day**: "You're up to date", "could not check" and the two rows
 * of *Weather & time* go when the page or the settings are left; an update found, coming down or ready stays. An install
 * begun without the permission keeps its *Install*, and the update's notification goes as the update's window opens.
 */
class FinishedAnswersGoWhenLeftTest {

    private fun source(path: String): String =
        TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/$path").readText()

    @Test
    fun `only a finished check's answer goes`() {
        val info = UpdateInfo("v9.9", "https://example.invalid", null, null)
        val apk = File("update.apk")
        for (gone in listOf(UpdateUiState.UpToDate, UpdateUiState.CheckFailed(UpdateCheckResult.Unreachable.Reason.RATE_LIMITED, 5L))) {
            assertEquals("$gone", UpdateUiState.Idle, gone.onceLeft())
        }
        for (kept in listOf(
            UpdateUiState.Idle, UpdateUiState.Checking, UpdateUiState.Available(info), UpdateUiState.Downloading(3), UpdateUiState.Verifying,
            UpdateUiState.ReadyToInstall(apk), UpdateUiState.NeedsPermission(apk), UpdateUiState.Error("not enough room"),
        )) assertSame("$kept", kept, kept.onceLeft())
    }

    @Test
    fun `the pages forget them when they are left and when the settings are`() {
        assertTrue(source("ui/AdvancedScreen.kt").contains("DisposableEffect(updateState) { onDispose { updateState.value = updateState.value.onceLeft() } }"))
        assertTrue(
            source("ui/SettingsScreen.kt").contains(
                "if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_START) updateState.value = updateState.value.onceLeft()",
            ),
        )
        val weather = source("ui/WeatherTimeScreen.kt").substringAfter("var weatherAsked by").substringBefore("LaunchedEffect(locationMode)")
        assertTrue(weather.contains("if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_START) {"))
        assertTrue("a search still running stays", weather.contains("if (updateTap != UpdateLocationTap.SEARCHING) updateTap = UpdateLocationTap.IDLE"))
        assertTrue(weather.contains("weatherAsked = false"))
    }

    @Test
    fun `back without the permission the update is still there to install`() {
        val back = source("ui/AdvancedScreen.kt").substringAfter("val permissionLauncher =").substringBefore("// Arriving here from the update dialog's")
        assertTrue(back.contains("updateState = UpdateUiState.ReadyToInstall(pending.apk)"))
        assertEquals("the only change of state is the granted one's", 1, Regex("updateState = ").findAll(back).count())
        assertFalse(back.contains("else"))
    }

    @Test
    fun `the notification goes as the window opens, whichever release it is about`() {
        val settings = source("ui/SettingsScreen.kt")
        assertTrue(settings.contains("LaunchedEffect(availableUpdate?.tagName) { if (availableUpdate != null) UpdateNotifier.cancel(screenContext) }"))
        assertEquals("taken back in one place", 1, Regex("UpdateNotifier\\.cancel\\(").findAll(settings).count())
        val post = source("update/UpdateNotifier.kt").substringAfter("return try {").substringBefore("} catch (_: SecurityException)")
        assertTrue("the older one goes once the new one is up", post.indexOf("takeBack(context, except = tagName)") > post.indexOf(".notify(tagName, NOTIFICATION_ID, notification)"))
    }
}
