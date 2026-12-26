package com.paperscrape.livewallpaper.engine

import com.paperscrape.livewallpaper.R
import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The card does not lie: what it shows, where it shows it, and whether it can be seen.
 *
 * ### Why this test exists
 *
 * The other tests that look at a card ask what it contains: `ThemePreviewSceneTest` asks *which
 * sprites are in the list*, `PreviewRendererAgreementTest` asks *whether a building's parts are the
 * deal the wallpaper would deal*. Neither asks where an object stands, nor whether anything is
 * standing in front of it, so a dolphin drawn on the sand or a bar mostly behind a house would leave
 * both green.
 *
 * The questions below are run against the same two sources the wallpaper itself runs on:
 * `SceneObjectCatalog` plus the customization's own density filters for what the scene draws, and
 * the **alpha channel of the shipped PNGs** for where the ink of a preview object actually falls.
 * Nothing here restates a number from the other side.
 *
 * - **R1, families.** Every family the scene draws at least once per tile appears on the card, and
 *   the card shows no family the scene does not draw. [EXEMPT_FROM_THE_CARD] lists what is left
 *   out on purpose, each with its reason; [HOUR_DEPENDENT] lists what a card may leave out because
 *   a card is a single hour and the scene is all of them -- but not show with its switch off (R9
 *   holds the moon to its hour).
 * - **R2, place.** Every boat and every dolphin has its ink inside the water band.
 * - **R3, sight.** Nothing is more than half covered by something drawn after it.
 * - **R4, colour and landscape.** The card is one real moment of the wallpaper's day, and every
 *   colour it paints the landscape with is the wallpaper's own rule at that moment: the sky from
 *   [SkyGradient], the hills, the mountains and the water blended on the moment's `dayBlend`, the
 *   road from `SceneObjectRenderer.roadColor` -- and there only when `SceneObjectRenderer.drawsRoad`
 *   says the scene has one. Without it a card's sky, road or ground could drift from the
 *   wallpaper's while R1 to R3 still passed, and a sky edit could fail to reach the card.
 * - **R5, the floor.** A card car's body ends on the floor the card gives it,
 *   `PREVIEW_CAR_FLOOR_DROP` below its ground line, measured off the body's PNG, so a body redrawn
 *   without the constant following it fails here instead of floating.
 * - **R6, the species.** A card shows a fir only where the wallpaper can stand one
 *   (`SceneObjectRenderer.drawsFirs`). R1 counts a fir as a tree, so it alone would pass a card that
 *   draws a fir where its wallpaper draws snowy oaks.
 * - **R7, the objects' colours.** The trees, the cars and the decorations wear the colours
 *   `colorFor` gives at the card's moment, the palms the shade `nightShadeFor` gives, the clouds
 *   `drawClouds`' pair on the same blend, and the windows the glass `drawNeighbourhoodBuilding`
 *   lights, a business's by its opening hours. R4 stops at the building walls; without R7 a night
 *   card could paint everything in front of them in its noon colours.
 * - **R8, the fixed art on a tinted body.** A pumpkin is carved where `halloweenEnabled` carves the
 *   wallpaper's, and a penguin's belly is the wallpaper's white.
 * - **R9, the moon.** The card shows the moon where its hour has it, and only with *Moon* on.
 * - **R10, the road on any stretch.** On every stretch the card has the road and the cars of its theme.
 *
 * The runs cover the twelve built-ins, customizations no built-in ships (including every
 * landscape colour edited), and **a theme saved under a `custom:` id**, where a rule keyed on the
 * theme's name -- palms by theme name -- would draw oaks while the wallpaper draws palms.
 *
 * ### The measurement
 *
 * An object's box is the union of its parts' **ink** -- the alpha bounding box of each PNG, in
 * sprite pixels over [SpriteBlitter.SPRITE_PIXELS_PER_UNIT], put through the part's own offset and
 * the item's own scale. Not the canvas: a sprite's canvas carries transparent margin that is part
 * of the drawing's placement and no part of what a viewer sees, and measuring canvases would call
 * a dolphin covered that is not and miss one that is.
 *
 * Draw order is [drawOrder], which is `ThemePreview.drawScene`'s order, a copy kept by hand (nothing
 * reads the painter's loops): backdrop above the horizon, the water, backdrop
 * below the horizon, the street, the road's traffic, then the things standing on the ground.
 */
class ThemePreviewTruthTest {

    // ------------------------------------------------------------------ the two exemption lists

    /**
     * Families the scene draws and the card is not expected to, each for a reason that is about
     * the artwork or the animation rather than about the layout.
     *
     * - `PARASOL`: the renderer draws it procedurally. There is no parasol sprite in the library,
     *   and standing in a differently-shaped one would be the card showing something the scene
     *   does not contain -- the one thing `ThemePreviewScenes` must not do.
     *
     * **`SANTA` is not exempt**, though it is a periodic flyby rather than a population: the
     * fireworks are periodic in the same way and the card draws those, and the sleigh is on the card
     * (decision 73). So the list holds only the exemption that rests on the
     * artwork not existing, and any theme whose `santaEnabled` is on owes the card its sleigh.
     */
    private val EXEMPT_FROM_THE_CARD = setOf("PARASOL")

    /**
     * Families whose presence depends on the hour rather than on the theme, so their absence cannot be
     * held against a card: a card is one moment. Their presence can: a card shows none of them with its
     * switch off, which is the scene drawing none at any hour.
     */
    private val HOUR_DEPENDENT = setOf("SUN", "MOON", "CLOUDS")

    // ------------------------------------------------------------------------------- what draws

    /**
     * Sprite name prefix to family, longest prefix first.
     *
     * Every drawable a card can emit must match one of these -- `every sprite the card can draw
     * has a family` asserts it. Without that, a prefix that misses its sprites (`fire_` against
     * `firetruck_body`) drops an object into an "unknown" bucket that both the presence check and
     * the coverage check skip. A silently unchecked object is worse than an unchecked one.
     */
    private val FAMILY_BY_PREFIX: List<Pair<String, String>> = listOf(
        "house_large_" to "HOUSE_LARGE",
        "house_small_" to "HOUSE_SMALL",
        "ground_flowers" to "FLOWERS",
        "santa_sleigh" to "SANTA",
        // Santa's waving arm and his head, and the sleigh's reindeer: pieces of the same group.
        "santa_arm" to "SANTA",
        "santa_head" to "SANTA",
        "santa_reindeer_" to "SANTA",
        "star_sparkle" to "LIGHTS",
        // The wreath on a front door: the one sprite of a building's Christmas decorations, its bulbs and star being flat
        // parts.
        "deco_wreath" to "DECORATIONS",
        // The Halloween decorations of a house or a shop, a family of their own; the Headless Horseman's pieces, one group
        // as the sleigh's; and the scarecrow with the light of its head.
        "deco_cobweb" to "HALLOWEEN_DECORATIONS",
        "deco_jack_o_lantern" to "HALLOWEEN_DECORATIONS",
        "horseman_" to "HORSEMAN",
        "scarecrow" to "SCARECROW",
        "restaurant_" to "RESTAURANT",
        // The shop, the two stations and the hospital, before `police_` -- the police car's livery -- which would
        // otherwise claim the police station's layers for the traffic.
        "police_station_" to "POLICE_STATION",
        "fire_station_" to "FIRE_STATION",
        "hospital_" to "HOSPITAL",
        "shop_" to "SHOP",
        "firetruck_" to "CAR",
        "palmtree_" to "PALM_TREE",
        "easteregg_" to "EASTER_EGG",
        "sailboat_" to "SAILBOAT",
        "snowman_" to "SNOWMAN",
        "penguin_" to "PENGUIN",
        "pumpkin_" to "PUMPKIN",
        "dolphin_" to "DOLPHIN",
        "school_" to "SCHOOL",
        "person_" to "PEOPLE",
        "police_" to "CAR",
        "bunny_" to "BUNNY",
        "tower_" to "TOWER",
        "cloud_" to "CLOUDS",
        "taxi_" to "CAR",
        "tree_" to "TREE",
        "gift_" to "GIFT",
        "bird_" to "BIRD",
        "moon_" to "MOON",
        "car_" to "CAR",
        "bar_" to "BAR",
        "sun_" to "SUN",
    )

    private fun familyOf(spriteName: String): String? =
        FAMILY_BY_PREFIX.firstOrNull { spriteName.startsWith(it.first) }?.second

    /**
     * An item's families: its sprites' -- or `FIREWORKS` for one of the card's paper flowers, which are flat cards with no
     * sprite ([ThemePreviewScenes.CARD_FIREWORKS]).
     */
    private fun familiesOf(item: PreviewItem): Set<String> =
        if (item in ThemePreviewScenes.CARD_FIREWORKS) setOf("FIREWORKS") else item.parts.mapNotNull { familyOf(nameOf(it.resId)) }.toSet()

    /** How many of a pool of [pool] candidates survive [density], the renderer's own arithmetic. */
    private fun poolCount(density: Float, pool: Int, salt: Int): Int {
        val offset = CandidateThreshold.offsetFor(salt)
        val fallback = CandidateThreshold.fallbackIndexFor(density, pool, offset)
        return (0 until pool).count { CandidateThreshold.isPresent(it, density, offset, fallback) }
    }

    /**
     * What the wallpaper draws for this theme and customization, per tile, by family.
     *
     * Read through the functions the engine reads -- the catalogue, `keepCandidate`,
     * `palmSpeciesApplied`, `variantFor`, `CarSelection`, `PedestrianPopulation`,
     * `CandidateThreshold` -- so this cannot drift from the scene the way a copied table would.
     */
    private fun sceneFamilies(theme: SceneTheme, c: SceneCustomization, night: Boolean): Map<String, Int> {
        val layout = SceneObjectCatalog.layoutFor(theme.id, theme.accentColor)
        val out = sortedMapOf<String, Int>()
        fun add(family: String, n: Int) {
            if (n > 0) out[family] = (out[family] ?: 0) + n
        }
        // A place among the houses draws, in each copy of the tile, the building the street deals it: in
        // copy 0 -- the stretch the card draws, where a fresh engine starts -- the building at the place's
        // rank across the tile. A built-in street has five places and the card three, the middle one by
        // depth of each row of the size table, the nearer of two (`StorefrontStreet.cardPlaceOf`); the
        // other two are left out on purpose (decision 65).
        val places = StorefrontStreet.places(layout)
        val drawnByTheCard = listOf(SceneSpace.SceneVariant.RESTAURANT, SceneSpace.SceneVariant.SCHOOL, SceneSpace.SceneVariant.BAR)
            .mapNotNull { StorefrontStreet.cardPlaceOf(places, it) }.toSet()
        for (raw in layout.staticObjects) {
            if (!c.keepCandidate(raw)) continue
            val spec = c.palmSpeciesApplied(raw, layout.hasPalmSlots())
            if (StorefrontStreet.isPlace(spec) && places.indexOfFirst { it === raw } !in drawnByTheCard) continue
            val family = when {
                StorefrontStreet.isPlace(spec) ->
                    StorefrontStreet.storefrontAt(theme.id.hashCode(), places.indexOfFirst { it === raw }).name
                spec.type == SceneObjectType.HOUSE || spec.type == SceneObjectType.SKYSCRAPER -> SceneObjectRenderer.variantFor(spec).name
                else -> spec.type.name
            }
            add(family, 1)
        }
        if (c.cars.visible) {
            add("CAR", CarSelection.countFor(if (night) c.carsNightDensity else c.cars.density, layout.cars.size))
        }
        if (c.people.visible) {
            add("PEOPLE", PedestrianPopulation.build(
                theme.id.hashCode(),
                if (night) c.peopleNightDensity else c.people.density,
                SceneSpace.PAVEMENT_NEAR_Y_FRACTION,
                SceneSpace.PAVEMENT_FAR_Y_FRACTION,
            ).size)
        }
        if (c.lake.visible && c.lake.sailboatsVisible) {
            add("SAILBOAT", poolCount(c.lake.sailboatsDensity, PaperRenderer.LAKE_DECORATION_POOL_SIZE, EffectId.SAILBOATS))
        }
        if (c.lake.visible && c.lake.dolphinsVisible) {
            add("DOLPHIN", poolCount(c.lake.dolphinsDensity, PaperRenderer.LAKE_DECORATION_POOL_SIZE, EffectId.DOLPHINS))
        }
        // The flock is a day population: `nightBirds` is off in every built-in, and a card drawn
        // at night owes none unless the customization has turned them on.
        if (c.birds.visible && (!night || c.birds.nightBirds)) {
            add("BIRD", poolCount(c.birds.density, PaperRenderer.BIRD_POOL_SIZE, EffectId.BIRDS))
        }
        if (c.flowersEnabled) add("FLOWERS", SceneObjectRenderer.FLOWER_CLUMP_COUNT)
        // The scene's tree lights are all inside a tree: the fir's own (`drawFir`, *Christmas firs*), the leafy
        // tree's and the palm's (`drawChristmasLights`, *Lights on the trees*). No trees, no lights -- which is why this
        // reads both switches and the trees'.
        if ((c.christmasTreeLightsEnabled || c.christmasFirsEnabled) && c.trees.visible) add("LIGHTS", 1)
        // Every building has a front door, and with the Christmas decorations on each carries its wreath
        // (decision 67): the scene's buildings, the towers, the houses and the seven among
        // them, as counted above.
        if (c.christmasBuildingLightsEnabled) {
            val buildings = out.filterKeys { k -> k == "TOWER" || k.startsWith("HOUSE_") || Storefront.ALL.any { it.name == k } }.values.sum()
            add("DECORATIONS", buildings)
        }
        // The Halloween decorations hang on the houses and the three shops, one set a building (decision 83).
        if (c.halloweenDecorationsEnabled) {
            val decorated = setOf(Storefront.RESTAURANT.name, Storefront.BAR.name, Storefront.SHOP.name)
            add("HALLOWEEN_DECORATIONS", out.filterKeys { k -> k.startsWith("HOUSE_") || k in decorated }.values.sum())
        }
        if (c.fireworksEnabled) add("FIREWORKS", 1)
        if (c.santaEnabled) add("SANTA", 1)
        if (c.headlessHorsemanEnabled) add("HORSEMAN", 1)
        if (c.sun.visible) add("SUN", 1)
        if (c.moon.visible) add("MOON", 1)
        if (c.clouds.visible) add("CLOUDS", 1)
        return out
    }

    /** What the card draws, by family: one object counts once for each family among its parts. */
    private fun cardFamilies(scene: ThemePreviewScene): Map<String, Int> {
        val out = sortedMapOf<String, Int>()
        for (item in drawOrder(scene)) {
            for (family in familiesOf(item)) {
                out[family] = (out[family] ?: 0) + 1
            }
        }
        return out
    }

    // ------------------------------------------------------------------------- where the ink is

    /** `ThemePreview.drawScene`'s order, which is the order that decides what covers what. */
    private fun drawOrder(scene: ThemePreviewScene): List<PreviewItem> = buildList {
        val horizon = ThemePreviewScene.HORIZON_UNITS
        addAll(scene.backdrop.filter { it.y < horizon })
        addAll(scene.water)
        addAll(scene.backdrop.filter { it.y >= horizon })
        addAll(scene.items)
        addAll(scene.cars)
        addAll(scene.ground)
    }

    private data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val area: Float get() = (right - left) * (bottom - top)
    }

    /** The union of an item's parts' ink, in card units. Null when no part has any ink. */
    private fun inkBox(item: PreviewItem): Box? {
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for (part in item.parts) {
            val ink = inkOf(part.resId) ?: continue
            // A part drawn [PreviewSprite.scale] times its size from its origin: a wreath.
            left = minOf(left, item.x + item.scale * (part.ox + part.scale * ink.left))
            top = minOf(top, item.y + item.scale * (part.oy + part.scale * ink.top))
            right = maxOf(right, item.x + item.scale * (part.ox + part.scale * ink.right))
            bottom = maxOf(bottom, item.y + item.scale * (part.oy + part.scale * ink.bottom))
        }
        return if (left > right) null else Box(left, top, right, bottom)
    }

    private fun overlapFraction(covered: Box, over: Box): Float {
        val left = maxOf(covered.left, over.left)
        val top = maxOf(covered.top, over.top)
        val right = minOf(covered.right, over.right)
        val bottom = minOf(covered.bottom, over.bottom)
        if (right <= left || bottom <= top) return 0f
        if (covered.area <= 0f) return 0f
        return ((right - left) * (bottom - top)) / covered.area
    }

    // --------------------------------------------------------------------------------- the runs

    /** The twelve built-ins, each with the customization it actually ships with. */
    private fun builtIns(): List<Pair<SceneTheme, SceneCustomization>> =
        ThemeCatalog.ALL.map { it to defaultCustomizationFor(it.id) }

    /**
     * Customizations no built-in ships, chosen to move every number the card branches on: the two
     * building densities that switch the skyline, the tree densities that switch the tree line,
     * a lake at the bottom of its range and one at the top, the palms switch (both halves), a theme with its
     * water turned off under it, and one with every decoration a user can turn on turned on.
     */
    private fun custom(): List<Pair<String, Pair<SceneTheme, SceneCustomization>>> {
        val sunset = ThemeCatalog.byId("sunset")
        val beach = ThemeCatalog.byId("beach")
        val tundra = ThemeCatalog.byId("tundra")
        val spring = ThemeCatalog.byId("spring")
        val base = defaultCustomizationFor("sunset")
        return listOf(
            "sunset, a city's density of buildings" to
                (sunset to base.copy(buildings = base.buildings.copy(density = 1f))),
            "sunset, woodland thinned to a scattering" to
                (sunset to base.copy(trees = base.trees.copy(density = 0.2f))),
            "sunset, woodland at its thickest" to
                (sunset to base.copy(trees = base.trees.copy(density = 1f))),
            "sunset, a pond at the bottom of its range with boats and dolphins on it" to
                (sunset to base.copy(lake = base.lake.copy(
                    visible = true, height = 0.1f, sailboatsVisible = true, dolphinsVisible = true,
                ))),
            "sunset, open water at full height" to
                (sunset to base.copy(lake = base.lake.copy(
                    visible = true, height = 1f, sailboatsVisible = true, dolphinsVisible = true,
                ))),
            "beach with its palms switched off" to
                (beach to defaultCustomizationFor("beach").copy(palmsEnabled = false)),
            // The palms switch on themes that plant none.
            "christmas with palms in place of its trees" to
                (ThemeCatalog.byId("christmas") to defaultCustomizationFor("christmas").copy(palmsInsteadOfTrees = true)),
            "autumn with palms in place of its trees" to
                (ThemeCatalog.byId("autumn") to defaultCustomizationFor("autumn").copy(palmsInsteadOfTrees = true)),
            "winter with palms in place of its trees" to
                (ThemeCatalog.byId("winter") to defaultCustomizationFor("winter").copy(palmsInsteadOfTrees = true)),
            // The firs stay firs among the palms, wherever the Christmas layer stands them (decision 66).
            "autumn with the Christmas lights and palms in place of its trees" to
                (ThemeCatalog.byId("autumn") to defaultCustomizationFor("autumn").copy(palmsInsteadOfTrees = true, christmasBuildingLightsEnabled = true, christmasTreeLightsEnabled = true, christmasFirsEnabled = true)),
            "christmas with palms, its woodland thinned to a scattering" to
                (ThemeCatalog.byId("christmas") to defaultCustomizationFor("christmas").let {
                    it.copy(palmsInsteadOfTrees = true, trees = it.trees.copy(density = 0.2f))
                }),
            // The wallpaper lights a palm too, and so must the card's.
            "beach with the Christmas lights on" to
                (beach to defaultCustomizationFor("beach").copy(christmasBuildingLightsEnabled = true, christmasTreeLightsEnabled = true, christmasFirsEnabled = true)),
            "beach with its sea turned off" to
                (beach to defaultCustomizationFor("beach").let { it.copy(lake = it.lake.copy(visible = false)) }),
            "tundra with the Christmas decorations on" to
                (tundra to defaultCustomizationFor("tundra").copy(christmasBuildingLightsEnabled = true, christmasTreeLightsEnabled = true, christmasFirsEnabled = true)),
            "tundra with the night birds its flock does not have" to
                (tundra to defaultCustomizationFor("tundra").let { it.copy(birds = it.birds.copy(nightBirds = true)) }),
            "spring with no houses and no people" to
                (spring to defaultCustomizationFor("spring").let {
                    it.copy(houses = it.houses.copy(visible = false), people = it.people.copy(visible = false))
                }),
            "spring in fall colours with pumpkins out" to
                (spring to defaultCustomizationFor("spring").let {
                    it.copy(fallColorsEnabled = true, pumpkins = it.pumpkins.copy(visible = true))
                }),
            // *Christmas lights*' three switches, each alone -- the trees' lights alone must still show on a card -- and the
            // Halloween theme's things, with Santa beside the Horseman.
            "autumn with only the lights on the trees" to
                (ThemeCatalog.byId("autumn") to defaultCustomizationFor("autumn").copy(christmasTreeLightsEnabled = true)),
            "autumn with only the Christmas firs" to
                (ThemeCatalog.byId("autumn") to defaultCustomizationFor("autumn").copy(christmasFirsEnabled = true)),
            "autumn with only the lights on the buildings" to
                (ThemeCatalog.byId("autumn") to defaultCustomizationFor("autumn").copy(christmasBuildingLightsEnabled = true)),
            "autumn with the Halloween decorations, the scarecrows and the Horseman" to
                (ThemeCatalog.byId("autumn") to defaultCustomizationFor("autumn").copy(
                    halloweenDecorationsEnabled = true, headlessHorsemanEnabled = true,
                    scarecrows = SceneCustomization.SCARECROWS_OFF.copy(visible = true, density = 0.5f),
                )),
            "sunset at its 19:00 with the Halloween decorations and the scarecrows" to
                (ThemeCatalog.byId("sunset") to defaultCustomizationFor("sunset").copy(
                    halloweenDecorationsEnabled = true,
                    scarecrows = SceneCustomization.SCARECROWS_OFF.copy(visible = true, density = 0.5f),
                )),
            "halloween with Santa beside the Horseman" to
                (ThemeCatalog.byId("halloween") to defaultCustomizationFor("halloween").copy(santaEnabled = true)),
            // Every building that keeps hours shut at the card's hour, its blinds and its shutter -- flat cards, the shutter's of the
            // door's own outline -- on the card (decision 69).
            "autumn with the three groups' hours 13:00-20:00, every building that keeps hours shut" to
                (ThemeCatalog.byId("autumn") to defaultCustomizationFor("autumn").copy(
                    shopHoursEnabled = true, shopOpenHour = 13f, shopCloseHour = 20f,
                    publicHoursEnabled = true, publicOpenHour = 13f, publicCloseHour = 20f,
                    towerHoursEnabled = true, towerOpenHour = 13f, towerCloseHour = 20f,
                )),
        )
    }

    /**
     * Whether the card is drawn at night: the strip's choice, or the fireworks switch on and the horror sky -- and at every
     * hour where Halloween's night sky by day is in force, whatever the strip asks, as the wallpaper (decision 82).
     */
    private fun cardNight(theme: SceneTheme, c: SceneCustomization, forceNight: Boolean?): Boolean =
        (forceNight ?: (c.horrorSkyEnabled || c.fireworksEnabled)) || c.nightOverDayActive()

    private fun checkFamilies(label: String, theme: SceneTheme, c: SceneCustomization, forceNight: Boolean?): List<String> {
        val night = cardNight(theme, c, forceNight)
        val scene = ThemePreviewScenes.forTheme(theme, c, forceNight)
        val expected = sceneFamilies(theme, c, night)
        val actual = cardFamilies(scene)
        val out = mutableListOf<String>()
        for ((family, count) in expected) {
            if (family in EXEMPT_FROM_THE_CARD || family in HOUR_DEPENDENT) continue
            if (actual[family] == null) out += "$label: R1 the scene draws $count $family and the card shows none"
        }
        for (family in actual.keys) {
            if (expected[family] == null) out += "$label: R1 the card shows $family and the scene draws none"
        }
        return out
    }

    private fun checkWater(label: String, theme: SceneTheme, c: SceneCustomization, forceNight: Boolean?): List<String> {
        val scene = ThemePreviewScenes.forTheme(theme, c, forceNight)
        val out = mutableListOf<String>()
        for (item in drawOrder(scene)) {
            val families = familiesOf(item)
            if (families.none { it in WATER_FAMILIES }) continue
            val what = families.first { it in WATER_FAMILIES }
            val box = inkBox(item) ?: continue
            if (!scene.hasLake) {
                out += "$label: R2 a $what is drawn on a card with no water"
                continue
            }
            // **The waterline, not the whole body.** Every pixel inside the band would be the wrong
            // rule: a sailboat's sail is above the water in the scene too -- `gatherLakeDecorations`'
            // own comment says a sail stands about four lane widths above its waterline -- and a
            // dolphin is drawn mid-leap, climbing out of it. What is true of both is where the
            // object *meets* the water: the bottom of its ink is the line it floats on, and that
            // line belongs inside the band. Below the band's floor is an animal on the ground;
            // above its surface is one in the air.
            //
            // A unit of slack, because the band's edge is a fill and the ink's edge is a
            // measurement, and a hull whose last row of pixels touches the waterline is afloat.
            val waterline = box.bottom
            if (waterline > scene.lake.bottom + CARD_WATERLINE_TOLERANCE_UNITS) {
                val out_ = waterline - scene.lake.bottom
                out += "$label: R2 a $what floats %.1f units below the water's floor (%.0f %% of its body is on the ground); ink %.1f..%.1f, water %.1f..%.1f"
                    .format(out_, 100f * out_ / (box.bottom - box.top), box.top, box.bottom, scene.lake.top, scene.lake.bottom)
            }
            if (waterline < scene.lake.top - CARD_WATERLINE_TOLERANCE_UNITS) {
                out += "$label: R2 a $what floats %.1f units above the water's surface; ink %.1f..%.1f, water %.1f..%.1f"
                    .format(scene.lake.top - waterline, box.top, box.bottom, scene.lake.top, scene.lake.bottom)
            }
        }
        return out
    }

    private fun checkVisible(label: String, theme: SceneTheme, c: SceneCustomization, forceNight: Boolean?): List<String> {
        val scene = ThemePreviewScenes.forTheme(theme, c, forceNight)
        val painted = drawOrder(scene)
        val boxes = painted.map { inkBox(it) }
        val families = painted.map { item -> familiesOf(item) }
        val out = mutableListOf<String>()
        for (i in painted.indices) {
            val box = boxes[i] ?: continue
            val family = families[i].firstOrNull { it in COVERABLE } ?: continue
            var worst = 0f
            var worstBy = ""
            for (j in i + 1 until painted.size) {
                val other = boxes[j] ?: continue
                val fraction = overlapFraction(box, other)
                if (fraction > worst) {
                    worst = fraction
                    worstBy = families[j].firstOrNull() ?: "something"
                }
            }
            if (worst > 0.5f) {
                out += "$label: R3 the $family at x=%.0f is %.0f %% covered by the $worstBy drawn after it"
                    .format(painted[i].x, 100f * worst)
            }
        }
        return out
    }

    /**
     * R5: every car on the card ends where the card says its floor is. The fire appliance is not a
     * car body and stands at the renderer's own two origins instead, so it is not asked.
     */
    private fun checkFloor(label: String, theme: SceneTheme, c: SceneCustomization, forceNight: Boolean?): List<String> {
        val scene = ThemePreviewScenes.forTheme(theme, c, forceNight)
        val out = mutableListOf<String>()
        for (item in scene.cars) {
            for (part in item.parts) {
                // The bodies; not the snow on their roofs (`car_body_*_snow`), which ends on the roof, not the floor.
                if (!nameOf(part.resId).startsWith("car_body_") || nameOf(part.resId).endsWith("_snow")) continue
                val ink = inkOf(part.resId) ?: continue
                val floor = item.y + item.scale * (part.oy + ink.bottom)
                val declared = item.y + item.scale * ThemePreviewScenes.PREVIEW_CAR_FLOOR_DROP
                if (kotlin.math.abs(floor - declared) > CARD_FLOOR_TOLERANCE_UNITS) {
                    out += "$label: R5 the ${nameOf(part.resId)} at x=%.0f ends at %.2f, %.2f card units %s the floor the card gives it (%.2f)"
                        .format(item.x, floor, kotlin.math.abs(floor - declared), if (floor < declared) "above" else "below", declared)
                }
            }
        }
        return out
    }

    /** R6: no fir on a card whose wallpaper stands none. */
    private fun checkSpecies(label: String, theme: SceneTheme, c: SceneCustomization, forceNight: Boolean?): List<String> {
        val scene = ThemePreviewScenes.forTheme(theme, c, forceNight)
        val firs = drawOrder(scene).count { item -> item.parts.any { nameOf(it.resId).startsWith("tree_fir") } }
        if (firs == 0 || SceneObjectRenderer.drawsFirs(c)) return emptyList()
        return listOf("$label: R6 the card shows $firs fir(s) and the wallpaper stands none (no Christmas decorations)")
    }

    // ------------------------------------------------------------------------------- the checks

    @Test
    fun `every sprite the card can draw has a family`() {
        val unknown = sortedSetOf<String>()
        for ((theme, c) in builtIns() + custom().map { it.second }) {
            for (forceNight in listOf(null, true)) {
                for (item in drawOrder(ThemePreviewScenes.forTheme(theme, c, forceNight))) {
                    for (part in item.parts) {
                        // A house's lit window at night is a flat card of the house, no sprite; so are a shut
                        // building's blinds and shutter.
                        if (part.isFlat) continue
                        val name = nameOf(part.resId)
                        if (familyOf(name) == null) unknown += name
                    }
                }
            }
        }
        assertEquals(
            "these sprites are on a card and FAMILY_BY_PREFIX does not name them, so both the " +
                "presence rule and the coverage rule silently skip whatever draws them",
            emptySet<String>(),
            unknown.toSet(),
        )
    }

    /**
     * **R10, the road on any stretch.** The card draws the stretch the scene is on (decision 149), whose street carries no
     * traffic of its own: on every stretch the card has the road and the cars the theme's wallpaper has, as on the first.
     */
    @Test
    fun `R10 on every stretch the card has the road and the cars of its theme`() {
        val fails = mutableListOf<String>()
        for ((theme, c) in builtIns()) {
            val own = ThemePreviewScenes.forTheme(theme, c, null)
            val road = SceneObjectRenderer.drawsRoad(SceneObjectCatalog.layoutFor(theme.id, theme.accentColor), c)
            if (own.hasRoad != road) fails += "${theme.id}: the theme's own card has the road ${own.hasRoad}, its wallpaper $road"
            for (stretch in listOf(-3, 1, 7, 40)) {
                val card = ThemePreviewScenes.forScene(theme, c, null, 77, stretch)
                if (card.hasRoad != road) fails += "${theme.id} stretch $stretch: the road ${card.hasRoad}, the wallpaper's $road"
                if (card.cars.size != own.cars.size) fails += "${theme.id} stretch $stretch: ${card.cars.size} cars, the theme's card ${own.cars.size}"
            }
        }
        report(fails)
    }

    @Test
    fun `R1 every family the scene draws is on the card, and nothing else is`() {
        val fails = mutableListOf<String>()
        for ((theme, c) in builtIns()) fails += checkFamilies(theme.id, theme, c, null)
        report(fails)
    }

    /**
     * **R9, the moon.** The card shows the moon at night, and with *Halloween* on by day too (the carved moon,
     * decision 74) -- and only while *Moon* is on, as the wallpaper draws it. Every built-in with
     * *Moon* on and off, *Halloween* on and off, at its own hour, forced to night and forced to day.
     */
    @Test
    fun `R9 the card shows the moon where its hour has it, and only with Moon on`() {
        val fails = mutableListOf<String>()
        var shown = 0
        var hidden = 0
        for ((theme, base) in builtIns()) for (moonOn in listOf(true, false)) for (halloween in listOf(true, false)) {
            val c = base.copy(moon = base.moon.copy(visible = moonOn), halloweenEnabled = halloween)
            for (forceNight in listOf(null, true, false)) {
                val night = cardNight(theme, c, forceNight)
                val expected = moonOn && (night || halloween)
                val actual = "MOON" in cardFamilies(ThemePreviewScenes.forTheme(theme, c, forceNight))
                if (actual != expected) {
                    fails += "${theme.id} moon=$moonOn halloween=$halloween forceNight=$forceNight: R9 the card ${if (actual) "shows" else "leaves out"} the moon"
                }
                if (actual) shown++
                if (!moonOn && (night || halloween)) hidden++
            }
        }
        // Not vacuous: the moon is drawn on some cards, and some cards with *Moon* off are ones its hour would have it on.
        assertTrue("R9 found no card with the moon", shown > 0)
        assertTrue("R9 found no card with Moon off at the moon's hour", hidden > 0)
        report(fails)
    }

    @Test
    fun `R2 every boat and every dolphin has its ink inside the water`() {
        val fails = mutableListOf<String>()
        for ((theme, c) in builtIns()) fails += checkWater(theme.id, theme, c, null)
        report(fails)
    }

    @Test
    fun `R3 nothing is more than half covered by what is drawn after it`() {
        val fails = mutableListOf<String>()
        for ((theme, c) in builtIns()) fails += checkVisible(theme.id, theme, c, null)
        report(fails)
    }

    @Test
    fun `R5 every card car ends on the floor the card gives it`() {
        val fails = mutableListOf<String>()
        var cars = 0
        for ((theme, c) in builtIns()) {
            fails += checkFloor(theme.id, theme, c, null)
            cars += ThemePreviewScenes.forTheme(theme, c).cars.count { item -> item.parts.any { nameOf(it.resId).startsWith("car_body_") } }
        }
        // Two per card: a rule that found no car body to measure would pass over nothing.
        assertEquals("the car bodies R5 measured on the twelve cards", 24, cars)
        report(fails)
    }

    @Test
    fun `R6 a card shows a fir only where its wallpaper can stand one`() {
        val fails = mutableListOf<String>()
        for ((theme, c) in builtIns()) {
            fails += checkSpecies(theme.id, theme, c, null)
            fails += checkSpecies("${theme.id} (forced night)", theme, c, true)
        }
        for ((label, pair) in custom()) fails += checkSpecies(label, pair.first, pair.second, null)
        report(fails)
        // And the rule is not vacuous: the one built-in with the decorations on does draw its fir.
        val christmas = ThemeCatalog.byId("christmas")
        assertTrue(
            "Christmas's card has no fir, so R6 is only ever asked about cards without one",
            drawOrder(ThemePreviewScenes.forTheme(christmas, defaultCustomizationFor("christmas")))
                .any { item -> item.parts.any { nameOf(it.resId).startsWith("tree_fir") } },
        )
    }

    @Test
    fun `R1, R2, R3 and R5 hold on the night the World and scene strip can force`() {
        val fails = mutableListOf<String>()
        for ((theme, c) in builtIns()) {
            val label = "${theme.id} (forced night)"
            fails += checkFamilies(label, theme, c, true)
            fails += checkWater(label, theme, c, true)
            fails += checkVisible(label, theme, c, true)
            fails += checkFloor(label, theme, c, true)
        }
        report(fails)
    }

    @Test
    fun `R1, R2, R3 and R5 hold on customizations no built-in ships`() {
        val fails = mutableListOf<String>()
        for ((label, pair) in custom()) {
            val (theme, c) = pair
            fails += checkFamilies(label, theme, c, null)
            fails += checkWater(label, theme, c, null)
            fails += checkVisible(label, theme, c, null)
            fails += checkFloor(label, theme, c, null)
        }
        report(fails)
    }

    /**
     * The school stands where the catalogue puts it, which is the one identity this file can
     * check against the scene rather than against itself.
     */
    @Test
    fun `the card's school is at the depth the catalogue gives every theme's school`() {
        val depths = ThemeCatalog.ALL.flatMap { theme ->
            SceneObjectCatalog.layoutFor(theme.id, theme.accentColor).staticObjects
                .filter { SceneObjectRenderer.variantFor(it) == SceneSpace.SceneVariant.SCHOOL }
                .map { it.depthFraction }
        }.toSet()
        assertEquals("every theme's school is at one depth", 1, depths.size)
        assertEquals(
            "the card's declared school depth is the catalogue's",
            depths.first(),
            ThemePreviewScenes.PreviewIdentity.SCHOOL_DEPTH,
            0.0005f,
        )
    }

    /** A theme saved from Beach, the way `snapshotEntry` saves one: its layout, a `custom:` id. */
    private fun <T> withSavedBeach(block: (SceneTheme, SceneCustomization) -> T): T {
        val beach = ThemeCatalog.byId("beach")
        val id = "custom:truth-test-beach"
        val entry = CustomThemeEntry(
            id = id,
            name = "Saved beach",
            theme = beach.copy(id = id, displayName = "Saved beach"),
            layout = SceneObjectCatalog.layoutFor("beach", beach.accentColor),
            customization = defaultCustomizationFor("beach"),
        )
        CustomThemeRegistry.update(CustomThemeData.EMPTY.copy(customThemes = listOf(entry)))
        try {
            return block(entry.theme, entry.customization)
        } finally {
            CustomThemeRegistry.update(CustomThemeData.EMPTY)
        }
    }

    /** Every landscape colour the card paints, moved off its default, on one theme. */
    private fun editedLandscape(): Pair<SceneTheme, SceneCustomization> {
        val autumn = ThemeCatalog.byId("autumn")
        val c = defaultCustomizationFor("autumn")
        return autumn to c.copy(
            sky = c.sky.copy(
                colorDayHigh = 0xFF123456.toInt(), colorDayLow = 0xFF654321.toInt(),
                colorNightHigh = 0xFF0A0B0C.toInt(), colorNightLow = 0xFF1C1D1E.toInt(),
                colorSunriseLow = 0xFFAA0011.toInt(), colorSunsetLow = 0xFF11AA00.toInt(),
            ),
            hillsColorDay = 0xFF778899.toInt(), hillsColorNight = 0xFF112233.toInt(),
            mountainsBack = c.mountainsBack.copy(visible = true, colorDay = 0xFF405060.toInt(), colorNight = 0xFF102030.toInt()),
            mountainsFront = c.mountainsFront.copy(visible = true, colorDay = 0xFF506070.toInt(), colorNight = 0xFF203040.toInt()),
            lake = c.lake.copy(visible = true, colorDay = 0xFF2080C0.toInt(), colorNight = 0xFF102040.toInt()),
        )
    }

    /**
     * R4: the landscape of the card is the wallpaper's own at the card's moment.
     *
     * "The card's moment" is itself held to the wallpaper: it must be what
     * `SunPositionCalculator.compute` gives for a clock hour, not a blend made up for a picture.
     */
    private fun checkLandscape(label: String, theme: SceneTheme, c: SceneCustomization, forceNight: Boolean?): List<String> {
        val night = cardNight(theme, c, forceNight)
        val layout = SceneObjectCatalog.layoutFor(theme.id, theme.accentColor)
        val scene = ThemePreviewScenes.forTheme(theme, c, forceNight)
        val phase = ThemePreviewScenes.cardPhase(theme, night)
        val out = mutableListOf<String>()
        // A whole hour, because that is what the fixed-time slider can set: the card's moment is
        // one a user can put the wallpaper at and compare.
        val hours = (0 until 24).map { it.toFloat() }
        if (hours.none { SunPositionCalculator.compute(it) == phase }) {
            out += "$label: R4 the card's moment is no hour the fixed-time slider can set"
        }
        val d = phase.dayBlend
        fun blend(night: Int, day: Int) = SceneColour.blendArgb(night, day, d)
        fun hex(v: Int) = "%08X".format(v)
        fun same(what: String, expected: Int, actual: Int) {
            if (expected != actual) out += "$label: R4 $what is ${hex(actual)} on the card, ${hex(expected)} in the wallpaper"
        }
        if (c.horrorSkyEnabled) {
            same("the sky's top", SkyGradient.horrorTop(d), scene.skyTop)
            same("the sky's horizon", SkyGradient.horrorBottom(d), scene.skyBottom)
        } else {
            same("the sky's top", SkyGradient.top(c.sky, d), scene.skyTop)
            same("the sky's horizon", SkyGradient.bottom(c.sky, d, phase.progress), scene.skyBottom)
        }
        // The user's hills, or the snow's under the winter palette ([GroundSnow]), as `drawHillLayers` reads them.
        same("the hills", blend(GroundSnow.hillsNight(c), GroundSnow.hillsDay(c)), scene.groundColour)
        if (c.lake.visible) same("the water", blend(c.lake.colorNight, c.lake.colorDay), scene.lake.colour)
        // Under the winter palette both layers are the frame's snow, the back one darker (`drawMountainLayer`).
        val snow = GroundSnow.snowAt(c, d)
        val mountainColours = buildSet {
            if (c.mountainsBack.visible) add(if (c.winterColorsEnabled) GroundSnow.backMountains(snow) else blend(c.mountainsBack.colorNight, c.mountainsBack.colorDay))
            if (c.mountainsFront.visible) add(if (c.winterColorsEnabled) snow else blend(c.mountainsFront.colorNight, c.mountainsFront.colorDay))
        }
        for (peak in scene.peaks) {
            if (peak.colour !in mountainColours) out += "$label: R4 a mountain is ${hex(peak.colour)}, which neither layer is"
        }
        if (mountainColours.isNotEmpty() && scene.peaks.isEmpty()) out += "$label: R4 the scene has mountains and the card none"
        val road = SceneObjectRenderer.drawsRoad(layout, c)
        if (road != scene.hasRoad) out += "$label: R4 the scene ${if (road) "has" else "has no"} road and the card ${if (scene.hasRoad) "has" else "has no"} road"
        if (road) same("the road", SceneObjectRenderer.roadColor(d), scene.roadColour)
        // The card's stars are the theme's sky's four colours, as the scene's (decision 120).
        for (star in scene.dots.filter { !it.front }) {
            if (star.colour !in theme.starSky.colours) out += "$label: R4 a star is ${hex(star.colour)}, not one of the theme's star colours"
        }
        val palms = scene.items.any { item -> item.parts.any { nameOf(it.resId).startsWith("palmtree_") } }
        // Whether a palm stands in the scene, read off the slots it keeps, not off the switch and the
        // trees' visibility: the firs stay firs among the palms, so Christmas at 20 % keeps two tree
        // slots, both firs, and the switch is on over a scene with no palm in it.
        val scenePalms = c.trees.visible && layout.staticObjects.any {
            c.keepCandidate(it) && c.palmSpeciesApplied(it, layout.hasPalmSlots()).type == SceneObjectType.PALM_TREE
        }
        if (palms != scenePalms) out += "$label: R4 the scene ${if (scenePalms) "has" else "has no"} palms and the card ${if (palms) "has" else "has no"}"
        return out
    }

    @Test
    fun `R4 the card's sky, hills, mountains, water and road are the wallpaper's`() {
        val fails = mutableListOf<String>()
        for ((theme, c) in builtIns()) {
            fails += checkLandscape(theme.id, theme, c, null)
            fails += checkLandscape("${theme.id} (forced night)", theme, c, true)
        }
        for ((label, pair) in custom()) fails += checkLandscape(label, pair.first, pair.second, null)
        val (autumn, edited) = editedLandscape()
        fails += checkLandscape("autumn with every landscape colour edited", autumn, edited, null)
        fails += checkLandscape("autumn with every landscape colour edited (forced night)", autumn, edited, true)
        val noCars = defaultCustomizationFor("autumn").let { it.copy(cars = it.cars.copy(visible = false)) }
        fails += checkLandscape("autumn with its cars switched off", autumn, noCars, null)
        report(fails)
    }

    @Test
    fun `the six rules hold on a theme saved under a custom id`() {
        val fails = withSavedBeach { theme, c ->
            val label = "a theme saved from Beach"
            checkFamilies(label, theme, c, null) + checkWater(label, theme, c, null) +
                checkVisible(label, theme, c, null) + checkLandscape(label, theme, c, null) +
                checkFloor(label, theme, c, null) + checkSpecies(label, theme, c, null)
        }
        report(fails)
    }

    @Test
    fun `an edited sky reaches the card`() {
        // The six sky colours a user edits reach the card: a card that painted its sky from the
        // theme's own arrays would never show the edit.
        val (autumn, edited) = editedLandscape()
        val scene = ThemePreviewScenes.forTheme(autumn, edited)
        assertEquals(0xFF123456.toInt(), scene.skyTop)
        assertEquals(0xFF654321.toInt(), scene.skyBottom)
    }

    @Test
    fun `rain and snow are painted over the card, stars behind it`() {
        val winter = ThemeCatalog.byId("winter")
        val c = defaultCustomizationFor("winter")
        assertTrue("winter snows by default", c.precipitation.visible)
        val snow = ThemePreviewScenes.forTheme(winter, c).dots
        assertTrue(snow.isNotEmpty() && snow.all { it.front })
        val stars = ThemePreviewScenes.forTheme(winter, c, forceNight = true).dots.filter { !it.front }
        assertTrue("a night card has stars in the sky pass", stars.isNotEmpty())
    }

    /**
     * R7: the card's trees, cars, decorations and clouds wear the wallpaper's colours at the card's
     * moment, and its palms the wallpaper's shade.
     *
     * R4 holds the landscape and the building walls to the wallpaper's `dayBlend`; this holds what
     * stands in front of them -- the trees, the cars, the snowmen, the gifts, the penguins, the
     * rabbits, the eggs, the pumpkins and the palms' light -- which the wallpaper blends toward night
     * as well, so a card painting them in `colorDay1` / `colorDay2` would show noon colours on a
     * night card. The expected values are asked of
     * the wallpaper's own functions -- `colorFor` for a tinted body, `nightShadeFor` for the palm --
     * over one instance of each of the category's two variants, so the card may wear either of the
     * user's two colours but no colour the wallpaper would not paint at that hour. The clouds have
     * one pair and are drawn only on a day card, so only Sunset's 19:00 (dayBlend 0.80) tells them
     * apart.
     *
     * The autumn canopy wears one of the fall palette's tones darkened by the moment's night
     * ([SceneObjectRenderer.fallCrownColour]), and every snow lying on the card -- the roofs', the caps,
     * the fir's, the distant houses', the cars' roofs -- the wallpaper's snow colour at the moment
     * ([GroundSnow.snowAt]), only under the winter palette. The rest of the fixed art -- trunks, bare
     * branches, ribbons, faces -- does not dim (decision 36) and is left out, as the
     * fir is, though the wallpaper shades its green as it shades a palm (`drawFir`).
     */
    private fun checkObjectColours(label: String, theme: SceneTheme, c: SceneCustomization, forceNight: Boolean?, seen: MutableMap<String, Int>? = null): List<String> {
        val night = cardNight(theme, c, forceNight)
        val scene = ThemePreviewScenes.forTheme(theme, c, forceNight)
        val d = ThemePreviewScenes.cardPhase(theme, night).dayBlend
        val out = mutableListOf<String>()
        fun hex(v: Int?) = if (v == null) "none" else "%08X".format(v)
        fun paints(type: SceneObjectType) = variantSpecs(type).map { c.colorFor(it, d) }.toSet()
        val palmShades = variantSpecs(SceneObjectType.PALM_TREE).map { c.nightShadeFor(it, d) }.toSet()
        val carPaints = VARIANT_CARS.map { c.colorFor(it, d) }.toSet()
        // `drawNeighbourhoodBuilding`'s glass: a house lit by the night alone, a business by the
        // night times its group's opening hours at the card's own hour -- the towers' for a tower, the
        // shops' or the public buildings' for one of the seven among the houses, by what it is
        // ([BusinessHours], 1 with a group's switch off).
        val hour = ThemePreviewScenes.cardHour(theme, night)
        for (item in drawOrder(scene)) {
            val family = familiesOf(item).firstOrNull()
            val house = family?.startsWith("HOUSE_") == true
            // One of the seven among the houses keeps its group's hours, a tower the towers' (decision 62).
            val storefront = Storefront.ALL.firstOrNull { it.name == family }
            val variant = SceneSpace.SceneVariant.entries.firstOrNull { it.name == family }
            val openness = when {
                storefront != null -> c.opennessFor(storefront, hour)
                variant != null -> c.opennessFor(variant, hour)
                else -> 1f
            }
            for (part in item.parts.filter { it.resId in GLASS_MASKS }) {
                // A house's glass is the dark glass of its unlit windows at night, and its lit ones are
                // flat cards over it in the lit glass (`drawLitPanes`; by day the two are one colour).
                val expected = if (house) {
                    SceneObjectRenderer.unlitWindowGlassColor(1f - d)
                } else {
                    SceneObjectRenderer.businessGlassColor(1f - d, openness)
                }
                if (part.tint != expected) {
                    out += "$label: R7 a ${if (house) "house's" else "business's"} window at x=%.0f is ${hex(part.tint)} on the card, the wallpaper lights it ${hex(expected)} at dayBlend %.3f, openness %.3f"
                        .format(item.x, d, openness)
                }
                seen?.let { val k = if (house) "HOUSE_GLASS" else if (openness < 1f && d < 1f) "CLOSED_BUSINESS_GLASS" else "BUSINESS_GLASS"; it[k] = (it[k] ?: 0) + 1 }
            }
            for (part in item.parts.filter { it.decoration && familyOf(nameOf(it.resId)) == "HALLOWEEN_DECORATIONS" }) {
                // The Halloween decorations: only on a card whose wallpaper hangs them; the door's jack-o'-lantern fixed art,
                // its candle lit as the wallpaper lights it at the card's moment, `(1 - dayBlend) * 255`, everything else at its
                // full light; the cobweb tinted as the wallpaper tints it, by the building's walls at the card's moment -- the
                // colour its wall masks are summed in ([HalloweenDecorations.webTintOn]).
                val alpha = if (part.resId == HalloweenDecorationTable.PUMPKIN_LIGHT_RES) ((1f - d) * 255f).toInt().coerceIn(0, 255) else 255
                val tint = if (part.resId == HalloweenDecorationTable.WEB_RES) {
                    item.parts.firstOrNull { it.resId in WALL_MASKS }?.tint?.let { HalloweenDecorations.webTintOn(it) }
                } else {
                    null
                }
                if (!c.halloweenDecorationsEnabled) {
                    out += "$label: R7 a Halloween decoration at x=%.0f on a card whose wallpaper hangs none".format(item.x)
                } else if (part.resId == HalloweenDecorationTable.WEB_RES && tint == null) {
                    out += "$label: R7 a cobweb at x=%.0f on a building with no wall".format(item.x)
                } else if (part.tint != tint || part.shade != SpriteBlitter.UNTINTED || part.alpha != alpha) {
                    out += "$label: R7 a Halloween decoration at x=%.0f is tinted ${hex(part.tint)} / shaded ${hex(part.shade)} / alpha ${part.alpha}".format(item.x)
                }
                seen?.let { it["HALLOWEEN_DECORATION"] = (it["HALLOWEEN_DECORATION"] ?: 0) + 1 }
            }
            if (item.parts.any { it.resId == ScarecrowTable.RES }) {
                // The scarecrow's candle: lit as the wallpaper lights it, `(1 - dayBlend) * 255`, and absent by day.
                val want = ((1f - d) * 255f).toInt().coerceIn(0, 255)
                val got = item.parts.firstOrNull { it.resId == ScarecrowTable.LIGHT_RES }?.alpha ?: 0
                if (got != want) out += "$label: R7 the scarecrow's candle at x=%.0f at alpha $got, the wallpaper's $want".format(item.x)
                if (want in 1..254) seen?.let { it["SCARECROW_CANDLE_AT_DUSK"] = (it["SCARECROW_CANDLE_AT_DUSK"] ?: 0) + 1 }
            }
            for (part in item.parts.filter { it.decoration && familyOf(nameOf(it.resId)) != "HALLOWEEN_DECORATIONS" }) {
                // The Christmas decorations: only on a card whose wallpaper hangs them (where, and which colour each,
                // `CardDecorationsTest`), in its own colours -- the lights' four, the star's gold -- which no hour dims, the
                // wreath its own drawing untinted.
                val allowed = SceneObjectRenderer.CHRISTMAS_LIGHT_COLOURS.toSet() + SceneObjectRenderer.STAR_GOLD
                if (!c.christmasBuildingLightsEnabled) {
                    out += "$label: R7 a Christmas decoration at x=%.0f on a card whose wallpaper hangs none".format(item.x)
                } else if (part.resId == R.drawable.deco_wreath) {
                    if (part.tint != null || part.shade != SpriteBlitter.UNTINTED) out += "$label: R7 a wreath at x=%.0f is tinted ${hex(part.tint)} / shaded ${hex(part.shade)}".format(item.x)
                } else if (part.tint !in allowed || part.alpha != 255) {
                    out += "$label: R7 a Christmas decoration at x=%.0f is ${hex(part.tint)} at alpha ${part.alpha}, none of the wallpaper's lit colours".format(item.x)
                }
                seen?.let { it["DECORATION"] = (it["DECORATION"] ?: 0) + 1 }
            }
            for (part in item.parts.filter { it.isFlat && !it.decoration }) {
                if (part.shore) {
                    // The parasols on the lake's shore (decision 137): only where the wallpaper's lake has a shore and *Show
                    // Parasols* is on, in the papers the wallpaper cuts them from at the card's moment.
                    val allowed = (listOf(LakeParasols.POLE_COLOUR, LakeParasols.WOOD_COLOUR) + LakeParasols.CLOTHS.toList())
                        .map { BarTerrace.shade(it, d) }.toSet() + c.parasolStripeColor(0, d) + c.parasolStripeColor(1, d)
                    val shore = c.lake.drawsWater && c.parasols.visible && LakeParasols.count(c.parasols.density) > 0 &&
                        LakeParasols.shore(c.lake, c.hillsVariation) == LakeParasols.Shore.SHORE
                    if (!shore || part.tint !in allowed || part.alpha != 255) {
                        out += "$label: R7 a shore parasol's card at x=%.0f is ${hex(part.tint)}, not the parasols' papers or on no shore".format(item.x)
                    }
                    seen?.let { it["LAKE_SHORE_PARASOL"] = (it["LAKE_SHORE_PARASOL"] ?: 0) + 1 }
                    continue
                }
                if (part.terrace) {
                    // The bar's tables and chairs (decision 136): before the bar only, in the papers the wallpaper cuts
                    // them from at the card's moment ([BarTerrace.shade]).
                    val allowed = listOf(BarTerrace.CHAIR_COLOUR, BarTerrace.TABLE_FOOT_COLOUR, BarTerrace.TABLE_TOP_COLOUR)
                        .map { BarTerrace.shade(it, d) }.toSet()
                    if (storefront != Storefront.BAR || part.tint !in allowed || part.alpha != 255) {
                        out += "$label: R7 a table's card at x=%.0f is ${hex(part.tint)} on ${family ?: "nothing"}, not the bar's papers".format(item.x)
                    }
                    seen?.let { it["BAR_TERRACE"] = (it["BAR_TERRACE"] ?: 0) + 1 }
                    continue
                }
                if (family == "FIREWORKS") {
                    // A paper flower of the card's fireworks: the wallpaper's night colours only -- the six papers and the
                    // inner layer's cream, which no hour dims (the fireworks go off only at night, decision 118).
                    val allowed = FireworkEffect.PAPER.toSet() + FireworkEffect.CREAM_COLOUR
                    if (part.tint !in allowed || part.alpha != 255) {
                        out += "$label: R7 a firework's paper at x=%.0f is ${hex(part.tint)} at alpha ${part.alpha}, none of the fireworks' colours".format(item.x)
                    }
                    seen?.let { it["FIREWORK_PAPER"] = (it["FIREWORK_PAPER"] ?: 0) + 1 }
                    continue
                }
                if (family == "SANTA") {
                    // Rudolph's nose (`SantaSleighDrawer`): a red disc over the reindeer's own, the wallpaper's red at every
                    // hour -- the sleigh is drawn at night as by day (decision 73).
                    if (part.discRadius <= 0f || part.tint != SantaSleighTable.RUDOLPH_NOSE_COLOUR || part.alpha != 255) {
                        out += "$label: R7 a flat card at x=%.0f is ${hex(part.tint)} on the sleigh, where the wallpaper draws only Rudolph's red nose"
                            .format(item.x)
                    }
                    seen?.let { it["RUDOLPH_NOSE"] = (it["RUDOLPH_NOSE"] ?: 0) + 1 }
                    continue
                }
                if (!house) {
                    // A shut business's blinds and shutter (`SceneObjectRenderer.drawShut`): the wallpaper's own
                    // colours at the card's hour, and only on a building the card shows shut.
                    val n = 1f - d
                    val shutColours = setOf(
                        SceneColour.blendArgb(SceneObjectRenderer.BLIND_DAY, SceneObjectRenderer.BLIND_NIGHT, n),
                        SceneColour.blendArgb(SceneObjectRenderer.BLIND_RAIL_DAY, SceneObjectRenderer.BLIND_RAIL_NIGHT, n),
                        SceneColour.blendArgb(SceneObjectRenderer.SHUTTER_DAY, SceneObjectRenderer.SHUTTER_NIGHT, n),
                        SceneColour.blendArgb(SceneObjectRenderer.SHUTTER_SLAT_DAY, SceneObjectRenderer.SHUTTER_SLAT_NIGHT, n),
                        SceneColour.blendArgb(SceneObjectRenderer.SHUTTER_UNDER_DAY, SceneObjectRenderer.SHUTTER_UNDER_NIGHT, n),
                    )
                    if (openness >= 1f || part.tint !in shutColours) {
                        out += "$label: R7 a flat card at x=%.0f is ${hex(part.tint)} on a building that is not a house, open %.3f: the wallpaper draws blinds and a shutter only on a shut one"
                            .format(item.x, openness)
                    }
                    seen?.let { it["SHUT_SIGN"] = (it["SHUT_SIGN"] ?: 0) + 1 }
                    continue
                }
                val expected = SceneObjectRenderer.windowGlassColor(1f - d)
                if (part.tint != expected) {
                    out += "$label: R7 a lit window at x=%.0f is ${hex(part.tint)} on a house, the wallpaper lights it ${hex(expected)} at dayBlend %.3f"
                        .format(item.x, d)
                }
                seen?.let { it["HOUSE_LIT_WINDOW"] = (it["HOUSE_LIT_WINDOW"] ?: 0) + 1 }
            }
            for (part in item.parts) {
                val name = nameOf(part.resId)
                val type = TINTED_BODIES[name]
                when {
                    name in CROWNS && c.fallColorsEnabled -> {
                        val allowed = SceneObjectRenderer.FALL_LEAF_TREE_PALETTE.map { SceneObjectRenderer.fallCrownColour(it, d) }.toSet()
                        if (part.tint !in allowed) {
                            out += "$label: R7 an autumn crown at x=%.0f is ${hex(part.tint)} on the card, the wallpaper paints ${allowed.joinToString(" or ") { hex(it) }} at dayBlend %.3f"
                                .format(item.x, d)
                        }
                        seen?.let { it["FALL_CROWN"] = (it["FALL_CROWN"] ?: 0) + 1 }
                    }
                    "snow" in name && !name.startsWith("snowman_") -> {
                        val expected = GroundSnow.snowAt(c, d)
                        if (!c.winterColorsEnabled || part.tint != expected) {
                            out += "$label: R7 a $name at x=%.0f is ${hex(part.tint)} on the card (winter ${c.winterColorsEnabled}), the wallpaper's snow is ${hex(expected)} at dayBlend %.3f"
                                .format(item.x, d)
                        }
                        seen?.let { it["LYING_SNOW"] = (it["LYING_SNOW"] ?: 0) + 1 }
                    }
                    type != null -> {
                        val allowed = paints(type)
                        if (part.tint !in allowed) {
                            out += "$label: R7 a $name at x=%.0f is ${hex(part.tint)} on the card, the wallpaper paints ${allowed.joinToString(" or ") { hex(it) }} at dayBlend %.3f"
                                .format(item.x, d)
                        }
                        seen?.let { it[type.name] = (it[type.name] ?: 0) + 1 }
                    }
                    name.startsWith("car_body_") -> {
                        if (part.tint !in carPaints) {
                            out += "$label: R7 a $name at x=%.0f is ${hex(part.tint)} on the card, the wallpaper paints ${carPaints.joinToString(" or ") { hex(it) }} at dayBlend %.3f"
                                .format(item.x, d)
                        }
                        seen?.let { it["CAR"] = (it["CAR"] ?: 0) + 1 }
                    }
                    name == "cloud_body" -> {
                        // `PaperRenderer.drawClouds`' pair on the moment's dayBlend, with the storm's
                        // dimming at zero: the card has no forecast.
                        val expected = SceneColour.blendArgb(c.clouds.colorNight, c.clouds.colorDay, d)
                        if (part.tint != expected) {
                            out += "$label: R7 a cloud is ${hex(part.tint)} on the card, the wallpaper paints ${hex(expected)} at dayBlend %.3f".format(d)
                        }
                        seen?.let { it["CLOUDS"] = (it["CLOUDS"] ?: 0) + 1 }
                    }
                    name.startsWith("palmtree_") -> {
                        if (part.tint != null || part.shade !in palmShades) {
                            out += "$label: R7 a $name at x=%.0f is shaded ${hex(part.shade)} (tint ${hex(part.tint)}) on the card, the wallpaper shades it ${palmShades.joinToString(" or ") { hex(it) }} at dayBlend %.3f"
                                .format(item.x, d)
                        }
                        seen?.let { it["PALM_TREE"] = (it["PALM_TREE"] ?: 0) + 1 }
                    }
                }
            }
        }
        return out
    }

    /** Every decoration a user can turn on, on, and every night colour R7 reads moved off its default. */
    private fun editedNightColours(): Pair<SceneTheme, SceneCustomization> {
        val beach = ThemeCatalog.byId("beach")
        val c = defaultCustomizationFor("beach")
        fun ObjectVariantConfig.edited(seed: Int) = copy(
            visible = true,
            colorNight1 = (0xFF000000.toInt() or (seed * 0x010203)),
            colorNight2 = (0xFF000000.toInt() or (seed * 0x030201)),
        )
        return beach to c.copy(
            trees = c.trees.edited(0x11), cars = c.cars.edited(0x12),
            snowmen = c.snowmen.edited(0x13), gifts = c.gifts.edited(0x14), penguins = c.penguins.edited(0x15),
            bunnies = c.bunnies.edited(0x16), easterEggs = c.easterEggs.edited(0x17), pumpkins = c.pumpkins.edited(0x18),
        )
    }

    @Test
    fun `R7 the card's trees, cars, decorations and clouds wear the wallpaper's colours at the card's moment`() {
        val fails = mutableListOf<String>()
        val seenAtNight = sortedMapOf<String, Int>()
        for ((theme, c) in builtIns()) {
            fails += checkObjectColours(theme.id, theme, c, null)
            fails += checkObjectColours("${theme.id} (forced night)", theme, c, true, seenAtNight)
            fails += checkObjectColours("${theme.id} (forced day)", theme, c, false)
        }
        val seenAtTheirMoment = sortedMapOf<String, Int>()
        for ((label, pair) in custom()) {
            fails += checkObjectColours(label, pair.first, pair.second, null, seenAtTheirMoment)
            fails += checkObjectColours("$label (forced night)", pair.first, pair.second, true, seenAtNight)
        }
        val (beach, edited) = editedNightColours()
        fails += checkObjectColours("beach with every decoration out and its night colours edited (forced night)", beach, edited, true, seenAtNight)
        fails += checkObjectColours("beach with every decoration out and its night colours edited", beach, edited, null)
        val (autumn, landscape) = editedLandscape()
        fails += checkObjectColours("autumn with every landscape colour edited (forced night)", autumn, landscape, true)
        // Opening hours on, 09:00 to 18:00: the midnight and 19:00 cards find the businesses shut --
        // every group, then each of the three alone, so a tower shut beside an open shop is asked too,
        // and a school shut beside the two stations and the hospital, which never close.
        for (id in listOf("autumn", "sunset", "new_year")) {
            val theme = ThemeCatalog.byId(id)
            val base = defaultCustomizationFor(id)
            val shops = base.copy(shopHoursEnabled = true, shopOpenHour = 9f, shopCloseHour = 18f)
            val towers = base.copy(towerHoursEnabled = true, towerOpenHour = 9f, towerCloseHour = 18f)
            val publics = base.copy(publicHoursEnabled = true, publicOpenHour = 9f, publicCloseHour = 18f)
            val all = shops.copy(
                towerHoursEnabled = true, towerOpenHour = 9f, towerCloseHour = 18f,
                publicHoursEnabled = true, publicOpenHour = 9f, publicCloseHour = 18f,
            )
            for ((name, hours) in listOf("all three groups" to all, "shops only" to shops, "towers only" to towers, "public buildings only" to publics)) {
                fails += checkObjectColours("$id with opening hours 9-18, $name", theme, hours, null, seenAtNight)
                fails += checkObjectColours("$id with opening hours 9-18, $name (forced night)", theme, hours, true, seenAtNight)
            }
        }
        println("ThemePreviewTruthTest: parts checked on night cards, by category: $seenAtNight")
        for ((theme, _) in builtIns()) {
            val night = defaultCustomizationFor(theme.id).let { it.horrorSkyEnabled || it.fireworksEnabled }
            println("ThemePreviewTruthTest: ${theme.id} card's moment dayBlend = %.4f".format(ThemePreviewScenes.cardPhase(theme, night).dayBlend))
        }
        report(fails)
        // Not vacuous: every category R7 reads was asked about at night at least once.
        for (category in listOf("TREE", "CAR", "PALM_TREE", "SNOWMAN", "GIFT", "PENGUIN", "BUNNY", "EASTER_EGG", "PUMPKIN", "HOUSE_GLASS", "HOUSE_LIT_WINDOW", "LAKE_SHORE_PARASOL", "CLOSED_BUSINESS_GLASS", "SHUT_SIGN", "DECORATION", "RUDOLPH_NOSE", "HALLOWEEN_DECORATION", "FALL_CROWN", "LYING_SNOW", "FIREWORK_PAPER", "BAR_TERRACE")) {
            assertTrue("R7 never met a $category on a night card: $seenAtNight", (seenAtNight[category] ?: 0) > 0)
        }
        // And a scarecrow's candle at dusk, half lit (Sunset's 19:00).
        assertTrue("R7 never met a scarecrow's candle at dusk: $seenAtTheirMoment", (seenAtTheirMoment["SCARECROW_CANDLE_AT_DUSK"] ?: 0) > 0)
    }

    /**
     * R8: the fixed art the wallpaper lays on a tinted body is on the card too -- a pumpkin is carved
     * where `halloweenEnabled` carves the wallpaper's, and a penguin's belly is the wallpaper's white,
     * [SceneObjectRenderer.PENGUIN_BELLY_COLOR], not a white of the card's own.
     */
    private fun checkFixedArt(label: String, theme: SceneTheme, c: SceneCustomization, forceNight: Boolean?, seen: MutableMap<String, Int>): List<String> {
        val scene = ThemePreviewScenes.forTheme(theme, c, forceNight)
        val out = mutableListOf<String>()
        for (item in drawOrder(scene)) {
            val names = item.parts.map { nameOf(it.resId) }
            if ("pumpkin_body" in names) {
                val carved = "pumpkin_face" in names
                if (carved != c.halloweenEnabled) {
                    out += "$label: R8 a pumpkin at x=%.0f is ${if (carved) "carved" else "smooth"} on the card and ${if (c.halloweenEnabled) "carved" else "smooth"} in the wallpaper".format(item.x)
                }
                seen[if (carved) "carved pumpkin" else "smooth pumpkin"] = (seen[if (carved) "carved pumpkin" else "smooth pumpkin"] ?: 0) + 1
            }
            for (part in item.parts.filter { nameOf(it.resId) == "penguin_belly" }) {
                if (part.tint != SceneObjectRenderer.PENGUIN_BELLY_COLOR) {
                    out += "$label: R8 a penguin's belly at x=%.0f is %08X on the card, %08X in the wallpaper".format(item.x, part.tint, SceneObjectRenderer.PENGUIN_BELLY_COLOR)
                }
                seen["penguin belly"] = (seen["penguin belly"] ?: 0) + 1
            }
        }
        return out
    }

    @Test
    fun `R8 a card's pumpkin is carved where the wallpaper carves it, and a penguin's belly is the wallpaper's white`() {
        val fails = mutableListOf<String>()
        val seen = sortedMapOf<String, Int>()
        for ((theme, c) in builtIns()) {
            for (forceNight in listOf(null, true)) fails += checkFixedArt("${theme.id} ($forceNight)", theme, c, forceNight, seen)
        }
        for ((label, pair) in custom()) fails += checkFixedArt(label, pair.first, pair.second, null, seen)
        val (beach, edited) = editedNightColours()
        fails += checkFixedArt("beach with every decoration out", beach, edited, null, seen)
        fails += checkFixedArt("beach with every decoration out, on Halloween", beach, edited.copy(halloweenEnabled = true), null, seen)
        report(fails)
        println("ThemePreviewTruthTest: $seen")
        for (what in listOf("carved pumpkin", "smooth pumpkin", "penguin belly")) {
            assertTrue("R8 never met a $what: $seen", (seen[what] ?: 0) > 0)
        }
    }

    @Test
    fun `the wallpaper paints its trees, cars, decorations, clouds, pumpkins and penguins through the functions R7 and R8 hold the card to`() {
        // R7 compares the card with `colorFor`, `nightShadeFor` and the clouds' blend. That is only a comparison with
        // the wallpaper if the wallpaper paints with them, so its own draw functions are read.
        val objects = source("engine/SceneObjectRenderer.kt")
        fun body(name: String): String = objects.substring(objects.indexOf("private fun $name("))
            .let { it.substring(0, it.indexOf("\n    }\n") + 6) }
        for (name in listOf("drawTree", "drawSnowman", "drawGift", "drawPenguin", "drawBunny", "drawEasterEgg", "drawPumpkin")) {
            assertTrue("$name no longer paints customization.colorFor(r.spec, dayBlend)", body(name).contains("customization.colorFor(r.spec, dayBlend)"))
        }
        assertTrue("drawPalmTree no longer shades with nightShadeFor", body("drawPalmTree").contains("customization.nightShadeFor(r.spec, dayBlend)"))
        assertTrue("drawCar no longer paints a plain car with colorFor", body("drawCar").contains("customization.colorFor(c.spec, dayBlend)"))
        val building = body("drawNeighbourhoodBuilding")
        assertTrue("drawNeighbourhoodBuilding no longer lights a business by its opening hours",
            building.contains("WindowBuildingKind.HOUSE) night else night * businessOpenness") && building.contains("windowGlassColor(glassNight)"))
        // R8's two pieces of fixed art, read the same way.
        val pumpkin = body("drawPumpkin")
        assertTrue("drawPumpkin no longer carves on halloweenEnabled",
            pumpkin.contains("if (customization.halloweenEnabled)") && pumpkin.contains("R.drawable.pumpkin_face, -19f, -30f"))
        assertTrue("drawPenguin no longer paints the belly with penguinBellyColor", body("drawPenguin").contains("R.drawable.penguin_belly, -9f, -38f, penguinBellyColor"))
        assertTrue("penguinBellyColor is no longer PENGUIN_BELLY_COLOR", objects.contains("private val penguinBellyColor = PENGUIN_BELLY_COLOR"))
        // And the card's painter hands a palm's shade to the blitter, or R7's shade never reaches
        // the screen: the painter is Compose and has no JVM test of its own.
        assertTrue("ThemePreview's painter no longer passes a part's shade to the blitter",
            source("ui/ThemePreview.kt").contains("SpriteScale.SCENE_UNITS, part.alpha, part.shade)"))
        val renderer = source("engine/PaperRenderer.kt")
        val drawClouds = renderer.substring(renderer.indexOf("private fun drawClouds("))
            .let { it.substring(0, it.indexOf("\n    }\n") + 6) }
        assertTrue("drawClouds no longer blends its pair on the day phase", drawClouds.contains("blendColor(clouds.colorNight, clouds.colorDay, dayPhase.dayBlend)"))
    }

    @Test
    fun `the wallpaper paints its sky, road and mountains through the rules R4 holds the card to`() {
        // R4 compares the card with SkyGradient and roadColor/drawsRoad, and both paint the mountains with PaperMountain. That is
        // only a comparison with the wallpaper if the wallpaper paints with them, so the renderers'
        // own source is read: a copy of the arithmetic appearing there would make R4 a comparison
        // of the card with itself.
        val renderer = source("engine/PaperRenderer.kt")
        val drawSky = renderer.substring(renderer.indexOf("private fun drawSky("), renderer.indexOf("private fun drawStars("))
        for (call in listOf("SkyGradient.top(", "SkyGradient.bottom(", "SkyGradient.horrorTop(", "SkyGradient.horrorBottom(")) {
            assertTrue("drawSky no longer calls $call", drawSky.contains(call))
        }
        assertTrue("drawSky computes a blend of its own again", !drawSky.contains("blendColor("))
        // The one paper mountain ([PaperMountain]), drawn by the wallpaper and by the card's painter, each from its own line.
        val soft = codeLines(renderer.substringAfter("private fun drawSoftMountain(").substringBefore("\n    /**"))
        assertTrue(
            "drawSoftMountain no longer draws the paper mountain",
            "PaperMountain.draw(canvas, mountainShape, mountainFacePaint, cx, baseY, width, height, mountainPaint.color, mountainShadowOffset(height))" in soft,
        )
        assertTrue(
            "the card's painter no longer draws the paper mountain",
            "PaperMountain.draw(target, shape, paint, peak.x, base, peak.halfWidth * 2f, height, peak.colour, PaperRenderer.mountainShadowOffset(height))" in
                codeLines(source("ui/ThemePreview.kt")),
        )
        // And the winter palette's snow through [GroundSnow], the rule R4 asks: the frame's colour set once, the hills'
        // pair and both mountain layers from it. Whole lines, comments off.
        val code = codeLines(renderer)
        assertTrue("draw no longer sets the frame's snow from GroundSnow.snowAt",
            "frameSnowColour = if (sceneCustomization.winterColorsEnabled) GroundSnow.snowAt(sceneCustomization, dayPhase.dayBlend) else SpriteBlitter.UNTINTED" in code)
        assertLinesAfter(
            "drawHillLayers no longer asks GroundSnow for the hills' pair",
            code,
            "private fun drawHillLayers(canvas: SceneCanvas, dayPhase: SunPositionCalculator.DayPhase) {",
            "val color = blendColor(",
            "GroundSnow.hillsNight(sceneCustomization),",
            "GroundSnow.hillsDay(sceneCustomization),",
            "dayPhase.dayBlend,",
            ")",
        )
        assertLinesAfter(
            "drawMountainLayer no longer paints the snow under the winter palette",
            code,
            "private fun drawMountainLayer(",
            "mountainPaint.setColourWithAlpha(",
            "if (sceneCustomization.winterColorsEnabled) {",
            "if (seedSalt == EffectId.MOUNTAINS_BACK) GroundSnow.backMountains(frameSnowColour) else frameSnowColour",
            "} else {",
            "blendColor(config.colorNight, config.colorDay, dayPhase.dayBlend)",
            "},",
            "255,",
            ")",
        )
        val objects = source("engine/SceneObjectRenderer.kt")
        val drawRoad = objects.substring(objects.indexOf("private fun drawRoad("))
            .let { it.substring(0, it.indexOf("\n    }\n") + 6) }
        assertTrue("drawRoad no longer asks drawsRoad", drawRoad.contains("drawsRoad(layout, customization)"))
        assertTrue("drawRoad no longer paints roadColor", drawRoad.contains("roadColor(dayBlend)"))
    }

    private fun source(path: String): String {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/kotlin/com/paperscrape/livewallpaper/$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("could not locate $path")
    }

    /** [text]'s lines, trimmed, with comment lines, trailing `//` comments and blank lines left out. */
    private fun codeLines(text: String): List<String> =
        text.lines().map { it.trim() }
            .filterNot { it.startsWith("*") || it.startsWith("/*") || it.startsWith("//") }
            .map { it.substringBefore(" //").trim() }
            .filter { it.isNotEmpty() }

    /** After the line [after], the first [expected] line and the ones following it, one after the other, in [lines]. */
    private fun assertLinesAfter(message: String, lines: List<String>, after: String, vararg expected: String) {
        val head = lines.indexOf(after)
        assertTrue("$message: no line `$after`", head >= 0)
        val rest = lines.subList(head + 1, lines.size)
        val at = rest.indexOf(expected.first())
        assertTrue("$message: no line `${expected.first()}` after `$after`", at >= 0)
        assertEquals(message, expected.toList(), rest.subList(at, minOf(rest.size, at + expected.size)))
    }

    private fun report(fails: List<String>) {
        assertTrue(
            "${fails.size} place(s) where the card does not say what the scene does:\n" +
                fails.joinToString("\n") { "  - $it" },
            fails.isEmpty(),
        )
    }

    private companion object {
        /**
         * How far a waterline may miss the band and still count as afloat.
         *
         * `CARD_`, not `LAKE_`: this is a length on the card's own 320x240 canvas, and
         * `UnitFrameTest` resolves a `LAKE_` prefix to the lake sprite's own units.
         */
        const val CARD_WATERLINE_TOLERANCE_UNITS = 1f

        /**
         * How far a car body's last row of ink may miss its floor: a twentieth of a card unit, which
         * is float rounding and not a pixel (the card is 316 px for 320 units on the BV6600).
         */
        const val CARD_FLOOR_TOLERANCE_UNITS = 0.05f
        val WATER_FAMILIES = setOf("SAILBOAT", "DOLPHIN")

        /** R7: every glass mask a building of the neighbourhood can be dealt -- the seven among the houses' too. */
        val GLASS_MASKS: Set<Int> = (NeighbourhoodTable.FAMILIES.values + NeighbourhoodTable.STOREFRONTS.values).flatMap { it.slots }.flatMap { it.options + it.heights }
            .flatMap { piece -> piece.parts.filter { it.role == PartRole.GLASS_MASK } }.map { it.res }.toSet()

        /** R7: the wall masks of every building's pieces, which carry the walls' colour (the cobweb's tint reads it). */
        val WALL_MASKS: Set<Int> = (NeighbourhoodTable.FAMILIES.values + NeighbourhoodTable.STOREFRONTS.values).flatMap { it.slots }.flatMap { it.options + it.heights }
            .flatMap { piece -> piece.parts.filter { it.role == PartRole.WALL_MASK } }.map { it.res }.toSet()

        /** R7: the three leafy crowns, which wear the fall palette under the autumn palette. */
        val CROWNS = setOf("tree_canopy_oak", "tree_canopy_drop", "tree_canopy_poplar")

        /** R7: the card's tinted bodies, and the category whose two colours each one wears. */
        val TINTED_BODIES = mapOf(
            "tree_canopy_oak" to SceneObjectType.TREE,
            "tree_canopy_drop" to SceneObjectType.TREE,
            "tree_canopy_poplar" to SceneObjectType.TREE,
            "snowman_body" to SceneObjectType.SNOWMAN,
            "gift_box" to SceneObjectType.GIFT,
            "penguin_body" to SceneObjectType.PENGUIN,
            "bunny_body" to SceneObjectType.BUNNY,
            "easteregg_shell" to SceneObjectType.EASTER_EGG,
            "pumpkin_body" to SceneObjectType.PUMPKIN,
        )

        private val PROBE_1 = 0xFF000001.toInt()
        private val PROBE_2 = 0xFF000002.toInt()

        private fun ObjectVariantConfig.probed() = copy(colorDay1 = PROBE_1, colorDay2 = PROBE_2)

        /** Every category R7 reads with two day colours no theme has, so `colorFor` at noon names the variant. */
        private val PROBE: SceneCustomization = SceneCustomization.DEFAULT.run {
            copy(
                trees = trees.probed(), cars = cars.probed(), snowmen = snowmen.probed(), gifts = gifts.probed(),
                penguins = penguins.probed(), bunnies = bunnies.probed(), easterEggs = easterEggs.probed(),
                pumpkins = pumpkins.probed(),
            )
        }

        private val VARIANT_SPECS = HashMap<SceneObjectType, List<StaticSceneObject>>()

        /**
         * One instance of each of [type]'s two variants, Color 1 first, told apart by the
         * wallpaper's own coin through `colorFor` -- not by a copy of the coin, which is private
         * to `SceneCustomization.kt` and should stay so.
         */
        fun variantSpecs(type: SceneObjectType): List<StaticSceneObject> = VARIANT_SPECS.getOrPut(type) {
            val byColour = HashMap<Int, StaticSceneObject>()
            var i = 0
            while (byColour.size < 2) {
                val spec = StaticSceneObject(type, depthFraction = 0.5f, tileFractionX = (i + 0.5f) / 1000f)
                byColour.putIfAbsent(PROBE.colorFor(spec, 1f), spec)
                check(++i < 1000) { "no position deals both variants of $type" }
            }
            listOf(byColour.getValue(PROBE_1), byColour.getValue(PROBE_2))
        }

        /** The same, for a car: the coin reads its lane and its start delay. */
        val VARIANT_CARS: List<CarObject> by lazy {
            val byColour = HashMap<Int, CarObject>()
            var i = 0
            while (byColour.size < 2) {
                val car = CarObject(laneYFraction = 0.5f, speedFraction = 0.1f, startDelaySeconds = i.toFloat(), color = 0)
                byColour.putIfAbsent(PROBE.colorFor(car, 1f), car)
                check(++i < 1000) { "no car deals both variants" }
            }
            listOf(byColour.getValue(PROBE_1), byColour.getValue(PROBE_2))
        }

        /** The families whose one job is to be seen: a star or a snowflake is not one of them. */
        val COVERABLE = setOf(
            "TOWER", "RESTAURANT", "SCHOOL", "BAR", "SHOP", "FIRE_STATION", "POLICE_STATION", "HOSPITAL", "HOUSE_LARGE", "HOUSE_SMALL",
            "TREE", "PALM_TREE", "PEOPLE", "CAR", "SAILBOAT", "DOLPHIN",
            "SNOWMAN", "GIFT", "PENGUIN", "BUNNY", "EASTER_EGG", "PUMPKIN",
        )

        private val NAMES: Map<Int, String> = R.drawable::class.java.fields
            .filter { it.type == Int::class.javaPrimitiveType }
            .associate { it.getInt(null) to it.name }

        fun nameOf(resId: Int): String = NAMES[resId] ?: "id$resId"

        private val INK = HashMap<Int, Box?>()

        /** The alpha bounding box of a shipped PNG, in the sprite's own local units. */
        fun inkOf(resId: Int): Box? = INK.getOrPut(resId) {
            val file = File(DRAWABLES, "${nameOf(resId)}.png")
            if (!file.isFile) return@getOrPut null
            val image = ImageIO.read(file) ?: return@getOrPut null
            var left = Int.MAX_VALUE
            var top = Int.MAX_VALUE
            var right = Int.MIN_VALUE
            var bottom = Int.MIN_VALUE
            for (y in 0 until image.height) {
                for (x in 0 until image.width) {
                    if ((image.getRGB(x, y) ushr 24) == 0) continue
                    if (x < left) left = x
                    if (x > right) right = x
                    if (y < top) top = y
                    if (y > bottom) bottom = y
                }
            }
            if (left > right) return@getOrPut null
            val unit = SpriteBlitter.SPRITE_PIXELS_PER_UNIT
            Box(left / unit, top / unit, (right + 1) / unit, (bottom + 1) / unit)
        }

        val DRAWABLES: File by lazy {
            var dir: File? = File(".").absoluteFile
            while (dir != null) {
                for (prefix in listOf("", "app/")) {
                    val candidate = File(dir, "${prefix}src/main/res/drawable-nodpi")
                    if (candidate.isDirectory) return@lazy candidate
                }
                dir = dir.parentFile
            }
            error("could not locate src/main/res/drawable-nodpi")
        }
    }
}
