package com.paperscrape.livewallpaper.weather

import com.paperscrape.livewallpaper.engine.DecorationExclusion
import com.paperscrape.livewallpaper.engine.PrecipitationType
import com.paperscrape.livewallpaper.engine.SceneCustomization
import com.paperscrape.livewallpaper.engine.defaultCustomizationFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Snow, from the provider to the two places snow can appear in the scene.
 *
 * There are two of them and they are **not** the same feature:
 *
 * - **Weather-driven:** snow falling through the air, from `PrecipitationType.SNOW`.
 * - **Theme-driven:** the winter presentation — roof snow, tree snow caps — from
 *   `SceneCustomization.winterColorsEnabled`, a seasonal decoration a user opts into on any
 *   theme at any time. Winter clothing is a setting of its own, `SceneCustomization.winterClothes`
 *   (decision 130), which the clothes calendar, when on, overrides on the days it covers (`dressedFor`).
 *
 * A live snowfall does not dress the buildings, and a winter palette does not make it snow: two
 * settings, which these tests pin through the snow path and the themes' defaults. Christmas is a
 * third, independent layer again.
 */
class SnowPathTest {

    /**
     * Tierra del Fuego (-54.5, -68.9), captured live at 09:00 local on 2026-08-21. A real
     * snowfall, filed the way Open-Meteo files one: a `snowfall` in centimetres alongside a
     * `precipitation` in millimetres, with `rain` and `showers` both at zero.
     *
     * A capture, not an invented body, and a mild snowfall: the harder case for the intensity floor.
     */
    private val realSnowfall = """
        {"latitude":-54.5,"longitude":-68.9,"timezone":"America/Argentina/Ushuaia",
         "utc_offset_seconds":-10800,
         "current":{"time":"2026-08-21T09:00","temperature_2m":-0.5,"precipitation":0.10,
                    "rain":0.00,"showers":0.00,"snowfall":0.07,"weather_code":73,"cloud_cover":91}}
    """.trimIndent()

    private fun snapshotOf(body: String) =
        WeatherSnapshotMapper.toSnapshot(OpenMeteoProvider.parse(body)!!)

    // -- the provider chain ---------------------------------------------------------------------

    @Test
    fun `the real snowfall reading parses with every field intact`() {
        val observation = OpenMeteoProvider.parse(realSnowfall)!!
        assertEquals(-0.5, observation.temperatureCelsius!!, 0.0001)
        assertEquals(91, observation.cloudCoverPercent)
        assertEquals(0.10, observation.precipitationMm!!, 0.0001)
        assertEquals(0.0, observation.rainMm!!, 0.0001)
        assertEquals(0.0, observation.showersMm!!, 0.0001)
        assertEquals(0.07, observation.snowfallCm!!, 0.0001)
        assertEquals(WeatherCondition.SNOW, observation.condition)
    }

    @Test
    fun `the real snowfall reading snows`() {
        val snapshot = snapshotOf(realSnowfall)
        assertEquals(PrecipitationType.SNOW, snapshot.precipitationType)
        assertTrue(snapshot.precipitationIntensity > 0f)
        assertEquals(0.91f, snapshot.cloudCoverFraction, 0.0001f)
        assertFalse(snapshot.isThunderstorm)
    }

    /**
     * The measurement that decides. `snowfall` is centimetres and `rain`/`showers` are zero here,
     * so the only field saying anything is the one that says snow.
     */
    @Test
    fun `snowfall outranks everything, including a rain code`() {
        val underRainCode = realSnowfall.replace("\"weather_code\":73", "\"weather_code\":61")
        assertEquals(PrecipitationType.SNOW, snapshotOf(underRainCode).precipitationType)
    }

    @Test
    fun `every snow code is snow and no snow code is rain`() {
        for (code in listOf(71, 73, 75, 77, 85, 86)) {
            val condition = OpenMeteoProvider.conditionForWmoCode(code)
            assertTrue("code $code", condition.isSnowy)
            assertFalse("code $code", condition.isRainy)
        }
    }

    /** The separation the forecast's kinds keep: rain is rain at -0.5 °C too, showers are rain, snow is snow. */
    @Test
    fun `rain, showers and snow stay separated`() {
        val rain = realSnowfall
            .replace("\"snowfall\":0.07", "\"snowfall\":0.00")
            .replace("\"rain\":0.00", "\"rain\":0.10")
            .replace("\"weather_code\":73", "\"weather_code\":61")
        assertEquals(PrecipitationType.RAIN, snapshotOf(rain).precipitationType)

        val showers = realSnowfall
            .replace("\"snowfall\":0.07", "\"snowfall\":0.00")
            .replace("\"showers\":0.00", "\"showers\":0.10")
            .replace("\"weather_code\":73", "\"weather_code\":80")
        assertEquals(PrecipitationType.RAIN, snapshotOf(showers).precipitationType)

        assertEquals(PrecipitationType.SNOW, snapshotOf(realSnowfall).precipitationType)
    }

    // -- the themes' own winter look ---------------------------------------------------------------

    /**
     * Roof snow and tree caps are gated on `SceneCustomization.winterColorsEnabled`, winter clothing on
     * `SceneCustomization.winterClothes` and the clothes calendar (`dressedFor`): no weather path writes any of them, and a
     * `LiveWeatherSnapshot` has no field they read. What this pins is the themes' defaults: a summer theme ships without the
     * winter look and without the Christmas layer.
     */
    @Test
    fun `a summer theme ships without the winter look or the Christmas layer`() {
        val summerScene = defaultCustomizationFor("beach")
        assertFalse("no winter look", summerScene.winterColorsEnabled)
        assertFalse("nor the Christmas layer", DecorationExclusion.christmasOn(summerScene))
    }

    /**
     * The winter presentation is a palette, and falling precipitation another setting.
     *
     * The Winter theme ships with falling snow, deliberately: a theme called Winter whose weather is
     * off is a theme whose central subject the user has to go and find in a menu. That is a *theme
     * default setting both fields*, not one field implying the other: a summer theme ships neither.
     */
    @Test
    fun `the Winter theme ships the winter palette and falling snow, a summer theme neither`() {
        val winter = defaultCustomizationFor("winter")
        assertTrue("the Winter theme dresses the scene", winter.winterColorsEnabled)
        assertTrue("and, by its own default, snows", winter.precipitation.visible)
        assertFalse("a summer theme ships no falling precipitation", defaultCustomizationFor("beach").precipitation.visible)
    }

    /**
     * Christmas is its own layer: the Christmas theme ships its three Christmas switches on (building lights, tree lights,
     * firs), and the winter palette alone is not Christmas.
     */
    @Test
    fun `Christmas ships its lights, and the winter palette alone is not Christmas`() {
        val christmas = defaultCustomizationFor("christmas")
        assertTrue((christmas.christmasBuildingLightsEnabled && christmas.christmasTreeLightsEnabled && christmas.christmasFirsEnabled))

        val winterOnly = SceneCustomization.DEFAULT.copy(winterColorsEnabled = true)
        assertFalse(DecorationExclusion.christmasOn(winterOnly))
    }

    // -- intensity ---------------------------------------------------------------------------------

    /**
     * Snow is measured in centimetres and rain in millimetres, and the intensity comes from the
     * millimetre total either way -- 0.07 cm of snow arrives with 0.10 mm of water behind it. What
     * matters is that a light snowfall is still visible rather than rounding away to nothing.
     */
    @Test
    fun `a light snowfall is still visible`() {
        val snapshot = snapshotOf(realSnowfall)
        assertTrue(snapshot.precipitationIntensity >= 0.15f)
    }

    @Test
    fun `heavier snow is heavier`() {
        val heavy = realSnowfall
            .replace("\"precipitation\":0.10", "\"precipitation\":4.00")
            .replace("\"snowfall\":0.07", "\"snowfall\":3.00")
        assertTrue(snapshotOf(heavy).precipitationIntensity > snapshotOf(realSnowfall).precipitationIntensity)
    }
}
