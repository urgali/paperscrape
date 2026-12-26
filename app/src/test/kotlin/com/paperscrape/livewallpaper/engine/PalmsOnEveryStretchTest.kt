package com.paperscrape.livewallpaper.engine

import com.paperscrape.livewallpaper.R
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The Palms switch says what every stretch draws** (decision 143; the switch's two halves, [palmSpeciesApplied]): a random
 * theme's stretches deal their objects anew, a palm among them where the street the theme was born with planted none. Which
 * half of the switch a stretch reads is the theme's street's, as the settings read it (`SettingsScreen`'s `themeHasPalms`):
 * on a theme that plants no palm, with the switch off no stretch stands a palm -- on the wallpaper nor on the gallery card --
 * and with it on the palm slots stand palms.
 */
class PalmsOnEveryStretchTest {

    private val engine = listOf(File("src/main/kotlin"), File("app/src/main/kotlin")).first { it.isDirectory }
        .resolve("com/paperscrape/livewallpaper/engine")

    private class Case(val id: String, val c: SceneCustomization, val stretches: List<Pair<Int, SceneObjectLayout>>)

    /**
     * Random themes born without a palm whose street builds on the JVM, with the stretches among the first 40 that deal one:
     * the first three such themes.
     */
    private val cases: List<Case> by lazy {
        (1..400).asSequence().map { "random:$it" }.mapNotNull { id ->
            val own = runCatching { SceneObjectCatalog.layoutFor(id, ACCENT) }.getOrNull() ?: return@mapNotNull null
            if (own.hasPalmSlots()) return@mapNotNull null
            val stretches = (0 until 40).map { k ->
                k to EndlessStreets.layoutFor(id, ACCENT, SceneSalt.stretchSalt(SEED, SceneSalt.LAYER_STREET, k))
            }.filter { it.second.hasPalmSlots() }
            if (stretches.isEmpty()) null
            else Case(id, defaultCustomizationFor(id, ThemeCatalog.byId("autumn").copy(id = id, accentColor = ACCENT)), stretches)
        }.take(3).toList()
    }

    @Test
    fun `on a theme that plants no palm, no stretch stands one while the switch is off`() {
        assertEquals("three random themes born without palms whose stretches deal one", 3, cases.size)
        for (case in cases) {
            val off = case.c.copy(palmsInsteadOfTrees = false)
            val on = case.c.copy(palmsInsteadOfTrees = true)
            assertTrue("${case.id}: the settings read the switch off", !off.palmsShown(layoutPlantsPalms = false))
            for ((k, layout) in case.stretches) {
                val kept = layout.staticObjects
                assertTrue(
                    "${case.id} stretch $k: a palm stands with the switch off",
                    kept.none { off.palmSpeciesApplied(it, layoutPlantsPalms = false).type == SceneObjectType.PALM_TREE },
                )
                assertTrue(
                    "${case.id} stretch $k: its palm slots are not palms with the switch on",
                    kept.filter { it.type == SceneObjectType.PALM_TREE }
                        .all { on.palmSpeciesApplied(it, layoutPlantsPalms = false).type == SceneObjectType.PALM_TREE },
                )
            }
        }
    }

    /** Every stretch's renderer reads the half of the switch the theme's street reads ([EndlessStreet.build]). */
    @Test
    fun `every stretch renderer reads the theme's half of the switch`() {
        val code = File(engine, "EndlessStreet.kt").readLines().map { it.substringBefore("//").trim() }
        val start = code.indexOfFirst { it == "val r = SceneObjectRenderer(" }
        assertTrue("EndlessStreet.build makes the stretch's renderer", start >= 0)
        val call = code.drop(start).takeWhile { it != ")" }
        assertTrue("the stretch's renderer is given the theme's palms: $call", "themePlantsPalms = owner.layoutPlantsPalms," in call)
    }

    /** The gallery card of a stretch that deals a palm, on a theme that plants none, shows no palm while the switch is off. */
    @Test
    fun `the gallery card of such a stretch shows no palm while the switch is off`() {
        val palmIds = R.drawable::class.java.fields.filter { it.name.startsWith("palm") }.map { it.getInt(null) }.toSet()
        assertTrue("the palm drawings", palmIds.isNotEmpty())
        var cards = 0
        for (case in cases) {
            val theme = ThemeCatalog.byId("autumn").copy(id = case.id, accentColor = ACCENT)
            val off = case.c.copy(palmsInsteadOfTrees = false)
            for ((k, _) in case.stretches.take(3)) {
                val card = ThemePreviewScenes.forScene(theme, off, null, SEED, k)
                cards++
                val drawn = (card.items + card.backdrop + card.ground).flatMap { it.parts }.map { it.resId }
                assertTrue("${case.id} stretch $k: the card shows a palm with the switch off", drawn.none { it in palmIds })
            }
        }
        assertEquals("cards drawn: three stretches of each theme", cases.size * 3, cards)
    }

    companion object {
        const val SEED = 0x6A1B
        const val ACCENT = 0xFF336699.toInt()
    }
}
