package com.paperscrape.livewallpaper.engine

import com.paperscrape.livewallpaper.ui.DependentSwitchUiState
import com.paperscrape.livewallpaper.ui.SettingsUiModel
import java.time.MonthDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules of the 5.22's choices that are arithmetic, held on the JVM: the parked cars and their switch (decision 124),
 * the bus among the ten and at the screen's edges (decision 123), the crests by the weather and never in snow (decision
 * 125), the trees' kinds by their seed (decision 126), the village drawn far to near (decision 52, the 5.22's village),
 * and the clothes' calendar (decision 130). What is drawn is held by the goldens and the instrumented tests.
 */
class SceneChoicesRulesTest {

    // --- the parked cars -------------------------------------------------------------------------------------------

    @Test
    fun `the parked cars stand in every built-in theme with cars, and the switch takes them away`() {
        var themes = 0
        for (theme in ThemeCatalog.ALL) {
            val layout = SceneObjectCatalog.layoutFor(theme.id, theme.accentColor)
            if (layout.cars.isEmpty()) continue
            val c = defaultCustomizationFor(theme.id)
            assertTrue("${theme.id}: the parked cars ship on", c.parkedCars)
            assertTrue("${theme.id}: the parked cars stand", SceneObjectRenderer.parkedCarsDrawn(layout, c))
            assertFalse("${theme.id}: off, none stand", SceneObjectRenderer.parkedCarsDrawn(layout, c.copy(parkedCars = false)))
            themes++
        }
        assertTrue("no built-in theme with cars", themes >= 10)
    }

    @Test
    fun `no parked car without a car driving at some hour, and the switch reads so (decision 40)`() {
        val layout = SceneObjectCatalog.layoutFor("autumn", ThemeCatalog.byId("autumn").accentColor)
        val c = defaultCustomizationFor("autumn")
        val hidden = c.copy(cars = c.cars.copy(visible = false))
        val none = c.copy(cars = c.cars.copy(density = 0f), carsNightDensity = 0f)
        val byNight = c.copy(cars = c.cars.copy(density = 0f), carsNightDensity = 0.5f)
        assertFalse("with Show Cars off", SceneObjectRenderer.parkedCarsDrawn(layout, hidden))
        assertFalse("with cars at 0 % by day and by night", SceneObjectRenderer.parkedCarsDrawn(layout, none))
        assertTrue("with cars by night only", SceneObjectRenderer.parkedCarsDrawn(layout, byNight))
        assertEquals(DependentSwitchUiState(shownOn = true, interactive = true), SettingsUiModel.parkedCars(c))
        assertEquals("kept, greyed and shown off", DependentSwitchUiState(shownOn = false, interactive = false), SettingsUiModel.parkedCars(none))
        assertEquals(DependentSwitchUiState(shownOn = false, interactive = true), SettingsUiModel.parkedCars(c.copy(parkedCars = false)))
    }

    // --- the bus -----------------------------------------------------------------------------------------------------

    @Test
    fun `one bus among the ten vehicles, the near lane's first plain car`() {
        val layout = SceneObjectCatalog.layoutFor("autumn", ThemeCatalog.byId("autumn").accentColor)
        val shells = layout.cars.filter { it.type == CarType.PLAIN }.map { CarShell.forCar(it) }
        assertEquals("one bus among the plain cars", 1, shells.count { it == CarShell.BUS })
        val first = layout.cars.first { SceneObjectCatalog.candidateIndexOf(it) == 0 }
        assertEquals("the bus is candidate 0, the near lane's first slot", CarShell.BUS, CarShell.forCar(first))
        assertEquals("61 units tall", 61f, CarShell.BUS.unitsTall, 0.5f)
        // Its five passengers are five people, none the driver again (kind, skin and outfit together).
        val driver = Triple(SeatedOccupants.driverKind(first), SeatedOccupants.driverSkin(first), SeatedOccupants.driverOutfit(first))
        val riders = (1..5).map {
            Triple(SeatedOccupants.busPassengerKind(first, it), SeatedOccupants.busPassengerSkin(first, it), SeatedOccupants.busPassengerOutfit(first, it))
        }
        assertFalse("a passenger is the driver drawn again: $riders against $driver", driver in riders)
        assertEquals("the five passengers are five people", 5, riders.toSet().size)
    }

    @Test
    fun `a vehicle starts and ends past the screen's edge, the bus included`() {
        for (height in listOf(800f, 1440f, 2400f, 3200f, 4800f)) {
            val busHalf = CarShell.BUS.lengthUnits / 2f * SceneSpace.CAR_BASE_SCALE *
                SceneSpace.perspectiveScaleAt(SceneSpace.ROAD_LANE_NEAR_Y_FRACTION) * SceneSpace.sceneScale(height)
            assertTrue(
                "at $height px the margin ${SceneObjectRenderer.vehicleEdgeMarginPx(height)} does not clear the bus's half $busHalf",
                SceneObjectRenderer.vehicleEdgeMarginPx(height) > busHalf,
            )
        }
    }

    // --- the crests --------------------------------------------------------------------------------------------------

    @Test
    fun `six crests in a drizzle, twenty-five in full rain, thirty in a storm, larger as the weather worsens`() {
        assertEquals(0, WaveCrests.count(0f, storm = false))
        assertEquals(6, WaveCrests.count(0.01f, storm = false))
        assertEquals(25, WaveCrests.count(1f, storm = false))
        assertEquals(30, WaveCrests.count(WaveCrests.strength(1f, storm = true), storm = true))
        assertEquals(30, WaveCrests.POOL)
        assertEquals(0.77f, WaveCrests.sizeFactor(0.25f), 1e-4f)
        assertEquals(1.22f, WaveCrests.sizeFactor(1f), 1e-4f)
        assertEquals(1.40f, WaveCrests.sizeFactor(WaveCrests.STORM_STRENGTH), 1e-4f)
        // Every crest has its place in the order of coming, once.
        val ranks = (0 until WaveCrests.ROWS.size).flatMap { r -> (0 until WaveCrests.ROWS[r]).map { WaveCrests.rank(r * 16 + it) } }
        assertEquals((0 until WaveCrests.POOL).toList(), ranks.sorted())
    }

    @Test
    fun `the crests a frame lays are as many as the weather asks, and none in snow`() {
        val n = WaveCrests.POOL
        val xs = FloatArray(n); val ys = FloatArray(n); val scales = FloatArray(n); val rises = FloatArray(n)
        val dolphin = BooleanArray(n); val wave = BooleanArray(n); val depths = FloatArray(n)
        for ((strength, storm) in listOf(0.25f to false, 1f to false, WaveCrests.STORM_STRENGTH to true)) {
            val laid = WaveCrests.gather(0, xs, ys, scales, rises, dolphin, wave, depths, 800f, 200f, 0.9f, 720, 1440, 0.84f, strength, storm, SceneTime(12.0))
            assertEquals("at $strength", WaveCrests.count(strength, storm), laid)
        }
        // In snow there is no rain to raise them, and a storm with snow raises none: Tundra's rain is snow.
        assertFalse(LiveWeatherSceneRules.wavesOnLake(raining = false, stormActive = true, snowing = true))
        assertTrue(LiveWeatherSceneRules.wavesOnLake(raining = true, stormActive = false, snowing = false))
    }

    // --- the trees ---------------------------------------------------------------------------------------------------

    @Test
    fun `the trees are oaks, drops and poplars by their seed, about five, three and two in ten`() {
        val counts = IntArray(3)
        for (i in 0 until 10_000) counts[TreeSpecies.of(i * 6.28f / 10_000f)]++
        assertEquals("oaks", 0.5f, counts[TreeSpecies.OAK] / 10_000f, 0.03f)
        assertEquals("drops", 0.3f, counts[TreeSpecies.DROP] / 10_000f, 0.03f)
        assertEquals("poplars", 0.2f, counts[TreeSpecies.POPLAR] / 10_000f, 0.03f)
        // A tree keeps its kind: the seed is its place's.
        val autumn = SceneObjectCatalog.layoutFor("autumn", ThemeCatalog.byId("autumn").accentColor)
        val trees = autumn.staticObjects.filter { it.type == SceneObjectType.TREE }
        assertTrue("Autumn draws more than one kind", trees.map { TreeSpecies.of(SceneObjectRenderer.idleSeedOf(it)) }.toSet().size > 1)
    }

    // --- the village -------------------------------------------------------------------------------------------------

    @Test
    fun `the village is drawn far to near, its church among its houses`() {
        val village = DistantVillage()
        var villages = 0
        for (seed in 0 until 400) {
            val n = DistantVillage.houseCount(1f, seed)
            assertTrue(n in 2..6)
            village.layout(360f, 800f, 300f, 160f, seed, n, 14f, 1f)
            for (a in 1 until n) {
                val before = village.footOf(village.drawOrder(a - 1))
                val after = village.footOf(village.drawOrder(a))
                assertTrue("seed $seed: a house standing nearer ($before) drawn before a farther one ($after)", before <= after)
            }
            assertEquals("every house drawn once", (0 until n).toList(), (0 until n).map { village.drawOrder(it) }.sorted())
            villages++
        }
        assertEquals(400, villages)
        assertEquals("no church in two houses", -1, DistantVillage.churchOf(2))
        assertTrue("a church in three or more", (3..6).all { DistantVillage.churchOf(it) in 0 until it })
    }

    // --- the clothes -------------------------------------------------------------------------------------------------

    @Test
    fun `the calendar dresses the people on its dates, and the switch decides the days it leaves out`() {
        val c = defaultCustomizationFor("autumn")
        val off = ClothesCalendar()
        assertNull("off, the calendar says nothing", off.clothesOn(MonthDay.of(1, 15)))
        assertEquals("off, the switch decides", c.winterClothes, dressedFor(c, off, MonthDay.of(1, 15)).winterClothes)
        val on = ClothesCalendar(enabled = true)
        assertTrue("15 January, winter clothes", dressedFor(c.copy(winterClothes = false), on, MonthDay.of(1, 15)).winterClothes)
        assertFalse("15 July, summer clothes", dressedFor(c.copy(winterClothes = true), on, MonthDay.of(7, 15)).winterClothes)
        assertTrue("31 March, still winter", on.clothesOn(MonthDay.of(3, 31))!!)
        assertFalse("1 April, summer", on.clothesOn(MonthDay.of(4, 1))!!)
        assertTrue("29 February, winter", on.clothesOn(MonthDay.of(2, 29))!!)
        // A calendar that leaves days out: those days are the switch's.
        val gaps = ClothesCalendar(enabled = true, winter = CalendarSpan(12, 1, 2, 28), summer = CalendarSpan(6, 1, 8, 31))
        assertNull(gaps.clothesOn(MonthDay.of(4, 20)))
        assertTrue(dressedFor(c.copy(winterClothes = true), gaps, MonthDay.of(4, 20)).winterClothes)
        assertFalse(dressedFor(c.copy(winterClothes = false), gaps, MonthDay.of(4, 20)).winterClothes)
        // The two spans cannot share a day.
        assertFalse(on.overlaps())
        assertTrue(ClothesCalendar(enabled = true, winter = CalendarSpan(10, 15, 3, 31)).overlaps())
    }

    @Test
    fun `out of the box the clothes are the palette's, the calendar off`() {
        for (theme in ThemeCatalog.ALL) {
            val c = defaultCustomizationFor(theme.id)
            assertEquals("${theme.id}: the clothes follow its winter palette out of the box", c.winterColorsEnabled, c.winterClothes)
        }
        assertFalse(ClothesCalendar.DEFAULT.enabled)
        assertEquals(ClothesCalendar.DEFAULT, clothesCalendarFromJson(ClothesCalendar.DEFAULT.toJson()))
    }
}
