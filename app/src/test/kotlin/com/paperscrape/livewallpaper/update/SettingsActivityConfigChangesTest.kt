package com.paperscrape.livewallpaper.update

import com.paperscrape.livewallpaper.engine.TestFiles
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **A configuration change during an update's download does not end the download.**
 *
 * The settings Activity handles itself the configuration changes a user makes with the phone in hand -- turning it,
 * dark mode, the display's size, the language, the font's size, and the font's weight, *Bold text*, a change of its own
 * from Android 12 (`fontWeightAdjustment`) -- and the ones the phone makes around them: a keyboard, a mouse or a touch
 * screen joined or taken away, another colour range of the screen, a SIM card, the grammatical gender chosen in the
 * phone's settings. So none of them makes it again and cancels the download running in its scope
 * (`UpdateDownloadLifetimeTest`). One the list does not claim recreates the Activity, cancels the download and, for a
 * screen opened from the update notification, asks GitHub again. Read off the manifest's `android:configChanges`, the
 * one test class that reads it.
 */
class SettingsActivityConfigChangesTest {

    /** What a user does with the phone in hand while a download runs; the two font settings handled alike. */
    @Test
    fun `the settings activity handles itself the changes a user makes with the phone in hand`() {
        val handled = handledChanges()
        for (change in listOf("orientation", "screenSize", "uiMode", "density", "locale", "fontScale", "fontWeightAdjustment")) {
            assertTrue("SettingsActivity must handle '$change' itself, or a download dies when it happens; declared: $handled", change in handled)
        }
    }

    /**
     * The changes the phone makes while the user is not touching the screen's settings. Each is named with the API
     * level from which Android sends it to an Activity (`ActivityInfo.CONFIG_*`); below that level the flag is read
     * and ignored, and the build accepts it because the compile SDK names it.
     */
    @Test
    fun `the settings activity handles the changes the phone makes around the user`() {
        val handled = handledChanges()
        val sinceApi = mapOf(
            "keyboard" to 1,
            "navigation" to 1,
            "touchscreen" to 1,
            "mcc" to 1,
            "mnc" to 1,
            "colorMode" to 26,
            "grammaticalGender" to 34,
            "assetsPaths" to 36,
        )
        for ((change, api) in sinceApi) {
            assertTrue(
                "SettingsActivity must handle '$change' itself (sent from API $api), or a download dies when it " +
                    "happens; declared: $handled",
                change in handled,
            )
        }
    }

    /** The flags of `android:configChanges` on `.ui.SettingsActivity`. */
    private fun handledChanges(): Set<String> {
        val manifest = TestFiles.locate("src/main/AndroidManifest.xml").readText()
        val declaration = manifest.substring(manifest.indexOf("android:name=\".ui.SettingsActivity\"")).substringBefore(">")
        return Regex("""android:configChanges="([^"]*)"""").find(declaration)?.groupValues?.get(1).orEmpty()
            .split("|").map { it.trim() }.toSet()
    }
}
