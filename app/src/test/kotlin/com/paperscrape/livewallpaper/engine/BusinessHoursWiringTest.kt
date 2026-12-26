package com.paperscrape.livewallpaper.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The business hours reach **both** window systems, and only in the buildings that are businesses.
 *
 * Lights and occupants are two separate call paths -- the glass's light rides the building's
 * `glassNight` (its glass mask's colour, `businessGlassColor`, and its door lamp), the
 * figures come from each building's doorway (`WindowWalk.Doorway`) -- and one schedule must govern both: touch one and the
 * other silently stays open. No pixel test can prove a *pair* of call sites is wired (a frame
 * where both respond cannot say they respond for the same reason), so this pins the call sites
 * themselves, the way [SkyscraperWindowTest] already pins the window-colour coupling by reading
 * the code. `BusinessHoursRenderTest` (instrumented) then shows each system responding on pixels.
 */
class BusinessHoursWiringTest {

    // ---------------------------------------------------------------- the lights, in one line

    /**
     * **One test, because one call site.**
     *
     * The composer computes the night once for whatever family it is drawing, so the rule is a
     * single line and the only way to lose it is to edit that line. A restaurant, a bar and a tower
     * each computing their own night would each have to remember to scale it, and a fourth business
     * would need a fourth.
     *
     * Both halves are asserted, because they fail differently: dropping `businessOpenness` leaves
     * shops lit all night, and dropping the house test makes homes go dark at closing time.
     */
    @Test
    fun `a business scales its night by the opening hours and a home never does`() {
        val lines = composer().filter { it.startsWith("val glassNight = ") }
        assertEquals(
            "a house's night unscaled, every other building's scaled by the openness",
            listOf("val glassNight = if (family.kind == WindowBuildingKind.HOUSE) night else night * businessOpenness"),
            lines,
        )
    }

    /**
     * **Whose hours**: the openness a building is drawn with is its
     * own group's -- the towers', the shops' or the public buildings' -- asked of
     * [SceneCustomization.opennessFor] with what it is (one of the seven among the houses by itself, a
     * tower by the variant it is drawn as), the rule its colours follow (`OpeningHoursGroupsTest` holds
     * the rule itself), at the frame's hour; and it is that openness, not another, the occupants are
     * thinned by.
     */
    @Test
    fun `a building keeps its own group's hours, at the frame's hour`() {
        val body = composer()
        assertTrue(
            "the openness must be the building's group's, by what it is",
            "customization.opennessFor(storefront, frameHour)" in body &&
                "customization.opennessFor(variant, frameHour)" in body,
        )
        // The occupants: walked out and in at the hours by the building's doorway, which is
        // moved on once a frame with the same group's hours at the same hour, by the same rule --
        // what it is drawn as: each of a tower's alternatives by its own spec, one of the seven by
        // what it is -- and handed to the figures the building is drawn with; and the doorway eases
        // the glass the building is drawn with.
        val doorways = functionLines("advanceDoorways")
        for (call in listOf(
            "val v = variantFor(a.spec)",
            "d.advance(ro, la, elapsed, present = customization.peopleFor(v, ro.people, frameHour),",
            "open = customization.opennessFor(v, frameHour) >= 1f, settle = settle)",
            "present = customization.peopleFor(storefront, roster.people, frameHour),",
            "open = customization.opennessFor(storefront, frameHour) >= 1f,",
            "val storefront = Storefront.ALL[index]",
        )) {
            assertTrue("the doorways must be given the same hours: $call", call in doorways)
        }
        assertTrue(
            "and the building drawn with its doorway",
            "WindowWalk.figuresAt(roster, layout, elapsed, r.doorway, windowFigures)" in body,
        )
        assertTrue("and its glass the doorway's", "doorway.glassAt(elapsed.seconds)" in body)
        val hours = rendererLines.filter { it.startsWith("frameHour =") }
        assertTrue("the frame's hour is the hour draw() was given: $hours", hours.isNotEmpty() && hours.all { it == "frameHour = hour24" })
        // Every function that moves the doorways on sets the frame's hour before it: the top of a frame, the
        // scene's and each stretch's on the screen ([beginFrame]), and a stretch kept off the screen
        // ([endlessKeepHours]).
        val calls = rendererLines.indices.filter { rendererLines[it] == "advanceDoorways(elapsedSeconds)" }
        val starts = calls.map { enclosingFunction(it) }
        val callers = starts.map { rendererLines[it].substringAfter("fun ").substringBefore("(") }
        assertTrue(
            "the doorways are moved on at the top of a frame and for a stretch kept off the screen: $callers",
            callers.containsAll(listOf("beginFrame", "endlessKeepHours")),
        )
        for ((line, start) in calls.zip(starts)) {
            assertTrue(
                "the doorways are moved on after the hour is set, in ${rendererLines[start]}",
                "frameHour = hour24" in rendererLines.subList(start, line),
            )
        }
    }

    /**
     * And a door's lamp lights with its own building's glass: a home's on the sky's own night, a
     * shop's and a tower's only while they are open.
     *
     * The composer hands the lamp `glassNight`, the number the building's glass crossfades on
     * (decision 50): given the unscaled night, a closed shop's lamp would burn beside its dark glass. A home's
     * `glassNight` *is* the unscaled `1f - dayBlend` (the test above pins the house branch), which is
     * what keeps an evening street inhabited; this pins both halves of that.
     */
    @Test
    fun `a door's lamp lights with its building's glass, a home's on the sky's night`() {
        val body = composer()
        assertTrue(
            "the lamp must light on the building's own glassNight",
            "PartRole.LAMP -> drawPorchLight(canvas, x = part.x, y = footY + part.y, lit = glassNight)" in body,
        )
        assertTrue(
            "the unscaled night must be what a house's glass -- and so its lamp -- is given",
            "val night = (1f - dayBlend).coerceIn(0f, 1f)" in body,
        )
    }

    // ---------------------------------------------------------------- the occupants, once

    /**
     * The hours reach the occupants through a building's doorway ([WindowWalk.Doorway]),
     * which walks them out and in: every building that is not a house is given one, and a house none
     * -- without a doorway every person of the roster is in, whatever the hour.
     */
    @Test
    fun `every commercial occupant goes through the openness and every house occupant does not`() {
        // One function gives every building -- a house, a tower, one of the seven among the houses -- its
        // roster, windows and doorway.
        val give = functionLines("giveRoster")
        assertTrue(
            "the house test must be the building's kind",
            "val house = family.kind == WindowBuildingKind.HOUSE" in give,
        )
        assertTrue(
            "and every building but a house must keep a doorway",
            "if (!house) r.doorway = WindowWalk.Doorway()" in give,
        )
    }

    // ---------------------------------------------------------------- source plumbing

    /** `SceneObjectRenderer.kt`'s lines, read once, each trimmed and without its comment: the code, compared whole. */
    private val rendererLines: List<String> by lazy { rendererSource().readLines().map { it.substringBefore("//").trim() } }

    /** The lines of the one function that draws every building. */
    private fun composer(): List<String> = functionLines("drawNeighbourhoodBuilding")

    /** The lines of the renderer's private function [name], up to the next one. */
    private fun functionLines(name: String): List<String> {
        val start = rendererLines.indexOfFirst { it.startsWith("private fun $name(") }
        assertTrue("no private fun $name in SceneObjectRenderer.kt", start >= 0)
        val end = rendererLines.subList(start + 1, rendererLines.size).indexOfFirst { it.startsWith("private fun ") }
        return if (end < 0) rendererLines.subList(start, rendererLines.size) else rendererLines.subList(start, start + 1 + end)
    }

    /** The index of the line that opens the renderer's function holding line [index] of [rendererLines]. */
    private fun enclosingFunction(index: Int): Int =
        (index downTo 0).firstOrNull { k ->
            val line = rendererLines[k]
            line.startsWith("private fun ") || line.startsWith("internal fun ") || line.startsWith("fun ")
        } ?: error("no function holds line ${index + 1} of SceneObjectRenderer.kt")

    private fun rendererSource(): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/kotlin/com/paperscrape/livewallpaper/engine/SceneObjectRenderer.kt")
                if (candidate.exists()) return candidate
            }
            dir = dir.parentFile
        }
        error("SceneObjectRenderer.kt not found from ${File(".").absolutePath}")
    }
}
