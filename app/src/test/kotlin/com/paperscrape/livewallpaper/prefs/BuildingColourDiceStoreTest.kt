package com.paperscrape.livewallpaper.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.paperscrape.livewallpaper.engine.AutoColorMode
import com.paperscrape.livewallpaper.engine.BuildingColourDice
import com.paperscrape.livewallpaper.engine.CustomThemeData
import com.paperscrape.livewallpaper.engine.CustomThemeEntry
import com.paperscrape.livewallpaper.engine.CustomThemeRegistry
import com.paperscrape.livewallpaper.engine.SceneObjectCatalog
import com.paperscrape.livewallpaper.engine.ThemeCatalog
import com.paperscrape.livewallpaper.engine.defaultCustomizationFor
import com.paperscrape.livewallpaper.engine.withResolvedDayNightColors
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test

/**
 * **The hills changed, the die is thrown again** (decision 53): on a theme of its own saved as it started, whose three
 * groups wear the die's colours, a new colour of its hills or its mountains, their automatic mode, or its mountains switched
 * off or on or brought to 0 %, rolls again every
 * group whose colours are still the die's, against the new hills; a group whose colours the user chose stays; on a
 * built-in theme nothing is rolled. Through [WallpaperPrefs] over a scratch store, as `WinterPaletteStoreTest`.
 */
class BuildingColourDiceStoreTest {

    private lateinit var dir: File
    private lateinit var scope: CoroutineScope
    private lateinit var store: DataStore<Preferences>
    private lateinit var prefs: WallpaperPrefs
    private val id = "custom:imported"

    @Before
    fun open() {
        dir = kotlin.io.path.createTempDirectory("dice-store").toFile()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        store = PreferenceDataStoreFactory.create(scope = scope) { File(dir, "prefs.preferences_pb") }
        prefs = WallpaperPrefs(store)
        // An imported theme: a palette of its own, which no built-in shares.
        val own = ThemeCatalog.SUNSET.copy(
            id = id, displayName = "Imported", skyDay = intArrayOf(0xFF7090C0.toInt()),
            hillColorsDay = intArrayOf(0xFF6A8F4E.toInt()), hillColorsNight = intArrayOf(0xFF1C2A18.toInt()),
        )
        val entry = CustomThemeEntry(id, "Imported", own, SceneObjectCatalog.layoutFor("autumn", own.accentColor), defaultCustomizationFor("autumn"))
        CustomThemeRegistry.update(CustomThemeData(customThemes = listOf(entry)))
        // Saved as it starts: its own starting customization, the die's colours (a theme's file carries its colours).
        CustomThemeRegistry.update(CustomThemeData(customThemes = listOf(entry.copy(customization = defaultCustomizationFor(id)))))
    }

    @After
    fun close() {
        scope.cancel()
        dir.deleteRecursively()
        CustomThemeRegistry.update(CustomThemeData.EMPTY)
    }

    private suspend fun now() = prefs.settingsFlow.first().pendingCustomization

    @Test
    fun `new hills roll the die again for the die's colours and leave the user's`() = runBlocking {
        val start = defaultCustomizationFor(id)
        assertEquals("the towers start from the die", BuildingColourDice.pair(id, BuildingColourDice.TOWERS, start).toList(),
            listOf(start.buildings.colorDay1, start.buildings.colorNight1, start.buildings.colorDay2, start.buildings.colorNight2))
        val chosen = 0xFF3355AA.toInt()
        prefs.setCategoryColorDay1(ObjectCategory.SHOPS, chosen, id)
        prefs.setHillsColorDay(0xFFB0B8C0.toInt(), id)
        prefs.setHillsColorNight(0xFF303840.toInt(), id)
        val after = now()
        val rolled = BuildingColourDice.pair(id, BuildingColourDice.TOWERS, after)
        assertEquals("the towers rolled on the new hills", rolled.toList(),
            listOf(after.buildings.colorDay1, after.buildings.colorNight1, after.buildings.colorDay2, after.buildings.colorNight2))
        assertEquals("the public buildings rolled too", BuildingColourDice.pair(id, BuildingColourDice.PUBLICS, after)[0], after.publics.colorDay1)
        assertEquals("the shops' colour the user chose stays", chosen, after.shops.colorDay1)
        assertEquals("and the rest of the shops' pair with it", start.shops.colorNight1, after.shops.colorNight1)
    }

    /**
     * *Reset Towers* (and *Reset Shops*, *Reset Public buildings*) rolls the die on the hills the user has now, not on the
     * theme's starting ones (decision 53): the colours the user chose for a group go, the
     * die's for today's ground come.
     */
    @Test
    fun `a reset rolls the die on the hills there are now`() = runBlocking {
        val start = defaultCustomizationFor(id)
        // Hills of the towers' own starting colours: on them the starting roll cannot stand out, so the die rolls another.
        prefs.setHillsColorDay(start.buildings.colorDay1, id)
        prefs.setHillsColorNight(start.buildings.colorNight1, id)
        prefs.setCategoryColorDay1(ObjectCategory.BUILDINGS, 0xFF3355AA.toInt(), id)
        prefs.setCategoryColorDay1(ObjectCategory.SHOPS, 0xFF3355AA.toInt(), id)
        prefs.resetCategory(ObjectCategory.BUILDINGS, id)
        prefs.resetCategory(ObjectCategory.SHOPS, id)
        val after = now()
        assertEquals("the hills stay the user's", start.buildings.colorDay1, after.hillsColorDay)
        for ((group, config) in listOf(BuildingColourDice.TOWERS to after.buildings, BuildingColourDice.SHOPS to after.shops)) {
            assertEquals("group $group: the die on the hills now", BuildingColourDice.pair(id, group, after).toList(),
                listOf(config.colorDay1, config.colorNight1, config.colorDay2, config.colorNight2))
        }
        assertNotEquals("not the starting hills' roll", BuildingColourDice.pair(id, BuildingColourDice.TOWERS, start).toList(),
            listOf(after.buildings.colorDay1, after.buildings.colorNight1, after.buildings.colorDay2, after.buildings.colorNight2))
        // A built-in theme's reset gives back the theme's own colours, whatever its hills.
        prefs.setHillsColorDay(0xFFB0B8C0.toInt(), "autumn")
        prefs.setCategoryColorDay1(ObjectCategory.BUILDINGS, 0xFF3355AA.toInt(), "autumn")
        prefs.resetCategory(ObjectCategory.BUILDINGS, "autumn")
        assertEquals(defaultCustomizationFor("autumn").buildings, now().buildings)
    }

    /**
     * **Mountains switched off count as changed** (decision 53):
     * off, the towers whose colours are still the die's roll on the hills alone; on again, the colours from before come back;
     * a group the user coloured stays.
     */
    @Test
    fun `mountains switched off roll on the hills alone and switched on give the colours back`() = runBlocking {
        val start = defaultCustomizationFor(id)
        for (front in listOf(true, false)) prefs.setMountainVisible(front, true, id)
        // Mountains of the towers' own starting colours: against them the starting roll cannot stand out, so the die rolls another.
        for (front in listOf(true, false)) {
            prefs.setMountainColorDay(front, start.buildings.colorDay1, id)
            prefs.setMountainColorNight(front, start.buildings.colorNight1, id)
        }
        val chosen = 0xFF3355AA.toInt()
        prefs.setCategoryColorDay1(ObjectCategory.SHOPS, chosen, id)
        fun towers(c: com.paperscrape.livewallpaper.engine.SceneCustomization) =
            listOf(c.buildings.colorDay1, c.buildings.colorNight1, c.buildings.colorDay2, c.buildings.colorNight2)
        val shown = now()
        assertEquals("with the mountains shown: the die on hills and mountains",
            BuildingColourDice.pair(id, BuildingColourDice.TOWERS, shown).toList(), towers(shown))
        assertNotEquals("the mountains moved the roll", towers(start), towers(shown))

        for (front in listOf(true, false)) prefs.setMountainVisible(front, false, id)
        val off = now()
        assertEquals("off: the die on the hills alone", BuildingColourDice.pair(id, BuildingColourDice.TOWERS, off).toList(), towers(off))
        assertNotEquals("off: the towers rolled again", towers(shown), towers(off))
        assertEquals("the shops' colour the user chose stays", chosen, off.shops.colorDay1)

        for (front in listOf(true, false)) prefs.setMountainVisible(front, true, id)
        val back = now()
        assertEquals("on again: the colours from before", towers(shown), towers(back))
        assertEquals("the shops' colour the user chose still stays", chosen, back.shops.colorDay1)
    }

    /**
     * **The ground is the one on the screen**: hills or mountains whose night is worked out from the day (or the other way
     * round), and mountains brought to 0 % and back, count as changed; the towers stand out from what is drawn, and the mode
     * put back brings the colours from before.
     */
    @Test
    fun `colours worked out and mountains at zero count as changed`() = runBlocking {
        val start = defaultCustomizationFor(id)
        fun towers(c: com.paperscrape.livewallpaper.engine.SceneCustomization) =
            listOf(c.buildings.colorDay1, c.buildings.colorNight1, c.buildings.colorDay2, c.buildings.colorNight2)
        suspend fun theDiesOnWhatIsDrawn(what: String): com.paperscrape.livewallpaper.engine.SceneCustomization {
            val c = now()
            assertEquals(what, BuildingColourDice.pair(id, BuildingColourDice.TOWERS, c.withResolvedDayNightColors()).toList(), towers(c))
            return c
        }
        // The stored night of the hills is the towers' own: with the night worked out from the day it is not drawn.
        prefs.setHillsColorNight(start.buildings.colorNight1, id)
        val byHand = theDiesOnWhatIsDrawn("hills by hand")
        prefs.setHillsAutoMode(AutoColorMode.FROM_DAY, id)
        val workedOut = theDiesOnWhatIsDrawn("hills worked out")
        assertNotEquals("the mode moved the roll", towers(byHand), towers(workedOut))
        prefs.setHillsAutoMode(AutoColorMode.MANUAL, id)
        assertEquals("by hand again: the colours from before", towers(byHand), towers(theDiesOnWhatIsDrawn("by hand again")))

        prefs.setHillsColorNight(start.hillsColorNight, id)
        for (front in listOf(true, false)) {
            prefs.setMountainVisible(front, true, id)
            prefs.setMountainColorDay(front, start.hillsColorDay, id)
            prefs.setMountainColorNight(front, start.buildings.colorNight1, id)
        }
        val mountains = theDiesOnWhatIsDrawn("mountains by hand")
        for (front in listOf(true, false)) prefs.setMountainAutoMode(front, AutoColorMode.FROM_DAY, id)
        assertNotEquals("the mountains' mode moved the roll", towers(mountains), towers(theDiesOnWhatIsDrawn("mountains worked out")))
        for (front in listOf(true, false)) prefs.setMountainAutoMode(front, AutoColorMode.MANUAL, id)
        for (front in listOf(true, false)) prefs.setMountainDensity(front, 0f, id)
        assertNotEquals("at 0 % no mountain is behind them", towers(mountains), towers(theDiesOnWhatIsDrawn("mountains at 0 %")))
        for (front in listOf(true, false)) prefs.setMountainDensity(front, 0.5f, id)
        assertEquals("back above 0 %", towers(mountains), towers(theDiesOnWhatIsDrawn("mountains back")))
    }

    /**
     * Towers the 6.0 rolled on hills whose night is worked out from the day wear the roll against the hills' stored night,
     * which is not the one drawn: they are still the die's, and new hills roll them again.
     */
    @Test
    fun `a pair the releases to 6-0 rolled on the stored ground is still the die's`() {
        val start = defaultCustomizationFor(id)
        // The stored night is the towers' own, so the 6.0's roll is not today's.
        val read = start.copy(hillsColorNight = start.buildings.colorNight1)
        val rolled = BuildingColourDice.pair(id, BuildingColourDice.TOWERS, read)
        val before = read.copy(
            hillsAutoMode = AutoColorMode.FROM_DAY,
            buildings = read.buildings.copy(colorDay1 = rolled[0], colorNight1 = rolled[1], colorDay2 = rolled[2], colorNight2 = rolled[3]),
        )
        assertNotEquals("today's roll is another", BuildingColourDice.pair(id, BuildingColourDice.TOWERS, before).toList(), rolled.toList())
        val after = before.copy(hillsColorDay = rolled[0])
        val now = BuildingColourDice.rerolledOver(before, after, id).buildings
        assertEquals(BuildingColourDice.pair(id, BuildingColourDice.TOWERS, after).toList(), listOf(now.colorDay1, now.colorNight1, now.colorDay2, now.colorNight2))
        assertNotEquals("rolled again", rolled.toList(), listOf(now.colorDay1, now.colorNight1, now.colorDay2, now.colorNight2))
    }

    @Test
    fun `a built-in theme rolls nothing`() = runBlocking {
        val start = defaultCustomizationFor("autumn")
        prefs.setHillsColorDay(0xFFB0B8C0.toInt(), "autumn")
        val after = now()
        assertEquals(start.buildings, after.buildings)
        assertEquals(start.shops, after.shops)
        assertEquals(start.publics, after.publics)
        assertNotEquals(start.hillsColorDay, after.hillsColorDay)
    }
}
