package com.paperscrape.livewallpaper.ui

import com.paperscrape.livewallpaper.engine.CalendarSpan
import com.paperscrape.livewallpaper.engine.ClothesCalendar
import com.paperscrape.livewallpaper.engine.TestFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.MonthDay

/**
 * **The People page reads the settings' date** (decision 160). *Winter clothes* is locked while the clothes calendar
 * covers the day and free on the days it leaves out ([SettingsUiModel.winterClothes]), so the day it is asked for decides
 * what the switch shows. The settings screen reads its date again at each ON_START and at midnight (`SettingsOpeningTest`);
 * a page that read the clock once would show, open over the midnight a span begins or ends on, or found again the next day,
 * the switch locked or free as the day before.
 *
 * The rule's side is run here; that the page asks it for the screen's date is asserted on the source, as the project does
 * for Compose it cannot run on the JVM: whole lines, the comments taken off.
 */
class PeopleClothesReadTheSettingsDateTest {

    @Test
    fun `the switch is locked or free by the day it is asked for, at both ends of a span`() {
        // A calendar that leaves days out: winter clothes from 1 December to 28 February, summer from 1 June to 31 August.
        val calendar = ClothesCalendar(enabled = true, winter = CalendarSpan(12, 1, 2, 28), summer = CalendarSpan(6, 1, 8, 31))
        fun on(date: LocalDate, stored: Boolean) = SettingsUiModel.winterClothes(stored, calendar, MonthDay.from(date))

        // The midnight a span begins: free with the stored choice, then locked on the calendar's clothes.
        val lastFree = on(LocalDate.of(2026, 11, 30), stored = false)
        val firstLocked = on(LocalDate.of(2026, 12, 1), stored = false)
        assertEquals(DependentSwitchUiState(shownOn = false, interactive = true), lastFree)
        assertEquals(DependentSwitchUiState(shownOn = true, interactive = false), firstLocked)
        assertNotEquals(lastFree, firstLocked)

        // The midnight a span ends: locked on its last day, free with the stored choice the day after.
        val lastLocked = on(LocalDate.of(2026, 8, 31), stored = true)
        val firstFreeAgain = on(LocalDate.of(2026, 9, 1), stored = true)
        assertEquals(DependentSwitchUiState(shownOn = false, interactive = false), lastLocked)
        assertEquals(DependentSwitchUiState(shownOn = true, interactive = true), firstFreeAgain)

        // The calendar's factory spans, turned on, cover the whole year: the switch stays locked, and its clothes change
        // at the border.
        val wholeYear = ClothesCalendar.DEFAULT.copy(enabled = true)
        assertEquals(
            DependentSwitchUiState(shownOn = false, interactive = false),
            SettingsUiModel.winterClothes(false, wholeYear, MonthDay.from(LocalDate.of(2026, 10, 31))),
        )
        assertEquals(
            DependentSwitchUiState(shownOn = true, interactive = false),
            SettingsUiModel.winterClothes(false, wholeYear, MonthDay.from(LocalDate.of(2026, 11, 1))),
        )
    }

    @Test
    fun `the settings screen hands its own date to World and scene`() {
        val home = code(rawLines("ui/SettingsScreen.kt"))
        // The one date of the screen: the state read again at each ON_START and at midnight, and no other.
        assertEquals(
            listOf("var today by remember { mutableStateOf(LocalDate.now()) }"),
            home.filter { it.startsWith("val today") || it.startsWith("var today") },
        )
        val at = home.indexOf("SettingsDestination.WORLD -> WorldSceneScreen(")
        assertTrue("the call of World & scene", at > 0)
        val call = home.drop(at + 1).takeWhile { it != ")" }
        assertEquals(listOf("today = today,"), call.filter { it.startsWith("today =") })
        assertEquals("no clock read in the call", emptyList<String>(), call.filter { ".now(" in it })
    }

    @Test
    fun `World and scene hands the date to the People page`() {
        val world = rawLines("ui/WorldSceneScreen.kt")
        val code = code(world)
        assertTrue(code.contains("import java.time.LocalDate"))
        assertTrue(code.contains("import java.time.MonthDay"))
        val screen = function(world, "internal fun WorldSceneScreen(")
        val parameters = screen.subList(1, screen.indexOf(") {"))
        assertEquals(1, parameters.count { it == "today: LocalDate," })
        assertEquals(
            "nothing in World & scene stands in for the date it is handed",
            emptyList<String>(),
            screen.filter { it.startsWith("val today") || it.startsWith("var today") },
        )
        assertEquals(
            listOf("\"people\" -> PeopleSubScreen(customization, settings.clothesCalendar, today, forThemeId, prefs, scope) { activeSection = null }"),
            screen.filter { it.startsWith("\"people\" ->") },
        )
    }

    @Test
    fun `the People page asks the rule for the date it is handed, and reads no clock`() {
        val world = rawLines("ui/WorldSceneScreen.kt")
        val people = function(world, "private fun PeopleSubScreen(")
        val parameters = people.subList(1, people.indexOf(") {"))
        assertEquals(1, parameters.count { it == "today: LocalDate," })
        assertEquals(
            listOf("val clothes = SettingsUiModel.winterClothes(customization.winterClothes, clothesCalendar, MonthDay.from(today))"),
            people.filter { "SettingsUiModel.winterClothes(" in it },
        )
        assertEquals("the page reads no clock of its own", emptyList<String>(), people.filter { ".now(" in it })
        assertEquals(
            "nothing on the page stands in for the date it is handed",
            emptyList<String>(),
            people.filter { it.startsWith("val today") || it.startsWith("var today") },
        )
        assertTrue(people.contains("checked = clothes.shownOn,"))
        assertTrue(people.contains("enabled = clothes.interactive,"))
        // And no other place of the file asks the switch's rule.
        assertEquals(1, code(world).count { "SettingsUiModel.winterClothes(" in it })
    }

    // ------------------------------------------------------------------ helpers

    /** The app's source file [path] under `com/paperscrape/livewallpaper/`, its lines as written. */
    private fun rawLines(path: String): List<String> =
        TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/$path").readLines()

    /** [lines] trimmed, the comment lines taken out and a comment at the end of a line cut off. */
    private fun code(lines: List<String>): List<String> =
        lines.map { it.trim() }
            .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
            .map { it.substringBefore(" //").trim() }

    /** The top-level function whose first line is [header], to its closing brace at the margin, as [code]. */
    private fun function(lines: List<String>, header: String): List<String> {
        val at = lines.indexOfFirst { it.trim() == header }
        assertTrue("no $header", at >= 0)
        val end = (at + 1 until lines.size).first { lines[it] == "}" }
        return code(lines.subList(at, end + 1))
    }
}
