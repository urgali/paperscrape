package com.paperscrape.livewallpaper.prefs

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import androidx.datastore.core.DataStore
import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.paperscrape.livewallpaper.prefs.PrefsRecovery.recoveringFromReadErrors
import com.paperscrape.livewallpaper.location.DeviceLocationKind
import com.paperscrape.livewallpaper.engine.AutoColorMode
import com.paperscrape.livewallpaper.engine.CustomThemeRegistry
import com.paperscrape.livewallpaper.engine.CalendarWindow
import com.paperscrape.livewallpaper.engine.SeasonalCalendar
import com.paperscrape.livewallpaper.engine.seasonalCalendarFromJsonString
import com.paperscrape.livewallpaper.engine.toJsonString
import com.paperscrape.livewallpaper.engine.ObjectVariantConfig
import com.paperscrape.livewallpaper.engine.PeopleDensity
import com.paperscrape.livewallpaper.engine.MountainLayerConfig
import com.paperscrape.livewallpaper.engine.DecorationExclusion
import com.paperscrape.livewallpaper.engine.DistantHousesConfig
import com.paperscrape.livewallpaper.engine.LakeConfig
import com.paperscrape.livewallpaper.engine.BirdsConfig
import com.paperscrape.livewallpaper.engine.BirdColorWeight
import com.paperscrape.livewallpaper.engine.StarsConfig
import com.paperscrape.livewallpaper.engine.SkyConfig
import com.paperscrape.livewallpaper.engine.SunConfig
import com.paperscrape.livewallpaper.engine.MoonConfig
import com.paperscrape.livewallpaper.engine.CloudsConfig
import com.paperscrape.livewallpaper.engine.PrecipitationConfig
import com.paperscrape.livewallpaper.engine.PrecipitationType
import com.paperscrape.livewallpaper.engine.RainToSnow
import com.paperscrape.livewallpaper.engine.RainbowConfig
import com.paperscrape.livewallpaper.engine.SceneCustomization
import com.paperscrape.livewallpaper.engine.BuildingColourDice
import com.paperscrape.livewallpaper.engine.rollsBuildingColours
import com.paperscrape.livewallpaper.engine.defaultCustomizationFor
import com.paperscrape.livewallpaper.engine.keptWithinItsControls
import com.paperscrape.livewallpaper.engine.refusedBySettings
import com.paperscrape.livewallpaper.engine.publicsCarriedOver
import com.paperscrape.livewallpaper.engine.SceneObjectCatalog
import com.paperscrape.livewallpaper.engine.StarAmount
import com.paperscrape.livewallpaper.engine.SunPositionCalculator
import com.paperscrape.livewallpaper.engine.spanOf
import com.paperscrape.livewallpaper.engine.monthDayText
import com.paperscrape.livewallpaper.engine.ClothesCalendar
import com.paperscrape.livewallpaper.engine.RandomSceneGenerator
import com.paperscrape.livewallpaper.engine.ThemeCatalog
import com.paperscrape.livewallpaper.engine.readAsDrawnBefore
import com.paperscrape.livewallpaper.engine.sceneCustomizationFromJson
import com.paperscrape.livewallpaper.engine.themeKnownAs
import com.paperscrape.livewallpaper.engine.toJson
import com.paperscrape.livewallpaper.weather.LiveWeatherStatus
import com.paperscrape.livewallpaper.weather.WeatherProviderId
import org.json.JSONObject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.io.IOException

/** The name of this store's file, shared with the instrumented tests rather than copied by hand. */
internal const val WALLPAPER_PREFS_STORE_NAME = "paperscrape_prefs"

// Without `corruptionHandler` a file damaged by a bad shutdown kills the process on every restart until
// the user clears app data. [PrefsRecovery] says why corruption, I/O failure and other errors get three
// answers, and why replacing this file cannot cost the user their custom themes.
private val Context.dataStore by preferencesDataStore(
    name = WALLPAPER_PREFS_STORE_NAME,
    corruptionHandler = PrefsRecovery.replacingCorruptFile(),
)

/** Immutable snapshot of all user-configurable wallpaper settings. */
data class WallpaperSettings(
    val themeId: String = "sunset",
    val syncWithRealTime: Boolean = true,
    val useLocationForSunTimes: Boolean = false,
    // A position typed by the user instead of the phone's fix; exclusive with useLocationForSunTimes
    // (WallpaperPrefs.setUseCustomLocation/setDeviceLocation). The sun times and Live Weather read whichever is on.
    val useCustomLocation: Boolean = false,
    /**
     * Which of the device's positioning systems [useLocationForSunTimes] means. Stored apart from the
     * on/off flag, so an install with one "Phone" setting and no key for this reads as
     * [DeviceLocationKind.NETWORK], the provider it was asking first: its behaviour and its permission
     * stay put.
     */
    val deviceLocationKind: DeviceLocationKind = DeviceLocationKind.NETWORK,
    val customLocationLatitude: Float = 45.4642f, // Milan -- an arbitrary but real default so a
    val customLocationLongitude: Float = 9.19f, // freshly-enabled toggle isn't at (0,0) in the ocean
    val customLocationLabel: String = "",
    // Live Weather: global, like the location modes it needs to know where to fetch for.
    // liveWeatherApiKey is the user's own Open-Meteo key and the only one there is (a key compiled in
    // would be readable in the dex): blank is the free keyless tier, set is the customer endpoint
    // (OpenMeteoProvider.resolveApiKey).
    val liveWeatherEnabled: Boolean = false,
    val liveWeatherApiKey: String = "",
    /**
     * Which service Live Weather fetches from, stored by
     * [com.paperscrape.livewallpaper.weather.WeatherProviderId.storageId]: a string, so reordering the
     * enum cannot reinterpret a choice and an unknown value reads as the default. Apart from every
     * other weather setting: changing provider disturbs neither the location nor the other keys.
     */
    val weatherProviderId: String = WeatherProviderId.DEFAULT.storageId,
    /**
     * The user's WeatherAPI.com key. Never compiled in, never logged, never sent anywhere but
     * WeatherAPI.com; kept apart from [liveWeatherApiKey] so switching provider and back loses neither.
     */
    val weatherApiComApiKey: String = "",
    /**
     * The user's OpenWeather key. Same rules as [weatherApiComApiKey]: never compiled in, never
     * logged, never sent anywhere but OpenWeather, and kept apart so switching provider and back
     * loses neither.
     */
    val openWeatherApiKey: String = "",
    /**
     * What Live Weather is actually doing, as a [LiveWeatherStatus.storageId]: the reason, not the
     * symptom, because the settings screen tells them apart (a missing key is one tap from fixed, a
     * dropped request is not).
     *
     * **Written by the wallpaper service, read by the settings screen**, and here rather than in a
     * store of its own because the settings flow already reaches the UI live. Not a user preference:
     * nothing in the UI sets it.
     */
    val liveWeatherStatus: String = LiveWeatherStatus.OFF.storageId,
    /**
     * Whether the app may check GitHub for a new release on its own: when the settings screen opens,
     * and -- with [updateNotificationsEnabled] -- from the update job every three hours
     * (`UpdateCheckJobService`). Off by default: a network request the user did not ask for. The
     * manual button is always there.
     */
    val automaticUpdateCheckEnabled: Boolean = false,
    /**
     * Whether a release found while nobody is looking may become a system notification. **A second
     * switch, not a new meaning for the first**: the one above was turned on by people who wanted a
     * prompt when they open the app, and a notification would change, unasked, what a control they
     * set does. Off by default, and inert while [automaticUpdateCheckEnabled] is off (the row is greyed,
     * not hidden, so the order to switch them on in shows).
     */
    val updateNotificationsEnabled: Boolean = false,
    // The device fix PaperWallpaperService resolved (WallpaperPrefs.setResolvedGpsLocation, at every
    // fix) or Update location now found (WallpaperPrefs.setDevicePositionFoundNow), apart from the
    // typed custom location. The settings name the place, not the coordinates:
    // the device fix reverse-geocoded (`LocationRow` in WeatherTimeScreen.kt), a custom location by
    // the label saved with it. Null until the first fix.
    val resolvedGpsLatitude: Float? = null,
    val resolvedGpsLongitude: Float? = null,
    /**
     * When the phone **took** the saved device fix above, as epoch millis: the moment it was saved less
     * the fix's age, so a stale position the phone held is saved with its true age (decision 112). The
     * only time a fix is saved with, and no time of the save is needed: the engine reuses a saved fix
     * with no expiry (`PaperWallpaperService.savedDeviceFix`), and the settings say this time under the position
     * ("Resolved from the GPS receiver, 3 h ago", `SettingsUiModel.devicePositionLine`): an old position
     * is still used, a town does not move, but it says how old it is. 0 when unknown -- never a fix, or
     * a position a store written before holds without this key, perhaps beside `device_fix_at`, a key
     * that is not read (decision 166) -- which is then shown with no age until a new fix arrives. Runtime
     * state of this phone, like the fix: a backup does not carry it.
     */
    val deviceFixTakenAtMillis: Long = 0L,
    /**
     * When the *Weather & time* page last asked for a refresh at once, as epoch millis; 0 never. Written
     * by *Update location now* with the position it found, and by *Update weather now* under a Custom
     * place (decision 111). The wallpaper's engine reads only that it **changed**: it takes the saved
     * position at once (sunrise and sunset) and asks the weather at its next pass on screen, whatever the
     * distance (`PaperWallpaperService`). An event of this phone, not a setting: a backup does not carry
     * it and a restore leaves it.
     */
    val refreshAskedAtMillis: Long = 0L,
    // Used only when syncWithRealTime == false; read from the store and a backup at the nearest whole hour
    // (keptFixedHour, decision 162).
    val fixedHour: Float = 18f,
    // How far near and far layers move apart while scrolling; read from the store and a backup within
    // PARALLAX_STRENGTH_MIN .. PARALLAX_STRENGTH_MAX (keptParallaxStrength, decision 162).
    val parallaxStrength: Float = 1f,
    // The scroll settings are global, not per theme: how the wallpaper moves, not how a theme looks.
    val scrollBackground: Boolean = false, // whether sun/moon/sky scroll with the parallax hills
    val swipeScroll: Boolean = true, // whether swiping between home screens scrolls the wallpaper at all
    // *Paper grain*, for the whole app: the crumpled paper over the scene (engine/PaperGrain.kt). Absent = on, also for
    // whoever updates from a version without it.
    val paperGrain: Boolean = true,
    /**
     * Whether this phone's home screen has ever moved the wallpaper with a swipe: written once, by the
     * wallpaper, the first time an engine that is not a preview sees the offset move (`SwipeReport`).
     * *Swipe scroll* reads on only after that (`SettingsUiModel.swipeScroll`), because many home
     * screens never report a swipe and the switch would be on over nothing. Runtime state of this
     * phone, like the GPS fix: a backup does not carry it and a restore leaves it.
     */
    val swipeReported: Boolean = false,
    // The continuous drift, independent of swiping: multiplies each frame's time step, not a swipe
    // offset. On by default, slow. Read from the store and a backup within SCROLL_SPEED_MIN .. SCROLL_SPEED_MAX
    // (keptScrollSpeed, extends decision 162).
    val scrollSpeed: Float = 0.15f,
    val autoThemeByDate: Boolean = false, // opt-in: overrides themeId during known seasonal windows
    /**
     * The user's edits to the holiday calendar, or [SeasonalCalendar.DEFAULT] if they have made none.
     * **Only the difference is stored**: the factory dates live in [CalendarWindow], so an install
     * that never edited the calendar resolves every date from them (`SeasonalCalendarIdentityTest`), and
     * a factory boundary moved in the code moves for everyone who has not overridden that window.
     */
    val seasonalCalendar: SeasonalCalendar = SeasonalCalendar.DEFAULT,
    /** The clothes calendar (decision 130), one for every theme. */
    val clothesCalendar: ClothesCalendar = ClothesCalendar.DEFAULT,
    /** In-progress (not yet saved) scene-object edits, and which theme they belong to. Only
     * applied when [pendingCustomizationThemeId] matches the theme actually being rendered --
     * see [com.paperscrape.livewallpaper.engine.CustomThemeRegistry.resolveActiveCustomization].
     * Switching to a different theme does *not* clear these (so switching back mid-edit resumes
     * where you left off), but they simply won't apply anywhere except that one theme. */
    val pendingCustomization: SceneCustomization = SceneCustomization.DEFAULT,
    val pendingCustomizationThemeId: String? = null,
    /**
     * Every theme that has a customization of its own on disk, keyed by theme id: **what makes a
     * per-theme edit survive editing another theme**. A live edit lands in the one-theme scratch space
     * [pendingCustomization] reads; it is archived here when another theme is edited, and restored
     * from here when this one is edited again. A theme never customised is absent and reads its defaults.
     */
    val themeCustomizations: Map<String, SceneCustomization> = emptyMap(),
) {

    /** [weatherProviderId] resolved; an unrecognised stored id reads as the default. */
    val weatherProvider: WeatherProviderId
        get() = WeatherProviderId.fromStorageId(weatherProviderId)

    /**
     * The key the **selected** provider is called with. Open-Meteo's may be blank (its free keyless
     * tier); a blank one for the others gives
     * [com.paperscrape.livewallpaper.weather.WeatherFetchResult.MissingApiKey] instead of a request.
     */
    val apiKeyForWeatherProvider: String
        get() = when (weatherProvider) {
            WeatherProviderId.OPEN_METEO -> liveWeatherApiKey
            WeatherProviderId.WEATHER_API_COM -> weatherApiComApiKey
            WeatherProviderId.OPEN_WEATHER -> openWeatherApiKey
        }

    /** [liveWeatherStatus] resolved. */
    val liveWeather: LiveWeatherStatus
        get() = LiveWeatherStatus.fromStorageId(liveWeatherStatus)

    companion object {
        /** The least and the most [parallaxStrength] a read of the store or of a backup gives (decision 162). */
        const val PARALLAX_STRENGTH_MIN = 0.5f
        const val PARALLAX_STRENGTH_MAX = 2f

        /**
         * [strength] as a read gives it: below [PARALLAX_STRENGTH_MIN] the least, above [PARALLAX_STRENGTH_MAX] the most,
         * between them the same number, bit for bit; not a finite number (NaN, infinite), [fallback].
         */
        fun keptParallaxStrength(strength: Float, fallback: Float): Float =
            if (strength.isFinite()) strength.coerceIn(PARALLAX_STRENGTH_MIN, PARALLAX_STRENGTH_MAX) else fallback

        /** The least and the most *Scroll speed* its slider offers, and a read of the store or of a backup gives (extends decision 162). */
        const val SCROLL_SPEED_MIN = 0f
        const val SCROLL_SPEED_MAX = 1f

        /**
         * [speed] as a read gives it: within [SCROLL_SPEED_MIN]..[SCROLL_SPEED_MAX], a number between them the same, bit for
         * bit; not a finite number, [fallback].
         */
        fun keptScrollSpeed(speed: Float, fallback: Float): Float =
            if (speed.isFinite()) speed.coerceIn(SCROLL_SPEED_MIN, SCROLL_SPEED_MAX) else fallback

        /** The latitudes and longitudes a Custom place can have: the coordinate fields accept nothing outside them. */
        const val LATITUDE_MIN = -90f
        const val LATITUDE_MAX = 90f
        const val LONGITUDE_MIN = -180f
        const val LONGITUDE_MAX = 180f

        /**
         * A stored or imported latitude as a read gives it (extends decision 162): one within [LATITUDE_MIN]..[LATITUDE_MAX]
         * the same, bit for bit; any other, or one that is not finite, is no place and reads [fallback], as a field that is
         * not a number does. Each coordinate on its own.
         */
        fun keptLatitude(latitude: Float, fallback: Float): Float =
            if (latitude >= LATITUDE_MIN && latitude <= LATITUDE_MAX) latitude else fallback

        /** [keptLatitude] for a longitude, within [LONGITUDE_MIN]..[LONGITUDE_MAX]. */
        fun keptLongitude(longitude: Float, fallback: Float): Float =
            if (longitude >= LONGITUDE_MIN && longitude <= LONGITUDE_MAX) longitude else fallback

        /**
         * *Use a custom place* as the *Location* choice reads the pair (extends decision 162): with *Use device location*
         * on too the choice is the device's, so the custom place reads off.
         */
        fun keptCustomLocation(useDeviceLocation: Boolean, useCustomLocation: Boolean): Boolean =
            useCustomLocation && !useDeviceLocation

        /** The first and the last hour the *Fixed time* slider offers, one whole hour a step: 24 it never writes. */
        const val FIXED_HOUR_MIN = 0f
        const val FIXED_HOUR_MAX = 23f

        /**
         * A stored or imported fixed hour as a read gives it (decision 162): **the nearest whole hour**, never cut down, so
         * 6.9999995, which a store or a backup can hold for 7, reads 7, and the scene stays where it was. An hour outside
         * 0..24 is first brought onto the clock as the scene brings it ([SunPositionCalculator.wrap24]: 30 is 6, -1 is 23), and
         * one that rounds past [FIXED_HOUR_MAX] reads [FIXED_HOUR_MIN], which is the same hour for the scene (23.6 reads 0). A
         * whole hour of the slider is the same number, bit for bit (-0 included); one that is not finite reads [fallback].
         */
        fun keptFixedHour(hour: Float, fallback: Float): Float {
            if (!hour.isFinite()) return fallback
            val inDay = if (hour >= 0f && hour <= 24f) hour else SunPositionCalculator.wrap24(hour)
            val whole = Math.round(inDay).toFloat()
            val kept = if (whole > FIXED_HOUR_MAX) SunPositionCalculator.wrap24(whole) else whole
            // Two `Float`s compared as numbers: -0 equals 0, so -0 comes back as it was read.
            return if (kept == hour) hour else kept
        }

        /**
         * A stored or imported weather provider as the page reads it and shows it (decision 162): an id no choice of the page
         * writes -- `visual_crossing`, a service the app does not talk to, among them -- reads as [WeatherProviderId.DEFAULT]'s;
         * a known one is the same.
         */
        fun keptWeatherProviderId(id: String?): String = WeatherProviderId.fromStorageId(id).storageId

        /**
         * An imported device location kind as the page writes it and the store reads it (decision 162): an id no choice of
         * the page writes -- `GPS` in capitals or ` gps` with a space among them -- reads as [DeviceLocationKind.NETWORK]'s;
         * `network` and `gps` are the same.
         */
        fun keptDeviceLocationKind(id: String?): String = DeviceLocationKind.fromStorageId(id).storageId
    }
}

/**
 * The hour the *Fixed time* slider writes, and awaits, for the one it is handed (decision 162): the nearest whole hour, as
 * [WallpaperSettings.keptFixedHour] reads it, so 6.9999995, which accessibility's set-progress hands the slider for 7, is
 * written 7 and the slider lets its copy go when the store reads 7 back. A whole hour is the same number, bit for bit.
 */
fun fixedHourAsTheSliderWrites(hour: Float): Float = WallpaperSettings.keptFixedHour(hour, hour)

/** Object categories customised one by one (visibility, density, two day/night colours), per theme,
 * through [WallpaperSettings.pendingCustomization]: the structural ones (houses, buildings, cars,
 * parasols, trees, shops, public buildings, people) on "World & scene", the seasonal decorations on
 * "Seasons & decorations". Both start from [defaultCustomizationFor], which adjusts them per theme
 * (City's dense towers, Christmas's snowmen). The storage is generic: every category has the four
 * colour keys, read only where the category has colours. */
enum class ObjectCategory {
    HOUSES, BUILDINGS, CARS, PARASOLS, TREES,
    // The shops' colours and opening hours (`SHOP_HOURS_ENABLED` and its two hours, which
    // `resetCategory(SHOPS)` puts back); whether they stand is their own switch, *Show Shops* (`SHOPS_VISIBLE`). A store without these
    // keys is read as `WallpaperPrefs.readFlatCustomization` says.
    SHOPS,
    // The public buildings (the school, the fire station, the police station, the hospital): colours and opening hours
    // (`PUBLIC_HOURS_ENABLED` and its two hours), and a switch of their own, as SHOPS.
    PUBLICS,
    // Visibility and density only: the people's artwork is finished, and a tint over it is what
    // `DESIGN_NOTES.md` decision 25 prevents.
    PEOPLE,
    SNOWMEN, GIFTS, PENGUINS, BUNNIES, EASTER_EGGS, PUMPKINS,
    // Visibility and density only, as PEOPLE: fixed art. A store without them reads the theme's own (off
    // but on Halloween).
    SCARECROWS,
    ;

    companion object {
        /**
         * The seven categories Seasons & decorations shows, each behind its season: what its "Reset
         * decorations to defaults" resets ([WallpaperPrefs.resetDecorations]), and nothing else.
         */
        val DECORATIONS: List<ObjectCategory> = listOf(SNOWMEN, GIFTS, PENGUINS, BUNNIES, EASTER_EGGS, PUMPKINS, SCARECROWS)
    }
}

/** Key-name prefix for [WallpaperPrefs]'s per-theme customization blobs. */
internal const val THEME_CUSTOMIZATION_KEY_PREFIX = "theme_customization_"

/**
 * When the phone took a device fix saved at [nowMillis] that was [ageMillis] old then
 * ([WallpaperSettings.deviceFixTakenAtMillis]). A negative age -- a cached position "from the future", the clock moved
 * back -- is taken as just taken: its true age cannot be known, and a time in the future would say nothing true.
 */
internal fun fixTakenAt(nowMillis: Long, ageMillis: Long): Long = nowMillis - ageMillis.coerceAtLeast(0L)

/**
 * [text] at most [limit] characters long. A character made of two (outside the basic plane, an emoji) is not cut in half:
 * the cut falls before it.
 */
internal fun cutWhole(text: String, limit: Int): String {
    if (text.length <= limit) return text
    val end = if (Character.isHighSurrogate(text[limit - 1])) limit - 1 else limit
    return text.substring(0, end)
}

/**
 * A place's name or a key as kept: at most [AppBackup.MAX_TEXT_SETTING_CHARS] characters ([cutWhole]), so a backup gives
 * back every text the app keeps. Its setters write it so, and the store and a backup are read so (decision 162).
 */
internal fun keptText(text: String): String = cutWhole(text, AppBackup.MAX_TEXT_SETTING_CHARS)

/**
 * `DataStore.edit`, but the write finishes even if the caller's scope is cancelled. A control's write
 * is launched from `rememberCoroutineScope()`, which leaving the page, or the system taking the Activity
 * back, cancels: a tap in that frame would bounce back, the app seeming to ignore the user. A write is a
 * few bytes and milliseconds, so making it uninterruptible costs nothing (`DurablePrefsWriteTest`).
 */
private suspend fun DataStore<Preferences>.editDurably(
    transform: suspend (MutablePreferences) -> Unit,
): Preferences = withContext(NonCancellable) { edit(transform) }

/**
 * The wallpaper's preferences, over one DataStore.
 *
 * The app builds it from a [Context], the process's one store file. The store is a constructor
 * parameter so a JVM test hands it a store over a scratch file and reads exactly what the app reads,
 * with the keys an older build wrote (`PalmsPreferenceStoreTest`).
 */
class WallpaperPrefs internal constructor(
    private val store: DataStore<Preferences>,
    /**
     * The look a theme was saved with in the gallery, if it was (`CustomThemeRegistry.savedCustomizationFor`):
     * what the first edit of such a theme starts from ([ensureFreshPendingTheme]). A parameter so a JVM
     * test can hand it its own saved looks; the app reads the registry.
     */
    private val savedLookFor: (String) -> SceneCustomization? = { CustomThemeRegistry.savedCustomizationFor(it) },
) {

    constructor(context: Context) : this(context.dataStore)

    private object Keys {
        /**
         * Night-time pedestrian and car densities: absent reads as the daytime value
         * ([PeopleDensity.resolveNightDensity]), so a store without them draws the night it drew.
         */
        val PEOPLE_NIGHT_DENSITY = floatPreferencesKey("people_night_density")
        val CARS_NIGHT_DENSITY = floatPreferencesKey("cars_night_density")
        /**
         * *Keep the road* (`SceneCustomization.keepRoad`). A store without it was written before the switch existed and
         * reads as the road it drew (`keepRoadAsDrawnBefore`); the first edit of a theme writes it ([pinKeepRoad]).
         */
        val KEEP_ROAD = booleanPreferencesKey("keep_road")
        /** *Parked cars* (`SceneCustomization.parkedCars`); absent, it reads the theme's own, on. */
        val PARKED_CARS = booleanPreferencesKey("parked_cars")
        /**
         * The one switch the six buildings among the houses had before *Show Shops* and *Show Public buildings*: read only
         * where those are absent, as the scene it drew ([placeSwitchRead]), and removed with them.
         */
        val PLACES_VISIBLE = booleanPreferencesKey("places_visible")
        /** *Show Shops* (`SceneCustomization.shopsVisible`, `DESIGN_NOTES.md` decision 109). */
        val SHOPS_VISIBLE = booleanPreferencesKey("shops_visible")
        /** *Show Public buildings* (`SceneCustomization.publicsVisible`). */
        val PUBLICS_VISIBLE = booleanPreferencesKey("publics_visible")

        /**
         * The opening hours, in three groups: the towers', the shops' (the restaurant, the bar and the
         * shop) and the public buildings' ([PUBLIC_HOURS_ENABLED]). Absent keys read as the
         * [SceneCustomization] defaults (switch off), unless the store holds the single setting
         * [BUSINESS_HOURS_ENABLED], which each group reads in their place.
         */
        val SHOP_HOURS_ENABLED = booleanPreferencesKey("shop_hours_enabled")
        val SHOP_OPEN_HOUR = floatPreferencesKey("shop_open_hour")
        val SHOP_CLOSE_HOUR = floatPreferencesKey("shop_close_hour")
        val TOWER_HOURS_ENABLED = booleanPreferencesKey("tower_hours_enabled")
        val TOWER_OPEN_HOUR = floatPreferencesKey("tower_open_hour")
        val TOWER_CLOSE_HOUR = floatPreferencesKey("tower_close_hour")

        /**
         * The public buildings' opening hours (the school, the fire station, the police station and the hospital). A
         * store without them kept the school on the shops' hours: each reads the shops' in its place
         * until the first edit writes them ([carryPublicsOver], [Keys.SCRATCH_KNOWS_PUBLICS]).
         */
        val PUBLIC_HOURS_ENABLED = booleanPreferencesKey("public_hours_enabled")
        val PUBLIC_OPEN_HOUR = floatPreferencesKey("public_open_hour")
        val PUBLIC_CLOSE_HOUR = floatPreferencesKey("public_close_hour")

        /**
         * The single opening-hours setting older stores hold, for the shops and the towers alike. Read,
         * never written: it is read into both groups (whoever had the hours on finds them on in both, at
         * the same hours), and the first edit writes both groups' keys from it and removes it
         * ([carryHoursOver]).
         */
        val BUSINESS_HOURS_ENABLED = booleanPreferencesKey("business_hours_enabled")
        val BUSINESS_OPEN_HOUR = floatPreferencesKey("business_open_hour")
        val BUSINESS_CLOSE_HOUR = floatPreferencesKey("business_close_hour")

        /**
         * The saved-themes document an import has written here but not yet into its own store.
         *
         * An import writes two DataStores with no transaction spanning them, and a process killed
         * between the two would leave the preferences new and the saved themes old. So the second
         * store's whole payload is written **inside the first store's atomic edit**, applied, then
         * cleared: the next start finds either nothing pending or the exact bytes the second store
         * should hold, and applying them again is idempotent.
         */
        val PENDING_IMPORT_THEMES = stringPreferencesKey("pending_import_themes")

        val THEME_ID = stringPreferencesKey("theme_id")
        val SYNC_REAL_TIME = booleanPreferencesKey("sync_real_time")
        val USE_LOCATION = booleanPreferencesKey("use_location")
        val USE_CUSTOM_LOCATION = booleanPreferencesKey("use_custom_location")
        val CUSTOM_LOCATION_LAT = floatPreferencesKey("custom_location_lat")
        val CUSTOM_LOCATION_LON = floatPreferencesKey("custom_location_lon")
        val CUSTOM_LOCATION_LABEL = stringPreferencesKey("custom_location_label")
        val LIVE_WEATHER_ENABLED = booleanPreferencesKey("live_weather_enabled")
        val LIVE_WEATHER_API_KEY = stringPreferencesKey("live_weather_api_key")
        val WEATHER_PROVIDER = stringPreferencesKey("weather_provider")
        // A store may still hold `visual_crossing_api_key` and the provider id `visual_crossing`, a
        // service the app does not talk to: the key is left unread, and the id reads as the default's
        // (`WallpaperSettings.keptWeatherProviderId`, decision 162).
        val WEATHER_API_COM_API_KEY = stringPreferencesKey("weatherapi_com_api_key")
        val OPEN_WEATHER_API_KEY = stringPreferencesKey("open_weather_api_key")
        val LIVE_WEATHER_STATUS = stringPreferencesKey("live_weather_status")
        val AUTOMATIC_UPDATE_CHECK = booleanPreferencesKey("automatic_update_check")
        val UPDATE_NOTIFICATIONS = booleanPreferencesKey("update_notifications")
        val RESOLVED_GPS_LAT = floatPreferencesKey("resolved_gps_lat")
        val RESOLVED_GPS_LON = floatPreferencesKey("resolved_gps_lon")
        // A store written before may hold `device_fix_at`, the moment a position was saved: a key that
        // is not read, left as it is and never written (decision 166). A position is saved with the
        // moment the phone took it, the key below.
        val DEVICE_FIX_TAKEN_AT = longPreferencesKey("device_fix_taken_at")
        val REFRESH_ASKED_AT = longPreferencesKey("refresh_asked_at")
        val DEVICE_LOCATION_KIND = stringPreferencesKey("device_location_kind")
        val FIXED_HOUR = floatPreferencesKey("fixed_hour")
        val PARALLAX_STRENGTH = floatPreferencesKey("parallax_strength")
        val AUTO_THEME_BY_DATE = booleanPreferencesKey("auto_theme_by_date")
        val SEASONAL_CALENDAR = stringPreferencesKey("seasonal_calendar_json")
        val PENDING_CUSTOMIZATION_THEME_ID = stringPreferencesKey("pending_customization_theme_id")

        /**
         * One theme's whole customization, as JSON, under a key named after that theme: the same
         * serialisation `CustomThemeStore` saves themes with (round-trip tested by
         * `CustomThemeDataJsonTest`), so a saved theme and a customised built-in are one format.
         */
        fun themeCustomization(themeId: String) =
            stringPreferencesKey("$THEME_CUSTOMIZATION_KEY_PREFIX$themeId")

        fun visible(category: ObjectCategory) = booleanPreferencesKey("obj_${category.name}_visible")
        fun density(category: ObjectCategory) = floatPreferencesKey("obj_${category.name}_density")
        fun colorDay1(category: ObjectCategory) = intPreferencesKey("obj_${category.name}_color_day_1")
        fun colorNight1(category: ObjectCategory) = intPreferencesKey("obj_${category.name}_color_night_1")
        fun colorDay2(category: ObjectCategory) = intPreferencesKey("obj_${category.name}_color_day_2")
        fun colorNight2(category: ObjectCategory) = intPreferencesKey("obj_${category.name}_color_night_2")

        /**
         * Which half of each pair the user owns, stored as [AutoColorMode.storageId]: a string, for
         * three states and so that a constant inserted in the enum repaints nothing. Absent means
         * [AutoColorMode.MANUAL].
         */
        fun autoMode1(category: ObjectCategory) = stringPreferencesKey("obj_${category.name}_auto_mode_1")
        fun autoMode2(category: ObjectCategory) = stringPreferencesKey("obj_${category.name}_auto_mode_2")
        val HILLS_VARIATION = floatPreferencesKey("hills_variation")
        val SNOW_PILES = floatPreferencesKey("snow_piles")
        val LEAF_PILES = floatPreferencesKey("leaf_piles")
        val HILLS_COLOR_DAY = intPreferencesKey("hills_color_day")
        val HILLS_COLOR_NIGHT = intPreferencesKey("hills_color_night")
        val HILLS_AUTO_MODE = stringPreferencesKey("hills_auto_mode")
        val SCROLL_BACKGROUND = booleanPreferencesKey("scroll_background")
        val SWIPE_SCROLL = booleanPreferencesKey("swipe_scroll")
        val PAPER_GRAIN = booleanPreferencesKey("paper_grain")
        val SWIPE_REPORTED = booleanPreferencesKey("swipe_reported")
        val SCROLL_SPEED = floatPreferencesKey("scroll_speed")
        fun mountainVisible(front: Boolean) = booleanPreferencesKey("mountain_${if (front) "front" else "back"}_visible")
        fun mountainDensity(front: Boolean) = floatPreferencesKey("mountain_${if (front) "front" else "back"}_density")
        fun mountainColorDay(front: Boolean) = intPreferencesKey("mountain_${if (front) "front" else "back"}_color_day")
        fun mountainColorNight(front: Boolean) = intPreferencesKey("mountain_${if (front) "front" else "back"}_color_night")
        fun mountainAutoMode(front: Boolean) = stringPreferencesKey("mountain_${if (front) "front" else "back"}_auto_mode")
        val LAKE_VISIBLE = booleanPreferencesKey("lake_visible")
        val LAKE_COLOR_DAY = intPreferencesKey("lake_color_day")
        val LAKE_COLOR_NIGHT = intPreferencesKey("lake_color_night")
        val LAKE_AUTO_MODE = stringPreferencesKey("lake_auto_mode")
        val LAKE_HEIGHT = floatPreferencesKey("lake_height")
        val LAKE_SAILBOATS_VISIBLE = booleanPreferencesKey("lake_sailboats_visible")
        val LAKE_SAILBOATS_DENSITY = floatPreferencesKey("lake_sailboats_density")
        val LAKE_DOLPHINS_VISIBLE = booleanPreferencesKey("lake_dolphins_visible")
        val LAKE_DOLPHINS_DENSITY = floatPreferencesKey("lake_dolphins_density")
        val STARS_VISIBLE = booleanPreferencesKey("stars_visible")
        /**
         * *# of Stars* in the earlier linear meaning (at most 70 stars): read only while [STARS_AMOUNT] is absent, as
         * the stars it drew ([StarAmount.fromLegacy]), and removed by the first write of the amount.
         */
        val STARS_DENSITY = floatPreferencesKey("stars_density")
        /** *# of Stars* as drawn today, 4 to 400 stars (decision 120). */
        val STARS_AMOUNT = floatPreferencesKey("stars_amount")
        /** *Shooting stars* ([StarsConfig.shooting]); absent, it reads the theme's own, on. */
        val SHOOTING_STARS_VISIBLE = booleanPreferencesKey("shooting_stars_visible")
        val SKY_COLOR_DAY_HIGH = intPreferencesKey("sky_color_day_high")
        val SKY_COLOR_DAY_LOW = intPreferencesKey("sky_color_day_low")
        val SKY_COLOR_NIGHT_HIGH = intPreferencesKey("sky_color_night_high")
        val SKY_COLOR_NIGHT_LOW = intPreferencesKey("sky_color_night_low")
        val SKY_COLOR_SUNRISE_LOW = intPreferencesKey("sky_color_sunrise_low")
        val SKY_COLOR_SUNSET_LOW = intPreferencesKey("sky_color_sunset_low")
        val SKY_AUTO_MODE_HIGH = stringPreferencesKey("sky_auto_mode_high")
        val SKY_AUTO_MODE_LOW = stringPreferencesKey("sky_auto_mode_low")
        val SKY_SUN_CLOUD_HEIGHT = floatPreferencesKey("sky_sun_cloud_height")
        val SUN_VISIBLE = booleanPreferencesKey("sun_visible")
        val SUN_COLOR = intPreferencesKey("sun_color")
        val MOON_VISIBLE = booleanPreferencesKey("moon_visible")
        val MOON_COLOR = intPreferencesKey("moon_color")
        val MOON_REALISTIC_PHASES = booleanPreferencesKey("moon_realistic_phases")
        val CLOUDS_VISIBLE = booleanPreferencesKey("clouds_visible")
        val CLOUDS_DENSITY = floatPreferencesKey("clouds_density")
        val CLOUDS_COLOR_DAY = intPreferencesKey("clouds_color_day")
        val CLOUDS_COLOR_NIGHT = intPreferencesKey("clouds_color_night")
        val CLOUDS_AUTO_MODE = stringPreferencesKey("clouds_auto_mode")
        val BIRDS_VISIBLE = booleanPreferencesKey("birds_visible")
        val BIRDS_DENSITY = floatPreferencesKey("birds_density")
        val BIRDS_NIGHT = booleanPreferencesKey("birds_night")
        fun birdColor(index: Int) = intPreferencesKey("birds_color_$index")
        fun birdWeight(index: Int) = floatPreferencesKey("birds_weight_$index")
        val PRECIPITATION_VISIBLE = booleanPreferencesKey("precipitation_visible")
        val PRECIPITATION_TYPE = stringPreferencesKey("precipitation_type")
        val PRECIPITATION_INTENSITY = floatPreferencesKey("precipitation_intensity")
        val PRECIPITATION_RAIN_COLOR_DAY = intPreferencesKey("precipitation_rain_color_day")
        val PRECIPITATION_RAIN_COLOR_NIGHT = intPreferencesKey("precipitation_rain_color_night")
        val PRECIPITATION_SNOW_COLOR_DAY = intPreferencesKey("precipitation_snow_color_day")
        val PRECIPITATION_SNOW_COLOR_NIGHT = intPreferencesKey("precipitation_snow_color_night")
        val PRECIPITATION_RAIN_AUTO_MODE = stringPreferencesKey("precipitation_rain_auto_mode")
        val PRECIPITATION_SNOW_AUTO_MODE = stringPreferencesKey("precipitation_snow_auto_mode")
        val PRECIPITATION_THUNDERSTORM = booleanPreferencesKey("precipitation_thunderstorm")
        val RAINBOW_VISIBLE = booleanPreferencesKey("rainbow_visible")
        val RAINBOW_OPACITY = floatPreferencesKey("rainbow_opacity")
        val FALL_COLORS_ENABLED = booleanPreferencesKey("fall_colors_enabled")
        val WINTER_COLORS_ENABLED = booleanPreferencesKey("winter_colors_enabled")
        /** *Winter clothes* (`SceneCustomization.winterClothes`); absent, it reads the store's own palette, the clothes it drew. */
        val WINTER_CLOTHES = booleanPreferencesKey("winter_clothes")
        /** The clothes calendar (`ClothesCalendar`, decision 130): one for every theme. */
        val CLOTHES_CALENDAR_ENABLED = booleanPreferencesKey("clothes_calendar_enabled")
        val CLOTHES_WINTER_FROM = stringPreferencesKey("clothes_winter_from")
        val CLOTHES_WINTER_TO = stringPreferencesKey("clothes_winter_to")
        val CLOTHES_SUMMER_FROM = stringPreferencesKey("clothes_summer_from")
        val CLOTHES_SUMMER_TO = stringPreferencesKey("clothes_summer_to")
        /**
         * *Lights on the buildings*, under the key of the single Christmas switch older stores hold, which the other two
         * read where they have no key of their own ([CHRISTMAS_TREE_LIGHTS_ENABLED], [CHRISTMAS_FIRS_ENABLED]).
         */
        val CHRISTMAS_DECORATIONS_ENABLED = booleanPreferencesKey("christmas_decorations_enabled")
        /** *Lights on the trees* and *Christmas firs*. Absent, each reads [CHRISTMAS_DECORATIONS_ENABLED]. */
        val CHRISTMAS_TREE_LIGHTS_ENABLED = booleanPreferencesKey("christmas_tree_lights_enabled")
        val CHRISTMAS_FIRS_ENABLED = booleanPreferencesKey("christmas_firs_enabled")
        val FLOWERS_ENABLED = booleanPreferencesKey("flowers_enabled")
        val PALMS_ENABLED = booleanPreferencesKey("palms_enabled")
        /**
         * The Palms switch on a theme whose layout plants no palm. Absent reads off: [PALMS_ENABLED]
         * is `true` on every theme, chosen or not (`SceneCustomization.palmsInsteadOfTrees`).
         */
        val PALMS_INSTEAD_OF_TREES = booleanPreferencesKey("palms_instead_of_trees")
        val HALLOWEEN_ENABLED = booleanPreferencesKey("halloween_enabled")
        val HORROR_SKY_ENABLED = booleanPreferencesKey("horror_sky_enabled")
        val SANTA_ENABLED = booleanPreferencesKey("santa_enabled")
        val FIREWORKS_ENABLED = booleanPreferencesKey("fireworks_enabled")

        /**
         * The Halloween switches. Absent, each reads as the theme's own: on in the Halloween theme, off in every other --
         * and the decorations off where the Christmas ones are on, the side chosen first (`DecorationExclusion`).
         */
        val LAUGHING_MOON_ENABLED = booleanPreferencesKey("laughing_moon_enabled")
        val NIGHT_SKY_BY_DAY_ENABLED = booleanPreferencesKey("night_sky_by_day_enabled")
        val HALLOWEEN_DECORATIONS_ENABLED = booleanPreferencesKey("halloween_decorations_enabled")
        val BLOOD_RAIN_ENABLED = booleanPreferencesKey("blood_rain_enabled")

        /** *Turn rain to snow* (decision 140), a Winter decoration's switch: absent, off, as in every theme. */
        val RAIN_TO_SNOW_ENABLED = booleanPreferencesKey("rain_to_snow_enabled")
        val HEADLESS_HORSEMAN_ENABLED = booleanPreferencesKey("headless_horseman_enabled")

        /** *Moon stays in place*. Absent, it reads as the theme's own, as the switches above. */
        val STILL_MOON_ENABLED = booleanPreferencesKey("still_moon_enabled")

        /** The distant houses on the mountains. Absent reads off, at 50 %. */
        val DISTANT_HOUSES_VISIBLE = booleanPreferencesKey("distant_houses_visible")
        val DISTANT_HOUSES_DENSITY = floatPreferencesKey("distant_houses_density")

        /**
         * Their walls (decision 135): *Same colours as Houses*, absent on (the houses' pairs), and the village's own
         * pairs and their modes, absent the pairs and modes of
         * [com.paperscrape.livewallpaper.engine.DistantHousesConfig.OWN_COLOURS] (both set by hand).
         */
        val DISTANT_HOUSES_COLOURS_FROM_HOUSES = booleanPreferencesKey("distant_houses_colours_from_houses")
        val DISTANT_HOUSES_COLOR_DAY_1 = intPreferencesKey("distant_houses_color_day_1")
        val DISTANT_HOUSES_COLOR_NIGHT_1 = intPreferencesKey("distant_houses_color_night_1")
        val DISTANT_HOUSES_COLOR_DAY_2 = intPreferencesKey("distant_houses_color_day_2")
        val DISTANT_HOUSES_COLOR_NIGHT_2 = intPreferencesKey("distant_houses_color_night_2")
        val DISTANT_HOUSES_AUTO_MODE_1 = stringPreferencesKey("distant_houses_auto_mode_1")
        val DISTANT_HOUSES_AUTO_MODE_2 = stringPreferencesKey("distant_houses_auto_mode_2")

        /**
         * Whether the live edit's keys were written by a build that knows the shops have colours of
         * their own. Absent in a store whose shops were drawn in the Buildings colours; set by the
         * first edit, which carries those colours into the shops' keys first ([ensureFreshPendingTheme],
         * [readFlatCustomization]).
         */
        val SCRATCH_KNOWS_SHOPS = booleanPreferencesKey("scratch_knows_shops")

        /**
         * The same for the public buildings' colours and hours: absent in a store whose school wore the
         * shops', set by the first edit, which carries them over first ([carryPublicsOver]).
         */
        val SCRATCH_KNOWS_PUBLICS = booleanPreferencesKey("scratch_knows_publics")
    }

    /**
     * *Show Shops* or *Show Public buildings* ([key]) in the live edit; in a store written before they existed, the one
     * switch of before and the buildings' switch ([buildingsVisible]) read as the scene they drew
     * (`SceneCustomization.placeSwitchAsDrawnBefore`), until the first edit writes it ([pinPlaceSwitches]).
     */
    private fun placeSwitchRead(prefs: Preferences, key: Preferences.Key<Boolean>, default: Boolean, buildingsVisible: Boolean): Boolean =
        prefs[key] ?: SceneCustomization.placeSwitchAsDrawnBefore(prefs[Keys.PLACES_VISIBLE] ?: default, buildingsVisible)

    private fun readVariantConfig(prefs: Preferences, category: ObjectCategory, default: ObjectVariantConfig): ObjectVariantConfig =
        ObjectVariantConfig(
            visible = prefs[Keys.visible(category)] ?: default.visible,
            density = prefs[Keys.density(category)] ?: default.density,
            colorDay1 = prefs[Keys.colorDay1(category)] ?: default.colorDay1,
            colorNight1 = prefs[Keys.colorNight1(category)] ?: default.colorNight1,
            colorDay2 = prefs[Keys.colorDay2(category)] ?: default.colorDay2,
            colorNight2 = prefs[Keys.colorNight2(category)] ?: default.colorNight2,
            autoMode1 = AutoColorMode.fromStorageId(prefs[Keys.autoMode1(category)]),
            autoMode2 = AutoColorMode.fromStorageId(prefs[Keys.autoMode2(category)]),
        )

    // **Read again when the saved themes change** ([CustomThemeRegistry.generationFlow]): a theme of the
    // user's own resolves its defaults (and a store's public buildings without keys) through the registry,
    // which its own collector fills in no fixed order with this one.
    val settingsFlow: Flow<WallpaperSettings> = store.data.recoveringFromReadErrors()
        .combine(CustomThemeRegistry.generationFlow) { prefs, _ -> prefs }
        .map { prefs -> settingsOf(prefs) }

    /**
     * The settings as stored, read once, or `null` when the store cannot be read just now (an `IOException`).
     *
     * For a reader that keeps what it reads, a backup: [settingsFlow] answers such a read with a fresh install's
     * settings ([PrefsRecovery.recoveringFromReadErrors]), which a backup would keep, and restore, as the user's. A
     * corrupt file is the store's handler's: rewritten empty once, it reads as a fresh install's.
     */
    suspend fun readSettings(): WallpaperSettings? {
        val prefs = try {
            store.data.first()
        } catch (_: IOException) {
            return null
        }
        return settingsOf(prefs)
    }

    /**
     * Every setting [prefs] holds, an absent one read as a fresh install's, each within the limits of its control (decision
     * 162 and its extension): *Parallax strength* and *Scroll speed* within their sliders, a value that is not finite read as
     * a fresh install's ([WallpaperSettings.keptParallaxStrength], [WallpaperSettings.keptScrollSpeed]); the *Location* pair
     * as its choice reads it, the device's where both are on ([WallpaperSettings.keptCustomLocation]); a coordinate that is
     * no place as a fresh install's ([WallpaperSettings.keptLatitude]); a holiday calendar its page would refuse, two windows
     * of a tier on the same day ([SeasonalCalendar.refusedBySettings]), as the factory one; the fixed hour at the nearest
     * whole hour ([WallpaperSettings.keptFixedHour]); the weather provider as the page shows it, an id no choice writes as
     * the default's ([WallpaperSettings.keptWeatherProviderId]); the place's name and the three keys cut as their fields cut
     * them ([keptText]).
     */
    private fun settingsOf(prefs: Preferences): WallpaperSettings {
        // The scratch keys are read against the defaults of the theme they are tagged with, so turning
        // Christmas's snowmen off leaves its other categories at Christmas's defaults, not flat ones.
        // Untagged, "sunset" (all off): pendingCustomization applies only to the theme it is tagged with
        // (CustomThemeRegistry.resolveActiveCustomization).
        val pendingThemeId = prefs[Keys.PENDING_CUSTOMIZATION_THEME_ID]
        val pending = readFlatCustomization(prefs, pendingThemeId ?: "sunset")
        // An absent setting reads as WallpaperSettings' own default; readUpdateSwitches repeats its two switches'.
        val fresh = WallpaperSettings()
        val useDeviceLocation = prefs[Keys.USE_LOCATION] ?: fresh.useLocationForSunTimes
        return WallpaperSettings(
            themeId = prefs[Keys.THEME_ID] ?: fresh.themeId,
            syncWithRealTime = prefs[Keys.SYNC_REAL_TIME] ?: fresh.syncWithRealTime,
            useLocationForSunTimes = useDeviceLocation,
            useCustomLocation = WallpaperSettings.keptCustomLocation(
                useDeviceLocation,
                prefs[Keys.USE_CUSTOM_LOCATION] ?: fresh.useCustomLocation,
            ),
            deviceLocationKind = DeviceLocationKind.fromStorageId(prefs[Keys.DEVICE_LOCATION_KIND]),
            customLocationLatitude = WallpaperSettings.keptLatitude(
                prefs[Keys.CUSTOM_LOCATION_LAT] ?: fresh.customLocationLatitude,
                fresh.customLocationLatitude,
            ),
            customLocationLongitude = WallpaperSettings.keptLongitude(
                prefs[Keys.CUSTOM_LOCATION_LON] ?: fresh.customLocationLongitude,
                fresh.customLocationLongitude,
            ),
            customLocationLabel = keptText(prefs[Keys.CUSTOM_LOCATION_LABEL] ?: fresh.customLocationLabel),
            liveWeatherEnabled = prefs[Keys.LIVE_WEATHER_ENABLED] ?: fresh.liveWeatherEnabled,
            liveWeatherApiKey = keptText(prefs[Keys.LIVE_WEATHER_API_KEY] ?: fresh.liveWeatherApiKey),
            weatherProviderId = WallpaperSettings.keptWeatherProviderId(prefs[Keys.WEATHER_PROVIDER]),
            weatherApiComApiKey = keptText(prefs[Keys.WEATHER_API_COM_API_KEY] ?: fresh.weatherApiComApiKey),
            openWeatherApiKey = keptText(prefs[Keys.OPEN_WEATHER_API_KEY] ?: fresh.openWeatherApiKey),
            liveWeatherStatus = prefs[Keys.LIVE_WEATHER_STATUS] ?: fresh.liveWeatherStatus,
            automaticUpdateCheckEnabled = prefs[Keys.AUTOMATIC_UPDATE_CHECK] ?: fresh.automaticUpdateCheckEnabled,
            updateNotificationsEnabled = prefs[Keys.UPDATE_NOTIFICATIONS] ?: fresh.updateNotificationsEnabled,
            resolvedGpsLatitude = prefs[Keys.RESOLVED_GPS_LAT],
            resolvedGpsLongitude = prefs[Keys.RESOLVED_GPS_LON],
            deviceFixTakenAtMillis = prefs[Keys.DEVICE_FIX_TAKEN_AT] ?: fresh.deviceFixTakenAtMillis,
            refreshAskedAtMillis = prefs[Keys.REFRESH_ASKED_AT] ?: fresh.refreshAskedAtMillis,
            fixedHour = WallpaperSettings.keptFixedHour(prefs[Keys.FIXED_HOUR] ?: fresh.fixedHour, fresh.fixedHour),
            parallaxStrength = WallpaperSettings.keptParallaxStrength(
                prefs[Keys.PARALLAX_STRENGTH] ?: fresh.parallaxStrength,
                fresh.parallaxStrength,
            ),
            scrollBackground = prefs[Keys.SCROLL_BACKGROUND] ?: fresh.scrollBackground,
            swipeScroll = prefs[Keys.SWIPE_SCROLL] ?: fresh.swipeScroll,
            paperGrain = prefs[Keys.PAPER_GRAIN] ?: fresh.paperGrain,
            swipeReported = prefs[Keys.SWIPE_REPORTED] ?: fresh.swipeReported,
            scrollSpeed = WallpaperSettings.keptScrollSpeed(prefs[Keys.SCROLL_SPEED] ?: fresh.scrollSpeed, fresh.scrollSpeed),
            autoThemeByDate = prefs[Keys.AUTO_THEME_BY_DATE] ?: fresh.autoThemeByDate,
            seasonalCalendar = seasonalCalendarFromJsonString(prefs[Keys.SEASONAL_CALENDAR]).let {
                if (it.refusedBySettings) SeasonalCalendar.DEFAULT else it
            },
            clothesCalendar = readClothesCalendar(prefs),
            pendingCustomizationThemeId = pendingThemeId,
            pendingCustomization = pending,
            // The theme under live edit is in the scratch keys until the user leaves it: folded in, so a
            // reader (a backup taken mid-edit) sees the edit.
            themeCustomizations = readThemeCustomizations(prefs, except = pendingThemeId).let { stored ->
                if (pendingThemeId == null) stored else stored + (pendingThemeId to pending)
            },
        )
    }

    /**
     * The customization the scratch keys hold, read against [themeId]'s defaults: what [settingsFlow]
     * shows and what [ensureFreshPendingTheme] archives. Each value within the limits of its control, one
     * that is not finite as the theme starts it ([keptWithinItsControls], extends decision 162).
     */
    private fun readFlatCustomization(prefs: Preferences, themeId: String): SceneCustomization {
        val defaults = defaultCustomizationFor(themeId)
        val shops = readShops(prefs, defaults)
        // Each group's own keys, or the single setting an older store holds.
        val shopHoursEnabled = prefs[Keys.SHOP_HOURS_ENABLED] ?: prefs[Keys.BUSINESS_HOURS_ENABLED] ?: defaults.shopHoursEnabled
        val shopOpenHour = prefs[Keys.SHOP_OPEN_HOUR] ?: prefs[Keys.BUSINESS_OPEN_HOUR] ?: defaults.shopOpenHour
        val shopCloseHour = prefs[Keys.SHOP_CLOSE_HOUR] ?: prefs[Keys.BUSINESS_CLOSE_HOUR] ?: defaults.shopCloseHour
        // The public buildings' hours: their keys; in a store that does not know them, the shops' hours (which
        // its school kept); once it knows them, the theme's defaults.
        val publicsKnown = prefs[Keys.SCRATCH_KNOWS_PUBLICS] == true
        // The three Christmas switches: the single switch's key is the first's, and the other two read it where they
        // have none -- whoever had the lights on finds all three on.
        val christmasLights = prefs[Keys.CHRISTMAS_DECORATIONS_ENABLED]
        val christmasBuildingLights = christmasLights ?: defaults.christmasBuildingLightsEnabled
        val christmasTreeLights = prefs[Keys.CHRISTMAS_TREE_LIGHTS_ENABLED] ?: christmasLights ?: defaults.christmasTreeLightsEnabled
        val christmasFirs = prefs[Keys.CHRISTMAS_FIRS_ENABLED] ?: christmasLights ?: defaults.christmasFirsEnabled
        // Without a key of their own, the Halloween decorations are the theme's -- and off where the Christmas ones are
        // on, the side chosen first (`DecorationExclusion`).
        val halloweenDecorations = prefs[Keys.HALLOWEEN_DECORATIONS_ENABLED]
            ?: (defaults.halloweenDecorationsEnabled && !(christmasBuildingLights || christmasTreeLights || christmasFirs))
        val buildings = readVariantConfig(prefs, ObjectCategory.BUILDINGS, towersDrawnIn(prefs, defaults.buildings))
        return SceneCustomization(
            houses = readVariantConfig(prefs, ObjectCategory.HOUSES, defaults.houses),
            buildings = buildings,
            shops = shops,
            publics = readPublics(prefs, defaults, shops),
            cars = readVariantConfig(prefs, ObjectCategory.CARS, defaults.cars),
            parasols = readVariantConfig(prefs, ObjectCategory.PARASOLS, defaults.parasols),
            people = readVariantConfig(prefs, ObjectCategory.PEOPLE, defaults.people),
            peopleNightDensity = PeopleDensity.resolveNightDensity(
                stored = prefs[Keys.PEOPLE_NIGHT_DENSITY],
                dayDensity = prefs[Keys.density(ObjectCategory.PEOPLE)] ?: defaults.people.density,
            ),
            // The pedestrians' rule, against the cars' own daytime value.
            carsNightDensity = PeopleDensity.resolveNightDensity(
                stored = prefs[Keys.CARS_NIGHT_DENSITY],
                dayDensity = prefs[Keys.density(ObjectCategory.CARS)] ?: defaults.cars.density,
            ),
            keepRoad = prefs[Keys.KEEP_ROAD] ?: false,
            parkedCars = prefs[Keys.PARKED_CARS] ?: defaults.parkedCars,
            shopsVisible = placeSwitchRead(prefs, Keys.SHOPS_VISIBLE, defaults.shopsVisible, buildings.visible),
            publicsVisible = placeSwitchRead(prefs, Keys.PUBLICS_VISIBLE, defaults.publicsVisible, buildings.visible),
            shopHoursEnabled = shopHoursEnabled,
            shopOpenHour = shopOpenHour,
            shopCloseHour = shopCloseHour,
            towerHoursEnabled = prefs[Keys.TOWER_HOURS_ENABLED] ?: prefs[Keys.BUSINESS_HOURS_ENABLED] ?: defaults.towerHoursEnabled,
            towerOpenHour = prefs[Keys.TOWER_OPEN_HOUR] ?: prefs[Keys.BUSINESS_OPEN_HOUR] ?: defaults.towerOpenHour,
            towerCloseHour = prefs[Keys.TOWER_CLOSE_HOUR] ?: prefs[Keys.BUSINESS_CLOSE_HOUR] ?: defaults.towerCloseHour,
            publicHoursEnabled = prefs[Keys.PUBLIC_HOURS_ENABLED]
                ?: if (publicsKnown) defaults.publicHoursEnabled else shopHoursEnabled,
            publicOpenHour = prefs[Keys.PUBLIC_OPEN_HOUR] ?: if (publicsKnown) defaults.publicOpenHour else shopOpenHour,
            publicCloseHour = prefs[Keys.PUBLIC_CLOSE_HOUR] ?: if (publicsKnown) defaults.publicCloseHour else shopCloseHour,
            trees = readVariantConfig(prefs, ObjectCategory.TREES, defaults.trees),
            snowmen = readVariantConfig(prefs, ObjectCategory.SNOWMEN, defaults.snowmen),
            gifts = readVariantConfig(prefs, ObjectCategory.GIFTS, defaults.gifts),
            penguins = readVariantConfig(prefs, ObjectCategory.PENGUINS, defaults.penguins),
            bunnies = readVariantConfig(prefs, ObjectCategory.BUNNIES, defaults.bunnies),
            easterEggs = readVariantConfig(prefs, ObjectCategory.EASTER_EGGS, defaults.easterEggs),
            pumpkins = readVariantConfig(prefs, ObjectCategory.PUMPKINS, defaults.pumpkins),
            scarecrows = readVariantConfig(prefs, ObjectCategory.SCARECROWS, defaults.scarecrows),
            hillsVariation = prefs[Keys.HILLS_VARIATION] ?: defaults.hillsVariation,
            snowPiles = prefs[Keys.SNOW_PILES] ?: defaults.snowPiles,
            leafPiles = prefs[Keys.LEAF_PILES] ?: defaults.leafPiles,
            hillsColorDay = prefs[Keys.HILLS_COLOR_DAY] ?: defaults.hillsColorDay,
            hillsColorNight = prefs[Keys.HILLS_COLOR_NIGHT] ?: defaults.hillsColorNight,
            hillsAutoMode = AutoColorMode.fromStorageId(prefs[Keys.HILLS_AUTO_MODE]),
            mountainsFront = MountainLayerConfig(
                visible = prefs[Keys.mountainVisible(true)] ?: defaults.mountainsFront.visible,
                density = prefs[Keys.mountainDensity(true)] ?: defaults.mountainsFront.density,
                colorDay = prefs[Keys.mountainColorDay(true)] ?: defaults.mountainsFront.colorDay,
                colorNight = prefs[Keys.mountainColorNight(true)] ?: defaults.mountainsFront.colorNight,
                autoMode = AutoColorMode.fromStorageId(prefs[Keys.mountainAutoMode(true)]),
            ),
            mountainsBack = MountainLayerConfig(
                visible = prefs[Keys.mountainVisible(false)] ?: defaults.mountainsBack.visible,
                density = prefs[Keys.mountainDensity(false)] ?: defaults.mountainsBack.density,
                colorDay = prefs[Keys.mountainColorDay(false)] ?: defaults.mountainsBack.colorDay,
                colorNight = prefs[Keys.mountainColorNight(false)] ?: defaults.mountainsBack.colorNight,
                autoMode = AutoColorMode.fromStorageId(prefs[Keys.mountainAutoMode(false)]),
            ),
            distantHouses = DistantHousesConfig(
                visible = prefs[Keys.DISTANT_HOUSES_VISIBLE] ?: defaults.distantHouses.visible,
                density = prefs[Keys.DISTANT_HOUSES_DENSITY] ?: defaults.distantHouses.density,
                coloursFromHouses = prefs[Keys.DISTANT_HOUSES_COLOURS_FROM_HOUSES] ?: defaults.distantHouses.coloursFromHouses,
                colours = defaults.distantHouses.colours.copy(
                    colorDay1 = prefs[Keys.DISTANT_HOUSES_COLOR_DAY_1] ?: defaults.distantHouses.colours.colorDay1,
                    colorNight1 = prefs[Keys.DISTANT_HOUSES_COLOR_NIGHT_1] ?: defaults.distantHouses.colours.colorNight1,
                    colorDay2 = prefs[Keys.DISTANT_HOUSES_COLOR_DAY_2] ?: defaults.distantHouses.colours.colorDay2,
                    colorNight2 = prefs[Keys.DISTANT_HOUSES_COLOR_NIGHT_2] ?: defaults.distantHouses.colours.colorNight2,
                    autoMode1 = prefs[Keys.DISTANT_HOUSES_AUTO_MODE_1]?.let { AutoColorMode.fromStorageId(it) } ?: defaults.distantHouses.colours.autoMode1,
                    autoMode2 = prefs[Keys.DISTANT_HOUSES_AUTO_MODE_2]?.let { AutoColorMode.fromStorageId(it) } ?: defaults.distantHouses.colours.autoMode2,
                ),
            ),
            lake = LakeConfig(
                visible = prefs[Keys.LAKE_VISIBLE] ?: defaults.lake.visible,
                colorDay = prefs[Keys.LAKE_COLOR_DAY] ?: defaults.lake.colorDay,
                colorNight = prefs[Keys.LAKE_COLOR_NIGHT] ?: defaults.lake.colorNight,
                height = prefs[Keys.LAKE_HEIGHT] ?: defaults.lake.height,
                sailboatsVisible = prefs[Keys.LAKE_SAILBOATS_VISIBLE] ?: defaults.lake.sailboatsVisible,
                sailboatsDensity = prefs[Keys.LAKE_SAILBOATS_DENSITY] ?: defaults.lake.sailboatsDensity,
                dolphinsVisible = prefs[Keys.LAKE_DOLPHINS_VISIBLE] ?: defaults.lake.dolphinsVisible,
                dolphinsDensity = prefs[Keys.LAKE_DOLPHINS_DENSITY] ?: defaults.lake.dolphinsDensity,
                autoMode = AutoColorMode.fromStorageId(prefs[Keys.LAKE_AUTO_MODE]),
            ),
            stars = StarsConfig(
                visible = prefs[Keys.STARS_VISIBLE] ?: defaults.stars.visible,
                density = prefs[Keys.STARS_AMOUNT]
                    ?: prefs[Keys.STARS_DENSITY]?.let { StarAmount.fromLegacy(it) }
                    ?: defaults.stars.density,
                shooting = prefs[Keys.SHOOTING_STARS_VISIBLE] ?: defaults.stars.shooting,
            ),
            sky = SkyConfig(
                colorDayHigh = prefs[Keys.SKY_COLOR_DAY_HIGH] ?: defaults.sky.colorDayHigh,
                colorDayLow = prefs[Keys.SKY_COLOR_DAY_LOW] ?: defaults.sky.colorDayLow,
                colorNightHigh = prefs[Keys.SKY_COLOR_NIGHT_HIGH] ?: defaults.sky.colorNightHigh,
                colorNightLow = prefs[Keys.SKY_COLOR_NIGHT_LOW] ?: defaults.sky.colorNightLow,
                colorSunriseLow = prefs[Keys.SKY_COLOR_SUNRISE_LOW] ?: defaults.sky.colorSunriseLow,
                colorSunsetLow = prefs[Keys.SKY_COLOR_SUNSET_LOW] ?: defaults.sky.colorSunsetLow,
                sunCloudHeight = prefs[Keys.SKY_SUN_CLOUD_HEIGHT] ?: defaults.sky.sunCloudHeight,
                autoModeHigh = AutoColorMode.fromStorageId(prefs[Keys.SKY_AUTO_MODE_HIGH]),
                autoModeLow = AutoColorMode.fromStorageId(prefs[Keys.SKY_AUTO_MODE_LOW]),
            ),
            sun = SunConfig(
                visible = prefs[Keys.SUN_VISIBLE] ?: defaults.sun.visible,
                color = prefs[Keys.SUN_COLOR] ?: defaults.sun.color,
            ),
            moon = MoonConfig(
                visible = prefs[Keys.MOON_VISIBLE] ?: defaults.moon.visible,
                color = prefs[Keys.MOON_COLOR] ?: defaults.moon.color,
                realisticPhases = prefs[Keys.MOON_REALISTIC_PHASES] ?: defaults.moon.realisticPhases,
            ),
            clouds = CloudsConfig(
                visible = prefs[Keys.CLOUDS_VISIBLE] ?: defaults.clouds.visible,
                density = prefs[Keys.CLOUDS_DENSITY] ?: defaults.clouds.density,
                colorDay = prefs[Keys.CLOUDS_COLOR_DAY] ?: defaults.clouds.colorDay,
                colorNight = prefs[Keys.CLOUDS_COLOR_NIGHT] ?: defaults.clouds.colorNight,
                autoMode = AutoColorMode.fromStorageId(prefs[Keys.CLOUDS_AUTO_MODE]),
            ),
            birds = BirdsConfig(
                visible = prefs[Keys.BIRDS_VISIBLE] ?: defaults.birds.visible,
                density = prefs[Keys.BIRDS_DENSITY] ?: defaults.birds.density,
                nightBirds = prefs[Keys.BIRDS_NIGHT] ?: defaults.birds.nightBirds,
                colors = defaults.birds.colors.mapIndexed { index, default ->
                    BirdColorWeight(
                        color = prefs[Keys.birdColor(index)] ?: default.color,
                        weight = prefs[Keys.birdWeight(index)] ?: default.weight,
                    )
                },
            ),
            precipitation = PrecipitationConfig(
                visible = prefs[Keys.PRECIPITATION_VISIBLE] ?: defaults.precipitation.visible,
                type = prefs[Keys.PRECIPITATION_TYPE]?.let { runCatching { PrecipitationType.valueOf(it) }.getOrNull() }
                    ?: defaults.precipitation.type,
                intensity = prefs[Keys.PRECIPITATION_INTENSITY] ?: defaults.precipitation.intensity,
                rainColorDay = prefs[Keys.PRECIPITATION_RAIN_COLOR_DAY] ?: defaults.precipitation.rainColorDay,
                rainColorNight = prefs[Keys.PRECIPITATION_RAIN_COLOR_NIGHT] ?: defaults.precipitation.rainColorNight,
                snowColorDay = prefs[Keys.PRECIPITATION_SNOW_COLOR_DAY] ?: defaults.precipitation.snowColorDay,
                snowColorNight = prefs[Keys.PRECIPITATION_SNOW_COLOR_NIGHT] ?: defaults.precipitation.snowColorNight,
                thunderstorm = prefs[Keys.PRECIPITATION_THUNDERSTORM] ?: defaults.precipitation.thunderstorm,
                rainAutoMode = AutoColorMode.fromStorageId(prefs[Keys.PRECIPITATION_RAIN_AUTO_MODE]),
                snowAutoMode = AutoColorMode.fromStorageId(prefs[Keys.PRECIPITATION_SNOW_AUTO_MODE]),
            ),
            rainbow = RainbowConfig(
                visible = prefs[Keys.RAINBOW_VISIBLE] ?: defaults.rainbow.visible,
                opacity = prefs[Keys.RAINBOW_OPACITY] ?: defaults.rainbow.opacity,
            ),
            fallColorsEnabled = prefs[Keys.FALL_COLORS_ENABLED] ?: defaults.fallColorsEnabled,
            winterColorsEnabled = prefs[Keys.WINTER_COLORS_ENABLED] ?: defaults.winterColorsEnabled,
            winterClothes = prefs[Keys.WINTER_CLOTHES] ?: prefs[Keys.WINTER_COLORS_ENABLED] ?: defaults.winterClothes,
            christmasBuildingLightsEnabled = christmasBuildingLights,
            christmasTreeLightsEnabled = christmasTreeLights,
            christmasFirsEnabled = christmasFirs,
            flowersEnabled = prefs[Keys.FLOWERS_ENABLED] ?: defaults.flowersEnabled,
            palmsEnabled = prefs[Keys.PALMS_ENABLED] ?: defaults.palmsEnabled,
            palmsInsteadOfTrees = prefs[Keys.PALMS_INSTEAD_OF_TREES] ?: defaults.palmsInsteadOfTrees,
            halloweenEnabled = prefs[Keys.HALLOWEEN_ENABLED] ?: defaults.halloweenEnabled,
            horrorSkyEnabled = prefs[Keys.HORROR_SKY_ENABLED] ?: defaults.horrorSkyEnabled,
            laughingMoonEnabled = prefs[Keys.LAUGHING_MOON_ENABLED] ?: defaults.laughingMoonEnabled,
            nightSkyByDayEnabled = prefs[Keys.NIGHT_SKY_BY_DAY_ENABLED] ?: defaults.nightSkyByDayEnabled,
            stillMoonEnabled = prefs[Keys.STILL_MOON_ENABLED] ?: defaults.stillMoonEnabled,
            halloweenDecorationsEnabled = halloweenDecorations,
            bloodRainEnabled = prefs[Keys.BLOOD_RAIN_ENABLED] ?: defaults.bloodRainEnabled,
            rainToSnowEnabled = prefs[Keys.RAIN_TO_SNOW_ENABLED] ?: defaults.rainToSnowEnabled,
            headlessHorsemanEnabled = prefs[Keys.HEADLESS_HORSEMAN_ENABLED] ?: defaults.headlessHorsemanEnabled,
            santaEnabled = prefs[Keys.SANTA_ENABLED] ?: defaults.santaEnabled,
            fireworksEnabled = prefs[Keys.FIREWORKS_ENABLED] ?: defaults.fireworksEnabled,
        ).keptWithinItsControls(defaults).let { DecorationExclusion.resolvedOn(it, defaults, themeId) }.let { RainToSnow.resolved(it, defaults) }.let { read ->
            // A store without *Keep the road* was written before it existed: read as the scene it drew (decisions 102
            // and 104), until the first edit writes what it reads ([pinKeepRoad]).
            if (prefs[Keys.KEEP_ROAD] != null) read else read.readAsDrawnBefore(SceneObjectCatalog.streetDrawnBefore(themeId))
        }
    }

    /**
     * The shops' colours in the live edit.
     *
     * **A store without shop keys drew its shops in the Buildings colours.** Where its live edit holds
     * a Buildings colour the user chose, the shops read as that pair (each colour stored, or the slate
     * of [SceneCustomization.DEFAULT], and the stored modes), keeping the look; where it holds none,
     * they start from the theme's own shop colours, as the towers do. The first edit writes that into
     * the shop keys and marks the space ([Keys.SCRATCH_KNOWS_SHOPS], [ensureFreshPendingTheme]); then
     * "Reset Shops to default" means the theme's shop colours.
     */
    private fun readShops(prefs: Preferences, defaults: SceneCustomization): ObjectVariantConfig {
        if (prefs[Keys.SCRATCH_KNOWS_SHOPS] == true || !holdsCategoryColour(prefs, ObjectCategory.BUILDINGS)) {
            return readVariantConfig(prefs, ObjectCategory.SHOPS, defaults.shops)
        }
        val drawnIn = SceneCustomization.DEFAULT.buildings
        return defaults.shops.copy(
            colorDay1 = prefs[Keys.colorDay1(ObjectCategory.BUILDINGS)] ?: drawnIn.colorDay1,
            colorNight1 = prefs[Keys.colorNight1(ObjectCategory.BUILDINGS)] ?: drawnIn.colorNight1,
            colorDay2 = prefs[Keys.colorDay2(ObjectCategory.BUILDINGS)] ?: drawnIn.colorDay2,
            colorNight2 = prefs[Keys.colorNight2(ObjectCategory.BUILDINGS)] ?: drawnIn.colorNight2,
            autoMode1 = AutoColorMode.fromStorageId(prefs[Keys.autoMode1(ObjectCategory.BUILDINGS)]),
            autoMode2 = AutoColorMode.fromStorageId(prefs[Keys.autoMode2(ObjectCategory.BUILDINGS)]),
        )
    }

    /**
     * The public buildings' colours in the live edit. **A store without public keys dressed its school
     * in the shops' colours**, read as [publicsCarriedOver] says: [shops] where changed by hand, the
     * theme's own pair where not. The first edit writes that into the public keys and marks the space
     * ([Keys.SCRATCH_KNOWS_PUBLICS], [carryPublicsOver]).
     */
    private fun readPublics(prefs: Preferences, defaults: SceneCustomization, shops: ObjectVariantConfig): ObjectVariantConfig =
        if (prefs[Keys.SCRATCH_KNOWS_PUBLICS] == true || holdsCategoryColour(prefs, ObjectCategory.PUBLICS)) {
            readVariantConfig(prefs, ObjectCategory.PUBLICS, defaults.publics)
        } else {
            publicsCarriedOver(shops, defaults)
        }

    /**
     * What the live edit's Buildings keys are read against: the theme's defaults -- or, for a store
     * without shop keys that holds a Buildings colour the user chose, the slate its towers were drawn
     * in, so the pair keeps its look instead of mixing the user's colour with the theme's. Written into
     * the keys by [carryShopsOver] at the first edit.
     */
    private fun towersDrawnIn(prefs: Preferences, defaults: ObjectVariantConfig): ObjectVariantConfig {
        if (prefs[Keys.SCRATCH_KNOWS_SHOPS] == true || !holdsCategoryColour(prefs, ObjectCategory.BUILDINGS)) return defaults
        val slate = SceneCustomization.DEFAULT.buildings
        return defaults.copy(
            colorDay1 = slate.colorDay1, colorNight1 = slate.colorNight1,
            colorDay2 = slate.colorDay2, colorNight2 = slate.colorNight2,
        )
    }

    /** Whether the live edit holds any of [category]'s four colours or two modes. */
    private fun holdsCategoryColour(prefs: Preferences, category: ObjectCategory): Boolean =
        prefs[Keys.colorDay1(category)] != null || prefs[Keys.colorNight1(category)] != null ||
            prefs[Keys.colorDay2(category)] != null || prefs[Keys.colorNight2(category)] != null ||
            prefs[Keys.autoMode1(category)] != null || prefs[Keys.autoMode2(category)] != null

    /** Every theme that has a persisted customization of its own, keyed by theme id; [except]'s is not read: its live edit stands for it. */
    private fun readThemeCustomizations(prefs: Preferences, except: String?): Map<String, SceneCustomization> {
        val out = HashMap<String, SceneCustomization>()
        for ((key, value) in prefs.asMap()) {
            val id = key.name.removePrefix(THEME_CUSTOMIZATION_KEY_PREFIX)
            if (id === key.name || value !is String || id == except) continue
            out[id] = sceneCustomizationFromJson(runCatching { JSONObject(value) }.getOrNull(), themeKnownAs(id))
        }
        return out
    }

    /**
     * Writes [c] into the flat scratch keys -- the inverse of [readFlatCustomization], key for key,
     * the automatic day/night modes included: a field left out comes back at its default when the
     * theme is restored from its archive, and the next edit writes that loss to disk. Nothing holds
     * every field to it at once: each switch's store test takes its own through the archive and back
     * (`ShootingStarsPreferenceStoreTest`, `PalmsPreferenceStoreTest`, `RainToSnowTest` among them).
     */
    private fun MutablePreferences.writeFlatCustomization(c: SceneCustomization) {
        fun variant(category: ObjectCategory, config: ObjectVariantConfig) {
            this[Keys.visible(category)] = config.visible
            this[Keys.density(category)] = config.density
            this[Keys.colorDay1(category)] = config.colorDay1
            this[Keys.colorNight1(category)] = config.colorNight1
            this[Keys.colorDay2(category)] = config.colorDay2
            this[Keys.colorNight2(category)] = config.colorNight2
            this[Keys.autoMode1(category)] = config.autoMode1.storageId
            this[Keys.autoMode2(category)] = config.autoMode2.storageId
        }
        variant(ObjectCategory.HOUSES, c.houses)
        variant(ObjectCategory.BUILDINGS, c.buildings)
        variant(ObjectCategory.SHOPS, c.shops)
        variant(ObjectCategory.PUBLICS, c.publics)
        variant(ObjectCategory.CARS, c.cars)
        variant(ObjectCategory.PARASOLS, c.parasols)
        variant(ObjectCategory.PEOPLE, c.people)
        variant(ObjectCategory.TREES, c.trees)
        variant(ObjectCategory.SNOWMEN, c.snowmen)
        variant(ObjectCategory.GIFTS, c.gifts)
        variant(ObjectCategory.PENGUINS, c.penguins)
        variant(ObjectCategory.BUNNIES, c.bunnies)
        variant(ObjectCategory.EASTER_EGGS, c.easterEggs)
        variant(ObjectCategory.PUMPKINS, c.pumpkins)
        variant(ObjectCategory.SCARECROWS, c.scarecrows)
        this[Keys.PEOPLE_NIGHT_DENSITY] = c.peopleNightDensity
        this[Keys.CARS_NIGHT_DENSITY] = c.carsNightDensity
        this[Keys.KEEP_ROAD] = c.keepRoad
        this[Keys.PARKED_CARS] = c.parkedCars
        this[Keys.SHOPS_VISIBLE] = c.shopsVisible
        this[Keys.PUBLICS_VISIBLE] = c.publicsVisible
        this[Keys.SHOP_HOURS_ENABLED] = c.shopHoursEnabled
        this[Keys.SHOP_OPEN_HOUR] = c.shopOpenHour
        this[Keys.SHOP_CLOSE_HOUR] = c.shopCloseHour
        this[Keys.TOWER_HOURS_ENABLED] = c.towerHoursEnabled
        this[Keys.TOWER_OPEN_HOUR] = c.towerOpenHour
        this[Keys.TOWER_CLOSE_HOUR] = c.towerCloseHour
        this[Keys.PUBLIC_HOURS_ENABLED] = c.publicHoursEnabled
        this[Keys.PUBLIC_OPEN_HOUR] = c.publicOpenHour
        this[Keys.PUBLIC_CLOSE_HOUR] = c.publicCloseHour
        // All three groups are written, so the single older setting has nothing left to say.
        remove(Keys.BUSINESS_HOURS_ENABLED)
        remove(Keys.BUSINESS_OPEN_HOUR)
        remove(Keys.BUSINESS_CLOSE_HOUR)
        this[Keys.HILLS_VARIATION] = c.hillsVariation
        this[Keys.SNOW_PILES] = c.snowPiles
        this[Keys.LEAF_PILES] = c.leafPiles
        this[Keys.HILLS_COLOR_DAY] = c.hillsColorDay
        this[Keys.HILLS_COLOR_NIGHT] = c.hillsColorNight
        this[Keys.HILLS_AUTO_MODE] = c.hillsAutoMode.storageId
        for ((front, m) in listOf(true to c.mountainsFront, false to c.mountainsBack)) {
            this[Keys.mountainVisible(front)] = m.visible
            this[Keys.mountainDensity(front)] = m.density
            this[Keys.mountainColorDay(front)] = m.colorDay
            this[Keys.mountainColorNight(front)] = m.colorNight
            this[Keys.mountainAutoMode(front)] = m.autoMode.storageId
        }
        this[Keys.DISTANT_HOUSES_VISIBLE] = c.distantHouses.visible
        this[Keys.DISTANT_HOUSES_DENSITY] = c.distantHouses.density
        this[Keys.DISTANT_HOUSES_COLOURS_FROM_HOUSES] = c.distantHouses.coloursFromHouses
        this[Keys.DISTANT_HOUSES_COLOR_DAY_1] = c.distantHouses.colours.colorDay1
        this[Keys.DISTANT_HOUSES_COLOR_NIGHT_1] = c.distantHouses.colours.colorNight1
        this[Keys.DISTANT_HOUSES_COLOR_DAY_2] = c.distantHouses.colours.colorDay2
        this[Keys.DISTANT_HOUSES_COLOR_NIGHT_2] = c.distantHouses.colours.colorNight2
        this[Keys.DISTANT_HOUSES_AUTO_MODE_1] = c.distantHouses.colours.autoMode1.storageId
        this[Keys.DISTANT_HOUSES_AUTO_MODE_2] = c.distantHouses.colours.autoMode2.storageId
        this[Keys.LAKE_VISIBLE] = c.lake.visible
        this[Keys.LAKE_COLOR_DAY] = c.lake.colorDay
        this[Keys.LAKE_COLOR_NIGHT] = c.lake.colorNight
        this[Keys.LAKE_HEIGHT] = c.lake.height
        this[Keys.LAKE_SAILBOATS_VISIBLE] = c.lake.sailboatsVisible
        this[Keys.LAKE_SAILBOATS_DENSITY] = c.lake.sailboatsDensity
        this[Keys.LAKE_DOLPHINS_VISIBLE] = c.lake.dolphinsVisible
        this[Keys.LAKE_DOLPHINS_DENSITY] = c.lake.dolphinsDensity
        this[Keys.LAKE_AUTO_MODE] = c.lake.autoMode.storageId
        this[Keys.STARS_VISIBLE] = c.stars.visible
        this[Keys.STARS_AMOUNT] = c.stars.density
        remove(Keys.STARS_DENSITY)
        this[Keys.SHOOTING_STARS_VISIBLE] = c.stars.shooting
        this[Keys.SKY_COLOR_DAY_HIGH] = c.sky.colorDayHigh
        this[Keys.SKY_COLOR_DAY_LOW] = c.sky.colorDayLow
        this[Keys.SKY_COLOR_NIGHT_HIGH] = c.sky.colorNightHigh
        this[Keys.SKY_COLOR_NIGHT_LOW] = c.sky.colorNightLow
        this[Keys.SKY_COLOR_SUNRISE_LOW] = c.sky.colorSunriseLow
        this[Keys.SKY_COLOR_SUNSET_LOW] = c.sky.colorSunsetLow
        this[Keys.SKY_SUN_CLOUD_HEIGHT] = c.sky.sunCloudHeight
        this[Keys.SKY_AUTO_MODE_HIGH] = c.sky.autoModeHigh.storageId
        this[Keys.SKY_AUTO_MODE_LOW] = c.sky.autoModeLow.storageId
        this[Keys.SUN_VISIBLE] = c.sun.visible
        this[Keys.SUN_COLOR] = c.sun.color
        this[Keys.MOON_VISIBLE] = c.moon.visible
        this[Keys.MOON_COLOR] = c.moon.color
        this[Keys.MOON_REALISTIC_PHASES] = c.moon.realisticPhases
        this[Keys.CLOUDS_VISIBLE] = c.clouds.visible
        this[Keys.CLOUDS_DENSITY] = c.clouds.density
        this[Keys.CLOUDS_COLOR_DAY] = c.clouds.colorDay
        this[Keys.CLOUDS_COLOR_NIGHT] = c.clouds.colorNight
        this[Keys.CLOUDS_AUTO_MODE] = c.clouds.autoMode.storageId
        this[Keys.BIRDS_VISIBLE] = c.birds.visible
        this[Keys.BIRDS_DENSITY] = c.birds.density
        this[Keys.BIRDS_NIGHT] = c.birds.nightBirds
        c.birds.colors.forEachIndexed { index, weight ->
            this[Keys.birdColor(index)] = weight.color
            this[Keys.birdWeight(index)] = weight.weight
        }
        this[Keys.PRECIPITATION_VISIBLE] = c.precipitation.visible
        this[Keys.PRECIPITATION_TYPE] = c.precipitation.type.name
        this[Keys.PRECIPITATION_INTENSITY] = c.precipitation.intensity
        this[Keys.PRECIPITATION_RAIN_COLOR_DAY] = c.precipitation.rainColorDay
        this[Keys.PRECIPITATION_RAIN_COLOR_NIGHT] = c.precipitation.rainColorNight
        this[Keys.PRECIPITATION_SNOW_COLOR_DAY] = c.precipitation.snowColorDay
        this[Keys.PRECIPITATION_SNOW_COLOR_NIGHT] = c.precipitation.snowColorNight
        this[Keys.PRECIPITATION_THUNDERSTORM] = c.precipitation.thunderstorm
        this[Keys.PRECIPITATION_RAIN_AUTO_MODE] = c.precipitation.rainAutoMode.storageId
        this[Keys.PRECIPITATION_SNOW_AUTO_MODE] = c.precipitation.snowAutoMode.storageId
        this[Keys.RAINBOW_VISIBLE] = c.rainbow.visible
        this[Keys.RAINBOW_OPACITY] = c.rainbow.opacity
        this[Keys.FALL_COLORS_ENABLED] = c.fallColorsEnabled
        this[Keys.WINTER_COLORS_ENABLED] = c.winterColorsEnabled
        this[Keys.WINTER_CLOTHES] = c.winterClothes
        this[Keys.CHRISTMAS_DECORATIONS_ENABLED] = c.christmasBuildingLightsEnabled
        this[Keys.CHRISTMAS_TREE_LIGHTS_ENABLED] = c.christmasTreeLightsEnabled
        this[Keys.CHRISTMAS_FIRS_ENABLED] = c.christmasFirsEnabled
        this[Keys.FLOWERS_ENABLED] = c.flowersEnabled
        this[Keys.PALMS_ENABLED] = c.palmsEnabled
        this[Keys.PALMS_INSTEAD_OF_TREES] = c.palmsInsteadOfTrees
        this[Keys.HALLOWEEN_ENABLED] = c.halloweenEnabled
        this[Keys.HORROR_SKY_ENABLED] = c.horrorSkyEnabled
        this[Keys.LAUGHING_MOON_ENABLED] = c.laughingMoonEnabled
        this[Keys.NIGHT_SKY_BY_DAY_ENABLED] = c.nightSkyByDayEnabled
        this[Keys.STILL_MOON_ENABLED] = c.stillMoonEnabled
        this[Keys.HALLOWEEN_DECORATIONS_ENABLED] = c.halloweenDecorationsEnabled
        this[Keys.BLOOD_RAIN_ENABLED] = c.bloodRainEnabled
        this[Keys.RAIN_TO_SNOW_ENABLED] = c.rainToSnowEnabled
        this[Keys.HEADLESS_HORSEMAN_ENABLED] = c.headlessHorsemanEnabled
        this[Keys.SANTA_ENABLED] = c.santaEnabled
        this[Keys.FIREWORKS_ENABLED] = c.fireworksEnabled
    }

    /**
     * [replaceAll], plus the saved-themes document the caller is about to apply to the other store.
     *
     * One atomic edit carrying both halves of an import's first step ([Keys.PENDING_IMPORT_THEMES] says
     * why the second store's payload travels inside the first store's write).
     */
    suspend fun replaceAllStagingThemes(
        settings: AppBackup.BackupSettings,
        themeCustomizations: Map<String, SceneCustomization>,
        pendingThemesJson: String,
    ) = replaceAll(settings, themeCustomizations, pendingThemesJson)

    /** The document an interrupted import left behind, or `null` if there is none. */
    suspend fun pendingImportThemes(): String? =
        store.data.first()[Keys.PENDING_IMPORT_THEMES]

    /** Marks the import complete. Safe to call when there is nothing pending. */
    suspend fun clearPendingImportThemes() {
        store.editDurably { it.remove(Keys.PENDING_IMPORT_THEMES) }
    }

    /**
     * Replaces every global preference and every per-theme customization in one transaction.
     *
     * Used by backup import and its rollback. **One `edit` block**, so a reader sees the whole previous
     * state or the whole new one, never a mixture; keeping it in step with `CustomThemeStore` is
     * [BackupRepository]'s job. The scratch keys and their marker are cleared, not restored: the
     * restored per-theme blobs are the truth. Runtime state a backup does not carry (the GPS fix and when
     * it was taken, the page's last refresh ask, the live weather status) is left as it is on this device.
     */
    suspend fun replaceAll(
        settings: AppBackup.BackupSettings,
        themeCustomizations: Map<String, SceneCustomization>,
        pendingThemesJson: String? = null,
    ) = store.editDurably { prefs ->
        if (pendingThemesJson == null) {
            prefs.remove(Keys.PENDING_IMPORT_THEMES)
        } else {
            prefs[Keys.PENDING_IMPORT_THEMES] = pendingThemesJson
        }
        prefs[Keys.THEME_ID] = settings.themeId
        prefs[Keys.SYNC_REAL_TIME] = settings.syncWithRealTime
        prefs[Keys.USE_LOCATION] = settings.useLocationForSunTimes
        prefs[Keys.USE_CUSTOM_LOCATION] = settings.useCustomLocation
        prefs[Keys.DEVICE_LOCATION_KIND] = settings.deviceLocationKind
        prefs[Keys.CUSTOM_LOCATION_LAT] = settings.customLocationLatitude
        prefs[Keys.CUSTOM_LOCATION_LON] = settings.customLocationLongitude
        prefs[Keys.CUSTOM_LOCATION_LABEL] = settings.customLocationLabel
        prefs[Keys.LIVE_WEATHER_ENABLED] = settings.liveWeatherEnabled
        prefs[Keys.LIVE_WEATHER_API_KEY] = settings.liveWeatherApiKey
        prefs[Keys.WEATHER_PROVIDER] = settings.weatherProviderId
        prefs[Keys.WEATHER_API_COM_API_KEY] = settings.weatherApiComApiKey
        prefs[Keys.OPEN_WEATHER_API_KEY] = settings.openWeatherApiKey
        prefs[Keys.AUTOMATIC_UPDATE_CHECK] = settings.automaticUpdateCheckEnabled
        prefs[Keys.UPDATE_NOTIFICATIONS] = settings.updateNotificationsEnabled
        prefs[Keys.FIXED_HOUR] = settings.fixedHour
        prefs[Keys.PARALLAX_STRENGTH] = settings.parallaxStrength
        prefs[Keys.SCROLL_BACKGROUND] = settings.scrollBackground
        prefs[Keys.SWIPE_SCROLL] = settings.swipeScroll
        prefs[Keys.PAPER_GRAIN] = settings.paperGrain
        prefs[Keys.SCROLL_SPEED] = settings.scrollSpeed
        prefs[Keys.AUTO_THEME_BY_DATE] = settings.autoThemeByDate
        prefs.writeClothesCalendar(settings.clothesCalendar)
        // The factory calendar is the absence of the key: a document agreeing with it would pin this
        // install to today's factory dates. A backup without the field, or of an untouched install, is "".
        if (settings.seasonalCalendarJson.isEmpty()) prefs.remove(Keys.SEASONAL_CALENDAR)
        else prefs[Keys.SEASONAL_CALENDAR] = settings.seasonalCalendarJson

        prefs.clearAllThemeCustomizationKeys()
        prefs.remove(Keys.PENDING_CUSTOMIZATION_THEME_ID)
        for (key in prefs.asMap().keys.filter { it.name.startsWith(THEME_CUSTOMIZATION_KEY_PREFIX) }) {
            prefs.remove(key)
        }
        for ((themeId, customization) in themeCustomizations) {
            prefs[Keys.themeCustomization(themeId)] = customization.toJson().toString()
        }
    }

    suspend fun setTheme(themeId: String) = store.editDurably { it.chooseTheme(themeId) }

    /**
     * [themeId] chosen **and shown**: *Automatic theme by date* off in the same edit, what a yes to "The
     * calendar is showing Autumn today. Show it anyway?" writes. One edit, or between two the wallpaper
     * would draw the previous pick for a frame or more.
     */
    suspend fun setThemeTurningAutoThemeOff(themeId: String) = store.editDurably {
        it.chooseTheme(themeId)
        it[Keys.AUTO_THEME_BY_DATE] = false
    }

    /**
     * [themeId] chosen. A random theme it replaces is gone for good -- its name is its street, and no card leads back to
     * it -- so the edits made to it go in the same write, with those of any random theme replaced before.
     */
    private fun MutablePreferences.chooseTheme(themeId: String) {
        this[Keys.THEME_ID] = themeId
        removeEditsOf(editedThemes().filter { RandomSceneGenerator.isRandomThemeId(it) && it != themeId }.toSet())
    }

    /**
     * What the settings hold of a saved theme about to be deleted, in one write: the edits made to it, and the choice of it,
     * which passes to Sunset, the theme drawn when the chosen one does not exist ([ThemeCatalog.knownId]). With them go the
     * edits of saved themes deleted by an earlier release, which left them: those of none of [saved], the ids there are; null, a saved theme cannot be read and its edits may be among them: they stay.
     */
    suspend fun forgetSavedTheme(themeId: String, saved: Set<String>?) = store.editDurably {
        if (it[Keys.THEME_ID] == themeId) it[Keys.THEME_ID] = ThemeCatalog.SUNSET.id
        it.removeEditsOf(it.editedThemes().filter { id -> id == themeId || (saved != null && id.startsWith(CUSTOM_THEME_ID_PREFIX) && id !in saved) }.toSet())
    }

    /** The themes whose edits are kept, put aside or in the live edit. */
    private fun Preferences.editedThemes(): List<String> =
        asMap().keys.mapNotNull { key -> key.name.removePrefix(THEME_CUSTOMIZATION_KEY_PREFIX).takeIf { it != key.name } } +
            listOfNotNull(this[Keys.PENDING_CUSTOMIZATION_THEME_ID])

    suspend fun setSyncWithRealTime(enabled: Boolean) =
        store.editDurably { it[Keys.SYNC_REAL_TIME] = enabled }

    /** The location off: neither the phone's nor the written one, in one edit. */
    suspend fun setLocationOff() =
        store.editDurably {
            it[Keys.USE_LOCATION] = false
            it[Keys.USE_CUSTOM_LOCATION] = false
        }

    /**
     * Turns on device location and says which positioning system it may use, in one edit: written
     * apart, the engine could see location on with the previous kind and start a fix from the wrong
     * system. Custom location is cleared: the two are never on together.
     */
    suspend fun setDeviceLocation(kind: DeviceLocationKind) =
        store.editDurably {
            it[Keys.DEVICE_LOCATION_KIND] = kind.storageId
            it[Keys.USE_LOCATION] = true
            it[Keys.USE_CUSTOM_LOCATION] = false
        }

    /** The written location in use, the phone's off in the same edit: the two are never on together. */
    suspend fun setUseCustomLocation() =
        store.editDurably {
            it[Keys.USE_CUSTOM_LOCATION] = true
            it[Keys.USE_LOCATION] = false
        }

    suspend fun setCustomLocation(latitude: Float, longitude: Float, label: String) =
        store.editDurably {
            it[Keys.CUSTOM_LOCATION_LAT] = latitude
            it[Keys.CUSTOM_LOCATION_LON] = longitude
            it[Keys.CUSTOM_LOCATION_LABEL] = keptText(label)
        }

    suspend fun setLiveWeatherEnabled(enabled: Boolean) =
        store.editDurably { it[Keys.LIVE_WEATHER_ENABLED] = enabled }

    /**
     * Live Weather on **and** the scene back on real time, in one edit: what a tap on the Live Weather
     * switch writes while a fixed hour holds it off. One edit, so the engine never sees half the pair.
     */
    suspend fun setLiveWeatherOnFollowingRealTime() = store.editDurably {
        it[Keys.LIVE_WEATHER_ENABLED] = true
        it[Keys.SYNC_REAL_TIME] = true
    }

    suspend fun setLiveWeatherApiKey(apiKey: String) =
        store.editDurably { it[Keys.LIVE_WEATHER_API_KEY] = keptText(apiKey) }

    /** Writes only the provider. Nothing else about Live Weather or the location is touched. */
    suspend fun setWeatherProvider(provider: WeatherProviderId) =
        store.editDurably { it[Keys.WEATHER_PROVIDER] = provider.storageId }

    suspend fun setWeatherApiComApiKey(apiKey: String) =
        store.editDurably { it[Keys.WEATHER_API_COM_API_KEY] = keptText(apiKey) }

    suspend fun setOpenWeatherApiKey(apiKey: String) =
        store.editDurably { it[Keys.OPEN_WEATHER_API_KEY] = keptText(apiKey) }

    suspend fun setAutomaticUpdateCheckEnabled(enabled: Boolean) =
        store.editDurably { it[Keys.AUTOMATIC_UPDATE_CHECK] = enabled }

    /** The two update switches as stored: what the update job reads, and nothing else. */
    data class UpdateSwitches(val automaticCheck: Boolean, val notifications: Boolean)

    /**
     * The two update switches, read once from the store: what `UpdateCheckJobs` schedules the job from
     * and what each run reads first. Not [settingsFlow], which builds every setting and emits again
     * whenever the saved themes change; never a screen's state, whose first value is a fresh install's.
     *
     * **Null when the read fails for a passing reason** (an `IOException`), not a fresh install's
     * switches: [PrefsRecovery.recoveringFromReadErrors] serves those to a flow that will read again,
     * and here they would be acted on (both off, the job cancelled until the next start). A corrupt
     * file is the store's handler's: rewritten empty once, it reads as both off.
     */
    suspend fun readUpdateSwitches(): UpdateSwitches? {
        val prefs = try {
            store.data.first()
        } catch (_: IOException) {
            return null
        }
        return UpdateSwitches(
            automaticCheck = prefs[Keys.AUTOMATIC_UPDATE_CHECK] ?: false,
            notifications = prefs[Keys.UPDATE_NOTIFICATIONS] ?: false,
        )
    }

    suspend fun setUpdateNotificationsEnabled(enabled: Boolean) =
        store.editDurably { it[Keys.UPDATE_NOTIFICATIONS] = enabled }

    /**
     * Records what Live Weather is doing. Called by the wallpaper service, never the UI, and only on a
     * change: the write re-emits the settings flow, which is how the settings screen learns of it.
     */
    suspend fun setLiveWeatherStatus(status: LiveWeatherStatus) =
        store.editDurably { it[Keys.LIVE_WEATHER_STATUS] = status.storageId }

    /**
     * Saves the position the device reported, with the moment the phone took it, [ageMillis] before now
     * ([fixTakenAt]): the fallback of the whole device-location path, surviving a reboot and a spell with
     * no signal, so the scene keeps the right town when the provider is slow, and the settings say how old
     * it is (decision 112).
     */
    suspend fun setResolvedGpsLocation(latitude: Float, longitude: Float, ageMillis: Long) =
        store.editDurably { it.putDeviceFix(latitude, longitude, ageMillis, System.currentTimeMillis()) }

    /**
     * *Update location now* found a position (`DeviceLocationProvider.positionNow`): saved as any device fix
     * is, with its age, and the refresh asked of the wallpaper in the same edit ([WallpaperSettings.refreshAskedAtMillis]),
     * so the engine never sees the new position without the ask, nor the ask without it.
     */
    suspend fun setDevicePositionFoundNow(latitude: Float, longitude: Float, ageMillis: Long) =
        store.editDurably {
            val now = System.currentTimeMillis()
            it.putDeviceFix(latitude, longitude, ageMillis, now)
            it[Keys.REFRESH_ASKED_AT] = now
        }

    /**
     * *Update weather now* under a Custom place: the wallpaper forgets its last request's place and time and
     * asks the weather at its next pass on screen ([WallpaperSettings.refreshAskedAtMillis]). Nothing else.
     */
    suspend fun askRefreshNow() = store.editDurably { it[Keys.REFRESH_ASKED_AT] = System.currentTimeMillis() }

    /**
     * A device fix as it is saved: the position and the moment the phone took it, [ageMillis] before
     * [nowMillis] ([fixTakenAt], [WallpaperSettings.deviceFixTakenAtMillis]), and nothing else. A
     * `device_fix_at` a store written before holds is left as it is, not read (decision 166).
     */
    private fun MutablePreferences.putDeviceFix(latitude: Float, longitude: Float, ageMillis: Long, nowMillis: Long) {
        this[Keys.RESOLVED_GPS_LAT] = latitude
        this[Keys.RESOLVED_GPS_LON] = longitude
        this[Keys.DEVICE_FIX_TAKEN_AT] = fixTakenAt(nowMillis, ageMillis)
    }

    suspend fun setFixedHour(hour: Float) = store.editDurably { it[Keys.FIXED_HOUR] = hour }

    suspend fun setParallaxStrength(strength: Float) =
        store.editDurably { it[Keys.PARALLAX_STRENGTH] = strength }

    suspend fun setScrollBackground(enabled: Boolean) =
        store.editDurably { it[Keys.SCROLL_BACKGROUND] = enabled }

    suspend fun setPaperGrain(enabled: Boolean) =
        store.editDurably { it[Keys.PAPER_GRAIN] = enabled }

    suspend fun setSwipeScroll(enabled: Boolean) =
        store.editDurably { it[Keys.SWIPE_SCROLL] = enabled }

    /**
     * The home screen has moved the wallpaper with a swipe ([WallpaperSettings.swipeReported]).
     * Written once; never written back to false.
     */
    suspend fun setSwipeReported() =
        store.editDurably { it[Keys.SWIPE_REPORTED] = true }

    suspend fun setScrollSpeed(speed: Float) =
        store.editDurably { it[Keys.SCROLL_SPEED] = speed }

    suspend fun setAutoThemeByDate(enabled: Boolean) =
        store.editDurably { it[Keys.AUTO_THEME_BY_DATE] = enabled }

    /** The clothes calendar (decision 130): refused, writing nothing, when its two spans share a day. */
    suspend fun setClothesCalendar(calendar: ClothesCalendar) {
        if (calendar.overlaps()) return
        store.editDurably { it.writeClothesCalendar(calendar) }
    }

    private fun MutablePreferences.writeClothesCalendar(calendar: ClothesCalendar) {
        this[Keys.CLOTHES_CALENDAR_ENABLED] = calendar.enabled
        this[Keys.CLOTHES_WINTER_FROM] = monthDayText(calendar.winter.start)
        this[Keys.CLOTHES_WINTER_TO] = monthDayText(calendar.winter.end)
        this[Keys.CLOTHES_SUMMER_FROM] = monthDayText(calendar.summer.start)
        this[Keys.CLOTHES_SUMMER_TO] = monthDayText(calendar.summer.end)
    }

    private fun readClothesCalendar(prefs: Preferences): ClothesCalendar {
        val read = ClothesCalendar(
            enabled = prefs[Keys.CLOTHES_CALENDAR_ENABLED] ?: false,
            winter = spanOf(prefs[Keys.CLOTHES_WINTER_FROM], prefs[Keys.CLOTHES_WINTER_TO]) ?: ClothesCalendar.DEFAULT_WINTER,
            summer = spanOf(prefs[Keys.CLOTHES_SUMMER_FROM], prefs[Keys.CLOTHES_SUMMER_TO]) ?: ClothesCalendar.DEFAULT_SUMMER,
        )
        return if (read.overlaps()) read.copy(winter = ClothesCalendar.DEFAULT_WINTER, summer = ClothesCalendar.DEFAULT_SUMMER) else read
    }

    /** *Winter clothes* (`SceneCustomization.winterClothes`, decision 130). */
    suspend fun setWinterClothes(enabled: Boolean, forThemeId: String) =
        setFlag(Keys.WINTER_CLOTHES, enabled, forThemeId)

    /**
     * Stores [calendar], or removes the key when it is back to the factory shape: "Reset to factory
     * dates" leaves the install like one that never touched the calendar, not frozen on today's dates.
     */
    suspend fun setSeasonalCalendar(calendar: SeasonalCalendar) =
        store.editDurably {
            if (calendar.isFactory) it.remove(Keys.SEASONAL_CALENDAR)
            else it[Keys.SEASONAL_CALENDAR] = calendar.toJsonString()
        }

    /** Puts every window back on its code-declared dates. */
    suspend fun resetSeasonalCalendar() = setSeasonalCalendar(SeasonalCalendar.DEFAULT)

    // Every mutator below except resetAllCategories and resetCustomizations (which remove the tag when the scratch is a
    // reset theme's) stamps PENDING_CUSTOMIZATION_THEME_ID = forThemeId in the same edit: the live edit applies only to
    // the theme it is tagged with (CustomThemeRegistry.resolveActiveCustomization).

    suspend fun setCategoryVisible(category: ObjectCategory, visible: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.visible(category)] = visible
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setCategoryDensity(category: ObjectCategory, density: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it.pinNightDensity(category, forThemeId)
            it[Keys.density(category)] = density
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    /**
     * "None at 0% by day and by night - tap to bring them back": [density] by day, and by night too where the night was never
     * set and is at 0 only because it reads as the day.
     */
    suspend fun bringBack(category: ObjectCategory, density: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.density(category)] = density
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    /**
     * The people's and the cars' night density never set reads as the day's (`PeopleDensity.resolveNightDensity`): before
     * the day's changes it is written as it reads, so the day's slider moves the day alone.
     */
    private fun MutablePreferences.pinNightDensity(category: ObjectCategory, themeId: String) {
        val night = when (category) {
            ObjectCategory.PEOPLE -> Keys.PEOPLE_NIGHT_DENSITY
            ObjectCategory.CARS -> Keys.CARS_NIGHT_DENSITY
            else -> return
        }
        if (this[night] != null) return
        val read = readFlatCustomization(this, themeId)
        this[night] = if (category == ObjectCategory.PEOPLE) read.peopleNightDensity else read.carsNightDensity
    }

    /** The night-time pedestrian density. The daytime one is `setCategoryDensity(PEOPLE, ...)`. */
    suspend fun setPeopleNightDensity(density: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.PEOPLE_NIGHT_DENSITY] = density
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    /** *Show Shops* (`SceneCustomization.shopsVisible`). */
    suspend fun setShopsVisible(enabled: Boolean, forThemeId: String) =
        setFlag(Keys.SHOPS_VISIBLE, enabled, forThemeId)

    /** *Show Public buildings* (`SceneCustomization.publicsVisible`). */
    suspend fun setPublicsVisible(enabled: Boolean, forThemeId: String) =
        setFlag(Keys.PUBLICS_VISIBLE, enabled, forThemeId)

    /** *Keep the road* (`SceneCustomization.keepRoad`). */
    suspend fun setKeepRoad(enabled: Boolean, forThemeId: String) =
        setFlag(Keys.KEEP_ROAD, enabled, forThemeId)

    /** *Parked cars* (`SceneCustomization.parkedCars`). */
    suspend fun setParkedCars(enabled: Boolean, forThemeId: String) =
        setFlag(Keys.PARKED_CARS, enabled, forThemeId)

    /** The night-time car density. The daytime one is `setCategoryDensity(CARS, ...)`. */
    suspend fun setCarsNightDensity(density: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.CARS_NIGHT_DENSITY] = density
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    /** The shops' opening hours on or off (the restaurant, the bar and the shop). */
    suspend fun setShopHoursEnabled(enabled: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.SHOP_HOURS_ENABLED] = enabled
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setShopOpenHour(hour: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.SHOP_OPEN_HOUR] = hour
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setShopCloseHour(hour: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.SHOP_CLOSE_HOUR] = hour
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    /** The towers' opening hours on or off. */
    suspend fun setTowerHoursEnabled(enabled: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.TOWER_HOURS_ENABLED] = enabled
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setTowerOpenHour(hour: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.TOWER_OPEN_HOUR] = hour
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setTowerCloseHour(hour: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.TOWER_CLOSE_HOUR] = hour
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    /** The public buildings' opening hours on or off (the school's: the two stations and the hospital never close). */
    suspend fun setPublicHoursEnabled(enabled: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.PUBLIC_HOURS_ENABLED] = enabled
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setPublicOpenHour(hour: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.PUBLIC_OPEN_HOUR] = hour
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setPublicCloseHour(hour: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.PUBLIC_CLOSE_HOUR] = hour
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setCategoryColorDay1(category: ObjectCategory, color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.colorDay1(category)] = color
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setCategoryColorNight1(category: ObjectCategory, color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.colorNight1(category)] = color
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setCategoryColorDay2(category: ObjectCategory, color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.colorDay2(category)] = color
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setCategoryColorNight2(category: ObjectCategory, color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.colorNight2(category)] = color
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setHillsVariation(variation: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.HILLS_VARIATION] = variation
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setHillsColorDay(color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it.editingGround(forThemeId) { this[Keys.HILLS_COLOR_DAY] = color }
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setHillsColorNight(color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it.editingGround(forThemeId) { this[Keys.HILLS_COLOR_NIGHT] = color }
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    /** *Show distant houses* on [forThemeId]. */
    suspend fun setDistantHousesVisible(visible: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.DISTANT_HOUSES_VISIBLE] = visible
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    /** The distant houses' amount on [forThemeId], 0..1. */
    suspend fun setDistantHousesDensity(density: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.DISTANT_HOUSES_DENSITY] = density.coerceIn(0f, 1f)
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    /** *Same colours as Houses* on [forThemeId] (decision 135). */
    suspend fun setDistantHousesColoursFromHouses(on: Boolean, forThemeId: String) =
        setFlag(Keys.DISTANT_HOUSES_COLOURS_FROM_HOUSES, on, forThemeId)

    /** One of the village's own colours on [forThemeId]: Color [variant] (1 or 2), by day or at [night]. */
    suspend fun setDistantHousesColour(variant: Int, night: Boolean, color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[
                when {
                    variant == 1 && !night -> Keys.DISTANT_HOUSES_COLOR_DAY_1
                    variant == 1 -> Keys.DISTANT_HOUSES_COLOR_NIGHT_1
                    !night -> Keys.DISTANT_HOUSES_COLOR_DAY_2
                    else -> Keys.DISTANT_HOUSES_COLOR_NIGHT_2
                },
            ] = color
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    /** The automatic mode of the village's own Color [variant] (1 or 2) on [forThemeId]. */
    suspend fun setDistantHousesAutoMode(variant: Int, mode: AutoColorMode, forThemeId: String) =
        setAutoMode(if (variant == 1) Keys.DISTANT_HOUSES_AUTO_MODE_1 else Keys.DISTANT_HOUSES_AUTO_MODE_2, mode, forThemeId)

    suspend fun setMountainVisible(front: Boolean, visible: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it.editingGround(forThemeId) { this[Keys.mountainVisible(front)] = visible }
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setMountainDensity(front: Boolean, density: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it.editingGround(forThemeId) { this[Keys.mountainDensity(front)] = density }
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setMountainColorDay(front: Boolean, color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it.editingGround(forThemeId) { this[Keys.mountainColorDay(front)] = color }
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setMountainColorNight(front: Boolean, color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it.editingGround(forThemeId) { this[Keys.mountainColorNight(front)] = color }
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setLakeVisible(visible: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.LAKE_VISIBLE] = visible
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setLakeColorDay(color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.LAKE_COLOR_DAY] = color
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setLakeColorNight(color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.LAKE_COLOR_NIGHT] = color
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setLakeHeight(height: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.LAKE_HEIGHT] = height
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setLakeSailboatsVisible(visible: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.LAKE_SAILBOATS_VISIBLE] = visible
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setLakeSailboatsDensity(density: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.LAKE_SAILBOATS_DENSITY] = density
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setLakeDolphinsVisible(visible: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.LAKE_DOLPHINS_VISIBLE] = visible
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setLakeDolphinsDensity(density: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.LAKE_DOLPHINS_DENSITY] = density
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setStarsVisible(visible: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.STARS_VISIBLE] = visible; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setStarsDensity(density: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.STARS_AMOUNT] = density; it.remove(Keys.STARS_DENSITY); it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setShootingStarsVisible(visible: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.SHOOTING_STARS_VISIBLE] = visible; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setSkyColorDayHigh(color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.SKY_COLOR_DAY_HIGH] = color; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setSkyColorDayLow(color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.SKY_COLOR_DAY_LOW] = color; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setSkyColorNightHigh(color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.SKY_COLOR_NIGHT_HIGH] = color; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setSkyColorNightLow(color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.SKY_COLOR_NIGHT_LOW] = color; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setSkyColorSunriseLow(color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.SKY_COLOR_SUNRISE_LOW] = color; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setSkyColorSunsetLow(color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.SKY_COLOR_SUNSET_LOW] = color; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setSkySunCloudHeight(height: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.SKY_SUN_CLOUD_HEIGHT] = height; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setSunVisible(visible: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.SUN_VISIBLE] = visible; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setSunColor(color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.SUN_COLOR] = color; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setMoonVisible(visible: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.MOON_VISIBLE] = visible; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setMoonColor(color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.MOON_COLOR] = color; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setMoonRealisticPhases(realistic: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.MOON_REALISTIC_PHASES] = realistic; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setCloudsVisible(visible: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.CLOUDS_VISIBLE] = visible; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setCloudsDensity(density: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.CLOUDS_DENSITY] = density; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setCloudsColorDay(color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.CLOUDS_COLOR_DAY] = color; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setCloudsColorNight(color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.CLOUDS_COLOR_NIGHT] = color; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    // ---- Automatic day/night colours -------------------------------------------------------
    //
    // One setter per colour pair, writing only the mode. **The colours are never touched here**, so a
    // pair switched to automatic and back returns the two values the user last chose. The derivation
    // happens on read, in `CustomThemeRegistry.resolveActiveCustomization`.

    suspend fun setCategoryAutoMode1(category: ObjectCategory, mode: AutoColorMode, forThemeId: String) =
        setAutoMode(Keys.autoMode1(category), mode, forThemeId)

    suspend fun setCategoryAutoMode2(category: ObjectCategory, mode: AutoColorMode, forThemeId: String) =
        setAutoMode(Keys.autoMode2(category), mode, forThemeId)

    suspend fun setHillsAutoMode(mode: AutoColorMode, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it.editingGround(forThemeId) { this[Keys.HILLS_AUTO_MODE] = mode.storageId }
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setMountainAutoMode(front: Boolean, mode: AutoColorMode, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it.editingGround(forThemeId) { this[Keys.mountainAutoMode(front)] = mode.storageId }
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setLakeAutoMode(mode: AutoColorMode, forThemeId: String) =
        setAutoMode(Keys.LAKE_AUTO_MODE, mode, forThemeId)

    suspend fun setSkyAutoModeHigh(mode: AutoColorMode, forThemeId: String) =
        setAutoMode(Keys.SKY_AUTO_MODE_HIGH, mode, forThemeId)

    suspend fun setSkyAutoModeLow(mode: AutoColorMode, forThemeId: String) =
        setAutoMode(Keys.SKY_AUTO_MODE_LOW, mode, forThemeId)

    suspend fun setCloudsAutoMode(mode: AutoColorMode, forThemeId: String) =
        setAutoMode(Keys.CLOUDS_AUTO_MODE, mode, forThemeId)

    suspend fun setPrecipitationRainAutoMode(mode: AutoColorMode, forThemeId: String) =
        setAutoMode(Keys.PRECIPITATION_RAIN_AUTO_MODE, mode, forThemeId)

    suspend fun setPrecipitationSnowAutoMode(mode: AutoColorMode, forThemeId: String) =
        setAutoMode(Keys.PRECIPITATION_SNOW_AUTO_MODE, mode, forThemeId)

    /** The one write every mode setter above performs, so the per-theme dance is stated once. */
    private suspend fun setAutoMode(
        key: androidx.datastore.preferences.core.Preferences.Key<String>,
        mode: AutoColorMode,
        forThemeId: String,
    ) = store.editDurably {
        it.ensureFreshPendingTheme(forThemeId)
        it[key] = mode.storageId
        it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
    }

    /** Settled snow on the ground, 0..1. Winter only -- see [SceneCustomization.snowPiles]. */
    suspend fun setSnowPiles(value: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.SNOW_PILES] = value.coerceIn(0f, 1f)
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    /** Heaps of fallen leaves, 0..1. Autumn only -- see [SceneCustomization.leafPiles]. */
    suspend fun setLeafPiles(value: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.LEAF_PILES] = value.coerceIn(0f, 1f)
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setBirdsVisible(visible: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.BIRDS_VISIBLE] = visible
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setBirdsDensity(density: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.BIRDS_DENSITY] = density
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setBirdsNight(nightBirds: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.BIRDS_NIGHT] = nightBirds
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setBirdColor(index: Int, color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.birdColor(index)] = color
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setBirdWeight(index: Int, weight: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.birdWeight(index)] = weight
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setPrecipitationVisible(visible: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.PRECIPITATION_VISIBLE] = visible; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setPrecipitationType(type: PrecipitationType, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.PRECIPITATION_TYPE] = type.name; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setPrecipitationIntensity(intensity: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.PRECIPITATION_INTENSITY] = intensity; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setPrecipitationRainColorDay(color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.PRECIPITATION_RAIN_COLOR_DAY] = color; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setPrecipitationRainColorNight(color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.PRECIPITATION_RAIN_COLOR_NIGHT] = color; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setPrecipitationSnowColorDay(color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.PRECIPITATION_SNOW_COLOR_DAY] = color; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setPrecipitationSnowColorNight(color: Int, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.PRECIPITATION_SNOW_COLOR_NIGHT] = color; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setPrecipitationThunderstorm(thunderstorm: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.PRECIPITATION_THUNDERSTORM] = thunderstorm; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setRainbowVisible(visible: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.RAINBOW_VISIBLE] = visible; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    suspend fun setRainbowOpacity(opacity: Float, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId); it[Keys.RAINBOW_OPACITY] = opacity; it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId }

    /** Exclusive with [setWinterColorsEnabled]: Fall Colors on turns Winter Colors off in the same edit
     * (the Christmas decorations untouched; [SceneCustomization.fallColorsEnabled]). */
    suspend fun setFallColorsEnabled(enabled: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it.pinWinterClothes(forThemeId)
            it[Keys.FALL_COLORS_ENABLED] = enabled
            if (enabled) it[Keys.WINTER_COLORS_ENABLED] = false
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    /**
     * *Lights on the buildings*, *Lights on the trees* and *Christmas firs*, the three Christmas switches.
     *
     * **Independent of the seasonal palettes**, which are two readings of the same leaves and exclude
     * each other: the lights hang on whatever the trees look like. **But none turns on while the theme's
     * Halloween decorations count** -- on, with a house or a shop standing to carry them
     * ([DecorationExclusion.halloweenOn]; the first on wins, and the settings grey the switch and say
     * why): a refused tap changes no switch. With nothing to carry them they do not count, the tap goes
     * through and the store holds both on; when the buildings come back, [DecorationExclusion.resolved]
     * reads one side.
     */
    suspend fun setChristmasBuildingLightsEnabled(enabled: Boolean, forThemeId: String) =
        setChristmasDecoration(Keys.CHRISTMAS_DECORATIONS_ENABLED, enabled, forThemeId)

    suspend fun setChristmasTreeLightsEnabled(enabled: Boolean, forThemeId: String) =
        setChristmasDecoration(Keys.CHRISTMAS_TREE_LIGHTS_ENABLED, enabled, forThemeId)

    suspend fun setChristmasFirsEnabled(enabled: Boolean, forThemeId: String) =
        setChristmasDecoration(Keys.CHRISTMAS_FIRS_ENABLED, enabled, forThemeId)

    /**
     * One of the three, **with the other two written as they read now**: a store without the two newer keys reads them
     * from the first's ([readFlatCustomization]), so writing that key alone would move all three. The Halloween
     * decorations are written as they read too: without a key of their own they follow the Christmas ones, and would turn
     * on by themselves when the last of these goes off.
     *
     * The scratch space is the theme's from [ensureFreshPendingTheme] on, so it is stamped before a refusal returns, or a
     * refused tap would leave this theme's look in the scratch marked as the theme edited before.
     */
    private suspend fun setChristmasDecoration(key: Preferences.Key<Boolean>, enabled: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
            val now = readFlatCustomization(it, forThemeId)
            if (enabled && !DecorationExclusion.christmasAllowed(now, DecorationExclusion.streetOf(forThemeId))) return@editDurably
            it[Keys.CHRISTMAS_DECORATIONS_ENABLED] = now.christmasBuildingLightsEnabled
            it[Keys.CHRISTMAS_TREE_LIGHTS_ENABLED] = now.christmasTreeLightsEnabled
            it[Keys.CHRISTMAS_FIRS_ENABLED] = now.christmasFirsEnabled
            // Stored on and set aside by the reading because nothing on the street carries them: kept, as their line says.
            it[Keys.HALLOWEEN_DECORATIONS_ENABLED] = now.halloweenDecorationsEnabled || (it[Keys.HALLOWEEN_DECORATIONS_ENABLED] == true &&
                !DecorationExclusion.halloweenDecorationsHang(now, DecorationExclusion.streetOf(forThemeId)))
            it[key] = enabled
        }

    /**
     * *Halloween decorations*: the cobwebs and the jack-o'-lanterns of the houses and the shops. Not turned
     * on while any of the theme's Christmas decorations counts -- on, with something standing to carry it
     * ([DecorationExclusion.christmasOn]): a refused tap changes no switch, and the scratch space is stamped as the
     * theme's before it returns, as in [setChristmasDecoration]. A Christmas switch on with nothing to carry it does
     * not refuse the tap, and the store then holds both on.
     */
    suspend fun setHalloweenDecorationsEnabled(enabled: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
            if (enabled && !DecorationExclusion.halloweenAllowed(readFlatCustomization(it, forThemeId), DecorationExclusion.streetOf(forThemeId))) return@editDurably
            it[Keys.HALLOWEEN_DECORATIONS_ENABLED] = enabled
        }

    /** *Laughing moon*. Stored as chosen: what it needs to show is the settings' to say (`SettingsUiModel`). */
    suspend fun setLaughingMoonEnabled(enabled: Boolean, forThemeId: String) =
        setFlag(Keys.LAUGHING_MOON_ENABLED, enabled, forThemeId)

    /** *Night sky by day*. Stored as chosen, as [setLaughingMoonEnabled]. */
    suspend fun setNightSkyByDayEnabled(enabled: Boolean, forThemeId: String) =
        setFlag(Keys.NIGHT_SKY_BY_DAY_ENABLED, enabled, forThemeId)

    /** *Moon stays in place*. Stored as chosen, as [setLaughingMoonEnabled]. */
    suspend fun setStillMoonEnabled(enabled: Boolean, forThemeId: String) =
        setFlag(Keys.STILL_MOON_ENABLED, enabled, forThemeId)

    /**
     * *Blood rain*. Refused while *Turn rain to snow* is on ([RainToSnow.bloodRainAllowed], decision 140: the first on stays):
     * a refused tap changes no switch, and the scratch space is stamped as the theme's before it returns.
     */
    suspend fun setBloodRainEnabled(enabled: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
            if (enabled && !RainToSnow.bloodRainAllowed(readFlatCustomization(it, forThemeId))) return@editDurably
            it[Keys.BLOOD_RAIN_ENABLED] = enabled
        }

    /** *Turn rain to snow* (decision 140). Refused while *Blood rain* is on ([RainToSnow.allowed]), as [setBloodRainEnabled]. */
    suspend fun setRainToSnowEnabled(enabled: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
            if (enabled && !RainToSnow.allowed(readFlatCustomization(it, forThemeId))) return@editDurably
            it[Keys.RAIN_TO_SNOW_ENABLED] = enabled
        }

    /** *Headless Horseman*, a plain per-theme switch as [setSantaEnabled]. */
    suspend fun setHeadlessHorsemanEnabled(enabled: Boolean, forThemeId: String) =
        setFlag(Keys.HEADLESS_HORSEMAN_ENABLED, enabled, forThemeId)

    private suspend fun setFlag(key: Preferences.Key<Boolean>, enabled: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[key] = enabled
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    /** Ground flowers on or off. Independent of every other flag. */
    suspend fun setFlowersEnabled(enabled: Boolean, forThemeId: String) =
        setFlag(Keys.FLOWERS_ENABLED, enabled, forThemeId)

    /**
     * The Palms switch, on any theme: on a layout that plants palms, whether they stay palms; on one
     * that plants none, whether its trees become palms. Independent of every other flag.
     *
     * **Writes both fields behind the switch** ([SceneCustomization.palmsEnabled] and
     * [SceneCustomization.palmsInsteadOfTrees]), so it needs no layout to know which the theme reads.
     * The first can hold a `true` the user never chose, which is why a theme without palms reads the
     * second. TREES is untouched: only the species filling the tree slots changes.
     */
    suspend fun setPalmsEnabled(enabled: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.PALMS_ENABLED] = enabled
            it[Keys.PALMS_INSTEAD_OF_TREES] = enabled
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    /**
     * Halloween on or off. **Clears nothing and is cleared by nothing**: Winter and Christmas are
     * untouched both ways.
     */
    suspend fun setHalloweenEnabled(enabled: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it[Keys.HALLOWEEN_ENABLED] = enabled
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    /** The horror sky, independent of [setHalloweenEnabled] in both directions. */
    suspend fun setHorrorSkyEnabled(enabled: Boolean, forThemeId: String) =
        setFlag(Keys.HORROR_SKY_ENABLED, enabled, forThemeId)

    /** Mutually exclusive with [setFallColorsEnabled] -- see that function's own doc comment. */
    suspend fun setWinterColorsEnabled(enabled: Boolean, forThemeId: String) =
        store.editDurably { it.ensureFreshPendingTheme(forThemeId)
            it.pinWinterClothes(forThemeId)
            it[Keys.WINTER_COLORS_ENABLED] = enabled
            if (enabled) it[Keys.FALL_COLORS_ENABLED] = false
            it[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
        }

    suspend fun setSantaEnabled(enabled: Boolean, forThemeId: String) =
        setFlag(Keys.SANTA_ENABLED, enabled, forThemeId)

    /** *Fireworks*, a plain per-theme switch as [setSantaEnabled]. */
    suspend fun setFireworksEnabled(enabled: Boolean, forThemeId: String) =
        setFlag(Keys.FIREWORKS_ENABLED, enabled, forThemeId)

    /**
     * **"Reset decorations to defaults"**: everything Seasons & decorations shows, in one write, back to
     * the theme's own on [forThemeId] only (`DESIGN_NOTES.md` decision 42) -- the seasonal palette and the
     * snow and leaf piles, the seven decorations with their densities and colours
     * ([ObjectCategory.DECORATIONS]), and the switches: the three Christmas ones, Santa, the fireworks, Halloween
     * and its six, the horror sky, the flowers, *Turn rain to snow*. Not the palms, whose switch is on the Trees page
     * ([resetCategory]).
     *
     * **Removed, not set false**: a reset means "forget what I chose", and the theme's own default may
     * be on (Winter, Christmas, New Year and Autumn turn their palettes on, Christmas its Santa).
     */
    suspend fun resetDecorations(forThemeId: String) = store.editDurably { prefs ->
        prefs.ensureFreshPendingTheme(forThemeId)
        for (category in ObjectCategory.DECORATIONS) prefs.removeCategoryKeys(category)
        prefs.remove(Keys.FALL_COLORS_ENABLED)
        prefs.remove(Keys.WINTER_COLORS_ENABLED)
        prefs.remove(Keys.SNOW_PILES)
        prefs.remove(Keys.LEAF_PILES)
        prefs.remove(Keys.CHRISTMAS_DECORATIONS_ENABLED)
        prefs.remove(Keys.CHRISTMAS_TREE_LIGHTS_ENABLED)
        prefs.remove(Keys.CHRISTMAS_FIRS_ENABLED)
        prefs.remove(Keys.SANTA_ENABLED)
        prefs.remove(Keys.FIREWORKS_ENABLED)
        prefs.remove(Keys.FLOWERS_ENABLED)
        prefs.remove(Keys.HALLOWEEN_ENABLED)
        prefs.remove(Keys.HORROR_SKY_ENABLED)
        prefs.remove(Keys.LAUGHING_MOON_ENABLED)
        prefs.remove(Keys.NIGHT_SKY_BY_DAY_ENABLED)
        prefs.remove(Keys.STILL_MOON_ENABLED)
        prefs.remove(Keys.HALLOWEEN_DECORATIONS_ENABLED)
        prefs.remove(Keys.BLOOD_RAIN_ENABLED)
        prefs.remove(Keys.RAIN_TO_SNOW_ENABLED)
        prefs.remove(Keys.HEADLESS_HORSEMAN_ENABLED)
        prefs[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
    }

    /**
     * Resets one category's visibility/density/colors back to defaults, **on [forThemeId]**.
     *
     * The scratch keys belong to the theme `PENDING_CUSTOMIZATION_THEME_ID` names, the last theme
     * *edited*, not necessarily the one *viewed* ([setTheme] writes only `THEME_ID`). So
     * [ensureFreshPendingTheme] runs first, as in the setters: the scratch is this theme's before
     * anything is removed, and the reset reaches a theme whose state is in its archive. Otherwise a
     * reset right after switching themes would remove the other theme's keys and leave this one as it
     * was. The tag is stamped afterwards, as the setters do.
     */
    suspend fun resetCategory(category: ObjectCategory, forThemeId: String) = store.editDurably { prefs ->
        prefs.ensureFreshPendingTheme(forThemeId)
        prefs.removeCategoryKeys(category)
        // Keys outside the per-category ones that belong to the category are reset with it: the people's
        // and the cars' night densities, and the opening hours of the towers ("Reset Towers"), the
        // shops and the public buildings. [ensureFreshPendingTheme] above has already carried the single
        // older setting into the groups' keys ([carryHoursOver], [carryPublicsOver]), so removing one
        // group's keys leaves the others'.
        if (category == ObjectCategory.PEOPLE) prefs.remove(Keys.PEOPLE_NIGHT_DENSITY)
        if (category == ObjectCategory.CARS) {
            prefs.remove(Keys.CARS_NIGHT_DENSITY)
            // As the theme ships it, written: without a key the store would read as one written before the switch
            // existed ([readAsDrawnBefore]), which reads the other categories' switches too.
            prefs[Keys.KEEP_ROAD] = defaultCustomizationFor(forThemeId).keepRoad
            // *Parked cars* is on the same page: back to the theme's, on (decision 124), which is the key absent.
            prefs.remove(Keys.PARKED_CARS)
        }
        // *Reset Shops* and *Reset Public buildings* bring back their switch, written as the theme ships it: without a key
        // the store would read the one switch of before (`placeSwitchRead`). *Reset Towers* is the towers' alone.
        if (category == ObjectCategory.BUILDINGS) {
            prefs.remove(Keys.TOWER_HOURS_ENABLED)
            prefs.remove(Keys.TOWER_OPEN_HOUR)
            prefs.remove(Keys.TOWER_CLOSE_HOUR)
        }
        if (category == ObjectCategory.SHOPS) {
            prefs[Keys.SHOPS_VISIBLE] = defaultCustomizationFor(forThemeId).shopsVisible
            prefs.remove(Keys.SHOP_HOURS_ENABLED)
            prefs.remove(Keys.SHOP_OPEN_HOUR)
            prefs.remove(Keys.SHOP_CLOSE_HOUR)
        }
        if (category == ObjectCategory.PUBLICS) {
            prefs[Keys.PUBLICS_VISIBLE] = defaultCustomizationFor(forThemeId).publicsVisible
            prefs.remove(Keys.PUBLIC_HOURS_ENABLED)
            prefs.remove(Keys.PUBLIC_OPEN_HOUR)
            prefs.remove(Keys.PUBLIC_CLOSE_HOUR)
        }
        // And the trees carry the Palms switch, which is on their page (`DESIGN_NOTES.md` decision 39):
        // back to the theme's own, on for Beach and Desert, off elsewhere. Both fields of the switch.
        if (category == ObjectCategory.TREES) {
            prefs.remove(Keys.PALMS_ENABLED)
            prefs.remove(Keys.PALMS_INSTEAD_OF_TREES)
        }
        prefs.rolledOnTheGroundNow(category, forThemeId)
        prefs[Keys.PENDING_CUSTOMIZATION_THEME_ID] = forThemeId
    }

    /**
     * *Reset Towers*, *Reset Shops* and *Reset Public buildings* of a theme whose colours come from the die (decision 53):
     * the group's colours rolled on the ground the user has now, the hills and the mountains as they are set, not on the
     * theme's starting ground (decision 53). Any other category, or a theme whose colours
     * are its own, keeps what removing its keys gave back.
     */
    private fun MutablePreferences.rolledOnTheGroundNow(category: ObjectCategory, forThemeId: String) {
        val group = when (category) {
            ObjectCategory.BUILDINGS -> BuildingColourDice.TOWERS
            ObjectCategory.SHOPS -> BuildingColourDice.SHOPS
            ObjectCategory.PUBLICS -> BuildingColourDice.PUBLICS
            else -> return
        }
        val theme = themeKnownAs(forThemeId) ?: return
        if (!rollsBuildingColours(theme)) return
        val rolled = BuildingColourDice.pair(forThemeId, group, readFlatCustomization(this, forThemeId))
        this[Keys.colorDay1(category)] = rolled[0]
        this[Keys.colorNight1(category)] = rolled[1]
        this[Keys.colorDay2(category)] = rolled[2]
        this[Keys.colorNight2(category)] = rolled[3]
    }

    /** One category's own keys: the switch, the density, the two colour pairs and their two modes. */
    private fun MutablePreferences.removeCategoryKeys(category: ObjectCategory) {
        remove(Keys.visible(category))
        remove(Keys.density(category))
        remove(Keys.colorDay1(category))
        remove(Keys.colorNight1(category))
        remove(Keys.colorDay2(category))
        remove(Keys.colorNight2(category))
        // The modes go with the colours: a pair left on FROM_DAY would hide the default under the derived half.
        remove(Keys.autoMode1(category))
        remove(Keys.autoMode2(category))
    }

    /**
     * Removes every per-theme scratch key (not the global settings, such as scroll speed or Live
     * Weather). Used by [ensureFreshPendingTheme] on a theme change, [resetAllCategories] ("Reset this
     * theme's scene"), [resetCustomizations] and [replaceAll] (a backup restore). **Every key a
     * `forThemeId` setter writes belongs here**: one left out survives every wipe and leaks one theme's
     * value into the next theme edited, a reset and a restore.
     */
    private fun MutablePreferences.clearAllThemeCustomizationKeys() {
        for (category in ObjectCategory.entries) removeCategoryKeys(category)
        // The nine pair modes outside the per-category loop, for the reason removeCategoryKeys gives.
        remove(Keys.HILLS_AUTO_MODE)
        remove(Keys.mountainAutoMode(true))
        remove(Keys.mountainAutoMode(false))
        remove(Keys.LAKE_AUTO_MODE)
        remove(Keys.SKY_AUTO_MODE_HIGH)
        remove(Keys.SKY_AUTO_MODE_LOW)
        remove(Keys.CLOUDS_AUTO_MODE)
        remove(Keys.PRECIPITATION_RAIN_AUTO_MODE)
        remove(Keys.PRECIPITATION_SNOW_AUTO_MODE)
        // Per-theme keys outside the per-category loop.
        remove(Keys.PEOPLE_NIGHT_DENSITY)
        remove(Keys.CARS_NIGHT_DENSITY)
        remove(Keys.KEEP_ROAD)
        remove(Keys.PARKED_CARS)
        remove(Keys.PLACES_VISIBLE)
        remove(Keys.SHOPS_VISIBLE)
        remove(Keys.PUBLICS_VISIBLE)
        remove(Keys.SHOP_HOURS_ENABLED)
        remove(Keys.SHOP_OPEN_HOUR)
        remove(Keys.SHOP_CLOSE_HOUR)
        remove(Keys.TOWER_HOURS_ENABLED)
        remove(Keys.TOWER_OPEN_HOUR)
        remove(Keys.TOWER_CLOSE_HOUR)
        remove(Keys.PUBLIC_HOURS_ENABLED)
        remove(Keys.PUBLIC_OPEN_HOUR)
        remove(Keys.PUBLIC_CLOSE_HOUR)
        remove(Keys.BUSINESS_HOURS_ENABLED)
        remove(Keys.BUSINESS_OPEN_HOUR)
        remove(Keys.BUSINESS_CLOSE_HOUR)
        remove(Keys.HILLS_VARIATION)
        remove(Keys.SNOW_PILES)
        remove(Keys.LEAF_PILES)
        remove(Keys.HILLS_COLOR_DAY)
        remove(Keys.HILLS_COLOR_NIGHT)
        for (front in listOf(true, false)) {
            remove(Keys.mountainVisible(front))
            remove(Keys.mountainDensity(front))
            remove(Keys.mountainColorDay(front))
            remove(Keys.mountainColorNight(front))
        }
        remove(Keys.DISTANT_HOUSES_VISIBLE)
        remove(Keys.DISTANT_HOUSES_DENSITY)
        remove(Keys.DISTANT_HOUSES_COLOURS_FROM_HOUSES)
        remove(Keys.DISTANT_HOUSES_COLOR_DAY_1)
        remove(Keys.DISTANT_HOUSES_COLOR_NIGHT_1)
        remove(Keys.DISTANT_HOUSES_COLOR_DAY_2)
        remove(Keys.DISTANT_HOUSES_COLOR_NIGHT_2)
        remove(Keys.DISTANT_HOUSES_AUTO_MODE_1)
        remove(Keys.DISTANT_HOUSES_AUTO_MODE_2)
        // The marker belongs to the space it describes: an empty space holds no Buildings colour,
        // so the shops read the theme's own either way, and the edit that fills it sets it again.
        remove(Keys.SCRATCH_KNOWS_SHOPS)
        remove(Keys.SCRATCH_KNOWS_PUBLICS)
        remove(Keys.LAKE_VISIBLE)
        remove(Keys.LAKE_COLOR_DAY)
        remove(Keys.LAKE_COLOR_NIGHT)
        remove(Keys.LAKE_HEIGHT)
        remove(Keys.LAKE_SAILBOATS_VISIBLE)
        remove(Keys.LAKE_SAILBOATS_DENSITY)
        remove(Keys.LAKE_DOLPHINS_VISIBLE)
        remove(Keys.LAKE_DOLPHINS_DENSITY)
        remove(Keys.STARS_VISIBLE)
        remove(Keys.STARS_DENSITY)
        remove(Keys.STARS_AMOUNT)
        remove(Keys.SHOOTING_STARS_VISIBLE)
        remove(Keys.SKY_COLOR_DAY_HIGH)
        remove(Keys.SKY_COLOR_DAY_LOW)
        remove(Keys.SKY_COLOR_NIGHT_HIGH)
        remove(Keys.SKY_COLOR_NIGHT_LOW)
        remove(Keys.SKY_COLOR_SUNRISE_LOW)
        remove(Keys.SKY_COLOR_SUNSET_LOW)
        remove(Keys.SKY_SUN_CLOUD_HEIGHT)
        remove(Keys.SUN_VISIBLE)
        remove(Keys.SUN_COLOR)
        remove(Keys.MOON_VISIBLE)
        remove(Keys.MOON_COLOR)
        remove(Keys.MOON_REALISTIC_PHASES)
        remove(Keys.CLOUDS_VISIBLE)
        remove(Keys.CLOUDS_DENSITY)
        remove(Keys.CLOUDS_COLOR_DAY)
        remove(Keys.CLOUDS_COLOR_NIGHT)
        remove(Keys.BIRDS_VISIBLE)
        remove(Keys.BIRDS_DENSITY)
        remove(Keys.BIRDS_NIGHT)
        for (index in 0 until 4) {
            remove(Keys.birdColor(index))
            remove(Keys.birdWeight(index))
        }
        remove(Keys.PRECIPITATION_VISIBLE)
        remove(Keys.PRECIPITATION_TYPE)
        remove(Keys.PRECIPITATION_INTENSITY)
        remove(Keys.PRECIPITATION_RAIN_COLOR_DAY)
        remove(Keys.PRECIPITATION_RAIN_COLOR_NIGHT)
        remove(Keys.PRECIPITATION_SNOW_COLOR_DAY)
        remove(Keys.PRECIPITATION_SNOW_COLOR_NIGHT)
        remove(Keys.PRECIPITATION_THUNDERSTORM)
        remove(Keys.RAINBOW_VISIBLE)
        remove(Keys.RAINBOW_OPACITY)
        remove(Keys.FALL_COLORS_ENABLED)
        remove(Keys.WINTER_COLORS_ENABLED)
        remove(Keys.WINTER_CLOTHES)
        remove(Keys.CHRISTMAS_DECORATIONS_ENABLED)
        remove(Keys.CHRISTMAS_TREE_LIGHTS_ENABLED)
        remove(Keys.CHRISTMAS_FIRS_ENABLED)
        remove(Keys.FLOWERS_ENABLED)
        remove(Keys.PALMS_ENABLED)
        remove(Keys.PALMS_INSTEAD_OF_TREES)
        remove(Keys.HALLOWEEN_ENABLED)
        remove(Keys.HORROR_SKY_ENABLED)
        remove(Keys.LAUGHING_MOON_ENABLED)
        remove(Keys.NIGHT_SKY_BY_DAY_ENABLED)
        remove(Keys.STILL_MOON_ENABLED)
        remove(Keys.HALLOWEEN_DECORATIONS_ENABLED)
        remove(Keys.BLOOD_RAIN_ENABLED)
        remove(Keys.RAIN_TO_SNOW_ENABLED)
        remove(Keys.HEADLESS_HORSEMAN_ENABLED)
        remove(Keys.SANTA_ENABLED)
        remove(Keys.FIREWORKS_ENABLED)
    }

    /**
     * [edit], a change of [forThemeId]'s ground -- its hills' and its mountains' colours or their automatic mode, whether the
     * mountains show and how many -- and,
     * on a theme whose three groups start from the die ([rollsBuildingColours]), the die thrown again for each group
     * whose colours are still the die's on the ground before ([BuildingColourDice.rerolledOver],
     * decision 53): their four colours written in their keys. A colour the user
     * chose stays as it is.
     */
    private fun MutablePreferences.editingGround(forThemeId: String, edit: MutablePreferences.() -> Unit) {
        val theme = themeKnownAs(forThemeId)
        if (theme == null || !rollsBuildingColours(theme)) {
            edit()
            return
        }
        val before = readFlatCustomization(this, forThemeId)
        edit()
        val after = readFlatCustomization(this, forThemeId)
        val rolled = BuildingColourDice.rerolledOver(before, after, forThemeId)
        for ((category, config) in listOf(
            ObjectCategory.BUILDINGS to (after.buildings to rolled.buildings),
            ObjectCategory.SHOPS to (after.shops to rolled.shops),
            ObjectCategory.PUBLICS to (after.publics to rolled.publics),
        )) {
            val (worn, now) = config
            if (worn == now) continue
            this[Keys.colorDay1(category)] = now.colorDay1
            this[Keys.colorNight1(category)] = now.colorNight1
            this[Keys.colorDay2(category)] = now.colorDay2
            this[Keys.colorNight2(category)] = now.colorNight2
        }
    }

    /**
     * The first statement of every per-theme setter (anything taking `forThemeId` except
     * [resetAllCategories]), inside the same edit, before the setter's own change.
     *
     * The scratch keys are one flat set, not namespaced per theme, and
     * `CustomThemeRegistry.resolveActiveCustomization` reads them for whichever theme
     * `PENDING_CUSTOMIZATION_THEME_ID` names. So when [forThemeId] is not the theme the scratch belongs
     * to, the outgoing theme's state is archived under its own key, every per-theme key is wiped
     * ([clearAllThemeCustomizationKeys]) and the incoming theme's state is written in: the setter's
     * change lands on that theme's own baseline, never on another theme's leftovers (the hills one
     * theme turned white showing on the next). On the same theme, an older store's shops, hours and
     * public buildings are carried into their own keys once, and its road, its places' switches and its
     * clothes written as it reads them ([pinPlaceSwitches], [pinKeepRoad], [pinWinterClothes]).
     */
    private fun MutablePreferences.ensureFreshPendingTheme(forThemeId: String) {
        val outgoing = this[Keys.PENDING_CUSTOMIZATION_THEME_ID]
        if (outgoing == forThemeId) {
            carryShopsOver(forThemeId)
            carryHoursOver()
            carryPublicsOver(forThemeId)
            pinPlaceSwitches(forThemeId)
            pinKeepRoad(forThemeId)
            pinWinterClothes(forThemeId)
            return
        }
        // **Archive, do not destroy**: the scratch is the only place an edit lives until the theme is
        // saved in the gallery, so the outgoing theme's state is written to its own key before the wipe.
        if (outgoing != null) {
            this[Keys.themeCustomization(outgoing)] =
                readFlatCustomization(this, outgoing).toJson().toString()
        }
        clearAllThemeCustomizationKeys()
        // The incoming theme's archived state is restored, so re-editing picks up where the user left off.
        // **With no archive, the look it was saved with in the gallery** (`DESIGN_NOTES.md` decision 43): edits
        // win over a saved version (`CustomThemeRegistry.resolveActiveCustomization`), so starting from the
        // factory values would make the first touch of any control hide the saved look. A reset of one page
        // still means the theme's factory values for that page, as its button says.
        val archived = this[Keys.themeCustomization(forThemeId)]
        if (archived != null) {
            writeFlatCustomization(sceneCustomizationFromJson(runCatching { JSONObject(archived) }.getOrNull(), themeKnownAs(forThemeId)))
        } else {
            savedLookFor(forThemeId)?.let { writeFlatCustomization(it) }
        }
        // Written by this build, whose writer gives the shops and the public buildings keys of their own.
        this[Keys.SCRATCH_KNOWS_SHOPS] = true
        this[Keys.SCRATCH_KNOWS_PUBLICS] = true
        pinPlaceSwitches(forThemeId)
        pinKeepRoad(forThemeId)
    }

    /**
     * A store written before *Winter clothes* (decision 130) reads the clothes as its palette's; at the first edit of the
     * theme ([ensureFreshPendingTheme]) and before the palette is changed, the clothes it reads are written under their own
     * key, so changing or resetting the palette does not change them.
     */
    private fun MutablePreferences.pinWinterClothes(themeId: String) {
        if (this[Keys.WINTER_CLOTHES] != null) return
        this[Keys.WINTER_CLOTHES] = this[Keys.WINTER_COLORS_ENABLED] ?: defaultCustomizationFor(themeId).winterClothes
    }

    /**
     * A scratch written before *Keep the road* existed, written as it reads ([readAsDrawnBefore]) where that differs from
     * its keys -- *Keep the road* and the switches and *Towers* amount of the categories its street lacked; the six
     * buildings' two switches are [pinPlaceSwitches]', written just before -- once, before the first edit lands. Without it the store would go on being read as the scene it drew: a user who later took both
     * car densities to 0 % would find the road kept, when the switch is off as every theme ships, and a category written
     * on would appear at the first edit (`DESIGN_NOTES.md` decisions 102 and 104).
     */
    private fun MutablePreferences.pinKeepRoad(themeId: String) {
        if (this[Keys.KEEP_ROAD] != null) return
        val read = readFlatCustomization(this, themeId)
        this[Keys.KEEP_ROAD] = read.keepRoad
        this[Keys.visible(ObjectCategory.HOUSES)] = read.houses.visible
        this[Keys.visible(ObjectCategory.PARASOLS)] = read.parasols.visible
        this[Keys.visible(ObjectCategory.BUILDINGS)] = read.buildings.visible
        this[Keys.density(ObjectCategory.BUILDINGS)] = read.buildings.density
        this[Keys.visible(ObjectCategory.CARS)] = read.cars.visible
    }

    /**
     * A scratch written before *Show Shops* and *Show Public buildings* existed, given both as it reads them
     * ([placeSwitchRead]: the scene it drew), once, before the first edit lands: from then on *Show Towers* is the towers'
     * alone, and turning it off or on moves the towers and nothing else (`DESIGN_NOTES.md` decision 109).
     * Before [pinKeepRoad], whose key would end the reading of a store older still as the scene it drew ([readAsDrawnBefore]).
     */
    private fun MutablePreferences.pinPlaceSwitches(themeId: String) {
        if (this[Keys.SHOPS_VISIBLE] != null && this[Keys.PUBLICS_VISIBLE] != null) return
        val read = readFlatCustomization(this, themeId)
        this[Keys.SHOPS_VISIBLE] = read.shopsVisible
        this[Keys.PUBLICS_VISIBLE] = read.publicsVisible
    }

    /**
     * A live edit without shop keys, edited again: the shops' colours it is read with ([readShops])
     * written into the shops' keys and the towers' colours it did not store written as the slate
     * ([towersDrawnIn]), once, and the space marked. From then on the keys are the truth, so a reset of
     * either page means the theme's own colours.
     */
    private fun MutablePreferences.carryShopsOver(themeId: String) {
        if (this[Keys.SCRATCH_KNOWS_SHOPS] == true) return
        if (holdsCategoryColour(this, ObjectCategory.BUILDINGS)) {
            val slate = SceneCustomization.DEFAULT.buildings
            if (this[Keys.colorDay1(ObjectCategory.BUILDINGS)] == null) this[Keys.colorDay1(ObjectCategory.BUILDINGS)] = slate.colorDay1
            if (this[Keys.colorNight1(ObjectCategory.BUILDINGS)] == null) this[Keys.colorNight1(ObjectCategory.BUILDINGS)] = slate.colorNight1
            if (this[Keys.colorDay2(ObjectCategory.BUILDINGS)] == null) this[Keys.colorDay2(ObjectCategory.BUILDINGS)] = slate.colorDay2
            if (this[Keys.colorNight2(ObjectCategory.BUILDINGS)] == null) this[Keys.colorNight2(ObjectCategory.BUILDINGS)] = slate.colorNight2
            val shops = readShops(this, defaultCustomizationFor(themeId))
            this[Keys.colorDay1(ObjectCategory.SHOPS)] = shops.colorDay1
            this[Keys.colorNight1(ObjectCategory.SHOPS)] = shops.colorNight1
            this[Keys.colorDay2(ObjectCategory.SHOPS)] = shops.colorDay2
            this[Keys.colorNight2(ObjectCategory.SHOPS)] = shops.colorNight2
            this[Keys.autoMode1(ObjectCategory.SHOPS)] = shops.autoMode1.storageId
            this[Keys.autoMode2(ObjectCategory.SHOPS)] = shops.autoMode2.storageId
        }
        this[Keys.SCRATCH_KNOWS_SHOPS] = true
    }

    /**
     * A live edit holding the single opening-hours setting, edited again: the setting written into the
     * shops' and the towers' keys and removed, once. From then on each group's keys are the truth, so
     * an edit or a reset ([resetCategory]) of one group leaves the other's. A key the setting did not
     * hold is not written: the group reads its default there.
     */
    private fun MutablePreferences.carryHoursOver() {
        val enabled = this[Keys.BUSINESS_HOURS_ENABLED]
        val open = this[Keys.BUSINESS_OPEN_HOUR]
        val close = this[Keys.BUSINESS_CLOSE_HOUR]
        if (enabled == null && open == null && close == null) return
        if (enabled != null) {
            if (this[Keys.SHOP_HOURS_ENABLED] == null) this[Keys.SHOP_HOURS_ENABLED] = enabled
            if (this[Keys.TOWER_HOURS_ENABLED] == null) this[Keys.TOWER_HOURS_ENABLED] = enabled
        }
        if (open != null) {
            if (this[Keys.SHOP_OPEN_HOUR] == null) this[Keys.SHOP_OPEN_HOUR] = open
            if (this[Keys.TOWER_OPEN_HOUR] == null) this[Keys.TOWER_OPEN_HOUR] = open
        }
        if (close != null) {
            if (this[Keys.SHOP_CLOSE_HOUR] == null) this[Keys.SHOP_CLOSE_HOUR] = close
            if (this[Keys.TOWER_CLOSE_HOUR] == null) this[Keys.TOWER_CLOSE_HOUR] = close
        }
        remove(Keys.BUSINESS_HOURS_ENABLED)
        remove(Keys.BUSINESS_OPEN_HOUR)
        remove(Keys.BUSINESS_CLOSE_HOUR)
    }

    /**
     * A live edit without public keys, edited again: the public buildings' colours and hours it is read
     * with ([readPublics], [readFlatCustomization]) written into their keys, once, and the space marked
     * -- after the shops' and the hours' carrying over, which they are read from. From then on an edit
     * or a reset of the shops leaves the public buildings'.
     */
    private fun MutablePreferences.carryPublicsOver(themeId: String) {
        if (this[Keys.SCRATCH_KNOWS_PUBLICS] == true) return
        val read = readFlatCustomization(this, themeId)
        val publics = read.publics
        this[Keys.colorDay1(ObjectCategory.PUBLICS)] = publics.colorDay1
        this[Keys.colorNight1(ObjectCategory.PUBLICS)] = publics.colorNight1
        this[Keys.colorDay2(ObjectCategory.PUBLICS)] = publics.colorDay2
        this[Keys.colorNight2(ObjectCategory.PUBLICS)] = publics.colorNight2
        this[Keys.autoMode1(ObjectCategory.PUBLICS)] = publics.autoMode1.storageId
        this[Keys.autoMode2(ObjectCategory.PUBLICS)] = publics.autoMode2.storageId
        this[Keys.PUBLIC_HOURS_ENABLED] = read.publicHoursEnabled
        this[Keys.PUBLIC_OPEN_HOUR] = read.publicOpenHour
        this[Keys.PUBLIC_CLOSE_HOUR] = read.publicCloseHour
        this[Keys.SCRATCH_KNOWS_PUBLICS] = true
    }

    /**
     * Resets every theme in [themeIds] as [resetAllCategories] resets one, **in one write**, so a crash
     * cannot leave some reset and the rest not: *Advanced & about*'s "Reset current edits to built-in
     * themes".
     */
    suspend fun resetCustomizations(themeIds: Set<String>) = store.editDurably { it.removeEditsOf(themeIds) }

    /** Resets [forThemeId]'s whole customization to its defaults ([removeEditsOf]). */
    suspend fun resetAllCategories(forThemeId: String) = store.editDurably { it.removeEditsOf(setOf(forThemeId)) }

    /**
     * Removes every edit made to the themes in [themeIds]: each one's archive, or the old look would come back at the next
     * edit, and -- only if the scratch space is one of theirs, or the theme under live edit would be reset
     * (`ThemeCustomizationPersistenceTest.resetIsTheOnlyThingThatRemovesACustomization`) -- every per-theme scratch key and
     * the pending-edit tag.
     */
    private fun MutablePreferences.removeEditsOf(themeIds: Set<String>) {
        val pending = this[Keys.PENDING_CUSTOMIZATION_THEME_ID]
        if (pending != null && pending in themeIds) {
            clearAllThemeCustomizationKeys()
            remove(Keys.PENDING_CUSTOMIZATION_THEME_ID)
        }
        for (id in themeIds) remove(Keys.themeCustomization(id))
    }
}
