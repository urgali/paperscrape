package com.paperscrape.livewallpaper.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * **The buildings a street shows stay the ones it showed** (`DESIGN_NOTES.md` §12, decisions 60 and 169): after the process
 * started again or another theme and back ([SceneStreets]), and with a setting that takes the trees out of the list or puts
 * the street in another order ([SceneObjectRenderer.diceNumbers]). The dice is driven as the renderer drives it, on the
 * streets the themes have, for hours of scroll.
 */
class StreetBuildingsKeptTest {
    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = java.nio.file.Files.createTempDirectory("scene-streets").toFile()
        SceneState.forgetForTest()
        SceneStreets.forgetForTest()
    }

    @After
    fun tearDown() {
        SceneState.forgetForTest()
        SceneStreets.forgetForTest()
        dir.deleteRecursively()
    }

    private class Ob(val slot: Int, val pop: Int, val base: Int, val size: Int, val fx: Float, val scale: Float, val half: Float, val allowed: Int, val depth: Float, val id: String)
    private val W = 720f
    private val H = 1440f
    private val tile = 1440f
    private val small = SilhouetteDeal.HOUSES.count { it.variant == SceneSpace.SceneVariant.HOUSE_SMALL }
    private val large = SilhouetteDeal.HOUSES.count { it.variant == SceneSpace.SceneVariant.HOUSE_LARGE }

    /** The buildings of stretch [c], drawn back to front as the renderer draws them: a tower at the depth the crest gives it. */
    private fun obs(theme: String, seed: Int, c: Int, cust: SceneCustomization): List<Ob> {
        val layout = EndlessStreets.layoutFor(theme, ThemeCatalog.byId(theme).accentColor, SceneSalt.stretchSalt(seed, SceneSalt.LAYER_STREET, c))
        val masks = SceneObjectCatalog.houseShapeMasks(layout.staticObjects)
        val numbers = SceneObjectRenderer.diceNumbers(layout.staticObjects)
        val out = ArrayList<Ob>()
        val base0 = Math.floorMod(c, EndlessStreet.RING) * SceneObjectRenderer.ENDLESS_DICE_HALF * 2
        fun depthOf(s: StaticSceneObject) =
            if (s.type != SceneObjectType.SKYSCRAPER) s.depthFraction
            else EndlessHills.towerDrawnDepth(seed, c, s.depthFraction, s.tileFractionX, cust.hillsVariation, s.scale)
        fun add(number: Int, s: StaticSceneObject, place: Boolean, scale: Float, near: Boolean, depth: Float = s.depthFraction) {
            val v = SceneObjectRenderer.variantFor(s)
            val slot = base0 + (if (near) SceneObjectRenderer.ENDLESS_DICE_HALF else 0) + number
            val h = SceneObjectCatalog.inkHalfWidthUnits(s) * scale
            val al = if (near) BuildingDice.ALL_FACES else masks[s] ?: BuildingDice.ALL_FACES
            val id = "$c/$near/$number"
            when {
                place -> out += Ob(slot, BuildingDice.POP_BUILDINGS, 0, Storefront.ALL.size, s.tileFractionX, scale, h, al, depth, id)
                s.type == SceneObjectType.HOUSE && v == SceneSpace.SceneVariant.HOUSE_SMALL -> out += Ob(slot, BuildingDice.POP_HOUSE_SMALL, 0, small, s.tileFractionX, scale, h, al, depth, id)
                s.type == SceneObjectType.HOUSE && v == SceneSpace.SceneVariant.HOUSE_LARGE -> out += Ob(slot, BuildingDice.POP_HOUSE_LARGE, small, large, s.tileFractionX, scale, h, al, depth, id)
                s.type == SceneObjectType.SKYSCRAPER && v == SceneSpace.SceneVariant.TOWER -> out += Ob(slot, BuildingDice.POP_CROWN, 0, SilhouetteDeal.TOWERS.size, s.tileFractionX, scale, h, al, depth, id)
            }
        }
        layout.staticObjects.withIndex().filter { cust.keepCandidate(it.value, layout.densityScheme) }.sortedBy { depthOf(it.value) }
            .forEach { (o, s) -> add(numbers[o], s, StorefrontStreet.isPlace(s), SceneObjectRenderer.effectiveScaleFor(s, depthOf(s), H), false, depthOf(s)) }
        val plan = SceneObjectCatalog.nearRowOf(layout)
        val nearNumbers = SceneObjectRenderer.diceNumbers(plan.objects.map { it.source })
        plan.objects.withIndex().filter { cust.keepCandidate(it.value.source, layout.densityScheme) }
            .forEach { (o, p) -> add(nearNumbers[o], p.spec, false, SceneObjectRenderer.nearScaleFor(p.spec, H), true) }
        val first = nearNumbers.count { it >= 0 }
        plan.shops.indices.filter { cust.keepCandidate(plan.shopSources[it], layout.densityScheme) }
            .forEach { k -> add(first + k, plan.shops[k], true, SceneObjectRenderer.nearScaleFor(plan.shops[k], H), true) }
        return out
    }

    private fun frame(d: BuildingDice, p: Double, of: (Int) -> List<Ob>, seedOf: (Int) -> Int): Map<String, Int> {
        d.beginFrame()
        val shown = LinkedHashMap<String, Int>()
        val c0 = Math.floor(p / tile).toInt()
        fun xOf(c: Int, o: Ob) = ((c + o.fx) * tile - p).toFloat()
        fun insideAt(x: Float, o: Ob): Boolean {
            val m = SceneObjectRenderer.DICE_INK_MARGIN_UNITS * o.scale
            return x + o.half + m >= 0f && x - o.half - m <= W
        }
        fun showsAt(x: Float, o: Ob) = x + o.half >= 0f && x - o.half <= W
        val all = (c0 - 1..c0 + 1).flatMap { c -> of(c).map { c to it } }.sortedBy { it.second.depth }
            .filter { (c, o) -> SceneObjectRenderer.isHorizontallyVisible(xOf(c, o), SceneObjectRenderer.MAX_OBJECT_HALF_WIDTH_UNITS * o.scale, W) }
        if (d.takenUndrawn) for ((c, o) in all) d.expect(o.slot, c, xOf(c, o), insideAt(xOf(c, o), o), showsAt(xOf(c, o), o))
        for ((c, o) in all) {
            val x = xOf(c, o)
            val inside = insideAt(x, o)
            val sh = showsAt(x, o)
            val v = d.valueFor(o.slot, o.pop, c, o.base, o.size, seedOf(c), x, inside, o.allowed, sh)
            if (sh) shown[o.id + "/" + o.pop] = v
        }
        d.endFrame()
        return shown
    }

    private fun dice() = BuildingDice(SceneObjectRenderer.DICE_SLOTS).also { it.keepOnReturn = true }

    /** A process that ends and one that starts: the file written, everything in memory forgotten, the file read. */
    private fun restart(seed: Int) {
        SceneStreets.write()
        SceneStreets.forgetForTest()
        SceneState.setForTest(seed, 0.0)
        SceneStreets.loadFrom(dir)
    }

    private class Scene(val theme: String, val seed: Int, val at: Double)

    private val scenes = Random(5).let { rnd ->
        listOf("sunset", "winter", "city", "spring").flatMap { t -> List(5) { Scene(t, rnd.nextInt(), (4.0 + rnd.nextDouble() * 16) * 1440.0) } }
    }

    @Test
    fun `the process started again and another theme and back show the same buildings`() {
        var shown = 0
        var rolledAnew = 0
        for (s in scenes) {
            SceneStreets.forgetForTest()
            File(dir, SceneStreets.FILE).delete()
            SceneState.setForTest(s.seed, 0.0)
            SceneStreets.loadFrom(dir)
            val cust = defaultCustomizationFor(s.theme)
            val cache = HashMap<Int, List<Ob>>()
            val of = { c: Int -> cache.getOrPut(c) { obs(s.theme, s.seed, c, cust) } }
            val seedOf = { c: Int -> s.theme.hashCode() xor SceneSalt.stretchSalt(s.seed, SceneSalt.LAYER_STREET, c) }
            val d = dice()
            SceneStreets.recall(s.theme, d)
            var p = 0.0
            while (p < s.at) { frame(d, p, of, seedOf); p += 10.0 }
            val before = frame(d, p, of, seedOf)
            SceneStreets.remember(s.theme, d)
            // Another theme, drawn and kept in between, then this one again.
            val other = dice()
            SceneStreets.recall("halloween", other)
            frame(other, p, of) { 7 }
            SceneStreets.remember("halloween", other)
            val back = dice()
            SceneStreets.recall(s.theme, back)
            assertEquals("${s.theme}, another theme and back", before, frame(back, p, of, seedOf))
            assertEquals("no roll for a building kept", 0, back.rolls)
            restart(s.seed)
            val again = dice()
            SceneStreets.recall(s.theme, again)
            assertEquals("${s.theme}, started again", before, frame(again, p, of, seedOf))
            // And a stretch scrolled in after it rolls as ever: no building on the screen changes under it.
            val on = frame(again, p + 10.0, of, seedOf)
            assertTrue(before.keys.filter { it in on }.all { on[it] == before[it] })
            shown += before.size
            rolledAnew += frame(dice(), p, of, seedOf).let { f -> before.keys.count { f[it] != before[it] } }
        }
        // What the file is for: an empty dice gives another street at the same place.
        assertTrue("of $shown buildings an empty dice changes $rolledAnew", rolledAnew > shown / 2)
    }

    /**
     * The street scrolls on under another theme, then the first comes back: some buildings on the screen are kept, the others
     * new to it, and no two of the seven stand on it together, whichever is drawn first (decision 60).
     */
    @Test
    fun `back after the street has scrolled on, the buildings new to the screen are none of those kept on it`() {
        var mixed = 0
        val wrong = ArrayList<String>()
        for (s in scenes) {
            val cust = defaultCustomizationFor(s.theme)
            val cache = HashMap<Int, List<Ob>>()
            val of = { c: Int -> cache.getOrPut(c) { obs(s.theme, s.seed, c, cust) } }
            val seedOf = { c: Int -> s.theme.hashCode() xor SceneSalt.stretchSalt(s.seed, SceneSalt.LAYER_STREET, c) }
            val d = dice()
            var p = s.at - 3 * 1440.0
            while (p < s.at) { frame(d, p, of, seedOf); p += 10.0 }
            val into = IntArray(SceneStreets.BUILDINGS * SceneStreets.NUMBERS)
            val n = d.keep(into)
            for (on in 1..30) {
                val back = dice()
                back.take(into, n)
                val places = frame(back, p + on * 60.0, of, seedOf).filterKeys { it.endsWith("/" + BuildingDice.POP_BUILDINGS) }.values
                if (back.rolls > 0 && places.size > 1) mixed++
                if (places.distinct().size != places.size) wrong += "${s.theme}, ${on * 60} px on: $places"
                assertFalse("told once", back.takenUndrawn)
            }
        }
        assertEquals("${wrong.size} of $mixed", emptyList<String>(), wrong.take(10))
        assertTrue("screens with buildings new to them $mixed", mixed > 200)
    }

    @Test
    fun `the trees taken out and the crest moved change no building on the screen`() {
        var reordered = 0
        for (s in scenes) {
            val def = defaultCustomizationFor(s.theme)
            val seedOf = { c: Int -> s.theme.hashCode() xor SceneSalt.stretchSalt(s.seed, SceneSalt.LAYER_STREET, c) }
            val streets = HashMap<Pair<String, Int>, List<Ob>>()
            val variants = mapOf(
                "as it is" to def,
                "no trees" to def.copy(trees = def.trees.copy(visible = false)),
                "fewer trees" to def.copy(trees = def.trees.copy(density = def.trees.density * 0.6f)),
                "no towers" to def.copy(buildings = def.buildings.copy(visible = false)),
                "flat hills" to def.copy(hillsVariation = 0f),
                "high hills" to def.copy(hillsVariation = 1f),
            )
            fun of(name: String) = { c: Int -> streets.getOrPut(name to c) { obs(s.theme, s.seed, c, variants.getValue(name)) } }
            val d = dice()
            var p = s.at - 3 * 1440.0
            while (p < s.at) { frame(d, p, of("as it is"), seedOf); p += 10.0 }
            val before = frame(d, p, of("as it is"), seedOf)
            for (name in variants.keys) {
                val after = frame(d, p, of(name), seedOf)
                // A tower off another crest is a little larger or smaller: one at the edge may come in, all the others stay.
                val moved = name.endsWith("hills")
                assertEquals("${s.theme}, $name", before.filterKeys { it in after }, if (moved) after.filterKeys { it in before } else after)
                if (moved) reordered += (0..20).count { c -> of(name)(c).map { it.id } != of("as it is")(c).map { it.id } }
                assertEquals("${s.theme}, back from $name", before, frame(d, p, of("as it is"), seedOf))
            }
        }
        assertTrue("stretches the hills put in another order: $reordered", reordered > 0)
    }

    /** The numbers are the row's own, of its buildings alone, and every stretch's fit the dice and the arrays that keep them. */
    @Test
    fun `every building has a number of its own, within the stretch's slots`() {
        var most = 0
        for (theme in ThemeCatalog.ALL) for (c in 0 until 40) {
            val layout = EndlessStreets.layoutFor(theme.id, theme.accentColor, SceneSalt.stretchSalt(9, SceneSalt.LAYER_STREET, c))
            val plan = SceneObjectCatalog.nearRowOf(layout)
            val street = SceneObjectRenderer.diceNumbers(layout.staticObjects)
            val near = SceneObjectRenderer.diceNumbers(plan.objects.map { it.source })
            for ((objects, numbers) in listOf(layout.staticObjects to street, plan.objects.map { it.source } to near)) {
                assertEquals((0 until numbers.count { it >= 0 }).toList(), numbers.filter { it >= 0 })
                for (i in objects.indices) {
                    val building = objects[i].type == SceneObjectType.HOUSE || objects[i].type == SceneObjectType.SKYSCRAPER || StorefrontStreet.isPlace(objects[i])
                    assertEquals(building, numbers[i] >= 0)
                }
            }
            most = maxOf(most, street.count { it >= 0 } + near.count { it >= 0 } + plan.shops.size)
        }
        assertTrue("$most buildings in a stretch", most in 1..SceneObjectRenderer.ENDLESS_DICE_HALF && most * EndlessStreet.RING <= SceneStreets.BUILDINGS)
    }

    private fun drawnWith(value: Int): BuildingDice = dice().also {
        it.take(intArrayOf(3, 0, BuildingDice.POP_CROWN, value), 1)
    }

    /** A slot kept for a stretch whose place in the ring another now has: its old building is not coming, and holds no face. */
    @Test
    fun `a building kept for another stretch takes no face from those rolled before it`() {
        val faces = (0 until 60).map { seed ->
            fun rolled(d: BuildingDice): Int {
                d.beginFrame()
                d.expect(3, EndlessStreet.RING, 0f, onScreen = true, drawingShows = true)
                return d.valueFor(5, BuildingDice.POP_CROWN, 0, 0, 2, seed, 100f, true)
            }
            rolled(dice()).also { assertEquals("seed $seed", it, rolled(drawnWith(1))) }
        }
        assertEquals("both faces rolled", setOf(0, 1), faces.toSet())
    }

    private fun kept(theme: String): List<Int> {
        val d = dice()
        SceneStreets.recall(theme, d)
        val into = IntArray(SceneStreets.BUILDINGS * SceneStreets.NUMBERS)
        return into.take(d.keep(into) * SceneStreets.NUMBERS)
    }

    @Test
    fun `the last sixteen themes are kept, and a street never drawn puts none out`() {
        SceneState.setForTest(5, 0.0)
        SceneStreets.loadFrom(dir)
        val themes = (0..SceneStreets.THEMES).map { "custom:$it" }
        for ((i, t) in themes.withIndex()) SceneStreets.remember(t, drawnWith(i))
        // The first, drawn again: the second is now the one drawn longest ago.
        SceneStreets.recall(themes[0], dice())
        // Every start makes the default theme's street, and may never draw it.
        repeat(3) { SceneStreets.recall("sunset", dice()) }
        restart(5)
        assertEquals(emptyList<Int>(), kept(themes[1]))
        for ((i, t) in themes.withIndex().filter { it.index != 1 }) assertEquals(t, listOf(3, 0, BuildingDice.POP_CROWN, i), kept(t))
    }

    @Test
    fun `the file is written only when a building changed, and one of another scene or unreadable gives nothing`() {
        SceneState.setForTest(5, 0.0)
        SceneStreets.loadFrom(dir)
        val file = File(dir, SceneStreets.FILE)
        SceneStreets.write()
        assertFalse("nothing to keep yet", file.exists())
        SceneStreets.remember("sunset", drawnWith(1))
        SceneStreets.write()
        assertEquals("seed=5\n${"sunset".hashCode()}=3,0,4,1\n", file.readText())
        assertTrue(file.delete())
        SceneStreets.remember("sunset", drawnWith(1))
        SceneStreets.write()
        assertFalse("the same buildings are not written again", file.exists())
        // A write that fails is not counted: the next one writes.
        val tmp = File(dir, SceneStreets.FILE + ".tmp")
        assertTrue(tmp.mkdir())
        SceneStreets.remember("sunset", drawnWith(0))
        SceneStreets.write()
        assertFalse(file.exists())
        assertTrue(tmp.delete())
        SceneStreets.write()
        assertEquals("seed=5\n${"sunset".hashCode()}=3,0,4,0\n", file.readText())
        val key = "sunset".hashCode()
        for (text in listOf("", "seed=6\n$key=3,0,4,1\n", "seed=5\n$key=3,0,4\n", "seed=5\n$key=3,0,4,x\n", "seed=5\nx=3,0,4,1\n", "seed=5\n$key=\n", "$key=3,0,4,1\n")) {
            SceneStreets.forgetForTest()
            file.writeText(text)
            SceneStreets.loadFrom(dir)
            assertEquals(text, emptyList<Int>(), kept("sunset"))
        }
        // A slot, a value or a population that cannot be is not shown: the dice rolls.
        for (text in listOf("9999,0,4,1", "-1,0,4,1", "3,0,4,-1", "3,0,4,77", "3,0,1,1")) {
            SceneStreets.forgetForTest()
            file.writeText("seed=5\n$key=$text\n")
            SceneStreets.loadFrom(dir)
            val d = dice()
            SceneStreets.recall("sunset", d)
            d.beginFrame()
            assertTrue(text, d.valueFor(3, BuildingDice.POP_CROWN, 0, 0, 2, 11, 0f, true) in 0..1)
            assertEquals(text, 1, d.rolls)
        }
    }

    /** The renderer hands the buildings over wherever it hands the place, and a new street takes its own: read off its source. */
    @Test
    fun `the renderer keeps the buildings with the place, the picker's preview neither`() {
        val lines = TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/engine/PaperRenderer.kt").readLines().map { it.trim() }
        val body = lines.drop(lines.indexOf("private fun keepScene() {") + 1).takeWhile { it != "}" }
        assertEquals(
            listOf(
                "if (!keepsScene) return",
                "objectRenderer.endless?.let { SceneStreets.remember(objectRendererThemeId, objectRenderer.endlessDice) }",
                "SceneState.save(continuousScrollAccum)",
            ),
            body,
        )
        assertEquals("the place saved nowhere else", 1, lines.count { it.contains("SceneState.save(") })
        assertEquals("every 30 s, hidden, the strength changed, the theme changed", 4, lines.count { it == "keepScene()" })
        assertTrue("if (keepsScene) SceneState.shownStretch = SceneState.stretchAt(scrollProgress, parallax.toDouble())" in lines)
        val street = TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/engine/SceneObjectRenderer.kt").readLines().map { it.trim() }
        val told = street.indexOf("if (endlessDice.takenUndrawn && geom.tileWidth > 0f) for (j in 0 until n) e.child(j).endlessExpect(geom, e.copy(j), screenWidth, screenHeight)")
        val from = street.indexOf("endlessDice.beginFrame()")
        assertTrue("told where the kept ones stand, before anything is drawn", told in from until from + street.drop(from).indexOf("while (true) {"))
        assertEquals("SceneStreets.recall(theme.id, r.endlessDice)", lines[lines.indexOfFirst { it.startsWith("r.endless = EndlessStreet(") } + 1])
        val service = TestFiles.locate("src/main/kotlin/com/paperscrape/livewallpaper/engine/PaperWallpaperService.kt").readLines().map { it.trim() }
        assertEquals(1, service.count { it == "keepsScene = !isPreview" })
    }
}
