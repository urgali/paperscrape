package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **At 0 % the wallpaper draws none of these, which is what lets their switch read off there**
 * (decision 40; the switch side is
 * `SwitchesTellTheTruthTest`). The settings screen may say "None at 0% density" only about things of
 * which the scene really draws none, and may not say it about the ones of which it draws some --
 * so both halves are asserted against the code that decides what stands:
 *
 *  - the static objects through [keepCandidate], on all twelve built-in layouts: houses, trees,
 *    parasols and the six seasonal decorations keep **nothing** at 0; the buildings keep their five
 *    places (exempt from density, `keepCandidate`'s KDoc), which is why their switch is not one of these;
 *  - the effects that select from a pool through [CandidateThreshold] -- clouds, rain and snow, birds,
 *    sailboats, dolphins, the two mountain layers -- admit no candidate at 0, for every candidate and
 *    every effect offset;
 *  - the stars, by `PaperRenderer.starCountFor`, which the renderer and the settings screen both ask
 *    (none at 0 % only: above it four stars at least, decision 120); the rainbow and the theme's own rain by their
 *    source: the rainbow returns when its visibility, which multiplies the opacity, is 0, and the rain when
 *    `PrecipitationLook` says nothing falls, which it says of the theme's own at 0 intensity. The renderer cannot be
 *    built on the JVM;
 *  - the distant houses on the mountains, switched on at 0 %: no place of any mountain stands
 *    one, the renderer returns before drawing, and the gallery card stands none either.
 *
 * And the ones left out: the cars and the people, whose night density is a slider of its own, so their switch reads
 * both densities (`SettingsUiModel.cars`, `SettingsUiModel.people`). The mountains keep none at 0, as every pooled
 * effect, and their switch reads off there.
 */
class NothingAtZeroTest {

    private val noneAtZero = listOf(
        SceneObjectType.HOUSE, SceneObjectType.TREE, SceneObjectType.PALM_TREE, SceneObjectType.PARASOL,
        SceneObjectType.SNOWMAN, SceneObjectType.GIFT, SceneObjectType.PENGUIN, SceneObjectType.BUNNY,
        SceneObjectType.EASTER_EGG, SceneObjectType.PUMPKIN,
    )

    private fun ObjectVariantConfig.atZero() = copy(visible = true, density = 0f)

    private fun allAtZero(c: SceneCustomization) = c.copy(
        houses = c.houses.atZero(), trees = c.trees.atZero(), parasols = c.parasols.atZero(),
        snowmen = c.snowmen.atZero(), gifts = c.gifts.atZero(), penguins = c.penguins.atZero(),
        bunnies = c.bunnies.atZero(), easterEggs = c.easterEggs.atZero(), pumpkins = c.pumpkins.atZero(),
        buildings = c.buildings.atZero(),
    )

    @Test
    fun `at 0 percent no house, tree, parasol or decoration stands, on any built-in`() {
        // Beside each built-in's own street, a street of every kind in `noneAtZero`: each kind at the ten
        // depths from 0, the farthest, to 0.9, each candidate at a place of its own across the tile.
        val everyKind = noneAtZero.flatMapIndexed { i, type ->
            (0 until 10).map { j -> StaticSceneObject(type, depthFraction = j / 10f, tileFractionX = (i * 10 + j) / 100f) }
        }
        for (theme in ThemeCatalog.ALL) {
            val layout = SceneObjectCatalog.layoutFor(theme.id, theme.accentColor)
            val zero = allAtZero(defaultCustomizationFor(theme.id))
            for (spec in layout.staticObjects + everyKind) {
                if (spec.type !in noneAtZero) continue
                assertFalse("${theme.id}: a ${spec.type} stands at 0 %", zero.keepCandidate(spec, layout.densityScheme))
                assertFalse("${theme.id}: a ${spec.type} stands at 0 % (grid scheme)", zero.keepCandidate(spec, DENSITY_SCHEME_GRID))
            }
            // ...and they do stand above it, or "none" would be saying nothing.
            val some = defaultCustomizationFor(theme.id)
            assertTrue(
                "${theme.id}: nothing stands at the theme's own densities either",
                layout.staticObjects.any { it.type in noneAtZero && some.keepCandidate(it, layout.densityScheme) },
            )
        }
    }

    @Test
    fun `the buildings keep their five places at 0 percent, so their switch is not one of these`() {
        for (theme in ThemeCatalog.ALL) {
            val layout = SceneObjectCatalog.layoutFor(theme.id, theme.accentColor)
            val zero = allAtZero(defaultCustomizationFor(theme.id))
            val shops = layout.staticObjects.count {
                it.type == SceneObjectType.SKYSCRAPER && zero.keepCandidate(it, layout.densityScheme)
            }
            // Five: the street's places among the houses, never thinned (decision 60).
            assertEquals("${theme.id}: places standing at 0 %", 5, shops)
        }
    }

    @Test
    fun `no pooled effect admits a candidate at 0 percent`() {
        for (effect in 0 until EffectId.COUNT) {
            val offset = CandidateThreshold.offsetFor(effect)
            for (pool in listOf(1, 8, 41, 64, 200)) {
                val fallback = CandidateThreshold.fallbackIndexFor(0f, pool, offset)
                assertEquals("effect $effect: a fallback candidate at 0 %", -1, fallback)
                for (i in 0 until pool) {
                    assertFalse("effect $effect, candidate $i, at 0 %", CandidateThreshold.isPresent(i, 0f, offset, fallback))
                }
                // Just above 0 at least one is kept -- the fallback -- which is why "0 %" and not "low".
                val tiny = CandidateThreshold.fallbackIndexFor(0.0001f, pool, offset)
                assertTrue((0 until pool).any { CandidateThreshold.isPresent(it, 0.0001f, offset, tiny) })
            }
        }
    }

    /**
     * The renderer's rules are read as whole lines with the comments taken off, each function's from its own body: a line
     * commented out or lengthened does not pass. The rainbow's is read as a factor of its visibility line, which is the
     * claim: whatever else multiplies it, an opacity of 0 makes it 0.
     */
    @Test
    fun `the stars and the rainbow draw nothing at 0, by the renderer's own rule`() {
        val renderer = source("engine/PaperRenderer.kt")
        assertTrue(
            "the star field must still be counted by starCountFor's rule, which the settings screen asks too",
            "starField.ensure(screenWidth, screenHeight, skyOfTheScene(), sceneCustomization.stars.density)" in codeLines(renderer),
        )
        assertEquals(0, PaperRenderer.starCountFor(0f))
        // Above 0 a star always stands (decision 120): four at the first step, 400 at the last.
        assertEquals(StarAmount.FEWEST, PaperRenderer.starCountFor(1e-4f))
        assertEquals(StarAmount.FEWEST, PaperRenderer.starCountFor(0.01f))
        assertEquals(StarAmount.MOST, PaperRenderer.starCountFor(1f))
        val rainbow = functionLines(renderer, "private fun drawRainbow(")
        assertTrue(
            "the rainbow's visibility must still multiply its opacity, and return at 0",
            rainbow.any { it.startsWith("val visibility = ") && "* rainbow.opacity.coerceIn(0f, 1f)" in it } &&
                "if (visibility <= 0f) return" in rainbow,
        )
        // What falls is one pure rule, `PrecipitationLook`, and the renderer returns when it says nothing does.
        val precipitation = functionLines(renderer, "private fun drawPrecipitation(")
        val look = codeLines(source("engine/PrecipitationLook.kt"))
        assertTrue(
            "the theme's own rain and snow must still return at 0 intensity",
            "if (!precip.visible || precip.intensity <= 0f) return NONE" in look &&
                "if (kind == PrecipitationLook.NONE || cloudlessSkyNow) return" in precipitation,
        )
    }

    /**
     * The wallpaper's village ([DistantVillage]) always holds two houses or more once it is laid out, so "none at 0 %" is
     * the renderer's own guard: `drawDistantVillage` returns before laying anything out while *Distant houses* draws
     * nothing. The card follows the same switch: no village on any mountain at 0 %, one on every mountain above it.
     */
    @Test
    fun `switched on at 0 percent, no distant house stands on any mountain, in the scene or on the card`() {
        val atZero = DistantHousesConfig(visible = true, density = 0f)
        assertFalse(atZero.drawsAny)
        for (theme in ThemeCatalog.ALL) {
            val c = defaultCustomizationFor(theme.id).copy(distantHouses = atZero)
            assertTrue("${theme.id}: the card stands a village at 0 %", ThemePreviewScenes.forTheme(theme, c).peaks.all { it.village == null })
            // ...and above 0 they do stand, or "none" would be saying nothing -- on the themes whose
            // mountains are on as they ship (Beach and Big City ship theirs off).
            val on = c.copy(distantHouses = DistantHousesConfig(visible = true, density = 1f))
            if (on.mountainsFront.drawsAny || on.mountainsBack.drawsAny) {
                val peaks = ThemePreviewScenes.forTheme(theme, on).peaks
                assertTrue("${theme.id}: no village on the card at 100 %", peaks.isNotEmpty() && peaks.all { (it.village?.houses ?: 0) >= DistantVillage.FEWEST })
            }
        }
        val body = functionLines(source("engine/PaperRenderer.kt"), "private fun drawDistantVillage(")
        assertTrue("the renderer must still return before drawing at 0 %", "if (!config.drawsAny) return" in body)
        assertTrue(
            "the guard must come before the village is laid out",
            body.indexOf("if (!config.drawsAny) return") < body.indexOfFirst { it.startsWith("distantVillage.layout(") },
        )
    }

    /** The row of a category's amount, on the pages of *World & scene*: the switch and its line are the rule's answers. */
    @Test
    fun `the category's row shows the switch and the line the rule answers`() {
        val row = codeLines(source("ui/SceneCategorySections.kt").substringAfter("internal fun ObjectCategorySection("))
        val line = row.indexOf("subtitle = when {")
        assertEquals(
            listOf(
                "noneOnTheme -> SettingsUiModel.noneOnThisThemeLine(title.lowercase())",
                "shown.noneAtZero -> NONE_AT_ZERO_LINE",
                "shown.noneAtThisAmount -> SettingsUiModel.noneAtThisAmountLine(config.density)",
                "else -> switchSubtitle ?: \"\$title can appear in every theme\"",
                "},",
                "checked = shown.shownOn,",
            ),
            row.drop(line + 1).take(6),
        )
    }

    /** [text]'s lines, trimmed, with the comments taken off. */
    private fun codeLines(text: String): List<String> = text.lines().map { it.substringBefore("//").trim() }

    /** The lines of the class member that starts with [header], to its closing brace at the members' indentation. */
    private fun functionLines(text: String, header: String): List<String> =
        codeLines(text.substringAfter(header, "").substringBefore("\n    }\n"))

    private fun source(path: String): String {
        val suffix = "src/main/kotlin/com/paperscrape/livewallpaper/$path"
        var dir: java.io.File? = java.io.File(".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val f = java.io.File(dir, "$prefix$suffix")
                if (f.isFile) return f.readText()
            }
            dir = dir.parentFile
        }
        error("source not found: $suffix")
    }
}
