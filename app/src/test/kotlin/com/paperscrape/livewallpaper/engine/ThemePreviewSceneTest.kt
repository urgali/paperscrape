package com.paperscrape.livewallpaper.engine

import com.paperscrape.livewallpaper.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What each built-in theme's gallery preview actually contains.
 *
 * The point of the preview is that a user can tell twelve themes apart by looking at them, and
 * the way it goes wrong is silently: a preview that shows an object the theme does not have, or
 * misses the one object the theme is about. Both are checked here against the real
 * [defaultCustomizationFor] rather than against a copy of it, so a change to a theme's defaults
 * either shows up in its preview or fails a test.
 */
class ThemePreviewSceneTest {

    private fun sceneFor(id: String): ThemePreviewScene =
        ThemePreviewScenes.forTheme(ThemeCatalog.byId(id), defaultCustomizationFor(id))

    /**
     * Every sprite the card draws, in every list it draws from.
     *
     * [ThemePreviewScene.water] belongs here and is easy to forget: it holds the boats and the
     * dolphins, so a helper that left it out would make
     * `beach has water with boats and dolphins` pass by looking at the wrong four lists.
     */
    private fun ThemePreviewScene.allSprites(): List<Int> =
        (backdrop + water + items + cars + ground).flatMap { item -> item.parts.map { it.resId } }

    /**
     * Whether the scene shows any of the winter drifts [variant]'s pieces can carry.
     *
     * A building's roof is dealt per instance -- a small house wears a gable's drift
     * or a mansard's, a large one one of four -- so naming a single drawable here would be
     * asserting which deal the preview's declared identity happens to produce, which is a fact
     * about `PreviewIdentity` and not about winter. The family's own set is the question worth
     * asking: *is this house wearing snow at all*.
     */
    private fun ThemePreviewScene.containsAnyDriftOf(variant: SceneSpace.SceneVariant): Boolean {
        val drifts = NeighbourhoodTable.FAMILIES.getValue(variant).slots
            .flatMap { it.options }
            .flatMap { piece -> piece.parts.filter { it.role == PartRole.SNOW }.map { it.res } }
            .toSet()
        return allSprites().any { it in drifts }
    }

    private fun ThemePreviewScene.contains(resId: Int) = allSprites().contains(resId)

    @Test
    fun `every built-in theme produces a scene with objects in it`() {
        for (theme in ThemeCatalog.ALL) {
            val scene = ThemePreviewScenes.forTheme(theme, defaultCustomizationFor(theme.id))
            assertTrue("${theme.id} has no objects", scene.allSprites().size >= 8)
        }
    }

    // -- the characteristic object of each theme ------------------------------------------------

    @Test
    fun `winter shows snow on the roofs, snow-capped trees and a snowman`() {
        val scene = sceneFor("winter")
        assertTrue("a house should wear its drift", scene.containsAnyDriftOf(SceneSpace.SceneVariant.HOUSE_LARGE))
        assertTrue(scene.contains(R.drawable.tree_canopy_oak_snowcap))
        assertTrue(scene.contains(R.drawable.snowman_body))
    }

    @Test
    fun `winter is not christmas - no gifts and no fairy lights`() {
        val scene = sceneFor("winter")
        assertFalse(scene.contains(R.drawable.gift_box))
        assertFalse(scene.contains(R.drawable.star_sparkle))
    }

    @Test
    fun `christmas shows firs with lights and gifts on top of the winter presentation`() {
        val scene = sceneFor("christmas")
        assertTrue(scene.contains(R.drawable.tree_fir))
        assertTrue(scene.contains(R.drawable.star_sparkle))
        assertTrue(scene.contains(R.drawable.gift_box))
        assertTrue("a house should wear its drift", scene.containsAnyDriftOf(SceneSpace.SceneVariant.HOUSE_LARGE))
    }

    @Test
    fun `halloween strips the trees, carves the moon and keeps the horror sky`() {
        val scene = sceneFor("halloween")
        assertTrue(scene.contains(R.drawable.tree_dead_branches))
        assertFalse(scene.contains(R.drawable.tree_canopy_oak))
        assertFalse(scene.contains(R.drawable.tree_canopy_drop))
        assertTrue(scene.contains(R.drawable.moon_jack_o_lantern))
        assertTrue(scene.contains(R.drawable.pumpkin_body))
        // HORROR_SKY_TOP_NIGHT / HORROR_SKY_LOW_NIGHT, not the theme's own sky: the horror sky
        // makes this a night card.
        assertEquals(PaperRenderer.HORROR_SKY_TOP_NIGHT, scene.skyTop)
        assertEquals(PaperRenderer.HORROR_SKY_LOW_NIGHT, scene.skyBottom)
    }

    /**
     * **The card draws the sun as the wallpaper does: the two drawings untinted.** The wallpaper
     * gives *Sun Color* to the ambient glow only and blits `sun_glow` and `sun_body` as they are drawn
     * (`PaperRenderer.drawCelestialBody`); a card that tinted both would show a near-black sun for a
     * blue pick where the wallpaper shows an orange sun with a blue halo. Asserted on every day card,
     * with a cold colour.
     */
    @Test
    fun `the card's sun is never tinted, whatever Sun Color says`() {
        for (theme in ThemeCatalog.ALL) {
            val base = defaultCustomizationFor(theme.id)
            // Halloween's card shows the carved moon whatever the hour, so its sun is never drawn.
            if (base.halloweenEnabled) continue
            val c = base.copy(sun = SunConfig(visible = true, color = 0xFF2060FF.toInt()))
            val sun = ThemePreviewScenes.forTheme(theme, c, forceNight = false).backdrop.flatMap { it.parts }
                .filter { it.resId == R.drawable.sun_body || it.resId == R.drawable.sun_glow }
            assertEquals("${theme.id}: both drawings on the card", 2, sun.size)
            assertTrue("${theme.id}: ${sun.map { it.tint }}", sun.all { it.tint == null })
        }
    }

    /**
     * The card's Halloween moon is the wallpaper's: the moon in the theme's own moon colour, not one orange for every
     * theme, and the light inside its carved face over it, untinted, where the wallpaper blits it.
     */
    @Test
    fun `the carved moon takes the theme's moon colour, with its face lit from inside`() {
        val parts = sceneFor("halloween").backdrop.flatMap { it.parts }
        val moon = parts.first { it.resId == R.drawable.moon_jack_o_lantern }
        assertEquals(defaultCustomizationFor("halloween").moon.color, moon.tint)
        val light = parts.first { it.resId == R.drawable.moon_jack_o_lantern_light }
        assertEquals(null, light.tint)
        assertEquals(PaperRenderer.HALLOWEEN_LIGHT_ORIGIN_X / SpriteBlitter.SPRITE_PIXELS_PER_UNIT, light.ox, 0.001f)
        assertEquals(PaperRenderer.HALLOWEEN_LIGHT_ORIGIN_Y / SpriteBlitter.SPRITE_PIXELS_PER_UNIT, light.oy, 0.001f)
        assertTrue("the light over the moon", parts.indexOf(light) > parts.indexOf(moon))
    }

    @Test
    fun `autumn turns the leaves and carries its pumpkins`() {
        val scene = sceneFor("autumn")
        assertTrue(scene.contains(R.drawable.tree_canopy_oak))
        assertTrue(scene.contains(R.drawable.pumpkin_body))
        // The canopies (an oak and a drop) wear the renderer's own fall palette, not the trees' configured colour.
        val crowns = setOf(R.drawable.tree_canopy_oak, R.drawable.tree_canopy_drop)
        val canopyTints = scene.items.flatMap { it.parts }.filter { it.resId in crowns }.map { it.tint }
        assertTrue(canopyTints.contains(0xFFD2691E.toInt()))
    }

    @Test
    fun `beach has water with boats and dolphins, palms, and no mountains`() {
        val scene = sceneFor("beach")
        assertTrue(scene.hasLake)
        assertTrue(scene.contains(R.drawable.sailboat_sail))
        assertTrue(scene.contains(R.drawable.dolphin_body))
        assertTrue(scene.contains(R.drawable.palmtree_fronds))
        assertTrue(scene.peaks.isEmpty())
    }

    @Test
    fun `desert has palms and mountains but no water`() {
        // Mountains and not dunes: the wallpaper has no desert branch and draws the Desert's two
        // mountain layers exactly as every other theme's, so the card does too.
        val scene = sceneFor("desert")
        assertFalse(scene.hasLake)
        assertTrue(scene.contains(R.drawable.palmtree_fronds))
        assertTrue(scene.peaks.isNotEmpty())
    }

    @Test
    fun `tundra has penguins and a lake with nothing sailing on it`() {
        val scene = sceneFor("tundra")
        assertTrue(scene.contains(R.drawable.penguin_body))
        assertTrue(scene.contains(R.drawable.snowman_body))
        assertTrue(scene.hasLake)
        assertFalse(scene.contains(R.drawable.sailboat_sail))
        assertFalse(scene.contains(R.drawable.dolphin_body))
    }

    @Test
    fun `easter has bunnies and eggs and no flowers`() {
        val scene = sceneFor("easter")
        assertTrue(scene.contains(R.drawable.bunny_body))
        assertTrue(scene.contains(R.drawable.easteregg_shell))
        assertFalse(scene.contains(R.drawable.ground_flowers_bloom))
        assertFalse(scene.contains(R.drawable.ground_flowers_dry))
    }

    @Test
    fun `spring is the theme with flowers`() {
        val scene = sceneFor("spring")
        // In bloom, not gone over: spring is the one theme that starts with flowers on, and it
        // starts with neither seasonal palette.
        assertTrue(scene.contains(R.drawable.ground_flowers_bloom))
        assertFalse(scene.contains(R.drawable.ground_flowers_dry))
        assertTrue(scene.hasLake)
        assertFalse(scene.contains(R.drawable.bunny_body))
    }

    @Test
    fun `new year is a night scene with fireworks`() {
        val scene = sceneFor("new_year")
        assertTrue("the card's three paper flowers", scene.backdrop.containsAll(ThemePreviewScenes.CARD_FIREWORKS))
        assertTrue(scene.contains(R.drawable.moon_full))
        assertEquals(ThemeCatalog.byId("new_year").skyNight.first(), scene.skyTop)
        assertFalse("New Year is not Christmas", scene.contains(R.drawable.gift_box))
    }

    /**
     * **The card's fireworks are three of the wallpaper's paper flowers, of different colours** (decision 103 draws them on
     * a night card with the switch on): each its three layers of petals -- the wallpaper's twelve, ten and eight, each petal
     * the wallpaper's own outline ([FireworkEffect.petalCorners]) -- in the burst's colour, its second colour and cream,
     * and the middle disc in the second; the three outer colours apart, every colour one of the six papers. And every
     * detail at least 2 px on the gallery card: the narrowest petal, the inner layer's, across its widest, and the disc.
     */
    @Test
    fun `the card's fireworks are three paper flowers of different colours, every detail 2 px on the gallery card`() {
        val flowers = ThemePreviewScenes.CARD_FIREWORKS
        assertEquals(3, flowers.size)
        val paper = FireworkEffect.PAPER.toSet()
        val outers = mutableListOf<Int>()
        for (flower in flowers) {
            val petals = flower.parts.filter { it.outline != null }
            val discs = flower.parts.filter { it.discRadius > 0f }
            assertEquals("petals", FireworkEffect.LAYER_PETALS.sum(), petals.size)
            assertEquals("the middle disc", 1, discs.size)
            assertTrue("flat cards only", flower.parts.all { it.isFlat && it.resId == 0 })
            val outer = petals.first().tint!!
            val middle = petals[FireworkEffect.LAYER_PETALS[0]].tint!!
            val inner = petals.last().tint!!
            assertTrue("outer %08X is a paper colour".format(outer), outer in paper)
            assertTrue("middle %08X is a paper colour".format(middle), middle in paper)
            assertTrue("two colours in a flower", outer != middle)
            assertEquals("the inner layer is cream", FireworkEffect.CREAM_COLOUR, inner)
            assertEquals("the disc wears the second colour", middle, discs.single().tint)
            outers += outer
            // The inner layer's petal, across its widest (corners 1 and 3 of the outline), and the disc's diameter.
            val o = petals.last().outline!!
            val widthPx = kotlin.math.hypot(o[2] - o[6], o[3] - o[7]) * flower.scale * ThemePreviewScenes.GALLERY_PX_PER_UNIT
            val discPx = 2f * discs.single().discRadius * flower.scale * ThemePreviewScenes.GALLERY_PX_PER_UNIT
            assertTrue("an inner petal is %.2f px across on the gallery card".format(widthPx), widthPx >= ThemePreviewScenes.CARD_DECORATION_MIN_PX)
            assertTrue("the middle disc is %.2f px across on the gallery card".format(discPx), discPx >= ThemePreviewScenes.CARD_DECORATION_MIN_PX)
        }
        assertEquals("three flowers of three outer colours: ${outers.map { "%08X".format(it) }}", 3, outers.toSet().size)
    }

    /** No flower on a night card with the switch off, nor on a day card with it on: the wallpaper's own rule. */
    @Test
    fun `the card's fireworks follow the switch and the night`() {
        val newYear = ThemeCatalog.byId("new_year")
        val off = ThemePreviewScenes.forTheme(newYear, defaultCustomizationFor("new_year").copy(fireworksEnabled = false))
        assertTrue(off.backdrop.none { it in ThemePreviewScenes.CARD_FIREWORKS })
        val byDay = ThemePreviewScenes.forTheme(newYear, defaultCustomizationFor("new_year"), forceNight = false)
        assertTrue(byDay.backdrop.none { it in ThemePreviewScenes.CARD_FIREWORKS })
        val autumn = ThemeCatalog.byId("autumn")
        val autumnOn = ThemePreviewScenes.forTheme(autumn, defaultCustomizationFor("autumn").copy(fireworksEnabled = true), forceNight = true)
        assertTrue(autumnOn.backdrop.containsAll(ThemePreviewScenes.CARD_FIREWORKS))
    }

    /**
     * A city is not "towers and shops, not houses": `SceneObjectCatalog` gives Big City two large
     * houses and a small one per tile -- the census reads them straight out of the layout -- and the
     * card draws them as the wallpaper does.
     *
     * What is true about a city is the *skyline*: four towers where every other theme gets two, and
     * no mountains behind them.
     */
    @Test
    fun `a city is a skyline, over the houses the scene gives it too`() {
        val scene = sceneFor("city")
        // A tower is any of its three bodies, each counted by its first tier.
        val tiers = setOf(R.drawable.tower_tier1_fx, R.drawable.tower_tier1_short_fx, R.drawable.tower_tier1_tall_fx)
        val towers = scene.items.count { item -> item.parts.any { it.resId in tiers } }
        assertTrue("expected a skyline, got $towers towers", towers >= 4)
        assertTrue(scene.peaks.isEmpty())
        assertTrue("the city's own houses", scene.contains(R.drawable.house_large_ground_fx))
    }

    /**
     * **No tower on the card where the wallpaper draws none** (decision 45): with *Towers* at 0 % no
     * tower of any theme is kept, so the card draws none either, not two (four on a city). Every
     * built-in theme, the city's skyline included, at 0 % and with *Show Buildings* off; and at the
     * factory amount the towers the wallpaper keeps are on it.
     */
    @Test
    fun `at Towers 0 percent, or with Show Buildings off, the card draws no tower`() {
        val towerParts = NeighbourhoodTable.FAMILIES.getValue(SceneSpace.SceneVariant.TOWER).slots
            .flatMap { it.options + it.heights }
            .flatMap { piece -> piece.parts.map { it.res } }
            .filter { it != 0 }
            .toSet()
        for (theme in ThemeCatalog.ALL) {
            val c = defaultCustomizationFor(theme.id)
            val none = ThemePreviewScenes.forTheme(theme, c.copy(buildings = c.buildings.copy(density = 0f)))
            assertFalse("${theme.id} at Towers 0 %", none.allSprites().any { it in towerParts })
            val off = ThemePreviewScenes.forTheme(theme, c.copy(buildings = c.buildings.copy(visible = false)))
            assertFalse("${theme.id} with Show Buildings off", off.allSprites().any { it in towerParts })
        }
        assertTrue("the city at the factory amount", sceneFor("city").allSprites().any { it in towerParts })
    }

    @Test
    fun `sunset shows the wallpaper's own sky an hour before sunset`() {
        // The wallpaper's own rule at the card's moment, not `theme.skyDusk`, an array the wallpaper
        // does not read: pinned to it the card would show a sky the wallpaper never draws, and stay
        // green through any change to the wallpaper's sky.
        val theme = ThemeCatalog.byId("sunset")
        val customization = defaultCustomizationFor("sunset")
        val scene = sceneFor("sunset")
        val phase = SunPositionCalculator.compute(ThemePreviewScenes.CARD_DUSK_HOUR)
        assertTrue("the sun is still up on the card", phase.isSunVisible)
        assertEquals(SkyGradient.top(customization.sky, phase.dayBlend), scene.skyTop)
        assertEquals(SkyGradient.bottom(customization.sky, phase.dayBlend, phase.progress), scene.skyBottom)
        assertTrue(scene.contains(R.drawable.sun_body))
        // And `skyDusk`'s coral is a colour the wallpaper's sky never reaches, at any minute of
        // the day: a card showing it would not be a choice of hour but a sky that is not there.
        for (minute in 0 until 24 * 60) {
            val p = SunPositionCalculator.compute(minute / 60f)
            assertTrue("minute $minute", SkyGradient.top(customization.sky, p.dayBlend) != theme.skyDusk.first())
        }
    }

    // -- nothing a theme does not have ----------------------------------------------------------

    @Test
    fun `no preview draws a lake the theme has turned off`() {
        for (theme in ThemeCatalog.ALL) {
            val customization = defaultCustomizationFor(theme.id)
            val scene = ThemePreviewScenes.forTheme(theme, customization)
            assertEquals("${theme.id} lake", customization.lake.visible, scene.hasLake)
            if (!customization.lake.visible) {
                assertFalse("${theme.id} draws boats without a lake", scene.contains(R.drawable.sailboat_sail))
            }
        }
    }

    @Test
    fun `the card draws the clump the scene would draw, under every palette`() {
        // The gallery is where the two clumps are seen side by side, one card per theme, and the
        // card is what a user decides from. A preview that kept the blooming clump while the scene
        // drew the dry one would be advertising a wallpaper that does not exist -- so this asserts
        // against `SceneObjectRenderer`'s own chooser rather than against a copy of its rule, and
        // it fails the moment the two files start deciding separately.
        val palettes = listOf(
            "none" to { c: SceneCustomization -> c.copy(fallColorsEnabled = false, winterColorsEnabled = false) },
            "autumn" to { c: SceneCustomization -> c.copy(fallColorsEnabled = true, winterColorsEnabled = false) },
            "winter" to { c: SceneCustomization -> c.copy(fallColorsEnabled = false, winterColorsEnabled = true) },
        )
        for (theme in ThemeCatalog.ALL) {
            for ((name, palette) in palettes) {
                val c = palette(defaultCustomizationFor(theme.id).copy(flowersEnabled = true))
                val scene = ThemePreviewScenes.forTheme(theme, c)
                val drawn = SceneObjectRenderer.groundFlowerSprite(c)
                val other =
                    if (drawn == R.drawable.ground_flowers_bloom) R.drawable.ground_flowers_dry
                    else R.drawable.ground_flowers_bloom
                assertTrue("${theme.id}/$name: the card is missing the clump", scene.contains(drawn))
                assertFalse("${theme.id}/$name: the card drew the other clump", scene.contains(other))
            }
        }
    }

    @Test
    fun `no preview draws a decoration the theme has turned off`() {
        val decorations = mapOf(
            R.drawable.snowman_body to { c: SceneCustomization -> c.snowmen.visible },
            R.drawable.gift_box to { c: SceneCustomization -> c.gifts.visible },
            R.drawable.penguin_body to { c: SceneCustomization -> c.penguins.visible },
            R.drawable.bunny_body to { c: SceneCustomization -> c.bunnies.visible },
            R.drawable.easteregg_shell to { c: SceneCustomization -> c.easterEggs.visible },
            R.drawable.pumpkin_body to { c: SceneCustomization -> c.pumpkins.visible },
            R.drawable.ground_flowers_bloom to { c: SceneCustomization -> c.flowersEnabled },
            R.drawable.ground_flowers_dry to { c: SceneCustomization -> c.flowersEnabled },
        )
        for (theme in ThemeCatalog.ALL) {
            val customization = defaultCustomizationFor(theme.id)
            val scene = ThemePreviewScenes.forTheme(theme, customization)
            for ((resId, isOn) in decorations) {
                if (!isOn(customization)) {
                    assertFalse("${theme.id} draws a decoration it has off", scene.contains(resId))
                }
            }
        }
    }

    @Test
    fun `every preview fits inside its own coordinate space`() {
        for (theme in ThemeCatalog.ALL) {
            val scene = ThemePreviewScenes.forTheme(theme, defaultCustomizationFor(theme.id))
            for (item in scene.backdrop + scene.water + scene.items + scene.cars + scene.ground) {
                assertTrue("${theme.id} object off the left edge", item.x >= -10f)
                assertTrue("${theme.id} object off the right edge", item.x <= ThemePreviewScene.WIDTH_UNITS + 10f)
                assertTrue("${theme.id} object below the card", item.y <= ThemePreviewScene.HEIGHT_UNITS)
                assertTrue("${theme.id} object above the card", item.y >= -0.5f)
            }
        }
    }

    @Test
    fun `a customised theme's preview follows the customization, not the built-in default`() {
        val theme = ThemeCatalog.byId("sunset")
        val withPumpkins = defaultCustomizationFor("sunset").let { base ->
            base.copy(pumpkins = base.pumpkins.copy(visible = true))
        }
        val scene = ThemePreviewScenes.forTheme(theme, withPumpkins)
        assertTrue(scene.contains(R.drawable.pumpkin_body))
        assertFalse(sceneFor("sunset").contains(R.drawable.pumpkin_body))
    }

    /**
     * **The card's falling leaves darken at night as the wallpaper's do** (decision 115; the cards take the wallpaper's
     * colours at their hour): by day each leaf dot wears one of the four autumn tones, at night the same tone darkened by
     * [SceneObjectRenderer.fallCrownColour] -- never a day tone in a night card.
     */
    @Test
    fun `the card's falling leaves darken at night as the wallpaper's`() {
        val theme = ThemeCatalog.byId("autumn")
        val c = defaultCustomizationFor("autumn")
        val tones = SceneObjectRenderer.FALL_LEAF_TREE_PALETTE.toSet()
        fun leafColours(night: Boolean) = ThemePreviewScenes.forTheme(theme, c, forceNight = night).dots
            .filter { it.front && it.radius == 1.4f }.map { it.colour }
        val day = leafColours(false)
        val night = leafColours(true)
        assertTrue("the card has falling leaves", day.isNotEmpty() && night.size == day.size)
        assertTrue("by day the leaves wear the autumn tones", day.all { it in tones })
        assertTrue("at night none wears a day tone", night.none { it in tones })
        val darkened = tones.map { SceneObjectRenderer.fallCrownColour(it, 0f) }.toSet()
        assertTrue("at night each is a tone darkened as the crowns are", night.all { it in darkened })
    }
}
