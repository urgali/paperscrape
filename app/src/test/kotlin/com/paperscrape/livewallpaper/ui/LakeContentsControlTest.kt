package com.paperscrape.livewallpaper.ui

import com.paperscrape.livewallpaper.engine.TestFiles
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The lake overrides its boats and dolphins; it does not overwrite the user's preferences.**
 *
 * ### The behaviour this is about
 *
 * `PaperRenderer.updateLakeBandY` returns early while the lake draws no water (off, or at 0 %
 * height), so `drawLake` never reaches the sailboats or the dolphins: there is no water for them
 * to float on. The settings screen says the same: on *Lake, boats and dolphins*, with **Show
 * Lake** off, "Show Sailboats" and "Show Dolphins" read off and the two density sliders are
 * locked, rather than four controls that move without effect -- on a screen a user meets early:
 * most built-in themes, Sunset among them, ship the lake off.
 *
 * `MoonPhaseControlTest` holds the same rule for Halloween and the moon, one screen over, so this
 * test is deliberately that test's shape, and the two should be read together.
 *
 * ### Two halves, and why neither proves the invariant alone
 *
 * **The rule** is [SettingsUiModel.lakeContents]: shown off and locked while the lake is off, the
 * stored values otherwise. A pure function of three booleans, so all eight combinations are
 * asserted directly, and with them the property that matters most -- that the *stored* values
 * never decide interactivity.
 *
 * **The wiring** cannot be reached that way. This project has no Compose UI test infrastructure
 * (not one `createComposeRule` in the tree), so there is no way to tap a switch and read a
 * DataStore back on the JVM; and an instrumented test that did would prove the rows are locked
 * without proving *nothing writes*, which is the half that destroys data when it is wrong. So the
 * wiring is pinned by reading the source, exactly as `MoonPhaseControlTest` pins its own.
 *
 * **What the source half actually proves.** That the four rows read their `checked` and `enabled`
 * from the derivation rather than from the raw flags; that all three inputs come from the same
 * resolved `customization`, which is what makes the override per-theme; and -- the load-bearing
 * one -- that each of the four lake-contents preferences is written **only by its own row in the
 * whole of `src/main`**, behind a touch. Together those say the stored values cannot be reached
 * by the lake path at all, which is the only way "the preferences survive" can be proved rather
 * than observed once.
 *
 * The rule it comes from is written down already, in `PeopleDensity.resolveNightDensity`: a
 * settings change is not entitled to silently alter what an existing user had set up. Writing
 * `false` into `sailboatsVisible` to make the switch look right would be exactly that.
 */
class LakeContentsControlTest {

    // ------------------------------------------------------------------ the rule

    /**
     * Every combination of the stored values is live, so only the lake decides whether the four are
     * locked: interactivity that also hung on the stored values would give a slider live only while
     * its own switch is on, and leave the *sliders* live under a switch that is locked off. And what
     * is stored is what shows -- the moment the lake goes on, since the override never writes.
     */
    @Test
    fun `with the lake on the controls are the stored values, live`() {
        for (boats in listOf(true, false)) {
            for (dolphins in listOf(true, false)) {
                val state = SettingsUiModel.lakeContents(
                    lakeVisible = true,
                    storedSailboatsVisible = boats,
                    storedDolphinsVisible = dolphins,
                )
                assertEquals("the sailboat switch must show what is stored", boats, state.sailboatsShownOn)
                assertEquals("the dolphin switch must show what is stored", dolphins, state.dolphinsShownOn)
                assertTrue("the controls must accept a touch", state.interactive)
                assertFalse("nothing is holding them", state.blockedByLakeOff)
            }
        }
    }

    /** Every combination of the stored values is locked off: the lake alone decides. */
    @Test
    fun `with the lake off the controls are off and locked, whatever is stored`() {
        for (boats in listOf(true, false)) {
            for (dolphins in listOf(true, false)) {
                val state = SettingsUiModel.lakeContents(
                    lakeVisible = false,
                    storedSailboatsVisible = boats,
                    storedDolphinsVisible = dolphins,
                )
                assertFalse("there is no water, so the switch shows off", state.sailboatsShownOn)
                assertFalse("there is no water, so the switch shows off", state.dolphinsShownOn)
                assertFalse("and they must not accept a touch that would do nothing", state.interactive)
                assertTrue("the rows owe the user the reason", state.blockedByLakeOff)
            }
        }
    }

    // ------------------------------------------------------------------ the wiring

    @Test
    fun `the four rows read their state from the derivation, not from the raw flags`() {
        val body = lakeSubScreenSource()
        assertTrue(
            "the screen must build the state through SettingsUiModel.lakeContents",
            body.contains("SettingsUiModel.lakeContents("),
        )
        // Through the 0 % rule too (`SettingsUiModel.amountSwitch`), which reads the derivation's
        // answer rather than the stored flag.
        assertTrue(
            "the sailboat switch must be drawn from the derivation",
            body.contains("SettingsUiModel.amountSwitch(lakeContents.sailboatsShownOn,") && body.contains("checked = sailboats.shownOn"),
        )
        assertTrue(
            "the dolphin switch must be drawn from the derivation",
            body.contains("SettingsUiModel.amountSwitch(lakeContents.dolphinsShownOn,") && body.contains("checked = dolphins.shownOn"),
        )
        assertEquals(
            "all four controls -- two switches and two sliders -- must take enabled from the derivation",
            4,
            Regex("""enabled = lakeContents\.interactive""").findAll(body).count(),
        )
        assertFalse(
            "the raw flag must not reach the switch -- it would show what the scene does not draw",
            body.contains("checked = customization.lake.sailboatsVisible"),
        )
        assertFalse(
            "the raw flag must not reach the switch -- it would show what the scene does not draw",
            body.contains("checked = customization.lake.dolphinsVisible"),
        )
    }

    /**
     * All three inputs come from the same resolved `customization`, which is what makes the
     * override per-theme. An input read from a global would show one theme's lake locking
     * another theme's boats.
     */
    @Test
    fun `the override and the values it overrides are read from the same theme's customization`() {
        val body = lakeSubScreenSource()
        // The lake as its switch shows it: on, and above 0 % height.
        assertTrue(body.contains("val lake = SettingsUiModel.amountSwitch(customization.lake.visible, customization.lake.height)"))
        assertTrue(body.contains("lakeVisible = lake.shownOn"))
        assertTrue(body.contains("storedSailboatsVisible = customization.lake.sailboatsVisible"))
        assertTrue(body.contains("storedDolphinsVisible = customization.lake.dolphinsVisible"))
    }

    /**
     * **Each of the four preferences is written only by its own row, on a touch.**
     *
     * This is the assertion that stands for "the stored values survive". A `LaunchedEffect` that
     * tidied the preferences when the lake went off -- the obvious and wrong repair -- would be
     * invisible to every other test in this suite and would destroy the user's setup on the first
     * frame of the screen.
     *
     * A switch has one writer; a density has two, both in its own row and both behind a touch: its
     * slider, and its switch turned on at 0 %, which brings the theme's density back so the boats
     * appear (`applyAmountTap`'s `setAmount`).
     */
    @Test
    fun `nothing but its own control ever writes a lake-contents preference`() {
        for (setter in listOf(
            "setLakeSailboatsVisible",
            "setLakeSailboatsDensity",
            "setLakeDolphinsVisible",
            "setLakeDolphinsDensity",
        )) {
            val callers = TestFiles.mainSources()
                .filter { it.name != "WallpaperPrefs.kt" }
                .flatMap { file ->
                    file.readLines().withIndex()
                        .filter { (_, line) -> line.contains("$setter(") }
                        .map { (index, line) -> "${file.name}:${index + 1}: ${line.trim()}" }
                }
            val expected = if (setter.endsWith("Density")) 2 else 1
            assertEquals(
                "$setter must have exactly $expected writer(s) outside WallpaperPrefs, in its own row: $callers",
                expected,
                callers.size,
            )
            for (caller in callers) {
                assertTrue("every writer must be in the lake screen: $caller", caller.startsWith("WorldSceneScreen.kt:"))
                val line = caller.substringAfter(": ")
                assertTrue(
                    "every writer must sit behind a touch -- a slider's commit or the switch's own tap: $caller",
                    line.startsWith("onCommit = ") || line.startsWith("onCheckedChange = ") ||
                        line.startsWith("setAmount = ") || line.startsWith("setVisible = "),
                )
            }
        }
    }

    /** Turning the lake off writes the lake's own visibility key and nothing else. */
    @Test
    fun `setting the lake's visibility touches no other preference`() {
        val setter = prefsSource().readText()
            .substringAfter("suspend fun setLakeVisible(")
            .substringBefore("\n    suspend fun ")
        val keysWritten = Regex("""Keys\.([A-Z_0-9]+)""").findAll(setter).map { it.groupValues[1] }.toSet()
        assertTrue(
            "setLakeVisible must write its own key: $keysWritten",
            keysWritten.any { it.contains("LAKE") && !it.contains("SAILBOAT") && !it.contains("DOLPHIN") },
        )
        assertTrue(
            "setLakeVisible must not touch the boats or the dolphins: $keysWritten",
            keysWritten.none { it.contains("SAILBOAT") || it.contains("DOLPHIN") },
        )
    }

    // ------------------------------------------------------------------ source plumbing

    private fun lakeSubScreenSource(): String =
        uiSource("WorldSceneScreen.kt").readText()
            .substringAfter("private fun LakeSubScreen(")
            .substringBefore("\nprivate fun ")

    private fun prefsSource(): File =
        TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/prefs/WallpaperPrefs.kt")

    private fun uiSource(name: String): File =
        TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/ui/$name")
}
