package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import com.paperscrape.livewallpaper.R
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/**
 * **The dice for the houses, the seven buildings in the places and the towers' crowns** ([BuildingDice],
 * decisions 8, 60 and 105): a roll
 * each time a copy comes on the screen, nothing changing while it is seen, never a shape already on the screen while one is
 * free, the street and the near row counted together; two houses alike only where the screen holds more of a size than its
 * shapes, as measured.
 *
 * The class is held directly; the street through the renderer's own copy numbering and cull, on the twelve built-in
 * streets and their near rows, for half an hour of scroll forward and back -- the renderer itself needs a phone, so the
 * slots and populations are the ones its draw loop hands the dice, read off its source as whole lines.
 */
class BuildingDiceTest {

    @Test
    fun `a slot keeps its roll while it is drawn, and rolls again when it comes back`() {
        val dice = BuildingDice(8)
        dice.beginFrame()
        val first = dice.valueFor(0, BuildingDice.POP_HOUSE_SMALL, 3, 0, 9, 42, 0f, true)
        for (frame in 0 until 300) {
            dice.beginFrame()
            assertEquals("frame $frame: changed while seen", first, dice.valueFor(0, BuildingDice.POP_HOUSE_SMALL, 3, 0, 9, 42, 0f, true))
        }
        assertEquals("one roll while seen", 1, dice.rolls)
        // Another copy in the same slot is one come in from the edge: a roll.
        dice.beginFrame()
        dice.valueFor(0, BuildingDice.POP_HOUSE_SMALL, 4, 0, 9, 42, 0f, true)
        assertEquals(2, dice.rolls)
        // A frame not drawn in between: off the screen, so a roll when it comes back, even as the same copy.
        dice.beginFrame()
        dice.beginFrame()
        dice.valueFor(0, BuildingDice.POP_HOUSE_SMALL, 4, 0, 9, 42, 0f, true)
        assertEquals(3, dice.rolls)
        // A catalogue of one has no die.
        dice.beginFrame()
        assertEquals(5, dice.valueFor(1, BuildingDice.POP_CROWN, 0, 5, 1, 42, 100f, true))
        assertEquals(3, dice.rolls)
    }

    /**
     * Decision 145: on the endless street a copy scrolled off and back shows what it showed. Its four stretches share one dice
     * that keeps a slot's value while its copy is the same ([BuildingDice.keepOnReturn]); a stretch's slots are its own while it
     * is among the four (`EndlessStreet.RING`), and a finger moves the street back at most `HILL_PARALLAX` x 2 (the
     * strongest parallax) of a screen, a fraction of a stretch.
     */
    @Test
    fun `on the endless street a copy that comes back shows what it showed`() {
        val dice = BuildingDice(8)
        dice.keepOnReturn = true
        dice.beginFrame()
        val first = dice.valueFor(0, BuildingDice.POP_HOUSE_SMALL, 3, 0, 9, 42, 0f, true)
        for (frame in 0 until 50) {
            dice.beginFrame()
            dice.valueFor(1, BuildingDice.POP_HOUSE_SMALL, 4, 0, 9, 42, 0f, true)
            dice.endFrame()
        }
        dice.beginFrame()
        assertEquals("came back other than it went", first, dice.valueFor(0, BuildingDice.POP_HOUSE_SMALL, 3, 0, 9, 42, 0f, true))
        // Another copy in the slot (a stretch four on) is another stretch: a roll.
        val rolls = dice.rolls
        dice.beginFrame()
        dice.valueFor(0, BuildingDice.POP_HOUSE_SMALL, 7, 0, 9, 42, 0f, true)
        assertEquals(rolls + 1, dice.rolls)
        val endless = sourceOf("EndlessStreet.kt")
        assertEquals("the endless street's dice keeps", 1, endless.count { it.trim() == "owner.endlessDice.keepOnReturn = true" })
        assertEquals("a stretch's slots by its number among four", 1,
            endless.count { it.trim() == "r.endlessDiceBase = Math.floorMod(c, RING) * SceneObjectRenderer.ENDLESS_DICE_HALF * 2" })
        // The hills' shift for the whole swipe at the strongest parallax, in stretches of two screens.
        assertTrue("a finger's reach is under a stretch", PaperRenderer.HILL_PARALLAX * 2f / 2f < 1f)
    }

    /** The lines of the engine's source file [name], found from the module's folder or the repository's. */
    private fun sourceOf(name: String): List<String> {
        val path = "src/main/kotlin/com/paperscrape/livewallpaper/engine/$name"
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val file = File(dir, prefix + path)
                if (file.isFile) return file.readLines()
            }
            dir = dir.parentFile
        }
        error("could not locate $path")
    }

    @Test
    fun `the same history gives the same street, another seed another`() {
        fun street(seed: Int): List<Int> {
            val dice = BuildingDice(16)
            val out = ArrayList<Int>()
            for (frame in 0 until 400) {
                dice.beginFrame()
                // Six slots coming and going, each its own copy number every 50 frames.
                for (slot in 0 until 6) {
                    if ((frame / 25 + slot) % 3 == 0) continue
                    out += dice.valueFor(slot, BuildingDice.POP_BUILDINGS, frame / 50 + slot, 0, Storefront.ALL.size, seed, slot * 100f, true)
                }
            }
            return out
        }
        assertEquals(street(7), street(7))
        assertNotEquals(street(7), street(8))
    }

    @Test
    fun `never a value already on the screen while the catalogue has one free, the least seen when it has not`() {
        for (seed in listOf(0, 1, -7, 99, "autumn".hashCode(), Int.MAX_VALUE)) {
            for (size in 2..9) {
                val dice = BuildingDice(32)
                val slots = 12
                for (frame in 0 until 600) {
                    dice.beginFrame()
                    // A slot a frame leaves and comes back with a new copy; the others stay.
                    val away = frame % slots
                    val values = ArrayList<Int>()
                    for (slot in 0 until slots) {
                        if (slot == away) continue
                        values += dice.valueFor(slot, BuildingDice.POP_HOUSE_LARGE, frame, 10, size, seed, slot * 100f, true) - 10
                    }
                    assertTrue(values.all { it in 0 until size })
                    if (frame >= slots) {
                        val counts = IntArray(size)
                        for (v in values) counts[v]++
                        // Two frames' worth of slots are "on the screen" for a roll: the spread stays within two.
                        assertTrue("seed $seed size $size frame $frame: ${counts.toList()}", counts.max() - counts.min() <= 2)
                        if (values.size <= size) assertEquals("seed $seed size $size frame $frame: twins", values.size, values.toSet().size)
                    }
                }
            }
        }
        // Two populations never count each other: the same face in two populations is no twin.
        val dice = BuildingDice(4)
        dice.beginFrame()
        val a = dice.valueFor(0, BuildingDice.POP_HOUSE_SMALL, 0, 0, 2, 5, 0f, true)
        val b = dice.valueFor(1, BuildingDice.POP_CROWN, 0, 0, 2, 5, 100f, true)
        val c = dice.valueFor(2, BuildingDice.POP_HOUSE_SMALL, 0, 0, 2, 5, 200f, true)
        assertNotEquals(a, c)
        assertTrue(b in 0..1)
    }

    /**
     * A house in front of a place rolls only among the shapes it is allowed (decision 141): over many entries and copies, and
     * with every other slot of its population holding the allowed ones, it never shows one outside them.
     */
    @Test
    fun `a slot keeps to its allowed faces, even when they are all on the screen`() {
        val allowed = 0b0010_0110
        // Alone: over its comings in, every allowed face and none other.
        val alone = BuildingDice(8)
        val seen = HashSet<Int>()
        for (frame in 0 until 600) {
            alone.beginFrame()
            seen += alone.valueFor(0, BuildingDice.POP_HOUSE_LARGE, frame / 7, 10, 6, 9, 0f, true, allowed)
            alone.endFrame()
        }
        assertEquals("every allowed face comes up, and only those", setOf(11, 12, 15), seen)
        // With the rest of its population on the screen holding every face, still only its own.
        val dice = BuildingDice(8)
        for (frame in 0 until 600) {
            dice.beginFrame()
            for (slot in 1..6) dice.valueFor(slot, BuildingDice.POP_HOUSE_LARGE, 0, 10, 6, 9, slot * 100f, true)
            val v = dice.valueFor(0, BuildingDice.POP_HOUSE_LARGE, frame / 7, 10, 6, 9, 0f, frame % 2 == 0, allowed)
            assertTrue("frame $frame: $v", allowed and (1 shl (v - 10)) != 0)
            dice.endFrame()
            assertTrue("frame $frame: after the frame's end", allowed and (1 shl (dice.current(0) - 10)) != 0)
        }
        val one = BuildingDice(2)
        one.beginFrame()
        assertEquals(14, one.valueFor(0, BuildingDice.POP_HOUSE_SMALL, 0, 10, 6, 3, 0f, true, 0b1_0000))
    }

    /**
     * **A slot held keeps its value only while that value is still one of its faces**: when the faces it may take narrow
     * under it (a new street's masks, decision 141), the same copy seen again rolls among the new ones instead of keeping a
     * shape the gate no longer allows.
     */
    @Test
    fun `a held value no longer allowed is rolled again among the faces allowed now`() {
        val dice = BuildingDice(4)
        dice.beginFrame()
        val held = dice.valueFor(0, BuildingDice.POP_HOUSE_LARGE, 2, 10, 6, 9, 0f, true)
        dice.endFrame()
        val narrowed = BuildingDice.ALL_FACES xor (1 shl (held - 10))
        dice.beginFrame()
        val now = dice.valueFor(0, BuildingDice.POP_HOUSE_LARGE, 2, 10, 6, 9, 0f, true, narrowed)
        assertTrue("held $held, now $now under faces ${Integer.toBinaryString(narrowed and 0b11_1111)}", narrowed and (1 shl (now - 10)) != 0)
        dice.endFrame()
        // Still allowed: kept, no roll.
        val rolls = dice.rolls
        dice.beginFrame()
        assertEquals(now, dice.valueFor(0, BuildingDice.POP_HOUSE_LARGE, 2, 10, 6, 9, 0f, true, narrowed))
        assertEquals(rolls, dice.rolls)
    }

    /**
     * **A held value is kept only among the same faces**: the same slot, copy and population handed other faces (another
     * first face, fewer faces) rolls among those, whatever bit of the allowed set the old value would read.
     */
    @Test
    fun `a held value is rolled again when the slot's faces start elsewhere or are fewer`() {
        for (slot in 0 until 8) {
            val dice = BuildingDice(8)
            dice.beginFrame()
            val held = dice.valueFor(slot, BuildingDice.POP_HOUSE_LARGE, 2, 10, 6, slot * 31 + 5, 0f, true)
            dice.endFrame()
            dice.beginFrame()
            val moved = dice.valueFor(slot, BuildingDice.POP_HOUSE_LARGE, 2, 20, 6, slot * 31 + 5, 0f, true)
            assertTrue("slot $slot: held $held, then $moved among 20 to 25", moved in 20..25)
            dice.endFrame()
            dice.beginFrame()
            val fewer = dice.valueFor(slot, BuildingDice.POP_HOUSE_LARGE, 2, 20, 2, slot * 31 + 5, 0f, true)
            assertTrue("slot $slot: then $fewer among 20 and 21", fewer in 20..21)
            dice.endFrame()
        }
    }

    /**
     * **A slot past the dice's own gives the first face allowed and keeps nothing**: a layout of more objects than the dice
     * holds draws its last ones at their first shape, never past the arrays; the renderer hands the dice -1 past either half
     * of its slots, the street's and the near row's.
     */
    @Test
    fun `a slot past the dice's own takes the first face allowed, and the renderer never hands one past its half`() {
        val dice = BuildingDice(8)
        dice.beginFrame()
        for (slot in listOf(-1, 8, 600)) {
            assertEquals(10, dice.valueFor(slot, BuildingDice.POP_HOUSE_LARGE, 0, 10, 6, 9, 0f, true))
            assertEquals(12, dice.valueFor(slot, BuildingDice.POP_HOUSE_LARGE, 0, 10, 6, 9, 0f, true, 0b10_0100))
        }
        dice.endFrame()
        assertEquals("nothing rolled", 0, dice.rolls)
        val lines = sourceOf("SceneObjectRenderer.kt").map { it.substringBefore("//").trim() }
        val set = lines.filter { it.startsWith("diceSlot = ") }
        assertEquals(listOf(
            "diceSlot = if (r.diceNumber < DICE_SLOTS / 2) r.diceNumber else -1",
            "diceSlot = if (r.diceNumber in 0 until DICE_SLOTS / 2) DICE_SLOTS / 2 + r.diceNumber else -1",
        ), set)
    }

    /**
     * **A copy coming in as one goes out**: at its roll the one going out was drawn the frame before and still counts, so
     * the copy coming in, off the screen, can take the shape of one on it; at the frame's end it rolls again, against what
     * the frame drew, and takes the shape the one going out left.
     */
    @Test
    fun `a copy off the screen that repeats one on it rolls again at the end of the frame`() {
        val dice = BuildingDice(8)
        dice.beginFrame()
        val a = dice.valueFor(0, BuildingDice.POP_HOUSE_SMALL, 0, 0, 2, 11, 0f, true)
        val c = dice.valueFor(1, BuildingDice.POP_HOUSE_SMALL, 0, 0, 2, 11, 700f, true)
        assertNotEquals(a, c)
        dice.endFrame()
        dice.beginFrame()
        assertEquals(a, dice.valueFor(0, BuildingDice.POP_HOUSE_SMALL, 0, 0, 2, 11, 0f, true))
        // Slot 1 has gone out; slot 2 comes in off the screen, beside where slot 1 stood: both shapes are held, so it takes
        // the farther one's, slot 0's.
        val b = dice.valueFor(2, BuildingDice.POP_HOUSE_SMALL, 0, 0, 2, 11, 760f, false)
        assertEquals("at its roll the one going out still counts", a, b)
        dice.endFrame()
        assertEquals("rolled again at the frame's end, to the shape left free", c, dice.current(2))
        assertEquals(1, dice.rolledAgain)
        // A copy on the screen never rolls again.
        dice.beginFrame()
        dice.valueFor(0, BuildingDice.POP_HOUSE_SMALL, 0, 0, 2, 11, 0f, true)
        dice.valueFor(3, BuildingDice.POP_HOUSE_SMALL, 0, 0, 2, 11, 10f, true)
        dice.valueFor(2, BuildingDice.POP_HOUSE_SMALL, 0, 0, 2, 11, 760f, true)
        val held = (0..3).filter { it != 1 }.map { dice.current(it) }
        dice.endFrame()
        assertEquals(held, (0..3).filter { it != 1 }.map { dice.current(it) })
    }

    /** **Where every shape is held, the one held only off the screen**, before the farther one held on it. */
    @Test
    fun `with no shape free, the one held off the screen before one held on it`() {
        val dice = BuildingDice(8)
        dice.beginFrame()
        val a = dice.valueFor(0, BuildingDice.POP_HOUSE_LARGE, 0, 4, 2, 3, 900f, true)
        val c = dice.valueFor(1, BuildingDice.POP_HOUSE_LARGE, 0, 4, 2, 3, 10f, false)
        assertNotEquals(a, c)
        dice.beginFrame()
        dice.valueFor(0, BuildingDice.POP_HOUSE_LARGE, 0, 4, 2, 3, 900f, true)
        dice.valueFor(1, BuildingDice.POP_HOUSE_LARGE, 0, 4, 2, 3, 10f, false)
        // Slot 0 is the farther, but on the screen: the new one takes slot 1's shape.
        assertEquals(c, dice.valueFor(2, BuildingDice.POP_HOUSE_LARGE, 0, 4, 2, 3, 0f, false))
    }

    /**
     * **How far each house shape's ink reaches either side of its foot**, in its drawing's units, by shape
     * ([SilhouetteDeal.HOUSES]; 0 for the other shapes): read off the PNGs of the parts its deal draws on every street of the
     * twelve (3 px a unit), snow, lamps and the people at the windows left out, the wider side. Apart from the renderer, whose
     * dice measures every shape of a size as wide as the widest and [SceneObjectRenderer.DICE_INK_MARGIN_UNITS] more.
     */
    private val houseInkHalf: FloatArray by lazy {
        val names = R.drawable::class.java.fields.associate { it.getInt(null) to it.name }
        val res = listOf("src/main/res/drawable-nodpi", "app/src/main/res/drawable-nodpi").map(::File).first { it.isDirectory }
        val ink = HashMap<Int, FloatArray>()
        fun inkOf(id: Int): FloatArray = ink.getOrPut(id) {
            val img = ImageIO.read(File(res, names.getValue(id) + ".png"))
            var l = img.width
            var r = -1
            for (x in 0 until img.width) for (y in 0 until img.height) if ((img.getRGB(x, y) ushr 24) > 0) { l = minOf(l, x); r = maxOf(r, x); break }
            floatArrayOf(l / 3f, (r + 1) / 3f)
        }
        val out = FloatArray(SilhouetteDeal.HOUSES.size)
        val deal = NeighbourhoodComposer.Deal()
        for (theme in ThemeCatalog.ALL) for (o in SceneObjectCatalog.layoutFor(theme.id, theme.accentColor).staticObjects) {
            if (o.type != SceneObjectType.HOUSE) continue
            val v = SceneObjectRenderer.variantFor(o)
            if (v != SceneSpace.SceneVariant.HOUSE_SMALL && v != SceneSpace.SceneVariant.HOUSE_LARGE) continue
            val family = NeighbourhoodTable.FAMILIES.getValue(v)
            val metre = v.spriteUnitsTall / family.unitsTall
            for (k in SilhouetteDeal.HOUSES.indices) {
                if (SilhouetteDeal.HOUSES[k].variant != v) continue
                NeighbourhoodComposer.deal(family, o.copy(silhouette = k), deal)
                var left = 0f
                var right = 0f
                for (d in 0 until deal.size) for (part in deal[d].piece.parts) {
                    if (part.res == 0 || part.role == PartRole.SNOW || part.role == PartRole.LAMP || part.role == PartRole.OCCUPANTS) continue
                    val b = inkOf(part.res)
                    left = minOf(left, part.x + b[0])
                    right = maxOf(right, part.x + b[1])
                }
                out[k] = maxOf(out[k], maxOf(-left, right) * metre)
            }
        }
        out
    }

    /**
     * The drawings' widest house of each size is as wide as the renderer's dice measures every house of that size
     * ([SceneObjectCatalog.inkHalfWidthUnits]), within a twentieth of a unit, and no shape is wider: the measure of the screen
     * above reads the same drawings the renderer draws.
     */
    @Test
    fun `each house shape's ink, read off its drawings, is at most the renderer's width and the widest is it`() {
        val layout = SceneObjectCatalog.layoutFor("spring", ThemeCatalog.byId("spring").accentColor).staticObjects
        for (v in listOf(SceneSpace.SceneVariant.HOUSE_SMALL, SceneSpace.SceneVariant.HOUSE_LARGE)) {
            val spec = layout.first { it.type == SceneObjectType.HOUSE && SceneObjectRenderer.variantFor(it) == v }
            val widths = SilhouetteDeal.HOUSES.indices.filter { SilhouetteDeal.HOUSES[it].variant == v }.map { houseInkHalf[it] }
            println("HOUSE_INK $v ${widths.joinToString { "%.2f".format(it) }} against ${SceneObjectCatalog.inkHalfWidthUnits(spec)}")
            assertEquals("$v: the widest", SceneObjectCatalog.inkHalfWidthUnits(spec), widths.max(), 0.05f)
            assertTrue("$v: every shape drawn", widths.all { it > 0f })
        }
    }

    /**
     * One copy drawn in a frame: its slot, key, the value it was drawn with, whether its paper was on the screen by the
     * renderer's measure ([inside], the one the dice is handed) and the x of its foot on the screen.
     */
    private class Draw(val slot: Slot, val key: Long, val value: Int, val inside: Boolean, val cx: Float)

    /** One object the draw loop hands the dice: its slot, its population and catalogue, where it stands and how big. */
    private class Slot(val slot: Int, val pop: Int, val base: Int, val size: Int, val tileFractionX: Float, val scale: Float, val near: Boolean) {
        /** The shapes the renderer lets it take ([SceneObjectCatalog.houseShapeMasks], decision 141), bit `k` for `base + k`. */
        var allowed = BuildingDice.ALL_FACES
        /** How far its paper can reach left and right of its foot on the BV6600's screen, as the renderer measures it. */
        var ink = floatArrayOf(0f, 0f)
        /** How far the widest drawing it can take reaches either side, what stands on it left out (the renderer's `diceShows`). */
        var drawingHalf = 0f
    }

    private fun slotsOf(themeId: String, screenH: Float): List<Slot> {
        val layout = SceneObjectCatalog.layoutFor(themeId, ThemeCatalog.byId(themeId).accentColor)
        val c = defaultCustomizationFor(themeId)
        val places = StorefrontStreet.places(layout)
        val small = SilhouetteDeal.HOUSES.count { it.variant == SceneSpace.SceneVariant.HOUSE_SMALL }
        val large = SilhouetteDeal.HOUSES.count { it.variant == SceneSpace.SceneVariant.HOUSE_LARGE }
        fun slotFor(index: Int, spec: StaticSceneObject, isPlace: Boolean, scale: Float, near: Boolean): Slot? {
            val v = SceneObjectRenderer.variantFor(spec)
            // The renderer's measure of the paper on the screen: the widest shape the dice can give, and the margin.
            val half = (SceneObjectCatalog.inkHalfWidthUnits(spec) + SceneObjectRenderer.DICE_INK_MARGIN_UNITS) * scale
            val ink = floatArrayOf(-half, half)
            val drawingHalf = SceneObjectCatalog.inkHalfWidthUnits(spec) * scale
            return when {
                isPlace -> Slot(index, BuildingDice.POP_BUILDINGS, 0, Storefront.ALL.size, spec.tileFractionX, scale, near)
                spec.type == SceneObjectType.HOUSE && v == SceneSpace.SceneVariant.HOUSE_SMALL ->
                    Slot(index, BuildingDice.POP_HOUSE_SMALL, 0, small, spec.tileFractionX, scale, near)
                spec.type == SceneObjectType.HOUSE && v == SceneSpace.SceneVariant.HOUSE_LARGE ->
                    Slot(index, BuildingDice.POP_HOUSE_LARGE, small, large, spec.tileFractionX, scale, near)
                spec.type == SceneObjectType.SKYSCRAPER && v == SceneSpace.SceneVariant.TOWER ->
                    Slot(index, BuildingDice.POP_CROWN, 0, SilhouetteDeal.TOWERS.size, spec.tileFractionX, scale, near)
                else -> null
            }?.also { it.ink = ink; it.drawingHalf = drawingHalf }
        }
        val street = layout.staticObjects.filter { c.keepCandidate(it, layout.densityScheme) }
        val masks = SceneObjectCatalog.houseShapeMasks(layout.staticObjects)
        val out = ArrayList<Slot>()
        street.forEachIndexed { i, spec ->
            slotFor(i, spec, places.any { it === spec }, SceneObjectRenderer.effectiveScaleFor(spec, screenH), near = false)
                ?.also { it.allowed = masks[spec] ?: BuildingDice.ALL_FACES }?.let(out::add)
        }
        val plan = SceneObjectCatalog.nearRowOf(layout)
        val nearSpecs = plan.objects.filter { c.keepCandidate(it.source, layout.densityScheme) }.map { it.spec to false } +
            plan.shops.indices.filter { k -> c.keepCandidate(plan.shopSources[k], layout.densityScheme) }.map { plan.shops[it] to true }
        nearSpecs.forEachIndexed { i, (spec, isPlace) ->
            slotFor(SceneObjectRenderer.DICE_SLOTS / 2 + i, spec, isPlace, SceneObjectRenderer.nearScaleFor(spec, screenH), near = true)?.let(out::add)
        }
        return out
    }

    /**
     * **Half an hour of the twelve themes**, each on its street as a save holds it (salt 0), on the BV6600's screen, 30 frames a second, the scroll going on a screen in 20
     * seconds and coming back every so often (as a finger does): every copy drawn asks the dice as the draw loop does. While
     * a copy is drawn it keeps its value, but for a roll again at the end of a frame while its paper is off the screen; the
     * seven buildings of the places never twice among the copies drawn; the houses of a size never twice on the screen on a
     * street whose screen never holds more of them than the size has shapes (four small, six large), the street and the
     * near row together; elsewhere a pair comes on the screen only when every shape of its size the house may take is already
     * on it, and stays until one of the two leaves (printed theme by theme); all seven buildings and every shape come by.
     * "On the screen" as the phone draws it: a house kept by its group's switch and density, by its own shape's ink read off
     * its drawings ([houseInkHalf]), not by the renderer's measure the dice is handed; each house rolls among the shapes the
     * renderer lets it take ([SceneObjectCatalog.houseShapeMasks]). A copy changes no more once the renderer's margin of it
     * reaches the screen (its snow, lights or smoke may be on it): a pair whose twin came on the screen after that is the two
     * rules meeting, counted apart and printed; one whose twin was there already, with a shape it may take free, fails.
     */
    @Test
    fun `half an hour of the twelve streets - never two alike while the shapes allow, nothing changes on the screen`() {
        val screenW = 720f
        val screenH = 1440f
        val tileW = screenW * 2f
        val frames = 30 * 60 * 30
        var crownTwins = 0
        var rolls = 0
        // Frames with more of a size of house drawn than it has shapes, and in those the frames with two alike on the screen
        // itself (their paper inside it), the drawn margin left out.
        var crowded = 0
        var crowdedTwinsOnScreen = 0
        var twinsOnScreen = 0
        var framesAll = 0
        var againAtEnd = 0
        val perTheme = StringBuilder()
        var drawnTwins = 0
        // The street a save holds (salt 0) for the whole half hour.
        for (theme in ThemeCatalog.ALL) {
            val slots = slotsOf(theme.id, screenH)
            val dice = BuildingDice(SceneObjectRenderer.DICE_SLOTS)
            val popsSeen = HashMap<Int, Slot>()
            // The renderer's seed: the theme's, its street's salt 0 (`SceneObjectRenderer.themeSeed`).
            val seed = theme.id.hashCode()
            val geom = GroundGeometry(0f, tileW, 0)
            val held = HashMap<Long, Int>()
            val seen = HashMap<Int, HashSet<Int>>()
            val frameDraws = ArrayList<Draw>()
            var themeCrowded = 0
            val crowdedBy = HashMap<Int, Int>()
            val mostBy = HashMap<Int, Int>()
            val sizeBy = HashMap<Int, Int>()
            var themeTwins = 0
            // The pairs that came on the screen: a copy entering it with a face another copy on it shows; of those, the ones
            // made while a face of their size was free on the screen, the frame before or this one.
            var pairsMade = 0
            var pairsAvoidable = 0
            var firstAvoidable = ""
            // A copy can change until the renderer's margin of it reaches the screen (its snow, lights or smoke may be on it):
            // the faces on the screen in the frame before, the last it could change in ([lockShown]). A pair whose twin came on
            // the screen after that is the two rules meeting ("nothing changes on the screen"): counted apart and printed.
            var pairsLocked = 0
            var lockedBefore = HashSet<Long>()
            var lockedNow = HashSet<Long>()
            val lockShown = HashMap<Long, Set<Int>>()
            var drawnPrev = HashSet<Long>()
            var screenBefore = HashMap<Int, HashMap<Long, Int>>()
            var unwrapped = 0.0
            for (frame in 0 until frames) {
                if (frame == 0) {
                    assertTrue("${theme.id}: a place and houses", slots.any { it.pop == BuildingDice.POP_BUILDINGS } && slots.any { it.pop == BuildingDice.POP_HOUSE_SMALL || it.pop == BuildingDice.POP_HOUSE_LARGE })
                    for (s in slots) popsSeen.putIfAbsent(s.pop, s)
                }
                // Forward a screen in 20 s; for 4 s of every 30 back at twice that.
                val t = frame % (30 * 30)
                unwrapped += if (t < 30 * 26) -screenW / (20.0 * 30) else screenW / (10.0 * 30)
                var wrapped = unwrapped % tileW
                if (wrapped > 0.0) wrapped -= tileW
                geom.shiftXWrapped = wrapped.toFloat()
                geom.scrollTileBias = Math.round((unwrapped - wrapped) / tileW).toInt()
                dice.beginFrame()
                val drawn = HashMap<Int, ArrayList<Int>>()
                val onScreen = HashMap<Int, ArrayList<Int>>()
                val now = HashMap<Long, Int>()
                val screenNow = HashMap<Int, HashMap<Long, Int>>()
                val slotOfKey = HashMap<Long, Slot>()
                for (s in slots) {
                    val half = SceneObjectRenderer.MAX_OBJECT_HALF_WIDTH_UNITS * s.scale
                    val x = SceneObjectRenderer.anchorXOf(s.tileFractionX, geom)
                    for (tileIndex in SceneObjectRenderer.firstVisibleTileOffset(x, half, tileW) until SceneObjectRenderer.tileOffsetLimit(x, half, tileW, screenW)) {
                        if (!SceneObjectRenderer.isHorizontallyVisible(x + tileIndex * tileW, half, screenW)) continue
                        val copy = SceneObjectRenderer.copyOf(s.tileFractionX, geom, tileIndex)
                        val cx = x + tileIndex * tileW
                        val inside = cx + s.ink[1] >= 0f && cx + s.ink[0] <= screenW
                        val shows = cx + s.drawingHalf >= 0f && cx - s.drawingHalf <= screenW
                        val v = dice.valueFor(s.slot, s.pop, copy, s.base, s.size, seed, cx, inside, s.allowed, shows)
                        val key = s.slot.toLong() shl 32 or (copy.toLong() and 0xFFFFFFFFL)
                        // The messages here are built only on a failure: a half hour of twelve streets is millions of draws.
                        held[key]?.let { if (it != v) fail("${theme.id} frame $frame: slot ${s.slot} copy $copy changed while drawn: expected $it, drew $v") }
                        frameDraws += Draw(s, key, v, inside, cx)
                    }
                }
                dice.endFrame()
                // What the frame drew and, rolled again at its end, what the next frame draws: a value changed only where
                // the copy's paper was not on the screen.
                for (d in frameDraws) {
                    val v = dice.current(d.slot.slot)
                    if (v != d.value) {
                        assertTrue("${theme.id} frame $frame: slot ${d.slot.slot} rolled again with its paper on the screen", !d.inside)
                        // And by the drawing the frame drew, read off its PNGs: a house seen changes under no measure.
                        if (d.slot.pop == BuildingDice.POP_HOUSE_SMALL || d.slot.pop == BuildingDice.POP_HOUSE_LARGE) {
                            val half = houseInkHalf[d.value] * d.slot.scale
                            assertTrue("${theme.id} frame $frame: slot ${d.slot.slot} changed with its drawing on the screen", d.cx + half <= 0f || d.cx - half >= screenW)
                        }
                        againAtEnd++
                    }
                    now[d.key] = v
                    drawn.getOrPut(d.slot.pop) { ArrayList() } += v
                    // On the screen as the phone draws it: a house by its own shape's ink, read off its drawings; a place and a
                    // tower's crown by the renderer's measure.
                    val seenHalf = if (d.slot.pop == BuildingDice.POP_HOUSE_SMALL || d.slot.pop == BuildingDice.POP_HOUSE_LARGE) houseInkHalf[v] * d.slot.scale else -1f
                    val shownNow = if (seenHalf < 0f) d.inside else d.cx + seenHalf > 0f && d.cx - seenHalf < screenW
                    if (shownNow) onScreen.getOrPut(d.slot.pop) { ArrayList() } += v
                    if (shownNow) screenNow.getOrPut(d.slot.pop) { HashMap() }[d.key] = v
                    if (shownNow) slotOfKey[d.key] = d.slot
                    if (d.inside) lockedNow += d.key
                    if (d.inside && d.key !in lockedBefore) {
                        if (d.key in drawnPrev) lockShown[d.key] = screenBefore[d.slot.pop]?.values?.toHashSet() ?: emptySet() else lockShown.remove(d.key)
                    }
                    seen.getOrPut(d.slot.pop) { HashSet() } += v
                }
                val drawsNow = ArrayList(frameDraws)
                val order = HashMap<Long, Int>()
                drawsNow.forEachIndexed { i, d -> order[d.key] = i }
                frameDraws.clear()
                held.clear()
                held.putAll(now)
                framesAll++
                for ((pop, shown) in screenNow) {
                    if (pop == BuildingDice.POP_CROWN || pop == BuildingDice.POP_BUILDINGS) continue
                    val first = slots.first { it.pop == pop }
                    val before = screenBefore[pop].orEmpty()
                    for ((key, v) in shown) {
                        if (key in before || shown.count { it.value == v } < 2) continue
                        pairsMade++
                        val allowed = slotOfKey.getValue(key).allowed
                        val atLock = lockShown[key]
                        if (atLock != null) {
                            // Its twin's face not on the screen when it could last change: the rules met. On it, and another
                            // face it may take free then: the dice could have changed it.
                            if (v !in atLock) { pairsLocked++; continue }
                            val freeThen = (first.base until first.base + first.size).filter { it !in atLock && allowed and (1 shl (it - first.base)) != 0 }
                            if (freeThen.isNotEmpty()) {
                                pairsAvoidable++
                                if (firstAvoidable.isEmpty()) firstAvoidable = "frame $frame, population $pop, face $v, free then $freeThen"
                            }
                            continue
                        }
                        // Come in with its paper already on the screen (a day's first frame, a scroll back):
                        // Of the copies coming on the screen together with one face, the one rolled last made the pair: the
                        // dice rolls in the order the frame draws.
                        if (shown.any { (k, w) -> k != key && w == v && k !in before && order.getValue(k) > order.getValue(key) }) continue
                        val taken = before.values.toHashSet()
                        for ((k, w) in shown) if (k != key) taken += w
                        // Free: a shape of its size no other house on the screen shows, among those this house may take.
                        val free = (first.base until first.base + first.size).filter { it !in taken && allowed and (1 shl (it - first.base)) != 0 }
                        if (free.isNotEmpty()) {
                            pairsAvoidable++
                            if (firstAvoidable.isEmpty()) firstAvoidable = "frame $frame, population $pop, face $v, free $free, key ${key.shr(32)}; " + drawsNow.filter { it.slot.pop == pop }.joinToString(" | ") { "s${it.slot.slot} v=${now[it.key]} cx=${"%.1f".format(it.cx)} in=${it.inside} dh=${"%.1f".format(it.slot.drawingHalf)} real=${"%.1f".format(houseInkHalf[now[it.key]!!] * it.slot.scale)} al=${it.slot.allowed}" }
                        }
                    }
                }
                screenBefore = screenNow
                val swap = lockedBefore
                lockedBefore = lockedNow
                lockedNow = swap
                lockedNow.clear()
                drawnPrev = HashSet(now.keys)
                var crowdedFrame = false
                var twinFrame = false
                for ((pop, values) in drawn) {
                    val twins = values.size - values.toSet().size
                    val shown = onScreen[pop].orEmpty()
                    val twinsShown = shown.size - shown.toSet().size
                    val size = slots.first { it.pop == pop }.size
                    if (pop == BuildingDice.POP_CROWN) { crownTwins += twinsShown; continue }
                    if (twinsShown > 0) twinFrame = true
                    if (shown.size > size) { crowdedFrame = true; themeCrowded++; crowdedBy[pop] = (crowdedBy[pop] ?: 0) + 1 }
                    mostBy[pop] = maxOf(mostBy[pop] ?: 0, shown.size)
                    sizeBy[pop] = size
                    if (twinsShown > 0) themeTwins++
                    if (twins > 0) drawnTwins++
                    // The seven buildings: never more places drawn than seven, so never two alike, on the screen or off it.
                    if (pop == BuildingDice.POP_BUILDINGS) {
                        if (values.size > size) fail("${theme.id} frame $frame: $values")
                        if (twins != 0) fail("${theme.id} frame $frame: two of the seven alike $values")
                    }
                }
                if (crowdedFrame) crowded++
                if (twinFrame) { twinsOnScreen++; if (crowdedFrame) crowdedTwinsOnScreen++ }
            }
            assertEquals("${theme.id}: all seven buildings came by", Storefront.ALL.indices.toSet(), seen[BuildingDice.POP_BUILDINGS])
            for (s in popsSeen.values.filter { it.pop != BuildingDice.POP_BUILDINGS }) {
                assertEquals("${theme.id}: every shape of population ${s.pop} came by", (s.base until s.base + s.size).toSet(), seen[s.pop])
            }
            // A street whose screen never holds more houses of a size than that size has shapes never shows two alike.
            if (crowdedBy.isEmpty()) assertEquals("${theme.id}: two houses alike on the screen", 0, themeTwins)
            // Where it does, a pair comes on the screen only when every shape of its size is on it: the dice never makes a
            // pair it could avoid (never a shape already on the screen while one is free, decision 60).
            assertEquals("${theme.id}: pairs made with a shape free on the screen, the first at $firstAvoidable", 0, pairsAvoidable)
            rolls += dice.rolls
            perTheme.append("DICE ${theme.id}: frames with more houses of a size on the screen than shapes $themeCrowded, with two alike on it $themeTwins of $frames, pairs coming on it $pairsMade (of them with the twin come on it after the newcomer could no longer change $pairsLocked); by population (most on screen / shapes / frames over): ${mostBy.keys.sorted().joinToString { "$it: ${mostBy[it]}/${sizeBy[it]}/${crowdedBy[it] ?: 0}" }}\n")
        }
        println("DICE half an hour x 12 themes on their streets: $rolls rolls, $againAtEnd rolled again at a frame's end, $framesAll frames, $drawnTwins with two alike drawn (the margin included); frames with more houses of a size drawn than its shapes: $crowded; " +
            "frames with two alike on the screen itself: $twinsOnScreen (of them crowded $crowdedTwinsOnScreen); crown pairs alike on screen (two shapes, allowed): $crownTwins")
        println(perTheme)
    }

    /** The renderer hands the dice what the simulation above hands it: read off its source, whole lines. */
    @Test
    fun `the renderer rolls every copy it draws, in the slots and populations above`() {
        val lines = sourceOf("SceneObjectRenderer.kt").map { it.trim() }
        // The two `diceSlot = ` lines are `a slot past the dice's own takes the first face allowed, ...`'s, whole.
        for (line in listOf(
            "dice.beginFrame()",
            "val shop = Storefront.ALL[dice.valueFor(diceSlot, BuildingDice.POP_BUILDINGS, copy, 0, Storefront.ALL.size, themeSeed, x, diceInside(x, effectiveScale, r), drawingShows = diceShows(x, effectiveScale, r))]",
            "val storefront = Storefront.ALL[dice.valueFor(diceSlot, BuildingDice.POP_BUILDINGS, copy, 0, Storefront.ALL.size, themeSeed, x, diceInside(x, effectiveScale, r), drawingShows = diceShows(x, effectiveScale, r))]",
            "r.spec.type == SceneObjectType.SKYSCRAPER -> BuildingDice.POP_CROWN",
            "r.alternativesBase == 0 -> BuildingDice.POP_HOUSE_SMALL",
            "else -> BuildingDice.POP_HOUSE_LARGE",
            "alternatives[dice.valueFor(diceSlot, pop, copy, r.alternativesBase, alternatives.size, themeSeed, x, diceInside(x, effectiveScale, r), r.allowedShapes, diceShows(x, effectiveScale, r)) - r.alternativesBase]",
            "r.allowedShapes = houseShapeMasks[spec] ?: BuildingDice.ALL_FACES",
            "private val houseShapeMasks: Map<StaticSceneObject, Int> = if (streetDrawnByStretches) emptyMap() else SceneObjectCatalog.houseShapeMasks(layout.staticObjects)",
            ".also(::giveAlternatives)",
            "dice.endFrame()",
            "diceScreenWidth = screenWidth",
            "private val themeSeed = themeId.hashCode() xor SceneSalt.streetSalt(stretchSalt)",
            "val half = r.diceHalfUnits * scale",
            "val half = (r.diceHalfUnits + DICE_INK_MARGIN_UNITS) * scale",
            // The endless scene: the stretches share one dice, each its own slots, rolled once a frame by the scene's renderer.
            "private val dice = diceOverride ?: BuildingDice(DICE_SLOTS)",
            "this.diceSlot = endlessSlot(r, near = false)",
            "this.diceSlot = endlessSlot(r, near = true)",
            "if (r.diceNumber in 0 until ENDLESS_DICE_HALF) endlessDiceBase + (if (near) ENDLESS_DICE_HALF else 0) + r.diceNumber else -1",
            "r.diceNumber = numbers[i]",
            "endlessDice.beginFrame()",
            "endlessDice.endFrame()",
            "drawStaticObject(canvas, r = r, x, groundY, scale, dayBlend, elapsed, copy)",
        )) assertTrue("missing: $line", line in lines)
        assertEquals("one beginFrame, in the draw", 1, lines.count { it == "dice.beginFrame()" })
        assertEquals("one beginFrame of the endless scene", 1, lines.count { it == "endlessDice.beginFrame()" })
        assertEquals("the street's and the near row's lists both", 2, lines.count { it.endsWith(".also(::giveAlternatives)") })
        // A frame starts only where the street is drawn: a hidden wallpaper draws nothing, so its slots stay on screen.
        val draw = lines.joinToString("\n").substringAfter("fun draw(canvas: SceneCanvas, geom: GroundGeometry").substringBefore("private fun drawNearRow(")
        assertTrue(draw.contains("dice.beginFrame()"))
    }
}
