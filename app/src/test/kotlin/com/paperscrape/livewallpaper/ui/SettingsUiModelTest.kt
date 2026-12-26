package com.paperscrape.livewallpaper.ui

import com.paperscrape.livewallpaper.location.DeviceLocationKind

import com.paperscrape.livewallpaper.engine.SceneCustomization
import com.paperscrape.livewallpaper.engine.TestFiles
import com.paperscrape.livewallpaper.prefs.WallpaperSettings
import com.paperscrape.livewallpaper.weather.LiveWeatherStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The settings UI presents two pairs of mutually exclusive booleans as one choice each --
 * location source and seasonal palette -- while the store keeps the two booleans of each pair, and
 * these tests are what says so: every flag combination reads back as exactly one mode, and the pair
 * of flags each mode's tap stores reads back as that mode.
 *
 * The ordinal assertions are not decoration. The segmented controls index their options by
 * `enum.ordinal` and read the tap back through `entries[index]`, so reordering either enum would
 * silently swap two settings; these pin the order to the labels shown on screen.
 */
class SettingsUiModelTest {

    // -- Location -----------------------------------------------------------------------------

    /**
     * A store with the device flag and no positioning kind -- an install that never chose one --
     * reads as Network, not GPS: the kind `WallpaperSettings` reads when none is stored.
     */
    @Test
    fun `a device flag with no stored kind reads as network, not GPS`() {
        assertEquals(
            LocationMode.NETWORK,
            SettingsUiModel.locationMode(useDeviceLocation = true, useCustomLocation = false),
        )
    }

    @Test
    fun `only the two device modes name a positioning system`() {
        assertEquals(DeviceLocationKind.GPS, SettingsUiModel.deviceKindFor(LocationMode.GPS))
        assertEquals(DeviceLocationKind.NETWORK, SettingsUiModel.deviceKindFor(LocationMode.NETWORK))
        assertEquals(null, SettingsUiModel.deviceKindFor(LocationMode.OFF))
        assertEquals(
            "Custom must never reach a positioning system: it needs no permission at all",
            null,
            SettingsUiModel.deviceKindFor(LocationMode.CUSTOM),
        )
    }

    /**
     * A state the preferences layer never produces -- both setters clear the other flag -- but a
     * reader still has to resolve it to something rather than throw. The device wins, as the
     * store and a backup read such a pair ([com.paperscrape.livewallpaper.prefs.WallpaperSettings.keptCustomLocation], decision 162).
     */
    @Test
    fun `both location flags set resolve to a device mode rather than throwing`() {
        assertEquals(
            LocationMode.NETWORK,
            SettingsUiModel.locationMode(useDeviceLocation = true, useCustomLocation = true),
        )
    }

    /**
     * Each mode as its tap stores it -- `(useDeviceLocation, useCustomLocation)`, the pair `WallpaperPrefs.setLocationOff`,
     * `setDeviceLocation` and `setUseCustomLocation` leave, with [SettingsUiModel.deviceKindFor]'s kind -- reads back as
     * that mode; with the device flag off, whichever kind is stored.
     */
    @Test
    fun `every location mode round-trips through its flags and kind`() {
        val stored = mapOf(
            LocationMode.OFF to (false to false),
            LocationMode.GPS to (true to false),
            LocationMode.NETWORK to (true to false),
            LocationMode.CUSTOM to (false to true),
        )
        assertEquals(LocationMode.entries.toSet(), stored.keys)
        for ((mode, flags) in stored) {
            val kinds = SettingsUiModel.deviceKindFor(mode)?.let { listOf(it) } ?: DeviceLocationKind.entries
            for (kind in kinds) {
                assertEquals("$mode $kind", mode, SettingsUiModel.locationMode(flags.first, flags.second, kind))
            }
        }
    }

    /**
     * The segmented control indexes its options by [LocationMode.ordinal], so the enum's order
     * *is* the on-screen order. Reordering the enum without reordering the labels would silently
     * put the user on a different mode from the one they tapped.
     */
    @Test
    fun `location option order matches the segmented control labels`() {
        assertEquals(0, LocationMode.OFF.ordinal) // "Off"
        assertEquals(1, LocationMode.GPS.ordinal) // "GPS"
        assertEquals(2, LocationMode.NETWORK.ordinal) // "Network"
        assertEquals(3, LocationMode.CUSTOM.ordinal) // "Custom"
        assertEquals(4, LocationMode.entries.size)
    }

    @Test
    fun `a fresh install starts with no location source`() {
        val defaults = WallpaperSettings()
        assertEquals(
            LocationMode.OFF,
            SettingsUiModel.locationMode(defaults.useLocationForSunTimes, defaults.useCustomLocation),
        )
    }

    // -- Seasonal palette ---------------------------------------------------------------------

    @Test
    fun `both palette flags set resolve to winter rather than throwing`() {
        assertEquals(
            SeasonalPalette.WINTER,
            SettingsUiModel.seasonalPalette(fallColorsEnabled = true, winterColorsEnabled = true),
        )
    }

    /**
     * Each palette as its tap stores it -- `(fallColorsEnabled, winterColorsEnabled)`, the pair
     * `WallpaperPrefs.setFallColorsEnabled` and `setWinterColorsEnabled` leave -- reads back as that palette.
     */
    @Test
    fun `every palette round-trips through its flags`() {
        val stored = mapOf(
            SeasonalPalette.NONE to (false to false),
            SeasonalPalette.AUTUMN to (true to false),
            SeasonalPalette.WINTER to (false to true),
        )
        assertEquals(SeasonalPalette.entries.toSet(), stored.keys)
        for ((palette, flags) in stored) {
            assertEquals("$palette", palette, SettingsUiModel.seasonalPalette(flags.first, flags.second))
        }
    }

    @Test
    fun `palette option order matches the segmented control labels`() {
        assertEquals(0, SeasonalPalette.NONE.ordinal) // "None"
        assertEquals(1, SeasonalPalette.AUTUMN.ordinal) // "Autumn"
        assertEquals(2, SeasonalPalette.WINTER.ordinal) // "Winter"
    }

    @Test
    fun `the default customization wears no seasonal palette`() {
        val defaults = SceneCustomization.DEFAULT
        assertEquals(
            SeasonalPalette.NONE,
            SettingsUiModel.seasonalPalette(defaults.fallColorsEnabled, defaults.winterColorsEnabled),
        )
    }

    // -- Live Weather --------------------------------------------------------------------------
    //
    // What these pin: Live Weather on, then Location set to Off (or "Follow real time" switched
    // off). A switch disabled while reading on, with World & scene locking clouds and
    // precipitation behind it, would be a dead end that persists: every instruction on screen
    // would tell the user to do the one thing the UI would not let them do.

    private fun liveWeather(
        enabled: Boolean = true,
        followRealTime: Boolean = true,
        mode: LocationMode = LocationMode.GPS,
        status: LiveWeatherStatus = LiveWeatherStatus.OK,
        keyMissing: Boolean = false,
        isTheWallpaper: Boolean = true,
        devicePositionUsable: Boolean = true,
    ) = SettingsUiModel.liveWeather(enabled, followRealTime, mode, devicePositionUsable, keyMissing, isTheWallpaper, status)

    /**
     * **No dead end.** The switch does not show the stored flag: it shows on only while real
     * weather can drive the scene now, so the stored "on" behind a switch drawn off is not
     * something the user can reach directly -- and that is safe only because nothing locks anything
     * while it is drawn off: the pages hide their controls only while it reads on (`ForecastWeatherControlsTest`). So:
     * drawn on, a tap turns it off; drawn off, nothing is driving the scene. Every combination.
     */
    @Test
    fun `a Live Weather switch drawn on can be switched off, and one drawn off locks nothing`() {
        for (enabled in listOf(true, false)) for (followRealTime in listOf(true, false)) for (mode in LocationMode.entries)
            for (status in LiveWeatherStatus.entries) for (keyMissing in listOf(true, false)) for (wallpaper in listOf(true, false)) {
                val state = liveWeather(enabled, followRealTime, mode, status, keyMissing, wallpaper)
                val label = "on=$enabled real=$followRealTime $mode $status key-missing=$keyMissing wallpaper=$wallpaper"
                if (state.shownOn) {
                    assertEquals(label, LiveWeatherTap.TURN_OFF, SettingsUiModel.liveWeatherTap(state))
                } else {
                    assertFalse("$label: drawn off, and a forecast drives the scene", state.drivingTheScene)
                    assertNotEquals("$label: drawn off, and the tap would turn it off", LiveWeatherTap.TURN_OFF, SettingsUiModel.liveWeatherTap(state))
                }
            }
    }

    @Test
    fun `case A - location switched off with Live Weather on`() {
        val state = liveWeather(enabled = true, mode = LocationMode.OFF, status = LiveWeatherStatus.NO_LOCATION)

        assertFalse("nothing to fetch for, so the switch reads off", state.shownOn)
        assertEquals(LiveWeatherBlocker.NO_LOCATION, state.blocker)
        assertEquals("and its tap goes to the location", LiveWeatherTap.SHOW_LOCATION, SettingsUiModel.liveWeatherTap(state))
        assertFalse("and the scene is on the theme's own weather", state.drivingTheScene)
    }

    @Test
    fun `case B - follow real time switched off with Live Weather on`() {
        // The status is what an engine published before the hour was fixed, with the settings
        // screen in front of it: it has not been on screen since to say otherwise.
        val state = liveWeather(enabled = true, followRealTime = false, status = LiveWeatherStatus.OK)

        assertFalse("a fixed hour has no now to fetch for, so the switch reads off", state.shownOn)
        assertEquals(LiveWeatherBlocker.FIXED_HOUR, state.blocker)
        assertEquals(LiveWeatherTap.FOLLOW_REAL_TIME, SettingsUiModel.liveWeatherTap(state))
        assertFalse("an old OK must not lock World & scene", state.drivingTheScene)
    }

    @Test
    fun `only a forecast actually in effect may claim to be driving the scene`() {
        // OK and STALE are the two states with a snapshot behind them; the rest are the states in
        // which LiveWeatherStatus itself already says the theme's weather is showing.
        assertTrue(liveWeather(status = LiveWeatherStatus.OK).drivingTheScene)
        assertTrue(liveWeather(status = LiveWeatherStatus.STALE).drivingTheScene)
        for (status in listOf(
            LiveWeatherStatus.OFF,
            LiveWeatherStatus.NO_LOCATION,
            LiveWeatherStatus.MISSING_API_KEY,
            LiveWeatherStatus.FAILED,
        )) {
            assertFalse("$status is not a forecast", liveWeather(status = status).drivingTheScene)
        }
    }

    @Test
    fun `driving the scene and running on the theme's weather are exact opposites while on`() {
        // The two screens read one fact, so World & scene cannot say "Driven by Live Weather"
        // while Weather & time shows the fallback banner.
        for (status in LiveWeatherStatus.entries) {
            val driving = liveWeather(status = status).drivingTheScene
            if (status == LiveWeatherStatus.OFF) continue // "not reported yet", claimed by neither
            assertEquals("$status", status.isRunningOnThemeWeather, !driving)
        }
    }

    @Test
    fun `the switch being off means nothing is driving the scene, whatever the last status said`() {
        for (status in LiveWeatherStatus.entries) {
            assertFalse(liveWeather(enabled = false, status = status).drivingTheScene)
        }
    }

    // ---- the two reset rows ------------------------------------------------------------------

    /**
     * **Each reset row counts what it resets.**
     * A row that counted only saved versions would tell a user who had edited two themes from the
     * menus "No built-in theme has your edits" beside a disabled button.
     */
    @Test
    fun `edits made from the menus light the edits row, saved versions light the saved row`() {
        val themes = com.paperscrape.livewallpaper.engine.ThemeCatalog.ALL
        fun defaults(id: String) = com.paperscrape.livewallpaper.engine.defaultCustomizationFor(id)
        val autumnSaved = com.paperscrape.livewallpaper.engine.CustomThemeEntry(
            id = "autumn", name = "My autumn",
            theme = com.paperscrape.livewallpaper.engine.ThemeCatalog.byId("autumn"),
            layout = com.paperscrape.livewallpaper.engine.SceneObjectLayout(emptyList(), emptyList()),
            customization = defaults("autumn").copy(hillsVariation = 0.4f),
        )
        val state = SettingsUiModel.themeResetState(
            builtIns = themes,
            overrides = mapOf("autumn" to autumnSaved),
            themeCustomizations = mapOf(
                "beach" to defaults("beach").copy(hillsVariation = 0.2f),          // edited
                "winter" to defaults("winter"),                                    // touched, moved back
                "autumn" to autumnSaved.customization,                             // the saved version itself
                "desert" to defaults("desert").let { it.copy(stars = it.stars.copy(visible = !it.stars.visible)) }, // edited
            ),
        )
        assertEquals(listOf("Autumn"), state.savedVersions)
        assertEquals(listOf("Desert", "Beach"), state.currentEdits)   // the gallery's order
        assertEquals(listOf("desert", "beach"), state.currentEditIds)

        val none = SettingsUiModel.themeResetState(themes, emptyMap(), emptyMap())
        assertEquals(emptyList<String>(), none.savedVersions)
        assertEquals(emptyList<String>(), none.currentEdits)
    }

    @Test
    fun `a line names its themes the way a sentence would`() {
        assertEquals("", SettingsUiModel.namesInProse(emptyList()))
        assertEquals("Autumn", SettingsUiModel.namesInProse(listOf("Autumn")))
        assertEquals("Autumn and Beach", SettingsUiModel.namesInProse(listOf("Autumn", "Beach")))
        assertEquals("Autumn, Beach and Winter", SettingsUiModel.namesInProse(listOf("Autumn", "Beach", "Winter")))
    }
    // -- Automatic theme by date, with a gap in the calendar ------------------------------------

    /**
     * The factory calendar covers every day, and the line says so; a calendar with a gap -- which
     * the calendar screen allows, and names -- does not, and the line must not say it does: "for
     * every day of the year" whatever the calendar holds would be false over a gap.
     */
    @Test
    fun `the automatic theme line says every day only when the calendar covers every day`() {
        val factory = com.paperscrape.livewallpaper.engine.SeasonalCalendar.DEFAULT
        assertEquals(
            "The calendar picks a theme for every day of the year, overriding your own pick",
            SettingsUiModel.autoThemeLine(factory, overridingYourPick = true),
        )
        assertEquals(
            "The calendar picks a theme for every day of the year",
            SettingsUiModel.autoThemeLine(factory, overridingYourPick = false),
        )
        // Spring moved to start on 10 March: 1-9 March have no season under them.
        val gapped = factory.withSpan(
            com.paperscrape.livewallpaper.engine.CalendarWindow.SPRING,
            com.paperscrape.livewallpaper.engine.CalendarSpan(3, 10, 5, 31),
        )
        for (overriding in listOf(true, false)) {
            val line = SettingsUiModel.autoThemeLine(gapped, overridingYourPick = overriding)
            assertFalse(line, line.contains("every day of the year"))
            assertTrue(line, line.contains("the 9 days no season covers, your own pick shows unless a holiday covers them"))
            assertEquals(line, overriding, line.contains("overriding your own pick"))
        }
        val oneDay = factory.withSpan(
            com.paperscrape.livewallpaper.engine.CalendarWindow.SPRING,
            com.paperscrape.livewallpaper.engine.CalendarSpan(3, 2, 5, 31),
        )
        assertTrue(SettingsUiModel.autoThemeLine(oneDay, false).contains("On the day no season covers"))
    }

    @Test
    fun `the gallery's caption names the other days only when there are some`() {
        val factory = com.paperscrape.livewallpaper.engine.SeasonalCalendar.DEFAULT
        assertEquals(
            "While this is on, the calendar picks the theme. The theme you choose below is the one used whenever you turn it off.",
            SettingsUiModel.autoThemeCaption(factory),
        )
        val gapped = factory.withSpan(
            com.paperscrape.livewallpaper.engine.CalendarWindow.WINTER,
            com.paperscrape.livewallpaper.engine.CalendarSpan(1, 5, 2, 29),
        )
        assertTrue(SettingsUiModel.autoThemeCaption(gapped).contains("on the days it covers"))
    }

    /** Both screens read the line from here: no screen keeps a fixed text of its own. */
    @Test
    fun `no screen prints the fixed every-day line any more`() {
        for (screen in listOf("SettingsScreen.kt", "ThemeGalleryScreen.kt")) {
            val code = TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/ui/$screen").readText()
            assertFalse(screen, code.contains("\"The calendar picks a theme for every day of the year"))
            assertTrue(screen, code.contains("SettingsUiModel.autoThemeLine(settings.seasonalCalendar"))
        }
    }
}
