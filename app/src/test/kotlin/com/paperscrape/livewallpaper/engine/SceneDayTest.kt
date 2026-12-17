package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The scene's day** ([SceneDay]): day 0 takes no salt (its street is `ShopPlanTable`'s), every other day draws its sky,
 * its street and its people again, the count turns once a new date and never back, and the thirty streets come round once
 * a month.
 */
class SceneDayTest {

    @Test
    fun `day 0 salts nothing, so its sky and street are the 5_23's`() {
        assertEquals(0, SceneDay.skySalt(0))
        assertEquals(0, SceneDay.streetSalt(0))
        assertEquals(0, SceneDay.planSalt(0))
        assertEquals(0, SceneDay.street(0))
        for (theme in ThemeCatalog.ALL) {
            assertEquals(theme.id.hashCode() xor (EffectId.CLOUDS * -0x61c88647), PaperRenderer.seedFor(theme, EffectId.CLOUDS, 0))
            assertTrue(theme.starSky.onDay(0) === theme.starSky)
        }
    }

    @Test
    fun `every other day of a year salts every seed, each in its own way`() {
        val sky = HashSet<Int>()
        val street = HashSet<Int>()
        for (day in 1..366) {
            val s = SceneDay.skySalt(day)
            val t = SceneDay.streetSalt(day)
            assertNotEquals("day $day: a sky salt of 0 would draw day 0's sky", 0, s)
            assertNotEquals("day $day: a street salt of 0 would draw day 0's street", 0, t)
            assertNotEquals("day $day: the sky and the street salted alike", s, t)
            sky += s
            street += t
        }
        assertEquals("two days of a year with one sky", 366, sky.size)
        assertEquals("two days of a year with one street's people", 366, street.size)
    }

    @Test
    fun `the thirty streets come round after thirty days, each with its own plan`() {
        for (day in 0..400) assertEquals(day % 30, SceneDay.street(day))
        val salts = (1 until SceneDay.STREETS).map { SceneDay.planSalt(it) }
        assertEquals("29 streets, 29 salts, none street 0's", 29, (salts.toSet() - 0).size)
        assertEquals(SceneDay.STREETS - 1, ShopPlanDays.CANDIDATES.size)
        assertEquals(SceneDay.STREETS - 1, ShopPlanDays.STREETS.size)
    }

    @Test
    fun `the count turns once on a new date, stays on the same, and never goes back`() {
        val start = SceneDay.turn(0, null, 20_000)
        assertEquals(SceneDay.Turn(0, 20_000), start)
        assertEquals("the same date, the same day", SceneDay.Turn(0, 20_000), SceneDay.turn(0, 20_000, 20_000))
        assertEquals("a new date, one day more", SceneDay.Turn(1, 20_001), SceneDay.turn(0, 20_000, 20_001))
        assertEquals("a week away is still one new day", SceneDay.Turn(2, 20_008), SceneDay.turn(1, 20_001, 20_008))
        // 19 990 is in September 2024, 20 008 in October: the month count turns too ([SceneMonthTest]).
        assertEquals("a clock set back is a new date too, the count goes on", SceneDay.Turn(3, 19_990, 1), SceneDay.turn(2, 20_008, 19_990))
    }

    @Test
    fun `a built-in street on another day is another street, on day 0 the 5_23's`() {
        for ((id, _) in SceneObjectCatalog.BUILT_IN_STREETS) {
            val today = SceneObjectCatalog.layoutFor(id, 0xFF8899AA.toInt())
            assertEquals("$id: day 0 is the default", today.staticObjects, SceneObjectCatalog.layoutFor(id, 0xFF8899AA.toInt(), 0).staticObjects)
            assertEquals("$id: day 30 is day 0's street", today.staticObjects, SceneObjectCatalog.layoutFor(id, 0xFF8899AA.toInt(), 30).staticObjects)
            val places0 = StorefrontStreet.places(today).map { it.tileFractionX }
            assertEquals("$id: street 0 is recognised as its theme's", id, StorefrontStreet.builtInStreetOf(StorefrontStreet.places(today)))
            for (day in 1 until SceneDay.STREETS) {
                val other = SceneObjectCatalog.layoutFor(id, 0xFF8899AA.toInt(), day)
                assertNotEquals("$id: street $day is street 0", today.staticObjects, other.staticObjects)
                assertEquals("$id: street $day has five places", 5, StorefrontStreet.places(other).size)
                assertNotEquals("$id: street $day stands its places where street 0 does", places0, StorefrontStreet.places(other).map { it.tileFractionX })
            }
        }
    }
}
