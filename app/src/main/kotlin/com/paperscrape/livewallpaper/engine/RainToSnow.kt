package com.paperscrape.livewallpaper.engine

import com.paperscrape.livewallpaper.weather.LiveWeatherSnapshot

/**
 * ***Turn rain to snow*** (`DESIGN_NOTES.md` decision 140: when the live weather or the scene rains, it snows instead): the
 * one place where the rain becomes snow. The renderer is handed the scene's settings through
 * [scene] and the forecast through [forecast], so every reader of what falls -- the drops and where they land
 * ([PrecipitationLook], [GroundedPrecipitation]), the umbrellas, the bar's tables, the people on the shore, the lake's waves,
 * the lightning, the sky's dimming -- reads the same snow, and none can say rain.
 *
 * - **The scene's rain** ([scene]): the theme's precipitation, on and set to Rain, is read as Snow, at its own amount, in the
 *   theme's snow colours; its thunderstorm needs Rain ([LiveWeatherSceneRules.stormActive]), so its lightning goes.
 * - **The forecast's rain** ([forecast]): a forecast of rain is read as one of snow, at the forecast's amount, and not as a
 *   thunderstorm, so no lightning; a forecast of snow, or of a thunderstorm with nothing said to fall, is read as it came.
 *
 * **Never on with *Blood rain*** (decision 140: the two exclude each other, the first on stays): the settings grey the
 * second switch (`SettingsUiModel.rainToSnow`, `bloodRain`), the store refuses it (`WallpaperPrefs`), and data holding
 * both on -- only a payload written by hand: the app never writes both -- is read with one of them off ([resolved]).
 *
 * Off ([SceneCustomization.rainToSnowEnabled] false, as in every theme) both hand back what they were given, the same object.
 */
object RainToSnow {

    /** [c] with its rain read as snow while *Turn rain to snow* is on; [c] itself otherwise, or where it does not rain. */
    fun scene(c: SceneCustomization): SceneCustomization =
        if (c.rainToSnowEnabled && c.precipitation.type == PrecipitationType.RAIN) {
            c.copy(precipitation = c.precipitation.copy(type = PrecipitationType.SNOW))
        } else {
            c
        }

    /**
     * [live] with its rain read as snow, and not as a thunderstorm, while [rainToSnow] is on; [live] itself otherwise, where it
     * reports no rain, and when there is no forecast.
     */
    fun forecast(live: LiveWeatherSnapshot?, rainToSnow: Boolean): LiveWeatherSnapshot? =
        if (live != null && rainToSnow && live.precipitationType == PrecipitationType.RAIN) {
            live.copy(precipitationType = PrecipitationType.SNOW, isThunderstorm = false)
        } else {
            live
        }

    /** Whether *Turn rain to snow* can be turned on in [c]: not while *Blood rain* is on. */
    fun allowed(c: SceneCustomization): Boolean = !c.bloodRainEnabled

    /** Whether *Blood rain* can be turned on in [c]: not while *Turn rain to snow* is on. */
    fun bloodRainAllowed(c: SceneCustomization): Boolean = !c.rainToSnowEnabled

    /**
     * [c] with at most one of the two on. Data holds both only where a payload was written by hand; then the one the theme
     * ships on stays ([themeDefaults]: *Blood rain* on the Halloween theme), and on every other theme *Turn rain to snow*, as
     * the Christmas and the Halloween decorations are read ([DecorationExclusion.resolved]).
     */
    fun resolved(c: SceneCustomization, themeDefaults: SceneCustomization): SceneCustomization {
        if (!c.rainToSnowEnabled || !c.bloodRainEnabled) return c
        return if (themeDefaults.bloodRainEnabled && !themeDefaults.rainToSnowEnabled) {
            c.copy(rainToSnowEnabled = false)
        } else {
            c.copy(bloodRainEnabled = false)
        }
    }
}
