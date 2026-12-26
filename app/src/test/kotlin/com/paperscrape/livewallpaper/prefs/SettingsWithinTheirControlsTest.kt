package com.paperscrape.livewallpaper.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.paperscrape.livewallpaper.engine.CalendarSpan
import com.paperscrape.livewallpaper.engine.CalendarWindow
import com.paperscrape.livewallpaper.engine.CustomThemeData
import com.paperscrape.livewallpaper.engine.EasterSpan
import com.paperscrape.livewallpaper.engine.SeasonalCalendar
import com.paperscrape.livewallpaper.engine.seasonalCalendarFromJsonString
import com.paperscrape.livewallpaper.engine.toJsonString
import com.paperscrape.livewallpaper.location.DeviceLocationKind
import com.paperscrape.livewallpaper.location.LocationSource
import com.paperscrape.livewallpaper.ui.LocationMode
import com.paperscrape.livewallpaper.ui.SettingsUiModel
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * **The settings are read within the limits of their controls** (extends decision 162), from the store and from a backup:
 * *Scroll speed* within its slider, 0 to 1, one that is not finite as a fresh install's (store) or the phone's (backup); a
 * coordinate that is no place (latitude past 90, longitude past 180) as one that is no number, each on its own; the
 * *Location* pair with both on as the device's, which is what the *Location* choice shows; a holiday calendar the settings
 * screen would refuse, two windows of a tier on the same day, as the factory one (store) or the phone's (backup). A value
 * inside its limits, and every calendar the screen can write, reads as written, bit for bit.
 */
class SettingsWithinTheirControlsTest {

    private lateinit var dir: File
    private lateinit var scope: CoroutineScope
    private lateinit var store: DataStore<Preferences>
    private lateinit var prefs: WallpaperPrefs

    @Before
    fun open() {
        dir = kotlin.io.path.createTempDirectory("settings-within-their-controls").toFile()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        store = PreferenceDataStoreFactory.create(scope = scope) { File(dir, "prefs.preferences_pb") }
        prefs = WallpaperPrefs(store)
    }

    @After
    fun close() {
        scope.cancel()
        dir.deleteRecursively()
    }

    private val scrollSpeed = floatPreferencesKey("scroll_speed")
    private val latitude = floatPreferencesKey("custom_location_lat")
    private val longitude = floatPreferencesKey("custom_location_lon")
    private val useDevice = booleanPreferencesKey("use_location")
    private val useCustom = booleanPreferencesKey("use_custom_location")
    private val calendarKey = stringPreferencesKey("seasonal_calendar_json")

    private fun assertSameBits(message: String, expected: Float, actual: Float) =
        assertEquals("$message: expected $expected, read $actual", expected.toRawBits(), actual.toRawBits())

    private fun read(edit: (MutablePreferences) -> Unit): WallpaperSettings = runBlocking {
        store.edit { it.clear(); edit(it) }
        val flow = prefs.settingsFlow.first()
        val once = checkNotNull(prefs.readSettings())
        assertEquals("settingsFlow and readSettings", flow, once)
        flow
    }

    private val fresh = WallpaperSettings()

    @Test
    fun `the store's Scroll speed is read within its slider, one that is no number as a fresh install's`() {
        val cases = listOf(
            5f to 1f, Float.MAX_VALUE to 1f, Math.nextUp(1f) to 1f, -1f to 0f, -Float.MAX_VALUE to 0f,
            Float.NaN to 0.15f, Float.POSITIVE_INFINITY to 0.15f, Float.NEGATIVE_INFINITY to 0.15f,
            0f to 0f, -0f to -0f, Float.MIN_VALUE to Float.MIN_VALUE, 0.3f to 0.3f, Math.nextDown(1f) to Math.nextDown(1f), 1f to 1f,
        )
        for ((stored, expected) in cases) assertSameBits("$stored", expected, read { it[scrollSpeed] = stored }.scrollSpeed)
        assertSameBits("absent", 0.15f, read { }.scrollSpeed)
    }

    @Test
    fun `a stored coordinate that is no place reads as a fresh install's, each on its own`() {
        val wrong = read { it[latitude] = 95f; it[longitude] = 12.5f }
        assertSameBits("latitude 95", fresh.customLocationLatitude, wrong.customLocationLatitude)
        assertSameBits("longitude kept", 12.5f, wrong.customLocationLongitude)
        val wrongLon = read { it[latitude] = 41.9f; it[longitude] = -200f }
        assertSameBits("latitude kept", 41.9f, wrongLon.customLocationLatitude)
        assertSameBits("longitude -200", fresh.customLocationLongitude, wrongLon.customLocationLongitude)
        for (noPlace in listOf(Float.NaN, Float.POSITIVE_INFINITY, Math.nextUp(90f), -90.5f)) {
            assertSameBits("latitude $noPlace", 45.4642f, read { it[latitude] = noPlace }.customLocationLatitude)
        }
        for (noPlace in listOf(Float.NaN, Float.NEGATIVE_INFINITY, Math.nextUp(180f), -181f)) {
            assertSameBits("longitude $noPlace", 9.19f, read { it[longitude] = noPlace }.customLocationLongitude)
        }
        for ((lat, lon) in listOf(90f to 180f, -90f to -180f, -0f to -0f, 41.902801f to 12.4964f)) {
            val s = read { it[latitude] = lat; it[longitude] = lon }
            assertSameBits("latitude $lat", lat, s.customLocationLatitude)
            assertSameBits("longitude $lon", lon, s.customLocationLongitude)
        }
    }

    @Test
    fun `a stored Location pair with both on reads as the device's, as its choice shows it`() {
        val both = read { it[useDevice] = true; it[useCustom] = true }
        assertTrue(both.useLocationForSunTimes)
        assertFalse(both.useCustomLocation)
        assertEquals(LocationSource.NETWORK, LocationSource.of(both))
        assertEquals(
            SettingsUiModel.locationMode(both.useLocationForSunTimes, both.useCustomLocation, both.deviceLocationKind),
            LocationMode.NETWORK,
        )
        val gps = read { it[useDevice] = true; it[useCustom] = true; it[stringPreferencesKey("device_location_kind")] = DeviceLocationKind.GPS.storageId }
        assertEquals(LocationSource.GPS, LocationSource.of(gps))
        for ((device, custom) in listOf(true to false, false to true, false to false)) {
            val s = read { it[useDevice] = device; it[useCustom] = custom }
            assertEquals("device $device custom $custom", device, s.useLocationForSunTimes)
            assertEquals("device $device custom $custom", custom, s.useCustomLocation)
        }
    }

    private fun calendarOf(vararg spans: Pair<CalendarWindow, CalendarSpan>, easter: EasterSpan = EasterSpan.FACTORY) =
        SeasonalCalendar(spans = mapOf(*spans), easter = easter)

    /** Calendars the settings screen refuses: two windows of a tier on the same day. */
    private val refused = listOf(
        calendarOf(CalendarWindow.HALLOWEEN to CalendarSpan(10, 1, 12, 5)),
        calendarOf(CalendarWindow.WINTER to CalendarSpan(11, 15, 2, 29)),
        calendarOf(CalendarWindow.NEW_YEAR to CalendarSpan(12, 20, 1, 10)),
        calendarOf(CalendarWindow.SPRING to CalendarSpan(3, 1, 6, 15), CalendarWindow.AUTUMN to CalendarSpan(9, 15, 11, 30)),
    )

    /** Calendars it can write: an occasion over a season, a season shortened, Easter moved. */
    private val written = listOf(
        calendarOf(CalendarWindow.HALLOWEEN to CalendarSpan(10, 15, 11, 2)),
        calendarOf(CalendarWindow.AUTUMN to CalendarSpan(9, 1, 11, 15)),
        calendarOf(easter = EasterSpan(5, 3)),
        calendarOf(CalendarWindow.CHRISTMAS to CalendarSpan(12, 5, 12, 24), easter = EasterSpan(0, 0)),
    )

    @Test
    fun `a stored calendar the settings screen would refuse reads as the factory one, any other as written`() {
        for (c in refused) assertEquals("$c", SeasonalCalendar.DEFAULT, read { it[calendarKey] = c.toJsonString() }.seasonalCalendar)
        for (c in written) assertEquals("$c", c, read { it[calendarKey] = c.toJsonString() }.seasonalCalendar)
        assertEquals(SeasonalCalendar.DEFAULT, read { }.seasonalCalendar)
    }

    // ---- a backup ----

    /** A backup as the app writes one, its settings then changed by [edit]. */
    private fun backupWith(edit: (JSONObject) -> Unit): String {
        val json = JSONObject(AppBackup.from(WallpaperSettings(), CustomThemeData.EMPTY, "6.0", 0L).toJsonString())
        edit(json.getJSONObject("settings"))
        return json.toString()
    }

    private fun imported(raw: String, phone: WallpaperSettings = WallpaperSettings()): AppBackup.BackupSettings {
        val parsed = parseAppBackup(raw, phone)
        assertTrue("$parsed", parsed is BackupParseResult.Ok)
        return (parsed as BackupParseResult.Ok).backup.settings
    }

    /** The phone a restore lands on: Rome, its own calendar, its own Scroll speed. */
    private val phone = WallpaperSettings(
        customLocationLatitude = 41.9028f,
        customLocationLongitude = 12.4964f,
        scrollSpeed = 0.4f,
        seasonalCalendar = calendarOf(CalendarWindow.HALLOWEEN to CalendarSpan(10, 20, 11, 1)),
    )

    @Test
    fun `a backup's Scroll speed is read within its slider, one that is no number as the phone's`() {
        for ((written, expected) in listOf(5.0 to 1f, -1.0 to 0f, 1e30 to 1f, 0.3f.toDouble() to 0.3f, 0.0 to 0f, 1.0 to 1f)) {
            assertSameBits("$written", expected, imported(backupWith { it.put("scrollSpeed", written) }).scrollSpeed)
        }
        assertSameBits("1e300 on the phone", 0.4f, imported(backupWith { it.put("scrollSpeed", 1e300) }, phone).scrollSpeed)
        assertSameBits("absent on the phone", 0.4f, imported(backupWith { it.remove("scrollSpeed") }, phone).scrollSpeed)
        assertSameBits("absent, phone at 3", 1f, imported(backupWith { it.remove("scrollSpeed") }, WallpaperSettings(scrollSpeed = 3f)).scrollSpeed)
    }

    @Test
    fun `a backup's coordinate that is no place reads as the phone's, each on its own`() {
        val s = imported(backupWith { it.put("customLocationLatitude", 95.0); it.put("customLocationLongitude", 12.5) }, phone)
        assertSameBits("latitude 95", 41.9028f, s.customLocationLatitude)
        assertSameBits("longitude kept", 12.5f, s.customLocationLongitude)
        val l = imported(backupWith { it.put("customLocationLongitude", 400.0) })
        assertSameBits("longitude 400, a fresh install", 9.19f, l.customLocationLongitude)
        val edges = imported(backupWith { it.put("customLocationLatitude", -90.0); it.put("customLocationLongitude", 180.0) }, phone)
        assertSameBits("-90", -90f, edges.customLocationLatitude)
        assertSameBits("180", 180f, edges.customLocationLongitude)
    }

    @Test
    fun `a backup's longitude that is no place reads as the phone's, the latitude as written`() {
        val s = imported(backupWith { it.put("customLocationLongitude", 400.0) }, phone)
        assertSameBits("longitude 400, the phone's", 12.4964f, s.customLocationLongitude)
        assertSameBits("latitude kept", 45.4642f, s.customLocationLatitude)
    }

    @Test
    fun `a backup's Location pair with both on reads as the device's`() {
        val s = imported(backupWith { it.put("useLocationForSunTimes", true); it.put("useCustomLocation", true) })
        assertTrue(s.useLocationForSunTimes)
        assertFalse(s.useCustomLocation)
        val custom = imported(backupWith { it.put("useLocationForSunTimes", false); it.put("useCustomLocation", true) })
        assertFalse(custom.useLocationForSunTimes)
        assertTrue(custom.useCustomLocation)
    }

    @Test
    fun `a backup's calendar the settings screen would refuse reads as the phone's, any other as written`() {
        for (c in refused) {
            val raw = c.toJsonString()
            assertEquals("$c, a fresh phone", "", imported(backupWith { it.put("seasonalCalendar", raw) }).seasonalCalendarJson)
            val onThePhone = imported(backupWith { it.put("seasonalCalendar", raw) }, phone).seasonalCalendarJson
            assertEquals("$c, the phone's", phone.seasonalCalendar, seasonalCalendarFromJsonString(onThePhone))
        }
        for (c in written) {
            val raw = c.toJsonString()
            assertEquals("$c", raw, imported(backupWith { it.put("seasonalCalendar", raw) }, phone).seasonalCalendarJson)
        }
    }

    @Test
    fun `a backup's calendar longer than the ceiling and refused reads as the phone's`() {
        val raw = refused.first().toJsonString().let { it.dropLast(1) + " ".repeat(AppBackup.MAX_CALENDAR_CHARS) + "}" }
        assertTrue(raw.length > AppBackup.MAX_CALENDAR_CHARS)
        val read = imported(backupWith { it.put("seasonalCalendar", raw) }, phone).seasonalCalendarJson
        assertEquals(phone.seasonalCalendar, seasonalCalendarFromJsonString(read))
        val long = written.first().toJsonString().let { it.dropLast(1) + " ".repeat(AppBackup.MAX_CALENDAR_CHARS) + "}" }
        assertEquals(written.first().toJsonString(), imported(backupWith { it.put("seasonalCalendar", long) }, phone).seasonalCalendarJson)
    }

    // The -0 comes back -0 through the backup's text with the `org.json` of these tests, which reads `-0` as a `Double`; the
    // phone's `org.json` is another implementation, whose reading of `-0` this test does not prove.
    @Test
    fun `a backup the app writes at the edges comes back the same`() {
        for (settings in listOf(
            WallpaperSettings(scrollSpeed = 1f, customLocationLatitude = 90f, customLocationLongitude = -180f, useCustomLocation = true),
            WallpaperSettings(scrollSpeed = 0f, customLocationLatitude = -90f, customLocationLongitude = 180f, useLocationForSunTimes = true),
            WallpaperSettings(scrollSpeed = -0f, customLocationLatitude = -0f, seasonalCalendar = written[3]),
        )) {
            val s = imported(AppBackup.from(settings, CustomThemeData.EMPTY, "6.1", 0L).toJsonString())
            assertSameBits("scroll", settings.scrollSpeed, s.scrollSpeed)
            assertSameBits("latitude", settings.customLocationLatitude, s.customLocationLatitude)
            assertSameBits("longitude", settings.customLocationLongitude, s.customLocationLongitude)
            assertEquals(settings.useCustomLocation, s.useCustomLocation)
            assertEquals(settings.useLocationForSunTimes, s.useLocationForSunTimes)
            assertEquals(settings.seasonalCalendar, seasonalCalendarFromJsonString(s.seasonalCalendarJson))
        }
    }
}
