package com.paperscrape.livewallpaper.ui

import com.paperscrape.livewallpaper.engine.quantiseToQuarterHour
import com.paperscrape.livewallpaper.engine.TestFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for [SliderDragState], the handover logic between a slider's locally held in-flight value
 * and the persisted value coming back through the preferences flow.
 *
 * The behaviours worth pinning are the ones that are easy to break: the thumb must follow the
 * finger without a storage round trip, exactly one write must happen per drag, and the local value
 * must not be released so early that the thumb snaps back to a stale value before the write lands.
 */
class SliderDragStateTest {

    // --- displayValue -------------------------------------------------------------------------

    @Test
    fun `shows the persisted value when nothing is in flight`() {
        assertEquals(0.4f, SliderDragState.displayValue(0.4f, inFlight = null, awaitingCommit = null), 0f)
    }

    @Test
    fun `shows the in-flight value while dragging`() {
        // The whole point: the thumb tracks the finger, not the stored value.
        assertEquals(0.9f, SliderDragState.displayValue(0.4f, inFlight = 0.9f, awaitingCommit = null), 0f)
    }

    @Test
    fun `shows the committed value while the write is still in flight`() {
        // Between the finger lifting and the flow emitting, the persisted value is still stale.
        assertEquals(0.9f, SliderDragState.displayValue(0.4f, inFlight = null, awaitingCommit = 0.9f), 0f)
    }

    @Test
    fun `an active drag takes priority over a pending commit`() {
        // Second drag started before the first write came back.
        assertEquals(0.2f, SliderDragState.displayValue(0.4f, inFlight = 0.2f, awaitingCommit = 0.9f), 0f)
    }

    @Test
    fun `display value follows the drag exactly with no smoothing or clamping`() {
        var v = 0f
        while (v <= 1f) {
            assertEquals(v, SliderDragState.displayValue(0.5f, inFlight = v, awaitingCommit = null), 0f)
            v += 0.01f
        }
    }

    // --- shouldCommit -------------------------------------------------------------------------

    @Test
    fun `commits when the drag ended on a different value`() {
        assertTrue(SliderDragState.shouldCommit(persisted = 0.4f, inFlight = 0.9f))
    }

    @Test
    fun `does not commit when the drag ended where it started`() {
        // A tap on the thumb, or a drag returned to its origin, must not produce a write, a flow
        // emission, or a scene update.
        assertFalse(SliderDragState.shouldCommit(persisted = 0.4f, inFlight = 0.4f))
    }

    @Test
    fun `does not commit when there was no drag at all`() {
        assertFalse(SliderDragState.shouldCommit(persisted = 0.4f, inFlight = null))
    }

    @Test
    fun `commits at both ends of the range`() {
        assertTrue(SliderDragState.shouldCommit(persisted = 0.5f, inFlight = 0f))
        assertTrue(SliderDragState.shouldCommit(persisted = 0.5f, inFlight = 1f))
    }

    // --- shouldReleaseLocalValue --------------------------------------------------------------

    @Test
    fun `releases once the persisted value matches what was committed`() {
        assertTrue(SliderDragState.shouldReleaseLocalValue(persisted = 0.9f, awaitingCommit = 0.9f))
    }

    @Test
    fun `holds on while the persisted value is still stale`() {
        // Releasing here is what would make the thumb snap back for a few frames.
        assertFalse(SliderDragState.shouldReleaseLocalValue(persisted = 0.4f, awaitingCommit = 0.9f))
    }

    @Test
    fun `releases immediately when nothing is pending`() {
        // External changes -- theme switch, reset, random theme -- must reach the slider.
        assertTrue(SliderDragState.shouldReleaseLocalValue(persisted = 0.4f, awaitingCommit = null))
    }

    @Test
    fun `holds the newer commit when an older one arrives first`() {
        // Two quick drags: 0.9 committed, then 0.2 committed, then 0.9 arrives. Showing 0.9 now
        // would be a visible flicker backwards.
        assertFalse(SliderDragState.shouldReleaseLocalValue(persisted = 0.9f, awaitingCommit = 0.2f))
        assertTrue(SliderDragState.shouldReleaseLocalValue(persisted = 0.2f, awaitingCommit = 0.2f))
    }

    // --- Whole interaction ----------------------------------------------------------------------

    @Test
    fun `a full drag produces exactly one commit`() {
        // Walks the real sequence: many onValueChange ticks, one onValueChangeFinished.
        var persisted = 0.30f
        var inFlight: Float? = null
        var awaitingCommit: Float? = null
        var writes = 0

        val dragTicks = listOf(0.31f, 0.35f, 0.42f, 0.51f, 0.63f, 0.70f, 0.74f, 0.75f)
        for (tick in dragTicks) {
            inFlight = tick
            assertEquals(
                "thumb must follow the finger during the drag",
                tick,
                SliderDragState.displayValue(persisted, inFlight, awaitingCommit),
                0f,
            )
        }

        // Finger lifts.
        if (SliderDragState.shouldCommit(persisted, inFlight)) {
            awaitingCommit = inFlight
            writes++
        }
        inFlight = null

        assertEquals("exactly one write per drag", 1, writes)
        assertEquals(
            "thumb must not snap back while the write is in flight",
            0.75f,
            SliderDragState.displayValue(persisted, inFlight, awaitingCommit),
            0f,
        )

        // The write lands and comes back through the flow.
        persisted = 0.75f
        assertTrue(SliderDragState.shouldReleaseLocalValue(persisted, awaitingCommit))
        awaitingCommit = null
        assertEquals(0.75f, SliderDragState.displayValue(persisted, inFlight, awaitingCommit), 0f)
    }

    /**
     * **A caller that transforms what it writes still gets its slider back.** The business hours are
     * written to the quarter hour, so a drag to 13:07 comes back as 13:00. Awaiting 13:07 would hold
     * the local copy for ever, and a change to the stored value made elsewhere afterwards would never
     * show. Awaiting what the caller says it stores (`PreferenceSlider`'s `storedAs`) releases on the
     * write, and the next external change is shown.
     */
    @Test
    fun `a transformed commit releases on what is actually stored`() {
        var persisted = 9.0f
        val settled = 13 + 7 / 60f
        val expected = quantiseToQuarterHour(settled)
        assertTrue(SliderDragState.shouldCommit(persisted, expected))
        var awaitingCommit: Float? = expected
        assertEquals("the thumb shows what will be stored", 13.0f, SliderDragState.displayValue(persisted, null, awaitingCommit), 0f)
        persisted = 13.0f   // the quantised write lands
        assertTrue(SliderDragState.shouldReleaseLocalValue(persisted, awaitingCommit))
        assertFalse(
            "awaiting the raw value is the defect: it never comes back",
            SliderDragState.shouldReleaseLocalValue(persisted, settled),
        )
        awaitingCommit = null
        persisted = 8.0f    // a change made elsewhere, later
        assertEquals(8.0f, SliderDragState.displayValue(persisted, null, awaitingCommit), 0f)
        // And a drag that stores what is already there writes nothing.
        assertFalse(SliderDragState.shouldCommit(8.0f, quantiseToQuarterHour(8.1f)))
    }

    /**
     * The four callers that transform say so, which is what the rule above rests on. Every `PreferenceSlider(` and
     * `SettingsSliderRow(` call of the settings pages (the `ui` files named `...Screen.kt`) is read whole, line by line, from
     * its opening line to the line that closes it at the same indentation; the ones that write a transformed value (the
     * business hours' quarter hour, Sun/Cloud Height's fraction to height, the fixed hour as the slider writes it) are the
     * four expected, and each declares a `storedAs =` that names the same transform.
     */
    @Test
    fun `every slider that transforms its value declares what it stores`() {
        val transforms = listOf("quantiseToQuarterHour", "sunCloudHeightForFraction", "fixedHourAsTheSliderWrites")
        val pages = TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/ui").listFiles().orEmpty()
            .filter { it.name.endsWith("Screen.kt") }.sortedBy { it.name }
        val names = pages.map { it.name }
        assertTrue("the settings pages: $names", "WorldSceneScreen.kt" in names && "WeatherTimeScreen.kt" in names)
        val named = Regex("""\b(PreferenceSlider|SettingsSliderRow)\(""")
        val opening = Regex("""^(\s*)(PreferenceSlider|SettingsSliderRow)\($""")
        val found = ArrayList<String>()
        for (page in pages) {
            val lines = page.readLines()
            for ((i, line) in lines.withIndex()) {
                val code = line.substringBefore("//")
                if (code.trimStart().startsWith("*") || !named.containsMatchIn(code)) continue
                val at = "${page.name}:${i + 1}"
                val open = opening.find(code.trimEnd())
                assertTrue("$at: a slider call that does not open a line of its own:\n$line", open != null)
                val indent = open!!.groupValues[1]
                val end = (i + 1 until lines.size).firstOrNull { lines[it] == "$indent)" }
                assertTrue("$at: a slider call that does not close at its indentation", end != null)
                val call = lines.subList(i + 1, end!!).map { it.trim() }
                val transform = transforms.filter { t -> call.any { "$t(committed)" in it || "$t(fraction)" in it } }
                if (transform.isEmpty()) continue
                assertEquals("$at: one transform a slider", 1, transform.size)
                val storedAs = call.filter { it.startsWith("storedAs =") }
                assertTrue(
                    "$at: a transforming slider without a storedAs naming ${transform[0]}:\n${call.joinToString("\n")}",
                    storedAs.size == 1 && storedAs[0].contains(transform[0]),
                )
                found += "${page.name}: ${transform[0]}"
            }
        }
        assertEquals(
            "the four transforming sliders",
            listOf(
                "WeatherTimeScreen.kt: fixedHourAsTheSliderWrites",
                "WorldSceneScreen.kt: sunCloudHeightForFraction",
                "WorldSceneScreen.kt: quantiseToQuarterHour",
                "WorldSceneScreen.kt: quantiseToQuarterHour",
            ),
            found,
        )
    }
}
