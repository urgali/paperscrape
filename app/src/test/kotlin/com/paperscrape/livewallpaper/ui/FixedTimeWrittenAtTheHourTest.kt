package com.paperscrape.livewallpaper.ui

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import com.paperscrape.livewallpaper.engine.TestFiles
import com.paperscrape.livewallpaper.prefs.WallpaperPrefs
import com.paperscrape.livewallpaper.prefs.fixedHourAsTheSliderWrites
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The *Fixed time* slider writes the whole hour, and awaits it** (decision 162): accessibility's set-progress hands the
 * slider 6.9999995 for 7 (13.999999 for 14, 15.000001 for 15); the page writes the nearest whole hour, as a read keeps it, and
 * the slider awaits that hour, so the label says 7:00 at once and the slider lets its copy go when the store reads it back.
 * Dragged, tapped or moved from a keyboard the slider hands whole hours, written the same, bit for bit; the row stays as it is
 * drawn (title, label, range, steps).
 */
class FixedTimeWrittenAtTheHourTest {

    private class Store : DataStore<Preferences> {
        val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> get() = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    private val fixedHourKey = floatPreferencesKey("fixed_hour")

    private fun assertSameBits(message: String, expected: Float, actual: Float) =
        assertEquals("$message: expected $expected, got $actual", expected.toRawBits(), actual.toRawBits())

    /**
     * What material3's set-progress hands the `0f..23f`, 22-step slider for [hour]: its tick, `lerp(0f, 23f, hour / 23f)`
     * worked out in `Float`s, as `androidx.compose.ui.util.lerp` works it out.
     */
    private fun handedByAccessibility(hour: Int): Float {
        val fraction = hour.toFloat() / 23f
        return (1f - fraction) * 0f + fraction * 23f
    }

    /** The app's source file [path], its lines trimmed, without comments: a line comment cut off, a comment line dropped. */
    private fun codeLines(path: String): List<String> =
        TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/$path").readText().lines().map { it.trim() }
            .filterNot { it.startsWith("*") || it.startsWith("/*") || it.startsWith("//") }
            .map { it.substringBefore(" //").trim() }
            .filter { it.isNotEmpty() }

    @Test
    fun `the hour accessibility hands the slider is written whole, a whole hour with the same bits`() {
        // The crumbs material3's set-progress hands the slider, the premise of the rest.
        assertSameBits("handed for 7", 6.9999995f, handedByAccessibility(7))
        assertSameBits("handed for 14", 13.999999f, handedByAccessibility(14))
        assertSameBits("handed for 15", 15.000001f, handedByAccessibility(15))
        for (hour in 0..23) {
            assertSameBits("handed for $hour", hour.toFloat(), fixedHourAsTheSliderWrites(handedByAccessibility(hour)))
            assertSameBits("the whole hour $hour", hour.toFloat(), fixedHourAsTheSliderWrites(hour.toFloat()))
            for (crumb in listOf(Math.nextDown(hour.toFloat()), Math.nextUp(hour.toFloat()))) {
                if (crumb < 0f || crumb > 23f) continue
                assertSameBits("$crumb", hour.toFloat(), fixedHourAsTheSliderWrites(crumb))
            }
        }
    }

    @Test
    fun `the Fixed time row writes and awaits the same whole hour, and stays as it is drawn`() {
        val page = codeLines("ui/WeatherTimeScreen.kt")
        val start = page.indexOf("title = \"Fixed time\",")
        assertTrue("the Fixed time row", start >= 0)
        assertEquals(
            listOf(
                "title = \"Fixed time\",",
                "valueLabel = { shown -> \"\${shown.toInt()}:00\" },",
                "value = settings.fixedHour,",
                "onCommit = { committed -> scope.launch { prefs.setFixedHour(fixedHourAsTheSliderWrites(committed)) } },",
                "storedAs = ::fixedHourAsTheSliderWrites,",
                "valueRange = 0f..23f,",
                "steps = 22,",
            ),
            page.subList(start, page.size).takeWhile { it != ")" },
        )
        assertTrue(page.contains("import com.paperscrape.livewallpaper.prefs.fixedHourAsTheSliderWrites"))
        assertEquals("one write of the fixed hour on the page", 1, page.count { it.contains("prefs.setFixedHour(") })

        val components = codeLines("ui/SettingsComponents.kt")
        val rowStart = components.indexOf("internal fun SettingsSliderRow(")
        assertTrue("SettingsSliderRow", rowStart >= 0)
        val rowEnd = components.subList(rowStart, components.size).indexOf("@Composable")
        val sliderRow = components.subList(rowStart, if (rowEnd < 0) components.size else rowStart + rowEnd)
        assertTrue("SettingsSliderRow takes storedAs", sliderRow.contains("storedAs: (Float) -> Float = { it },"))
        assertTrue("SettingsSliderRow hands storedAs on", sliderRow.contains("storedAs = storedAs,"))

        // PreferenceSlider awaits what storedAs says comes back, shows it until then, and lets it go when the store reads it.
        val sliderStart = components.indexOf("internal fun PreferenceSlider(")
        assertTrue("PreferenceSlider", sliderStart >= 0)
        val slider = components.subList(sliderStart, sliderStart + components.subList(sliderStart, components.size).indexOf("@Composable"))
        assertTrue("PreferenceSlider takes storedAs", slider.contains("storedAs: (Float) -> Float = { it },"))
        fun block(first: String, size: Int): List<String> {
            val at = slider.indexOf(first)
            assertTrue("PreferenceSlider: $first", at >= 0)
            return slider.subList(at, minOf(at + size, slider.size))
        }
        assertEquals(
            listOf(
                "onValueChangeFinished = {",
                "val settled = inFlight",
                "val expected = settled?.let(storedAs)",
                "if (SliderDragState.shouldCommit(value, expected) && settled != null) {",
                "awaitingCommit = expected",
                "onCommit(settled)",
                "}",
                "inFlight = null",
            ),
            block("onValueChangeFinished = {", 8),
        )
        assertEquals(
            listOf(
                "LaunchedEffect(value, awaitingCommit) {",
                "if (SliderDragState.shouldReleaseLocalValue(value, awaitingCommit)) {",
                "awaitingCommit = null",
            ),
            block("LaunchedEffect(value, awaitingCommit) {", 3),
        )
        assertTrue(slider.contains("val displayed = SliderDragState.displayValue(value, inFlight, awaitingCommit)"))
        assertTrue(slider.contains("value = displayed,"))
    }

    @Test
    fun `an hour set from TalkBack comes back from the store as the slider awaits it`() = runBlocking {
        for (hour in 0..23) {
            val store = Store()
            store.state.value = emptyPreferences().toMutablePreferences().apply { this[fixedHourKey] = ((hour + 1) % 24).toFloat() }
            val prefs = WallpaperPrefs(store, savedLookFor = { null })
            val persisted = prefs.settingsFlow.first().fixedHour

            val handed = handedByAccessibility(hour)
            val expected = fixedHourAsTheSliderWrites(handed)
            assertTrue("$hour: a change is written", SliderDragState.shouldCommit(persisted, expected))
            assertEquals(
                "the label while the write is on its way",
                "$hour:00",
                "${SliderDragState.displayValue(persisted, null, expected).toInt()}:00",
            )

            prefs.setFixedHour(fixedHourAsTheSliderWrites(handed))
            assertSameBits("$hour stored", hour.toFloat(), checkNotNull(store.state.value[fixedHourKey]))
            val read = prefs.settingsFlow.first().fixedHour
            assertSameBits("$hour read", hour.toFloat(), read)
            assertTrue("$hour: the slider lets its copy go", SliderDragState.shouldReleaseLocalValue(read, expected))
            assertFalse(
                "$hour: set again from TalkBack on the same hour, nothing is written",
                SliderDragState.shouldCommit(read, fixedHourAsTheSliderWrites(handedByAccessibility(hour))),
            )
        }
    }
}
