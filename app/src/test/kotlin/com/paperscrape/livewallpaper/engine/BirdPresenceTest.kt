package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the flock is on screen, and how solid it is while it is ([BirdsConfig.presenceAt], the birds' alpha): opaque
 * paper for as long as the sun is up, golden hour included -- not `dayBlend` itself, which slides from 1 down to 0.5
 * across the last 12% of the daylight arc and would leave the birds half transparent at sunset -- then gone soon after
 * sunset, unless night birds are on.
 */
class BirdPresenceTest {

    private fun flock(night: Boolean) = BirdsConfig(
        visible = true, density = 0.5f, nightBirds = night,
        colors = listOf(BirdColorWeight(0xFF000000.toInt(), 1f)),
    )

    private val day = flock(night = false)
    private val nightToo = flock(night = true)

    @Test
    fun `the flock is fully solid for the whole time the sun is up`() {
        // dayBlend holds at 1.0 across the middle of the arc and eases to 0.5 at the horizon. Every one of these is
        // daylight, and a paper bird in daylight is opaque paper. The golden hour is not a fade to half: on the default
        // 06:00/20:00 arc 0.8, 0.7 and 0.5 are 19:00, 19:20 and sunset itself.
        for (blend in listOf(1.0f, 0.9f, 0.8f, 0.75f, 0.7f, 0.6f, 0.5f)) {
            assertEquals("dayBlend $blend is daylight", 1f, day.presenceAt(blend), 1e-6f)
        }
    }

    @Test
    fun `the flock leaves after the sun does, and is gone before full dark`() {
        assertTrue("just below the horizon it is still mostly there", day.presenceAt(0.45f) > 0.5f)
        assertTrue("halfway down it has gone", day.presenceAt(0.25f) <= 0f)
        assertEquals("and stays gone", 0f, day.presenceAt(0.0f), 1e-6f)
    }

    @Test
    fun `the fade is monotone`() {
        var previous = -1f
        for (step in 0..20) {
            val value = day.presenceAt(step / 20f)
            assertTrue("presence must not fall as the sky brightens", value >= previous)
            previous = value
        }
    }

    @Test
    fun `night birds are solid at every hour`() {
        for (step in 0..20) {
            assertEquals(1f, nightToo.presenceAt(step / 20f), 1e-6f)
        }
    }

    @Test
    fun `presence is clamped to a usable alpha`() {
        for (blend in listOf(-1f, 0f, 0.3f, 0.5f, 2f)) {
            val value = day.presenceAt(blend)
            assertTrue("out of range: $value", value in 0f..1f)
        }
    }
}
