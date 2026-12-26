package com.paperscrape.livewallpaper.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import com.paperscrape.livewallpaper.engine.CustomThemeData
import com.paperscrape.livewallpaper.engine.SunPositionCalculator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * **A fixed hour reads at the nearest whole hour** (decision 162), from the store and from a backup: 6.9999995, which a
 * store or a backup can hold for 7, reads 7, so the page says 7:00 and the scene stays where it was; never cut down, which
 * would take the scene to 6:00. An hour outside 0..24 is brought onto the clock first, as the scene brings it, and one that
 * rounds to 24 reads 0. Every whole hour the slider offers reads the same, bit for bit; a value that is no number reads as a
 * fresh install's (store) or the phone's (backup).
 */
class FixedHourReadAtTheHourTest {

    private class Store : DataStore<Preferences> {
        val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> get() = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    private val fixedHour = floatPreferencesKey("fixed_hour")

    private fun assertSameBits(message: String, expected: Float, actual: Float) =
        assertEquals("$message: expected $expected, read $actual", expected.toRawBits(), actual.toRawBits())

    /** The fixed hour a store holding [stored] (none: the key absent) reads, by both of the store's reads. */
    private fun storeRead(stored: Float?): Float = runBlocking {
        val store = Store()
        if (stored != null) store.state.value = emptyPreferences().toMutablePreferences().apply { this[fixedHour] = stored }
        val prefs = WallpaperPrefs(store, savedLookFor = { null })
        val flow = prefs.settingsFlow.first()
        assertEquals("settingsFlow and readSettings", flow, checkNotNull(prefs.readSettings()))
        flow.fixedHour
    }

    /** Hours the app's slider wrote, a crumb off the whole hour, and the hour each reads. */
    private val writtenByTheSlider = listOf(
        6.9999995f to 7f, 7.0000005f to 7f, 13.999999f to 14f, 15.000001f to 15f, Math.nextDown(1f) to 1f, Math.nextUp(23f) to 23f,
    )

    /**
     * Hours no slider writes, and the hour each reads: rounded half up, round the clock first only outside 0..24 (the hour
     * just under 6.5 taken round the clock would be 6.5 in a `Float`, and read 7).
     */
    private val writtenByHand = listOf(
        7.5f to 8f, 6.5f to 7f, Math.nextDown(6.5f) to 6f, 0.5f to 1f, 6.4f to 6f, 23.4f to 23f, 23.5f to 0f, 23.6f to 0f, Math.nextDown(24f) to 0f, 24f to 0f,
        30.2f to 6f, 48f to 0f, -1f to 23f, -0.6f to 23f, -0.4f to 0f, -24.5f to 0f,
    )

    @Test
    fun `a stored fixed hour reads at the nearest whole hour, a whole one with the same bits`() {
        for ((stored, expected) in writtenByTheSlider + writtenByHand) assertSameBits("$stored", expected, storeRead(stored))
        for (hour in 0..23) assertSameBits("$hour", hour.toFloat(), storeRead(hour.toFloat()))
        assertSameBits("-0", -0f, storeRead(-0f))
        for (noNumber in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertSameBits("$noNumber", 18f, storeRead(noNumber))
        }
        assertSameBits("absent", 18f, storeRead(null))
    }

    @Test
    fun `an hour the slider wrote reads where the scene drew it`() {
        for ((written, _) in writtenByTheSlider) {
            val drawn = SunPositionCalculator.wrap24(written)
            val read = SunPositionCalculator.wrap24(storeRead(written))
            val apart = minOf(abs(drawn - read), 24f - abs(drawn - read))
            assertTrue("$written: drawn at $drawn, read at $read", apart < 1e-5f)
        }
    }

    // ---- a backup ----

    /** The phone a restore lands on, its own fixed hour 9. */
    private val phone = WallpaperSettings(fixedHour = 9f)

    private fun backupWith(edit: (JSONObject) -> Unit): String {
        val json = JSONObject(AppBackup.from(WallpaperSettings(), CustomThemeData.EMPTY, "6.0", 0L).toJsonString())
        edit(json.getJSONObject("settings"))
        return json.toString()
    }

    private fun imported(raw: String): AppBackup {
        val parsed = parseAppBackup(raw, phone)
        assertTrue("$parsed", parsed is BackupParseResult.Ok)
        return (parsed as BackupParseResult.Ok).backup
    }

    @Test
    fun `a backup's fixed hour reads at the nearest whole hour, one that is no number as the phone's`() {
        for ((written, expected) in writtenByTheSlider + writtenByHand) {
            assertSameBits("$written", expected, imported(backupWith { it.put("fixedHour", written.toDouble()) }).settings.fixedHour)
        }
        for (hour in 0..23) {
            assertSameBits("$hour", hour.toFloat(), imported(backupWith { it.put("fixedHour", hour.toDouble()) }).settings.fixedHour)
        }
        assertSameBits("1e300", 9f, imported(backupWith { it.put("fixedHour", 1e300) }).settings.fixedHour)
        assertSameBits("absent", 9f, imported(backupWith { it.remove("fixedHour") }).settings.fixedHour)
    }

    @Test
    fun `a backup written again carries the whole hour it read`() {
        val again = JSONObject(imported(backupWith { it.put("fixedHour", 6.9999995f.toDouble()) }).toJsonString())
        assertEquals(7.0, again.getJSONObject("settings").getDouble("fixedHour"), 0.0)
    }
}
