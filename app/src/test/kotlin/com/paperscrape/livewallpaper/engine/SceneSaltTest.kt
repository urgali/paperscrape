package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The salts of the scene** ([SceneSalt]): 0 salts nothing (the theme's own sky and street, what a save holds), any
 * other number salts the sky and the street each in its own way.
 */
class SceneSaltTest {

    @Test
    fun `0 salts nothing, so the sky and the street are the theme's own`() {
        assertEquals(0, SceneSalt.skySalt(0))
        assertEquals(0, SceneSalt.streetSalt(0))
        for (theme in ThemeCatalog.ALL) {
            assertEquals(theme.id.hashCode() xor (EffectId.CLOUDS * -0x61c88647), PaperRenderer.seedFor(theme, EffectId.CLOUDS, 0))
            assertTrue(theme.starSky.withSalt(0) === theme.starSky)
        }
    }

    @Test
    fun `every other number salts every seed, each in its own way`() {
        val sky = HashSet<Int>()
        val street = HashSet<Int>()
        for (n in 1..366) {
            val s = SceneSalt.skySalt(n)
            val t = SceneSalt.streetSalt(n)
            assertNotEquals("$n: a sky salt of 0 would draw the theme's own sky", 0, s)
            assertNotEquals("$n: a street salt of 0 would draw the theme's own street", 0, t)
            assertNotEquals("$n: the sky and the street salted alike", s, t)
            sky += s
            street += t
        }
        assertEquals("two numbers with one sky", 366, sky.size)
        assertEquals("two numbers with one street's people", 366, street.size)
    }
}
