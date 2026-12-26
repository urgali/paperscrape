package com.paperscrape.livewallpaper.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import com.paperscrape.livewallpaper.engine.CustomThemeData
import com.paperscrape.livewallpaper.engine.TestFiles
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * ***Parallax strength* is read within 0.5 .. 2** (decision 162): from the store, by the app's own reader over a scratch
 * file, and from a backup. A value below is read as 0.5, above as 2; one that is not finite as a fresh install's, 1, in the
 * store, and as the defaults', kept within the limits, in a backup; one inside, and the factory's, exactly as written, bit for
 * bit. Writing is left as it is: the setter writes what it is given. The settings' slider offers the same limits, read from
 * the one place they are written ([WallpaperSettings.PARALLAX_STRENGTH_MIN], [WallpaperSettings.PARALLAX_STRENGTH_MAX]).
 */
class ParallaxStrengthWithinLimitsTest {

    private lateinit var dir: File
    private lateinit var scope: CoroutineScope
    private lateinit var store: DataStore<Preferences>
    private lateinit var prefs: WallpaperPrefs

    private val key = floatPreferencesKey("parallax_strength")

    @Before
    fun open() {
        dir = kotlin.io.path.createTempDirectory("parallax-within-limits").toFile()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        store = PreferenceDataStoreFactory.create(scope = scope) { File(dir, "prefs.preferences_pb") }
        prefs = WallpaperPrefs(store)
    }

    @After
    fun close() {
        scope.cancel()
        dir.deleteRecursively()
    }

    /** Stored, then read: outside the limits to the nearer one, not finite to 1, inside unchanged. */
    private val storeCases = listOf(
        50f to 2f,
        0.01f to 0.5f,
        -3f to 0.5f,
        Float.NaN to 1f,
        Float.POSITIVE_INFINITY to 1f,
        Float.NEGATIVE_INFINITY to 1f,
        Float.MAX_VALUE to 2f,
        -0f to 0.5f,
        Math.nextDown(0.5f) to 0.5f,
        Math.nextUp(2f) to 2f,
        0.5f to 0.5f,
        Math.nextUp(0.5f) to Math.nextUp(0.5f),
        1.37f to 1.37f,
        2f / 3f to 2f / 3f,
        Math.nextDown(2f) to Math.nextDown(2f),
        2f to 2f,
    )

    private fun assertSameBits(message: String, expected: Float, actual: Float) =
        assertEquals("$message: expected $expected, read $actual", expected.toRawBits(), actual.toRawBits())

    @Test
    fun `the store's value is read within the limits, the ones inside bit for bit`() = runBlocking {
        for ((stored, expected) in storeCases) {
            store.edit { it[key] = stored }
            assertSameBits("$stored read by settingsFlow", expected, prefs.settingsFlow.first().parallaxStrength)
            assertSameBits("$stored read by readSettings", expected, checkNotNull(prefs.readSettings()).parallaxStrength)
        }
    }

    @Test
    fun `a store without the key reads the factory's 1`() = runBlocking {
        assertSameBits("absent", 1f, prefs.settingsFlow.first().parallaxStrength)
        assertSameBits("the factory's", 1f, WallpaperSettings().parallaxStrength)
    }

    @Test
    fun `the setter still writes what it is given, and the read keeps it within the limits`() = runBlocking {
        prefs.setParallaxStrength(50f)
        assertSameBits("written", 50f, checkNotNull(store.data.first()[key]))
        assertSameBits("read", 2f, prefs.settingsFlow.first().parallaxStrength)
        prefs.setParallaxStrength(1.37f)
        assertSameBits("written inside", 1.37f, checkNotNull(store.data.first()[key]))
        assertSameBits("read inside", 1.37f, prefs.settingsFlow.first().parallaxStrength)
    }

    /** A backup as the app writes one, its *Parallax strength* then replaced by [value] as a JSON number. */
    private fun backupWith(value: Double?): String {
        val json = JSONObject(AppBackup.from(WallpaperSettings(), CustomThemeData.EMPTY, "6.0", 0L).toJsonString())
        val settings = json.getJSONObject("settings")
        if (value == null) {
            val _ = settings.remove("parallaxStrength")
        } else {
            val _ = settings.put("parallaxStrength", value)
        }
        return json.toString()
    }

    private fun imported(raw: String, defaults: WallpaperSettings = WallpaperSettings()): Float {
        val parsed = parseAppBackup(raw, defaults)
        assertTrue("$parsed", parsed is BackupParseResult.Ok)
        return (parsed as BackupParseResult.Ok).backup.settings.parallaxStrength
    }

    @Test
    fun `a backup's value is imported within the limits, the ones inside bit for bit`() {
        assertSameBits("50", 2f, imported(backupWith(50.0)))
        assertSameBits("0.01", 0.5f, imported(backupWith(0.01)))
        assertSameBits("-3", 0.5f, imported(backupWith(-3.0)))
        assertSameBits("1e30, finite as a Float", 2f, imported(backupWith(1e30)))
        // As the writer puts a Float: the Double it widens to.
        for (inside in listOf(0.5f, Math.nextUp(0.5f), 1.37f, 2f / 3f, Math.nextDown(2f), 2f)) {
            assertSameBits("$inside", inside, imported(backupWith(inside.toDouble())))
        }
    }

    @Test
    fun `a backup without the value, or with one that is not finite, reads the defaults' kept within the limits`() {
        assertSameBits("absent", 1f, imported(backupWith(null)))
        assertSameBits("1e300", 1f, imported(backupWith(1e300)))
        assertSameBits("-1e300", 1f, imported(backupWith(-1e300)))
        assertSameBits("absent, this phone's 1.37", 1.37f, imported(backupWith(null), WallpaperSettings(parallaxStrength = 1.37f)))
        assertSameBits("absent, defaults of 50", 2f, imported(backupWith(null), WallpaperSettings(parallaxStrength = 50f)))
    }

    @Test
    fun `a backup the app writes comes back with the same value`() {
        for (inside in listOf(0.5f, Math.nextUp(0.5f), 1f, 1.37f, 2f / 3f, 2f)) {
            val raw = AppBackup.from(WallpaperSettings(parallaxStrength = inside), CustomThemeData.EMPTY, "6.1", 0L).toJsonString()
            assertSameBits("$inside", inside, imported(raw))
        }
    }

    @Test
    fun `the slider offers the limits the store is read within`() {
        val source = TestFiles.locate(WORLD_SCENE_SCREEN).readLines().map { it.trim() }
        val row = source.indexOf("title = \"Parallax strength\",")
        assertTrue("the Parallax strength row", row > 0)
        val ranges = source.drop(row).takeWhile { it != ")" }.filter { it.startsWith("valueRange =") }
        assertEquals(
            listOf("valueRange = WallpaperSettings.PARALLAX_STRENGTH_MIN..WallpaperSettings.PARALLAX_STRENGTH_MAX,"),
            ranges,
        )
        assertEquals(0.5f, WallpaperSettings.PARALLAX_STRENGTH_MIN)
        assertEquals(2f, WallpaperSettings.PARALLAX_STRENGTH_MAX)
    }

    private companion object {
        const val WORLD_SCENE_SCREEN = "src/main/kotlin/com/paperscrape/livewallpaper/ui/WorldSceneScreen.kt"
    }
}
