package com.paperscrape.livewallpaper.engine

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The distant houses on the mountains (`DESIGN_NOTES.md` §12, decision 52): off as every theme ships, and when on **a
 * village on each mountain** ([DistantVillage]) set into the slope of the round mountain the wallpaper and the card draw
 * ([PaperMountain], [DistantHouses.surfaceY]): two to six houses by the amount, a church from three houses up, every top
 * inside the slope by [DistantVillage.INSIDE_PX], drawn far to near by their feet, every detail at two pixels or more.
 * Laid out on the wallpaper's own mountains -- the layer as `PaperRenderer.drawMountainLayer` lays it out, held to its lines
 * below -- and on the gallery card's.
 */
class DistantHousesTest {

    private companion object {
        /**
         * The BV6600's screen, a larger one, the tallest phones' (21:9) and a tablet on its side: the village is laid out
         * from the screen's height.
         */
        val SCREENS = listOf(720f to 1440f, 1080f to 2340f, 1080f to 2520f, 2560f to 1600f)

        /** The mountains as each theme ships them (null), then both layers at 10 to 100 %. */
        val MOUNTAIN_AMOUNTS: List<Float?> = listOf<Float?>(null) + (1..10).map { it / 10f }

        /** The amounts of *Distant houses* the villages are laid out at. */
        val AMOUNTS = listOf(0.01f, 0.25f, 0.5f, 0.75f, 1f)

        /** The scene's seed the mountains are laid out for (decision 148: a scene has one). */
        const val SCENE_SEED = 0x6A1B

        /** The stretches each layer is laid out on (decision 143): the first, its neighbours, one behind and one far on. */
        val STRETCHES = listOf(0, 1, 2, -1, 1000)
    }

    @Test
    fun `every theme ships them off, and data that never knew them reads them off`() {
        for (theme in ThemeCatalog.ALL) {
            val c = defaultCustomizationFor(theme.id)
            assertFalse(theme.id, c.distantHouses.visible)
            assertEquals(theme.id, DistantHousesConfig.STARTING_DENSITY, c.distantHouses.density, 0f)
        }
        val old = JSONObject(defaultCustomizationFor("autumn").toJson().toString()).apply { remove("distantHouses") }
        assertEquals(DistantHousesConfig.OFF, sceneCustomizationFromJson(old).distantHouses)
        val on = defaultCustomizationFor("autumn").copy(distantHouses = DistantHousesConfig(true, 0.73f))
        assertEquals(on.distantHouses, sceneCustomizationFromJson(JSONObject(on.toJson().toString())).distantHouses)
    }

    /**
     * **Their walls' colours** (decision 135): every theme ships *Same colours as Houses* on and the village's own pairs
     * as [DistantHousesConfig.OWN_COLOURS]; a theme file, saved theme or backup without them (the 5.22's) reads the same,
     * and the switch and the pairs round-trip.
     */
    @Test
    fun `every theme ships the walls in the houses' colours, and data without them reads the same`() {
        for (theme in ThemeCatalog.ALL) {
            val c = defaultCustomizationFor(theme.id).distantHouses
            assertTrue(theme.id, c.coloursFromHouses)
            assertEquals(theme.id, DistantHousesConfig.OWN_COLOURS, c.colours)
        }
        val by522 = JSONObject(defaultCustomizationFor("christmas").copy(distantHouses = DistantHousesConfig(true, 1f)).toJson().toString())
        by522.getJSONObject("distantHouses").apply { remove("coloursFromHouses"); remove("colours") }
        val read = sceneCustomizationFromJson(by522).distantHouses
        assertEquals(DistantHousesConfig(true, 1f), read)
        val mine = DistantHousesConfig(
            true, 0.6f, coloursFromHouses = false,
            colours = DistantHousesConfig.OWN_COLOURS.copy(colorDay2 = 0xFF2A6F3E.toInt(), autoMode1 = AutoColorMode.FROM_DAY),
        )
        val on = defaultCustomizationFor("autumn").copy(distantHouses = mine)
        assertEquals(mine, sceneCustomizationFromJson(JSONObject(on.toJson().toString())).distantHouses)
    }

    /**
     * The rule is the village's ([DistantVillage]) and both drawings hand it the same two things: the wallpaper's
     * `drawDistantVillage` and the gallery card's painter pass the theme's Distant houses settings and its houses' pairs,
     * whatever the theme, the snow or the lights (decision 135).
     */
    @Test
    fun `the wallpaper and the card hand the village the same colours`() {
        val draw = drawVillageLines()
        assertEquals("config, sceneCustomization.houses,", draw[draw.indexOf("sceneCustomization.christmasBuildingLightsEnabled,") + 1])
        val card = File(sourceRoot(), "ui/ThemePreview.kt").readText().lines().map { it.trim() }.single { it.startsWith("cardVillage.draw(") }
        assertTrue(card, card.contains("v.christmas, v.walls, v.houseColours,"))
        val mine = DistantHousesConfig(true, 1f, coloursFromHouses = false, colours = DistantHousesConfig.OWN_COLOURS.copy(colorDay1 = 0xFF2A6F3E.toInt()))
        var cards = 0
        for (theme in ThemeCatalog.ALL) {
            for (walls in listOf(DistantHousesConfig(true, 1f), mine)) {
                val c = defaultCustomizationFor(theme.id).copy(distantHouses = walls)
                // A theme whose card shows no mountain has no village to hand anything to.
                val village = ThemePreviewScenes.forTheme(theme, c).peaks.firstNotNullOfOrNull { it.village } ?: continue
                assertEquals(theme.id, walls, village.walls)
                assertEquals(theme.id, c.houses, village.houseColours)
                cards++
            }
        }
        assertTrue("$cards cards with a village", cards >= 16)
    }

    /**
     * **The snow on the roofs** (decision 135): under the winter palette the top [DistantVillage.SNOW_CAP] of every
     * roof and the top [DistantVillage.SPIRE_SNOW_CAP] of the spire in the snow's colour, the roof its own colour under
     * it; without the palette no snow at all. The drawing is the shapes' (the JVM cannot draw them): its lines are held here,
     * the colours in `VillagePaletteTest`, the shapes on the phone in `GlDrawCallTest` and `DiscAgreementTest`.
     */
    @Test
    fun `under the winter palette the snow lies on the top of every roof, and nowhere without it`() {
        val source = File(sourceRoot(), "engine/DistantVillage.kt").readText().lines().map { it.trim() }
        assertEquals("on a house and on the nave", 2, source.count { it == "snowCap(canvas, l - dp, r + dp, t, x[k], t - roofH[k], SNOW_CAP)" })
        assertEquals(1, source.count { it == "snowCap(canvas, tl - dp * 0.5f, tl + tw + dp * 0.5f, towerTop, tl + tw / 2, towerTop - unit * 0.5f, SPIRE_SNOW_CAP)" })
        val cap = source.dropWhile { !it.startsWith("private fun snowCap(") }.take(5)
        assertEquals("no snow without the palette", "if (paletteSnow == NO_SNOW) return", cap[1])
        assertEquals("val y = capEdge(ry, base, share)", cap[2])
        assertEquals("tri(canvas, capEdge(rx, l, share), y, capEdge(rx, r, share), y, rx, ry, paletteSnow)", cap[3])
        // The edge [share] of the way from the ridge down to the eave: half way for a roof, the ridge itself at 0.
        val v = DistantVillage()
        assertEquals(15f, v.capEdge(10f, 20f, DistantVillage.SNOW_CAP), 1e-4f)
        assertEquals(10f, v.capEdge(10f, 20f, 0f), 0f)
        assertEquals(20f, v.capEdge(10f, 20f, 1f), 0f)
        assertEquals(13.5f, v.capEdge(10f, 20f, DistantVillage.SPIRE_SNOW_CAP), 1e-4f)
        assertTrue(DistantVillage.SNOW_CAP in 0.3f..0.7f && DistantVillage.SPIRE_SNOW_CAP in 0.2f..0.5f)
        // The roof under the cap is drawn first, in its own colour.
        val house = source.indexOf("tri(canvas, l - dp, t, r + dp, t, x[k], t - roofH[k], roof)")
        assertEquals("snowCap(canvas, l - dp, r + dp, t, x[k], t - roofH[k], SNOW_CAP)", source[house + 1])
    }

    /**
     * **Each house its own Color**: a house and the church wear the wall and the under-paper of the variant their own coin
     * deals ([DistantVillage.wallVariantOf]), and the coin deals both colours, about half and half.
     */
    @Test
    fun `each house wears Color 1 or Color 2 by its own coin`() {
        val source = File(sourceRoot(), "engine/DistantVillage.kt").readText().lines().map { it.trim() }
        assertEquals("on a house and on the church", 2, source.count { it == "val variant = wallVariantOf(seed, k)" })
        assertEquals(2, source.count { it == "val wall = wallColour[variant]" })
        assertEquals("a house's walls and the nave's", 2, source.count { it == "rect(canvas, l, t, r, foot[k], wall)" })
        assertEquals("the bell tower's", 1, source.count { it == "rect(canvas, tl, towerTop, tl + tw, foot[k], wall)" })
        assertEquals("the church's under-paper", 1, source.count { it == "val under = underColour[variant]" })
        assertEquals("a house's under-paper", 1, source.count { it == "rect(canvas, l + dp, t + dp, r + dp, foot[k] + dp, underColour[variant])" })
        val v = DistantVillage()
        var second = 0; var all = 0
        for (seed in 1..400) for (k in 0 until DistantVillage.MOST) { all++; second += v.wallVariantOf(seed, k) }
        assertTrue("$second of $all wear Color 2", second in (all * 4 / 10)..(all * 6 / 10))
    }

    /** Two houses at the least, six at full, never fewer as the amount rises, on every seed. */
    @Test
    fun `a village holds two to six houses, more as the amount rises`() {
        val amounts = (1..20).map { it / 20f }
        var three = 0
        var seeds = 0
        for (seed in seedsOfEveryMountain()) {
            seeds++
            var last = 0
            for (amount in amounts) {
                val n = DistantVillage.houseCount(amount, seed)
                assertTrue("seed $seed at $amount: $n houses", n in DistantVillage.FEWEST..DistantVillage.MOST)
                assertTrue("seed $seed: fewer houses as the amount rose", n >= last)
                last = n
            }
            assertEquals("seed $seed: six at full", DistantVillage.MOST, DistantVillage.houseCount(1f, seed))
            val least = DistantVillage.houseCount(0.01f, seed)
            assertTrue("seed $seed: $least at the least", least in 2..3)
            if (DistantVillage.houseCount(0.5f, seed) >= 3) three++
        }
        assertTrue("at half most villages have a church: $three of $seeds", three > seeds / 2)
    }

    /** No church under three houses; from three, the back-row house (odd) nearest the middle. */
    @Test
    fun `the church stands from three houses up, in the back row nearest the middle`() {
        assertEquals(-1, DistantVillage.churchOf(2))
        for (n in 3..DistantVillage.MOST) {
            val church = DistantVillage.churchOf(n)
            assertTrue("$n houses: the church $church is a back-row house", church in 0 until n && church % 2 == 1)
            val middle = (n - 1) / 2f
            val nearest = (0 until n).filter { it % 2 == 1 }.minOf { kotlin.math.abs(it - middle) }
            assertEquals("$n houses: the church is the back-row house nearest the middle", nearest, kotlin.math.abs(church - middle), 0f)
        }
    }

    /**
     * **Every top inside the slope, and far to near.** On the wallpaper's own mountains, every theme, its mountains as it
     * ships them and at 10 to 100 %, every screen and every amount: each house's highest point -- ridge, or the church's
     * spire -- stays [DistantVillage.INSIDE_PX] pixels or more under the mountain's outline above its middle, and the
     * village is drawn by its feet, the higher first, so a nearer house is never cut by one behind it.
     */
    @Test
    fun `on the wallpaper every house's top is inside the slope, and the village is drawn far to near`() {
        val village = DistantVillage()
        var houses = 0
        for (theme in ThemeCatalog.ALL) for (mountains in MOUNTAIN_AMOUNTS) for ((w, h) in SCREENS) {
            val px = h / 1440f
            val unit = DistantVillage.UNIT_PX * px
            for (layer in layersOf(theme, mountains, w, h)) for (i in layer.indices) for (amount in AMOUNTS) {
                val seed = layer.seeds[i]
                val n = DistantVillage.houseCount(amount, seed)
                village.layout(layer.cx[i], layer.baseY, layer.width[i], layer.height[i], seed, n, unit, px)
                val what = "${theme.id} ${layer.name} mountain $i, ${w.toInt()}x${h.toInt()}, mountains $mountains, amount $amount"
                houses += checkVillage(village, n, layer.cx[i], layer.baseY, layer.width[i], layer.height[i], unit, px, what, seed)
            }
        }
        println("DISTANT_HOUSES wallpaper: $houses houses laid out")
        assertTrue("no house was laid out", houses > 10_000)
    }

    /**
     * The same on the gallery card, laid out as its painter lays it (`ui/ThemePreview.kt`: the card's mountain, its
     * village's seed, houses and house size, a pixel of the gallery card), every built-in at 30, 50 and 100 %.
     */
    @Test
    fun `on the card every house's top is inside the slope, and the village is drawn far to near`() {
        val village = DistantVillage()
        val px = 1f / ThemePreviewScenes.GALLERY_PX_PER_UNIT
        val base = ThemePreviewScene.HORIZON_UNITS + 2f
        var houses = 0
        for (theme in ThemeCatalog.ALL) for (amount in listOf(0.3f, 0.5f, 1f)) {
            val c0 = defaultCustomizationFor(theme.id)
            val c = c0.copy(
                distantHouses = DistantHousesConfig(true, amount),
                mountainsBack = c0.mountainsBack.copy(visible = true, density = maxOf(c0.mountainsBack.density, 0.5f)),
                mountainsFront = c0.mountainsFront.copy(visible = true, density = maxOf(c0.mountainsFront.density, 0.5f)),
            )
            val peaks = ThemePreviewScenes.forTheme(theme, c).peaks
            // The back layer's four, then the front's five (`ThemePreviewScenes.buildPeaks`).
            assertEquals("${theme.id}: the card's mountains", 9, peaks.size)
            for ((k, peak) in peaks.withIndex()) {
                val v = peak.village!!
                val height = base - peak.peakY
                village.layout(peak.x, base, peak.halfWidth * 2f, height, v.seed, v.houses, v.unit, px)
                houses += checkVillage(village, v.houses, peak.x, base, peak.halfWidth * 2f, height, v.unit, px, "${theme.id} at $amount: card mountain $k", v.seed)
            }
        }
        assertTrue("the card's painter lays the village out as this test does", cardPainterCall().startsWith("cardVillage.layout(peak.x, base, peak.halfWidth * 2f, height, v.seed, v.houses, v.unit, px)"))
        println("DISTANT_HOUSES card: $houses houses laid out")
        assertTrue("no card house was laid out", houses > 100)
    }

    /** The checks of one laid-out village; returns how many houses it holds. */
    private fun checkVillage(
        village: DistantVillage, n: Int, cx: Float, baseY: Float, width: Float, height: Float, unit: Float, px: Float, what: String,
        seed: Int,
    ): Int {
        assertEquals("$what: the houses laid out", n, village.count)
        val half = width / 2f
        val drawn = (0 until n).map { village.drawOrder(it) }
        assertEquals("$what: every house drawn once", (0 until n).toList(), drawn.sorted())
        for (a in 1 until n) {
            assertTrue("$what: a house drawn before one standing higher", village.footOf(drawn[a - 1]) <= village.footOf(drawn[a]))
        }
        for (k in 0 until n) {
            val along = ((village.xOf(k) - cx) / half).coerceIn(-0.95f, 0.95f)
            val surface = DistantHouses.surfaceY(baseY, height, along)
            val top = village.topOf(k, unit)
            assertTrue(
                "$what: house $k's top at $top is within ${DistantVillage.INSIDE_PX} px of the outline at $surface",
                top >= surface + DistantVillage.INSIDE_PX * px - 1e-3f * unit,
            )
            // And over the highest point itself: the church's spire stands over its bell tower, at one end of the nave,
            // where a slope drops the outline lower than over the middle.
            // Worked out here as `drawChurch` draws it, not read from the layout: the tower at the nave's end the seed picks.
            val apexX = if (k != DistantVillage.churchOf(n)) village.xOf(k) else {
                val dp = maxOf(1f, unit / DistantVillage.UNIT_PX)
                val tw = maxOf(3f * px, unit * 0.3f)
                val tl = if (DistantVillage.hash(seed, k, 11) < 0.5f) village.xOf(k) - village.widthOf(k) / 2 - dp
                else village.xOf(k) + village.widthOf(k) / 2 - tw + dp
                tl + tw / 2
            }
            val apexAlong = ((apexX - cx) / half).coerceIn(-0.95f, 0.95f)
            val apexSurface = DistantHouses.surfaceY(baseY, height, apexAlong)
            assertTrue(
                "$what: house $k's highest point at $top is within ${DistantVillage.INSIDE_PX} px of the outline over it at $apexSurface",
                top >= apexSurface + DistantVillage.INSIDE_PX * px - 1e-3f * unit,
            )
        }
        return n
    }

    /** The card painter's line that lays a village out. */
    private fun cardPainterCall(): String =
        File(sourceRoot(), "ui/ThemePreview.kt").readText().lines().map { it.trim() }.single { it.startsWith("cardVillage.layout(") }

    /**
     * One layer of mountains as `PaperRenderer.drawMountainLayer` lays it out across its tile (its numbers are held to the
     * renderer's own lines below): where each present mountain stands, how wide and tall, the seed of its village; on a
     * base line of the hill's solid line -- the lake's top edge when there is water -- the front layer 0.015 below.
     */
    private class Layer(
        val name: String,
        val indices: List<Int>,
        val cx: FloatArray,
        val width: FloatArray,
        val height: FloatArray,
        val seeds: IntArray,
        val baseY: Float,
    )

    /** The two layers of [theme] with its mountains at [mountains] (null: as the theme ships), on a screen [w] x [h]. */
    private fun layersOf(theme: SceneTheme, mountains: Float?, w: Float, h: Float): List<Layer> {
        val c0 = defaultCustomizationFor(theme.id)
        val c = if (mountains == null) c0 else c0.copy(
            mountainsBack = c0.mountainsBack.copy(visible = true, density = mountains),
            mountainsFront = c0.mountainsFront.copy(visible = true, density = mountains),
        )
        val hillTop = SceneSpace.GROUND_SOLID_TOP_Y_FRACTION
        val base = if (c.lake.drawsWater) (h * hillTop - h * 0.16f * c.lake.height.coerceIn(0f, 1f)) / h else hillTop
        val out = mutableListOf<Layer>()
        for ((name, config, salt) in listOf(
            Triple("back", c.mountainsBack, EffectId.MOUNTAINS_BACK),
            Triple("front", c.mountainsFront, EffectId.MOUNTAINS_FRONT),
        )) {
            if (!config.drawsAny) continue
            val front = salt == EffectId.MOUNTAINS_FRONT
            val offset = CandidateThreshold.offsetFor(salt)
            val fallback = CandidateThreshold.fallbackIndexFor(config.density, PaperRenderer.MOUNTAIN_POOL_SIZE, offset)
            // The layer's seed for the scene's seed [SCENE_SEED] (`PaperRenderer.seedFor`, with its sky number), then each
            // stretch of a run its own, salted by its number (decision 143), as `drawMountainLayer` works them out.
            val skyNumber = (SCENE_SEED and 0x3FFFFFF) or 1
            val seed = PaperRenderer.seedFor(theme, salt, skyNumber)
            val layerSalt = if (front) SceneSalt.LAYER_MOUNTAINS_FRONT else SceneSalt.LAYER_MOUNTAINS_BACK
            val n = PaperRenderer.MOUNTAIN_POOL_SIZE
            val indices = (0 until n).filter { CandidateThreshold.isPresent(it, config.density, offset, fallback) }
            val tileWidth = w * 2f
            val peak = h * if (front) 0.105f else 0.15f
            val baseWidth = h * if (front) 0.175f else 0.25f
            for (stretch in STRETCHES) {
                val copySeed = seed xor SceneSalt.stretchSalt(SCENE_SEED, layerSalt, stretch)
                val cx = FloatArray(n); val width = FloatArray(n); val height = FloatArray(n); val seeds = IntArray(n)
                for (i in indices) {
                    val tileFractionX = (i + 0.5f) / n + (CandidateNoise.value(copySeed, i, CandidateNoise.CH_X) - 0.5f) * (1f / n) * 1.0f
                    cx[i] = tileFractionX * tileWidth
                    height[i] = peak * CandidateNoise.range(copySeed, i, CandidateNoise.CH_HEIGHT, 0.75f, 1.25f)
                    width[i] = baseWidth * CandidateNoise.range(copySeed, i, CandidateNoise.CH_WIDTH, 0.75f, 1.25f)
                    seeds[i] = DistantHouses.seedFor(copySeed, i)
                }
                out += Layer("$name stretch $stretch", indices, cx, width, height, seeds, h * (base + if (front) 0.015f else 0f))
            }
        }
        return out
    }

    /** The village seeds of every mountain of every theme's two layers, on every stretch of a run ([STRETCHES]). */
    private fun seedsOfEveryMountain(): List<Int> = ThemeCatalog.ALL.flatMap { theme ->
        listOf(EffectId.MOUNTAINS_BACK, EffectId.MOUNTAINS_FRONT).flatMap { layer ->
            val layerSeed = PaperRenderer.seedFor(theme, layer, (SCENE_SEED and 0x3FFFFFF) or 1)
            val layerSalt = if (layer == EffectId.MOUNTAINS_FRONT) SceneSalt.LAYER_MOUNTAINS_FRONT else SceneSalt.LAYER_MOUNTAINS_BACK
            STRETCHES.flatMap { stretch ->
                val copySeed = layerSeed xor SceneSalt.stretchSalt(SCENE_SEED, layerSalt, stretch)
                (0 until PaperRenderer.MOUNTAIN_POOL_SIZE).map { DistantHouses.seedFor(copySeed, it) }
            }
        }
    }

    /** The layout above is the renderer's: its own lines, read. */
    @Test
    fun `the test's mountains are laid out as the renderer lays them out`() {
        val renderer = File(sourceRoot(), "engine/PaperRenderer.kt").readText()
        val body = renderer.substringAfter("private fun drawMountainLayer(").substringBefore("private fun drawSoftMountain(")
        val lines = body.lines().map { it.trim() }
        // Whole lines, comments aside (a substring passes a changed line).
        for (line in listOf(
            "val layer = if (seedSalt == EffectId.MOUNTAINS_BACK) SceneSalt.LAYER_MOUNTAINS_BACK else SceneSalt.LAYER_MOUNTAINS_FRONT",
            "val copySeed = seed xor SceneSalt.stretchSalt(SceneState.seed, layer, tileOffset - bias)",
            "val tileFractionX = (i + 0.5f) / MOUNTAIN_POOL_SIZE +",
            "(CandidateNoise.value(copySeed, i, CandidateNoise.CH_X) - 0.5f) * (1f / MOUNTAIN_POOL_SIZE) * 1.0f",
            "val width = baseWidth * CandidateNoise.range(copySeed, i, CandidateNoise.CH_WIDTH, 0.75f, 1.25f)",
            "val x = origin + tileFractionX * tileWidth",
            "val height = peakHeight * CandidateNoise.range(copySeed, i, CandidateNoise.CH_HEIGHT, 0.75f, 1.25f)",
            "drawDistantVillage(canvas, x, baseY, width, height, DistantHouses.seedFor(copySeed, i), dayPhase.dayBlend)",
        )) assertTrue("drawMountainLayer has no line `$line`", line in lines)
        assertTrue(renderer.lines().map { it.trim() }.contains("private val skyNumber: Int get() = (SceneState.seed and 0x3FFFFFF) or 1"))
        assertTrue(renderer.lines().map { it.trim() }.contains("theme.id.hashCode() xor (effectOrdinal * -0x61c88647) xor SceneSalt.skySalt(skyNumber)"))
        assertTrue(renderer.contains("peakHeightFraction = 0.15f, widthOfHeightFraction = 0.25f"))
        assertTrue(renderer.contains("baseYFraction = effectiveBaseYFraction + 0.015f, peakHeightFraction = 0.105f, widthOfHeightFraction = 0.175f"))
        assertTrue(renderer.contains("val bandHeight = screenHeight * LakeParasols.LAKE_BAND_MAX_HEIGHT_FRACTION * lake.height.coerceIn(0f, 1f)"))
        assertEquals(0.16f, LakeParasols.LAKE_BAND_MAX_HEIGHT_FRACTION)
    }

    /**
     * **The size rule**: a house's unit is [DistantVillage.UNIT_PX], 14 px on the BV6600's 1440 -- the distant houses'
     * floor ([SceneSpace.distantHousePixelsTall]) -- and grows with the screen's height; smaller than every building of the
     * village in town.
     */
    @Test
    fun `a distant house is the floor's size, 14 px on the BV6600`() {
        val bv6600 = 1440f
        val floor = SceneSpace.distantHousePixelsTall(SceneSpace.DISTANT_HOUSE_FLOOR_Y_FRACTION, bv6600)
        assertEquals(14f, floor, 0.01f)
        assertEquals("the village's unit is the floor's", floor, DistantVillage.UNIT_PX, 0.01f)
        val draw = drawVillageLines()
        assertTrue("val px = screenHeight / 1440f" in draw)
        assertTrue("val unit = DistantVillage.UNIT_PX * px" in draw)
        // And smaller than every building of the village: its farthest house is about 40 px.
        val farthestHouse = SceneSpace.SceneVariant.HOUSE_SMALL.metresTall * SceneSpace.pixelsPerMetre(bv6600) *
            SceneSpace.depthScale(0f)
        assertTrue("$floor against the village's $farthestHouse", floor < farthestHouse / 2f)
    }

    /**
     * **Two pixels**, the floor every drawn detail is held to: a window is at least two pixels and 0.15 of a house's unit
     * (2.1 px on the BV6600), on a house and on the church alike; a roof, which takes the snow under the winter palette,
     * is 0.3 of the unit.
     */
    @Test
    fun `every window and every roof is at least two pixels at the size they are drawn`() {
        val source = File(sourceRoot(), "engine/DistantVillage.kt").readText().lines().map { it.trim() }
        assertEquals("the window's size, on a house and on the church", 2, source.count { it == "val ws = maxOf(2f * px, unit * 0.15f)" })
        assertTrue("a window of ${DistantVillage.UNIT_PX * 0.15f} px at the unit", DistantVillage.UNIT_PX * 0.15f >= 2f)
        assertTrue("roofH[k] = unit * (if (isChurch) 0.34f else 0.3f)" in source)
        assertTrue("a roof of ${DistantVillage.UNIT_PX * 0.3f} px", DistantVillage.UNIT_PX * 0.3f >= 2f)
    }

    @Test
    fun `nothing is drawn while the switch is off or at 0 percent`() {
        assertFalse(DistantHousesConfig(visible = false, density = 1f).drawsAny)
        assertFalse(DistantHousesConfig(visible = true, density = 0f).drawsAny)
        assertTrue(DistantHousesConfig(visible = true, density = 0.01f).drawsAny)
        val draw = drawVillageLines()
        assertTrue(draw.indexOf("if (!config.drawsAny) return") in 0 until draw.indexOfFirst { it.startsWith("distantVillage.layout(") })
    }

    @Test
    fun `the houses on the mountains carry the lights with either range up, and with neither there is nothing to carry them`() {
        val d = SceneCustomization.DEFAULT
        val alone = d.copy(
            houses = d.houses.copy(visible = false), buildings = d.buildings.copy(visible = false), shopsVisible = false, publicsVisible = false,
            distantHouses = DistantHousesConfig(visible = true, density = 0.5f),
        )
        fun hang(front: Boolean, back: Boolean) = DecorationExclusion.buildingLightsHang(
            alone.copy(mountainsFront = d.mountainsFront.copy(visible = front), mountainsBack = d.mountainsBack.copy(visible = back)),
        )
        assertEquals(listOf(true, true, true, false), listOf(hang(true, true), hang(true, false), hang(false, true), hang(false, false)))
    }

    /** `PaperRenderer.drawDistantVillage`'s lines, trimmed. */
    private fun drawVillageLines(): List<String> {
        val renderer = File(sourceRoot(), "engine/PaperRenderer.kt").readText()
        return renderer.substringAfter("private fun drawDistantVillage(").substringBefore("\n    }\n").lines().map { it.trim() }
    }

    private fun repoRoot(): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            if (File(dir, "app/src/main/res/drawable-nodpi").isDirectory) return dir
            dir = dir.parentFile
        }
        error("repository root not found from ${File(".").absolutePath}")
    }

    private fun sourceRoot(): File = File(repoRoot(), "app/src/main/kotlin/com/paperscrape/livewallpaper")
}
