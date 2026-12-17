package com.paperscrape.livewallpaper.engine

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.paperscrape.livewallpaper.prefs.WallpaperPrefs
import com.paperscrape.livewallpaper.ui.SettingsUiModel
import com.paperscrape.livewallpaper.weather.LiveWeatherSnapshot
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ***Turn rain to snow*** (`DESIGN_NOTES.md` decision 140): while it is on, the rain the scene or the forecast brings falls
 * as snow and its lightning goes; off in every theme; never on with *Blood rain*, the first on stays. [RainToSnow], the
 * renderer's two setters, the store, a theme's file and the settings' lines.
 */
class RainToSnowTest {

    private val autumn = defaultCustomizationFor("autumn")
    private fun rainy(on: Boolean, storm: Boolean = false) = autumn.copy(
        rainToSnowEnabled = on,
        precipitation = autumn.precipitation.copy(visible = true, type = PrecipitationType.RAIN, intensity = 0.7f, thunderstorm = storm),
    )
    private fun forecast(type: PrecipitationType?, storm: Boolean) =
        LiveWeatherSnapshot(precipitationType = type, precipitationIntensity = 0.6f, cloudCoverFraction = 0.8f, isThunderstorm = storm, fetchedAtMillis = 1L)

    @Test
    fun `the scene's rain falls as snow at its own amount, and its lightning goes`() {
        val off = rainy(false, storm = true)
        assertSame("off: the settings as they are", off, RainToSnow.scene(off))
        val on = rainy(true, storm = true)
        val drawn = RainToSnow.scene(on)
        assertEquals(PrecipitationType.SNOW, drawn.precipitation.type)
        assertEquals("as hard as the rain", 0.7f, drawn.precipitation.intensity)
        assertEquals("the theme's snow colours kept", on.precipitation.snowColorDay, drawn.precipitation.snowColorDay)
        assertEquals(PrecipitationLook.SNOW, PrecipitationLook.kind(drawn.precipitation, null))
        assertFalse("no blood in snow", PrecipitationLook.blood(PrecipitationLook.kind(drawn.precipitation, null), drawn))
        assertFalse("no lightning", LiveWeatherSceneRules.stormActive(null, drawn.precipitation.visible,
            drawn.precipitation.type == PrecipitationType.RAIN, drawn.precipitation.thunderstorm))
        assertTrue("the same theme without the switch flashes", LiveWeatherSceneRules.stormActive(null, off.precipitation.visible,
            off.precipitation.type == PrecipitationType.RAIN, off.precipitation.thunderstorm))
        // Snow chosen: nothing to turn.
        val snowing = on.copy(precipitation = on.precipitation.copy(type = PrecipitationType.SNOW))
        assertSame(snowing, RainToSnow.scene(snowing))
    }

    @Test
    fun `the forecast's rain falls as snow and is no thunderstorm, its snow and its dry storm as they came`() {
        assertNull(RainToSnow.forecast(null, true))
        val rain = forecast(PrecipitationType.RAIN, storm = true)
        assertSame("off: the forecast as it came", rain, RainToSnow.forecast(rain, false))
        val drawn = RainToSnow.forecast(rain, true)!!
        assertEquals(PrecipitationType.SNOW, drawn.precipitationType)
        assertEquals(0.6f, drawn.precipitationIntensity)
        assertEquals(0.8f, drawn.cloudCoverFraction)
        assertFalse("no lightning", drawn.isThunderstorm)
        assertFalse(LiveWeatherSceneRules.stormActive(drawn.isThunderstorm, true, true, true))
        assertEquals(PrecipitationLook.SNOW, PrecipitationLook.kind(rainy(true).precipitation, drawn))
        // The sky as under real snow (decision 140): darkened by the clouds alone, as under a forecast of snow, the storm's
        // darkening gone with its lightning.
        fun sky(f: com.paperscrape.livewallpaper.weather.LiveWeatherSnapshot) =
            StormAtmosphere.strength(f.precipitationType, f.precipitationIntensity, f.isThunderstorm, f.cloudCoverFraction)
        val realSnow = forecast(PrecipitationType.SNOW, storm = false)
        assertEquals(sky(realSnow), sky(drawn), 0f)
        assertTrue("darker as the storm it was", sky(rain) > sky(drawn))
        assertTrue("and as plain rain", sky(forecast(PrecipitationType.RAIN, storm = false)) > sky(drawn))
        val snow = forecast(PrecipitationType.SNOW, storm = true)
        assertSame("its own snow, thunder and all", snow, RainToSnow.forecast(snow, true))
        val dryStorm = forecast(null, storm = true)
        assertSame("a storm with nothing falling: no rain to turn", dryStorm, RainToSnow.forecast(dryStorm, true))
    }

    /** The renderer holds both through [RainToSnow]: every reader of what falls reads the same snow. */
    @Test
    fun `the renderer is handed the settings and the forecast through the one rule`() {
        val lines = File("src/main/kotlin/com/paperscrape/livewallpaper/engine/PaperRenderer.kt").readLines().map { it.trim() }
        val settings = lines.indexOf("var sceneCustomization: SceneCustomization = SceneCustomization.DEFAULT")
        assertEquals(listOf("set(value) {", "field = RainToSnow.scene(value)", "liveWeatherOverride = forecastAsReported", "}"),
            lines.subList(settings + 1, settings + 5))
        val forecast = lines.indexOf("var liveWeatherOverride: com.paperscrape.livewallpaper.weather.LiveWeatherSnapshot? = null")
        assertEquals(listOf("set(value) {", "forecastAsReported = value", "field = RainToSnow.forecast(value, sceneCustomization.rainToSnowEnabled)", "}"),
            lines.subList(forecast + 1, forecast + 5))
        // Nothing else writes the backing fields.
        assertEquals(1, lines.count { it.startsWith("field = RainToSnow.scene(") })
    }

    /** The gallery card draws the theme's rain as snow with the switch on (decision 140), as a theme of snow draws it. */
    @Test
    fun `the card shows the snow`() {
        val theme = ThemeCatalog.byId("autumn")
        fun card(c: SceneCustomization) =
            ThemePreviewScenes.forTheme(theme, c.copy(clouds = c.clouds.copy(visible = true, density = 0.6f)), forceNight = false).dots
        val snowing = rainy(false).let { it.copy(precipitation = it.precipitation.copy(type = PrecipitationType.SNOW)) }
        assertEquals("the rain turned: the snow's dots", card(snowing), card(rainy(true)))
        assertTrue("and not the rain's", card(rainy(false)) != card(rainy(true)))
    }

    @Test
    fun `off in every theme`() {
        assertFalse(SceneCustomization.DEFAULT.rainToSnowEnabled)
        for (theme in ThemeCatalog.ALL) assertFalse(theme.id, defaultCustomizationFor(theme.id).rainToSnowEnabled)
        assertTrue("Blood rain: on in the Halloween theme", defaultCustomizationFor("halloween").bloodRainEnabled)
    }

    /** The first on stays: the second is refused while the first is on; data with both is read with one off. */
    @Test
    fun `never on with Blood rain, the first on stays`() {
        val halloween = defaultCustomizationFor("halloween")
        assertFalse("Halloween ships Blood rain on: Turn rain to snow cannot go on", RainToSnow.allowed(halloween))
        assertTrue(RainToSnow.allowed(halloween.copy(bloodRainEnabled = false)))
        assertFalse(RainToSnow.bloodRainAllowed(autumn.copy(rainToSnowEnabled = true)))
        // Both on: the side the theme ships on stays, on every other theme Turn rain to snow.
        val both = halloween.copy(rainToSnowEnabled = true)
        val onHalloween = RainToSnow.resolved(both, halloween)
        assertTrue(onHalloween.bloodRainEnabled && !onHalloween.rainToSnowEnabled)
        val onAutumn = RainToSnow.resolved(autumn.copy(bloodRainEnabled = true, rainToSnowEnabled = true), autumn)
        assertTrue(onAutumn.rainToSnowEnabled && !onAutumn.bloodRainEnabled)
        assertSame(halloween, RainToSnow.resolved(halloween, halloween))
    }

    @Test
    fun `the store refuses the second switch and reads planted data with one of the two`() = runBlocking {
        val dir = kotlin.io.path.createTempDirectory("rain-to-snow").toFile()
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            CustomThemeRegistry.update(CustomThemeData.EMPTY)
            val store = PreferenceDataStoreFactory.create(scope = scope) { File(dir, "prefs.preferences_pb") }
            val prefs = WallpaperPrefs(store)
            suspend fun now() = prefs.settingsFlow.first().pendingCustomization
            prefs.setRainToSnowEnabled(true, "halloween")
            assertFalse("Halloween: Blood rain on, refused", now().rainToSnowEnabled)
            assertTrue(now().bloodRainEnabled)
            prefs.setBloodRainEnabled(false, "halloween")
            prefs.setRainToSnowEnabled(true, "halloween")
            assertTrue(now().rainToSnowEnabled)
            prefs.setBloodRainEnabled(true, "halloween")
            assertFalse("Turn rain to snow on: Blood rain refused", now().bloodRainEnabled)
            prefs.setRainToSnowEnabled(false, "halloween")
            assertFalse(now().rainToSnowEnabled)
            // Where the theme ships neither, the refusal is the setter's own: Blood rain turned on by hand stays the one on.
            prefs.setBloodRainEnabled(true, "autumn")
            prefs.setRainToSnowEnabled(true, "autumn")
            assertTrue("Autumn: Blood rain on by hand, kept", now().bloodRainEnabled)
            assertFalse("and Turn rain to snow refused", now().rainToSnowEnabled)
            assertTrue("never written on", store.data.first()[booleanPreferencesKey("rain_to_snow_enabled")] != true)
            prefs.setBloodRainEnabled(false, "autumn")
            // On, through the archive and back: an edit on another theme archives Autumn, one on Autumn restores it.
            prefs.setRainToSnowEnabled(true, "autumn")
            prefs.setStarsVisible(false, "winter")
            val archived = prefs.settingsFlow.first()
            assertTrue("archived", archived.themeCustomizations.getValue("autumn").rainToSnowEnabled)
            assertFalse("Winter's as it ships", archived.themeCustomizations.getValue("winter").rainToSnowEnabled)
            prefs.setStarsVisible(true, "autumn")
            assertTrue("restored", now().rainToSnowEnabled)
            prefs.setRainToSnowEnabled(false, "autumn")
            // Planted by hand with both on.
            for ((theme, keepsBlood) in listOf("halloween" to true, "autumn" to false)) {
                store.edit {
                    it[stringPreferencesKey("pending_customization_theme_id")] = theme
                    it[booleanPreferencesKey("blood_rain_enabled")] = true
                    it[booleanPreferencesKey("rain_to_snow_enabled")] = true
                }
                val read = now()
                assertEquals(theme, keepsBlood, read.bloodRainEnabled)
                assertEquals(theme, !keepsBlood, read.rainToSnowEnabled)
            }
            // The decorations' reset puts it back off.
            prefs.setBloodRainEnabled(false, "autumn")
            prefs.setRainToSnowEnabled(true, "autumn")
            assertTrue(now().rainToSnowEnabled)
            prefs.resetDecorations("autumn")
            assertFalse(now().rainToSnowEnabled)
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun `a theme's file carries it, reads it off where it is absent, and one of the two where both are on`() {
        val on = autumn.copy(rainToSnowEnabled = true)
        val json = on.toJson()
        assertTrue(json.getBoolean("rainToSnowEnabled"))
        assertTrue(sceneCustomizationFromJson(json, ThemeCatalog.byId("autumn")).rainToSnowEnabled)
        json.remove("rainToSnowEnabled")
        assertFalse("written before the switch: off", sceneCustomizationFromJson(json, ThemeCatalog.byId("autumn")).rainToSnowEnabled)
        val both = defaultCustomizationFor("halloween").copy(rainToSnowEnabled = true).toJson()
        val read = sceneCustomizationFromJson(both, ThemeCatalog.byId("halloween"))
        assertTrue(read.bloodRainEnabled && !read.rainToSnowEnabled)
    }

    @Test
    fun `the switches and the lines say what happens`() {
        val halloween = defaultCustomizationFor("halloween")
        val greyed = SettingsUiModel.rainToSnow(halloween)
        assertFalse(greyed.shownOn || greyed.interactive)
        assertTrue(greyed.blockedByTheOther)
        val on = autumn.copy(rainToSnowEnabled = true)
        assertTrue(SettingsUiModel.rainToSnow(on).shownOn)
        assertTrue(SettingsUiModel.bloodRain(on).blockedByTheOther)
        assertFalse(SettingsUiModel.bloodRain(halloween).blockedByTheOther)
        // The thunderstorm reads off and locked while its rain falls as snow, and says why.
        val storm = SettingsUiModel.thunderstorm(true, precipitationVisible = true, precipitationIsRain = true, skyHasClouds = true, rainToSnow = true)
        assertFalse(storm.shownOn || storm.interactive)
        assertEquals(SettingsUiModel.THUNDERSTORM_RAIN_TO_SNOW_LINE, SettingsUiModel.thunderstormLockLine(true, rainFalls = true, rainToSnow = true))
        assertEquals(SettingsUiModel.THUNDERSTORM_NEEDS_CLOUDS_LINE, SettingsUiModel.thunderstormLockLine(false, rainFalls = true, rainToSnow = true))
        assertTrue(SettingsUiModel.thunderstorm(true, true, true, true, rainToSnow = false).shownOn)
        assertEquals(SettingsUiModel.RAIN_FALLS_AS_SNOW_LINE, SettingsUiModel.rainToSnowNote(on))
        assertNull(SettingsUiModel.rainToSnowNote(autumn))
        assertEquals("counted among the decorations on", SettingsUiModel.decorationsOn(autumn) + 1, SettingsUiModel.decorationsOn(on))
        // The Winter page and the list of Decorations name it, each switch greyed with the other's reason.
        val seasons = File("src/main/kotlin/com/paperscrape/livewallpaper/ui/SeasonsScreen.kt").readLines().map { it.trim() }
        assertTrue(seasons.contains("\"Turn rain to snow\" to customization.rainToSnowEnabled,"))
        assertTrue(seasons.contains("title = \"Turn rain to snow\","))
        assertTrue(seasons.contains("supporting = if (rainToSnow.blockedByTheOther) SettingsUiModel.BLOOD_RAIN_ALREADY_ON_LINE else RAIN_TO_SNOW_LINE,"))
        assertTrue(seasons.contains("enabled = rainToSnow.interactive,"))
        assertTrue(seasons.contains("supporting = if (bloodRain.blockedByTheOther) SettingsUiModel.RAIN_TO_SNOW_ALREADY_ON_LINE else BLOOD_RAIN_LINE,"))
        assertTrue(seasons.contains("enabled = bloodRain.interactive,"))
        val world = File("src/main/kotlin/com/paperscrape/livewallpaper/ui/WorldSceneScreen.kt").readLines().map { it.trim() }
        assertTrue(world.contains("SettingsUiModel.rainToSnowNote(customization)?.let { note ->"))
        assertTrue(world.contains("weatherPages.rainLine + (SettingsUiModel.liveWeatherRainToSnowNote(customization)?.let { \" \$it\" } ?: \"\"),"))
        assertTrue(world.contains("rainToSnow = customization.rainToSnowEnabled,"))
        val weather = File("src/main/kotlin/com/paperscrape/livewallpaper/ui/SettingsScreen.kt").readLines().map { it.trim() }
        assertTrue(weather.contains("rainToSnowNote = SettingsUiModel.liveWeatherRainToSnowNote(customization),"))
        assertEquals(SettingsUiModel.LIVE_WEATHER_RAIN_TO_SNOW_LINE, SettingsUiModel.liveWeatherRainToSnowNote(on))
        assertNull(SettingsUiModel.liveWeatherRainToSnowNote(autumn))
        val banner = File("src/main/kotlin/com/paperscrape/livewallpaper/ui/WeatherTimeScreen.kt").readLines().map { it.trim() }
        assertTrue(banner.contains("(rainToSnowNote?.let { \" \$it\" } ?: \"\"),"))
        // The six lines word for word, as decision 140 has them.
        assertEquals("When it rains, from Live Weather or the scene, it snows instead, with no lightning.",
            com.paperscrape.livewallpaper.ui.RAIN_TO_SNOW_LINE)
        assertEquals("Off while Blood rain is on (Halloween): only one of the two. Your choice is kept until then.",
            SettingsUiModel.BLOOD_RAIN_ALREADY_ON_LINE)
        assertEquals("Off while Turn rain to snow is on (Winter): only one of the two. Your choice is kept until then.",
            SettingsUiModel.RAIN_TO_SNOW_ALREADY_ON_LINE)
        assertEquals("Turn rain to snow is on (Seasons & decorations, Winter): rain falls as snow.", SettingsUiModel.RAIN_FALLS_AS_SNOW_LINE)
        assertEquals("Occasional lightning flashes (only while Rain is selected), no lightning while Turn rain to snow is on.",
            SettingsUiModel.THUNDERSTORM_RAIN_TO_SNOW_LINE)
        assertEquals("With Turn rain to snow on, its rain falls as snow, with no lightning.", SettingsUiModel.LIVE_WEATHER_RAIN_TO_SNOW_LINE)
    }
}
