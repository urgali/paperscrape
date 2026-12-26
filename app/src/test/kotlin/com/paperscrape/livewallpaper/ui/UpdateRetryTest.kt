package com.paperscrape.livewallpaper.ui

import com.paperscrape.livewallpaper.update.UpdateCheckResult
import com.paperscrape.livewallpaper.update.UpdateInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Two ends of the update flow, decided by pure functions in `AdvancedScreen.kt`.
 *
 * 1. "Install update" starts the same release again after its download failed, or after "Try again"
 *    found it again ([mayStartDownload]); a download under way, being verified, ready to install or
 *    waiting for the install permission is not started a second time, nor any other beside one under way.
 * 2. A tapped update notification whose check finds no update shows in *Advanced & about* what the
 *    check found, a failure included ([updateStateFor], which the page's own button uses too):
 *    without a connection it says the check failed.
 */
class UpdateRetryTest {

    private val info = UpdateInfo(
        tagName = "v5.9",
        releasePageUrl = "https://github.com/urgali/paperscrape/releases/tag/v5.9",
        releaseNotes = null,
    )
    private val apk = java.io.File("x.apk")

    private fun repoFile(path: String): java.io.File =
        generateSequence(java.io.File("").absoluteFile) { it.parentFile }.map { java.io.File(it, path) }.first { it.exists() }

    @Test
    fun `a failed download of a release can be started again`() {
        val failed = UpdateUiState.Error("The download did not finish.")
        assertTrue("after an error the same release starts again", mayStartDownload(failed, "v5.9", "v5.9"))
        assertTrue("after Try again found it again", mayStartDownload(UpdateUiState.Available(info), "v5.9", "v5.9"))
        assertTrue("a release never started starts", mayStartDownload(UpdateUiState.Idle, null, "v5.9"))
    }

    @Test
    fun `a download under way or done is not started twice`() {
        for (state in listOf(
            UpdateUiState.Downloading(40), UpdateUiState.Verifying,
            UpdateUiState.ReadyToInstall(apk), UpdateUiState.NeedsPermission(apk),
        )) {
            assertFalse("$state", mayStartDownload(state, "v5.9", "v5.9"))
        }
    }

    /** One file on the phone: a download beside another would write it with the other. */
    @Test
    fun `no download starts beside another - of another release, or after the page was left`() {
        for (state in listOf(UpdateUiState.Downloading(40), UpdateUiState.Verifying)) {
            assertFalse("$state, another release", mayStartDownload(state, "v5.9", "v5.10"))
            assertFalse("$state, the page opened again", mayStartDownload(state, null, "v5.9"))
        }
        assertTrue("a newer release over one ready to install", mayStartDownload(UpdateUiState.ReadyToInstall(apk), "v5.9", "v5.10"))
        // Both ways in go through the guard, which marks the release as started at once.
        val screen = repoFile("app/src/main/kotlin/com/paperscrape/livewallpaper/ui/AdvancedScreen.kt").readText()
        assertEquals("one place starts it", 1, Regex("""scope\.launch \{ runDownload\(""").findAll(screen).count())
        assertTrue(screen.contains("if (!mayStartDownload(updateState, startedTag, info.tagName)) return\n        startedTag = info.tagName\n        updateState = UpdateUiState.Downloading(-1)\n        scope.launch { runDownload(info) }"))
    }

    @Test
    fun `a tapped notification shows what the check found, failure included`() {
        assertEquals(UpdateUiState.Available(info), updateStateFor(UpdateCheckResult.Available(info)))
        assertEquals(UpdateUiState.UpToDate, updateStateFor(UpdateCheckResult.UpToDate))
        val reason = UpdateCheckResult.Unreachable.Reason.NO_CONNECTION
        assertEquals(UpdateUiState.CheckFailed(reason), updateStateFor(UpdateCheckResult.Unreachable(reason)))
    }
}
