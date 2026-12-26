package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **A new day changes nothing that stands** (`DESIGN_NOTES.md` §12, decision 146): what each stretch holds -- its street, its
 * places and houses, its trees and decorations, its meadow, its row below the road, its hills, towers, parasols, mountains and
 * villages -- comes from the scene's seed and the stretch's number alone ([SceneSalt.stretchSalt]); the date reaches only who
 * is there and the colours (the coats by the Winter palette and the calendar, the hour, the weather). So the files that decide
 * what stands read no clock and no date, and the scene's renderer takes its seed and position from [SceneState] before its
 * first frame.
 */
class EndlessDayChangesNothingTest {

    private val engine = listOf(File("src/main/kotlin"), File("app/src/main/kotlin")).first { it.isDirectory }
        .resolve("com/paperscrape/livewallpaper/engine")

    @Test
    fun `what stands reads no date and no clock`() {
        val words = listOf("LocalDate", "Calendar", "currentTimeMillis", "epochDay", "EpochDay", "dayOfYear", "DayOfYear", "Month", "month", "ZonedDateTime", "Instant", "SystemClock", "elapsedRealtime")
        for (name in listOf("EndlessStreets.kt", "EndlessStreet.kt", "EndlessNearRow.kt", "EndlessHills.kt", "SceneSalt.kt", "SceneState.kt", "BuildingDice.kt", "LakeParasols.kt")) {
            val code = File(engine, name).readLines().map { it.substringBefore("//").trim() }
                .filterNot { it.startsWith("*") || it.startsWith("/*") }
            for (w in words) assertFalse("$name reads $w: ${code.firstOrNull { it.contains(w) }}", code.any { it.contains(w) })
        }
    }

    @Test
    fun `the stretches are the seed's and the stretch's, and the renderer reads the scene before its first frame`() {
        // The same seed and stretch, the same street, whatever else happened in between.
        val a = EndlessStreets.layoutFor("autumn", ThemeCatalog.byId("autumn").accentColor, SceneSalt.stretchSalt(77, SceneSalt.LAYER_STREET, 5))
        SceneObjectCatalog.layoutFor("beach", ThemeCatalog.byId("beach").accentColor)
        val b = EndlessStreets.layoutFor("autumn", ThemeCatalog.byId("autumn").accentColor, SceneSalt.stretchSalt(77, SceneSalt.LAYER_STREET, 5))
        assertEquals(a.staticObjects.map { it.type to it.tileFractionX }, b.staticObjects.map { it.type to it.tileFractionX })
        val renderer = File(engine, "PaperRenderer.kt").readLines().map { it.substringBefore("//").trim() }
        val init = renderer.indexOf("SceneState.load(context)")
        assertTrue("the renderer reads the scene's state", init >= 0)
        assertEquals("continuousScrollAccum = SceneState.position", renderer.drop(init + 1).first { it.isNotEmpty() })
    }

    /**
     * Every street renderer the scene's renderer makes draws the endless street, the first one too: the renderer starts on
     * Sunset, and a wallpaper on Sunset never asks for another.
     */
    @Test
    fun `every street renderer of the scene draws the endless street`() {
        val code = File(engine, "PaperRenderer.kt").readLines().map { it.substringBefore("//").trim() }.filter { it.isNotEmpty() }
        val made = code.indices.filter { code[it].contains("SceneObjectRenderer(") && !code[it].startsWith("private fun") }
        assertEquals("two street renderers made: the first and a new theme's", 2, made.size)
        for (i in made) {
            val end = (i until code.size).first { code[it].startsWith(").also(::attachEndless)") || code[it].endsWith(".also(::attachEndless)") || code[it] == ".also(::attachEndless)" }
            assertTrue("the renderer made at line $i is endless", end - i <= 6)
        }
    }
}
