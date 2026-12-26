package com.paperscrape.livewallpaper.engine

import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **Every one of the seven buildings among the houses keeps its front clear in every place it can stand in**: the 40 %
 * rule and "no trunk or pole across", [ShopFrontVisibilityTest]'s two, measured for the restaurant, the bar, the shop, the
 * school, the fire station, the police station and the hospital in each of the five places of each built-in street as a
 * save holds it (the street with salt 0, [SceneObjectCatalog.layoutFor]: what the gallery saves and a saved built-in theme
 * draws) -- since the dice gives any of the seven to any place ([BuildingDice]), a front that is clear for one building and
 * covered for another is a covered front somebody will see. The stretches of the endless street are held by
 * `EndlessFrontsTest`, which measures the same two rules on them.
 *
 * Each front is the building's own: its ink's wider side and its drawn height, in its own pieces, at the place's metre
 * (`spriteUnitsTall / unitsTall` of the place's family, the renderer's scale). In front of it stand the street's trees
 * and palms -- where the plan stands them, the ones it moved included (`ShopPlanTable`) -- measured as
 * [ShopFrontVisibilityTest] measures them; its houses, each at the tallest shape the dice may give it (decision 141: a
 * house in front of a place only those [SceneObjectCatalog.houseShapeMasks] allows, any other every shape of its size);
 * and the street's nearer places with the widest and tallest of the seven standing in each. Measured declared (the
 * building's family height) and on ink (its drawn height), at the reference viewport; with the trees each street plants,
 * with the palms the Palms switch puts in their places on the ten that plant none, and with the trees it puts back on
 * Beach and Desert.
 */
class StorefrontFrontVisibilityTest : StorefrontFrontVisibilityBase() {
    @Test
    fun `each of the seven buildings keeps both rules in each place of every built-in street`() =
        checkStreets(SceneCustomization.DEFAULT, streets = { true }, expected = 12, label = "STOREFRONT_FRONTS")

    /**
     * And with the Palms switch putting palms in the trees' places on the ten streets that plant
     * none: the plan runs on the layout, before any switch, so the fronts are measured again with the palms
     * standing, as [ShopFrontVisibilityTest] does for the building of each row.
     */
    @Test
    fun `with palms in place of the trees, each of the seven still keeps both rules everywhere`() =
        checkStreets(
            SceneCustomization.DEFAULT.copy(palmsInsteadOfTrees = true), streets = { !it.hasPalmSlots() }, expected = 10,
            label = "STOREFRONT_FRONTS_PALMS",
        )

    /**
     * And the other way round on Beach and Desert, whose palms the switch turns back into trees (decision 37):
     * the plan places the five against both species on all twelve streets.
     */
    @Test
    fun `with trees in place of the palms on Beach and Desert, each of the seven still keeps both rules`() =
        checkStreets(
            SceneCustomization.DEFAULT.copy(palmsEnabled = false), streets = { it.hasPalmSlots() }, expected = 2,
            label = "STOREFRONT_FRONTS_TREES",
        )

    /**
     * The widths the street's places are planned with ([Storefront.halfWidthUnits], typed in `Storefronts.kt`
     * for the planner) are the ones the shipped PNGs measure: a redraw that widens a building fails here
     * until the number moves with it, and the plan with the number ([ShopPlanTableTest]).
     */
    @Test
    fun `the half widths the planner reads are the ones the PNGs measure`() {
        for (storefront in Storefront.ALL) {
            assertEquals("$storefront: half width in piece units", inkHalf(storefront), storefront.halfWidthUnits, 0.01f)
        }
    }
}

/** What [StorefrontFrontVisibilityTest] and [SavedStreetFrontVisibilityTest] share: the streets, the fronts and the occluders they measure. */
abstract class StorefrontFrontVisibilityBase {
    internal val themes = ThemeCatalog.ALL.map { it.id }

    internal val refW = 1080f
    internal val refH = 2340f
    internal val tile = refW * 2f

    internal fun checkStreets(c: SceneCustomization, streets: (SceneObjectLayout) -> Boolean, expected: Int, label: String) {
        val verdict = frontsBroken("saved", c, streets, themes.map { it to SceneObjectCatalog.layoutFor(it, 0xFF8899AA.toInt()) })
        println("$label worst on ink: ${"%.3f".format(verdict.worst)} at ${verdict.worstName}, ${verdict.checked} fronts")
        assertEquals("this test asserted over no front at all", expected * 5 * Storefront.ALL.size, verdict.checked)
        val failures = verdict.failures
        assertTrue("fronts outside the rules: $failures", failures.isEmpty())
    }

    /** What [frontsBroken] found on one street of each theme: the fronts outside the rules, how many it measured, the worst on ink. */
    internal class FrontVerdict(val failures: List<String>, val checked: Int, val worst: Float, val worstName: String)

    /**
     * Both rules for each of the seven buildings in each place of [layouts] (theme to its layout) that [streets] takes,
     * with [c]'s trees and palms, each house at the tallest shape the dice may give it.
     */
    internal fun frontsBroken(
        label: String, c: SceneCustomization, streets: (SceneObjectLayout) -> Boolean, layouts: List<Pair<String, SceneObjectLayout>>,
    ): FrontVerdict {
        var checked = 0
        var worst = 0f
        var worstName = ""
        val failures = mutableListOf<String>()
        for ((themeId, layout) in layouts) {
            if (!streets(layout)) continue
            val masks = SceneObjectCatalog.houseShapeMasks(layout.staticObjects)
            val objects = layout.staticObjects.map { c.palmSpeciesApplied(it, layout.hasPalmSlots()) }
            val places = objects.filter { StorefrontStreet.isPlace(it) }
            assertEquals("$label $themeId: five places among the houses", 5, places.size)
            for (place in places) for (storefront in Storefront.ALL) {
                checked++
                val name = "$label $themeId/${SceneObjectRenderer.variantFor(place)}@%.3f/$storefront".format(place.depthFraction)
                for (onInk in listOf(false, true)) {
                    val coverage = coverage(objects, place, storefront, onInk, masks)
                    if (onInk && coverage > worst) { worst = coverage; worstName = name }
                    if (coverage > 0.40f) failures += "$name ${if (onInk) "on ink" else "declared"} ${"%.1f".format(coverage * 100)}%"
                }
                val f = front(place, storefront, onInk = false)
                val cx = (f[0] + f[2]) / 2f
                val crossers = objects
                    .filter { it.depthFraction > place.depthFraction }
                    .mapNotNull { o -> member(o)?.let { o to wrap(it, cx) } }
                    .filter { (_, b) -> b[2] > f[0] && b[0] < f[2] && b[3] > f[1] && b[1] < f[3] }
                if (crossers.isNotEmpty()) {
                    failures += "$name crossed by " +
                        crossers.joinToString { (o, _) -> "a ${SceneObjectRenderer.variantFor(o)} at x=${o.tileFractionX}" }
                }
            }
        }
        return FrontVerdict(failures, checked, worst, worstName)
    }

    /**
     * A street's row as `themes/street-places-saved-by-v5.23.txt` writes it: a theme a line, `id;places;moved indices;moved x`,
     * each float as its bits in hexadecimal.
     */
    internal fun parsePlans(row: String): Map<String, SceneObjectCatalog.StreetPlan?> {
        val out = LinkedHashMap<String, SceneObjectCatalog.StreetPlan?>()
        for (line in row.split('\n')) {
            if (line.isBlank()) continue
            val f = line.split(';')
            if (f[1] == "-") { out[f[0]] = null; continue }
            fun floats(s: String) = if (s.isEmpty()) FloatArray(0) else s.split(',').map { java.lang.Float.intBitsToFloat(java.lang.Long.parseLong(it, 16).toInt()) }.toFloatArray()
            fun ints(s: String) = if (s.isEmpty()) IntArray(0) else s.split(',').map { it.toInt() }.toIntArray()
            out[f[0]] = SceneObjectCatalog.StreetPlan(floats(f[1]), ints(f[2]), floats(f[3]))
        }
        return out
    }

    // ---- the model, written for this file ------------------------------------------------------

    /** The place's metre: how the renderer scales a piece standing in it. */
    internal fun metre(place: StaticSceneObject): Float {
        val v = SceneObjectRenderer.variantFor(place)
        return v.spriteUnitsTall / NeighbourhoodTable.FAMILIES.getValue(v).unitsTall
    }

    internal fun front(place: StaticSceneObject, storefront: Storefront, onInk: Boolean): FloatArray {
        val s = SceneObjectRenderer.effectiveScaleFor(place, refH) * metre(place)
        val g = refH * SceneSpace.groundYFraction(place.depthFraction)
        val x = place.tileFractionX * tile
        val half = inkHalf(storefront) * s
        val tall = (if (onInk) drawnTall(storefront) else storefront.family.unitsTall) * s
        return floatArrayOf(x - half, g - tall, x + half, g)
    }

    /** The widest and the tallest of the seven in [place]: the body a nearer place puts in front, whoever stands there. */
    internal fun envelope(place: StaticSceneObject, onInk: Boolean): FloatArray {
        val fronts = Storefront.ALL.map { front(place, it, onInk) }
        return floatArrayOf(fronts.minOf { it[0] }, fronts.minOf { it[1] }, fronts.maxOf { it[2] }, fronts.maxOf { it[3] })
    }

    /** How much of [storefront]'s front in [place] is covered; [masks] the shapes the dice may give the houses ([SceneObjectCatalog.houseShapeMasks]). */
    internal fun coverage(
        objects: List<StaticSceneObject>, place: StaticSceneObject, storefront: Storefront, onInk: Boolean, masks: Map<StaticSceneObject, Int>,
    ): Float {
        val f = front(place, storefront, onInk)
        val cx = (f[0] + f[2]) / 2f
        val boxes = objects
            .filter { it !== place && it.depthFraction > place.depthFraction }
            .flatMap { if (StorefrontStreet.isPlace(it)) listOf(envelope(it, onInk)) else occluders(it, masks) }
            .map { wrap(it, cx) }
            .filter { it[2] > f[0] && it[0] < f[2] && it[3] > f[1] && it[1] < f[3] }
        if (boxes.isEmpty()) return 0f
        val n = 160
        var covered = 0
        for (iy in 0 until n) {
            val y = f[1] + (iy + 0.5f) / n * (f[3] - f[1])
            for (ix in 0 until n) {
                val x = f[0] + (ix + 0.5f) / n * (f[2] - f[0])
                if (boxes.any { x >= it[0] && x <= it[2] && y >= it[1] && y <= it[3] }) covered++
            }
        }
        return covered.toFloat() / (n * n)
    }

    internal fun occluders(o: StaticSceneObject, masks: Map<StaticSceneObject, Int>): List<FloatArray> {
        val v = SceneObjectRenderer.variantFor(o)
        val s = SceneObjectRenderer.effectiveScaleFor(o, refH)
        val g = refH * SceneSpace.groundYFraction(o.depthFraction)
        val x = o.tileFractionX * tile
        return when (v) {
            SceneSpace.SceneVariant.TREE -> crowns(treeCrown(o), x, g, s) + floatArrayOf(x - 16f * s, g - 62f * s, x + 16f * s, g)
            SceneSpace.SceneVariant.PALM_TREE -> crowns(SpriteOccluderTable.PALM_CROWN, x, g, s) + floatArrayOf(x - 8f * s, g - 58f * s, x + 13f * s, g)
            // The street's parasol puts nothing in front: none is drawn in the street (decision 137).
            // A house as tall as its family declares, or as it draws where its own deal stands it a storey
            // above: the renderer's deal, by the silhouette the street dealt it.
            SceneSpace.SceneVariant.HOUSE_SMALL, SceneSpace.SceneVariant.HOUSE_LARGE -> {
                val family = NeighbourhoodTable.FAMILIES.getValue(v)
                val half = familyInkHalf(family) * v.spriteUnitsTall / family.unitsTall
                val deal = NeighbourhoodComposer.Deal()
                // The tallest shape the dice may give it (decision 141): those its mask allows, or every one of its size.
                val mask = masks[o] ?: BuildingDice.ALL_FACES
                val shapes = SilhouetteDeal.HOUSES.indices.filter { SilhouetteDeal.HOUSES[it].variant == v }
                var top = 0f
                for ((k, shape) in shapes.withIndex()) {
                    if (mask and (1 shl k) == 0) continue
                    NeighbourhoodComposer.deal(family, o.copy(silhouette = shape), deal)
                    for (i in 0 until deal.size) for (part in deal[i].piece.parts) {
                        if (part.res == 0 || part.role == PartRole.SNOW || part.role == PartRole.LAMP || part.role == PartRole.OCCUPANTS) continue
                        top = maxOf(top, -(deal[i].baseY + part.y))
                    }
                }
                val tall = maxOf(v.spriteUnitsTall, top * v.spriteUnitsTall / family.unitsTall)
                listOf(floatArrayOf(x - half * s, g - tall * s, x + half * s, g))
            }
            else -> emptyList()
        }
    }

    internal fun crowns(family: List<SpriteOccluderTable.InkBox>, x: Float, g: Float, s: Float): List<FloatArray> = family.map { ink ->
        val shrinkX = (ink.contentRight - ink.contentLeft) * (1f - ink.rowMax) / 2f
        val shrinkY = (ink.contentBottom - ink.contentTop) * (1f - ink.columnMax) / 2f
        floatArrayOf(x + (ink.contentLeft + shrinkX) * s, g + (ink.contentTop + shrinkY) * s, x + (ink.contentRight - shrinkX) * s, g + (ink.contentBottom - shrinkY) * s)
    }

    internal fun member(o: StaticSceneObject): FloatArray? {
        val v = SceneObjectRenderer.variantFor(o)
        val s = SceneObjectRenderer.effectiveScaleFor(o, refH)
        val g = refH * SceneSpace.groundYFraction(o.depthFraction)
        val x = o.tileFractionX * tile
        return when (v) {
            SceneSpace.SceneVariant.TREE -> floatArrayOf(x - 16f * s, g - 62f * s, x + 16f * s, g)
            SceneSpace.SceneVariant.PALM_TREE -> floatArrayOf(x - 8f * s, g - 58f * s, x + 13f * s, g)
            else -> null
        }
    }

    internal fun wrap(b: FloatArray, cx: Float): FloatArray {
        val boxCx = (b[0] + b[2]) / 2f
        val rawDx = (boxCx - cx).mod(tile)
        val dx = if (rawDx > tile / 2f) rawDx - tile else rawDx
        val shift = (cx + dx) - boxCx
        return floatArrayOf(b[0] + shift, b[1], b[2] + shift, b[3])
    }

    /** The wider side of [storefront]'s ink in its own piece units: every part's PNG columns, snow, lamps and busts excluded. */
    internal fun inkHalf(storefront: Storefront): Float = familyInkHalf(storefront.family)

    internal fun familyInkHalf(f: BuildingFamily): Float = inkHalfByFamily.getOrPut(f) {
        var left = 0f
        var right = 0f
        for (slot in f.slots) for (piece in slot.options + slot.heights) for (part in piece.parts) {
            if (part.res == 0 || part.role == PartRole.SNOW || part.role == PartRole.LAMP || part.role == PartRole.OCCUPANTS) continue
            val (l, r) = inkColumns(part.res) ?: continue
            left = minOf(left, part.x + l / 3f)
            right = maxOf(right, part.x + r / 3f)
        }
        maxOf(-left, right)
    }

    /** [storefront]'s drawn height in its own piece units: the top of its deal's highest part, snow, lamps and busts excluded. */
    internal fun drawnTall(storefront: Storefront): Float {
        var top = 0f
        for (slot in storefront.family.slots) for (piece in slot.options + slot.heights) for (part in piece.parts) {
            if (part.res == 0 || part.role == PartRole.SNOW || part.role == PartRole.LAMP || part.role == PartRole.OCCUPANTS) continue
            top = maxOf(top, -part.y)
        }
        return top
    }

    internal val names: Map<Int, String> get() = TestFiles.drawableNames

    internal val drawables: File by lazy {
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

    /** The first and one-past-last opaque columns of a sprite, in its PNG's pixels. */
    internal fun inkColumns(res: Int): Pair<Int, Int>? =
        if (inkColumnsByRes.containsKey(res)) inkColumnsByRes[res] else readInkColumns(res).also { inkColumnsByRes[res] = it }

    private fun readInkColumns(res: Int): Pair<Int, Int>? {
        val image = ImageIO.read(File(drawables, "${names.getValue(res)}.png")) ?: return null
        var l = Int.MAX_VALUE
        var r = -1
        for (y in 0 until image.height) for (x in 0 until image.width) {
            if ((image.getRGB(x, y) ushr 24) != 0) { l = minOf(l, x); r = maxOf(r, x + 1) }
        }
        return if (r < 0) null else l to r
    }

    /**
     * The crown drawings one leafy tree shows, re-derived here from its seed: its kind's crown and snow (the oak, the drop or
     * the poplar, [SpriteOccluderTable.TREE_CROWN]'s first three and last three), mirrored where the seed turns it, and the
     * bare branches unturned.
     */
    internal fun treeCrown(o: StaticSceneObject): List<SpriteOccluderTable.InkBox> {
        val seed = (o.tileFractionX * 97f) % 6.28f
        val kind = kotlin.math.floor(seed * 7.13f).let { seed * 7.13f - it }.let { if (it > 0.8f) 2 else if (it > 0.5f) 1 else 0 }
        val turned = (seed * 3.71f + 0.2f).let { it - kotlin.math.floor(it) } > 0.5f
        val t = SpriteOccluderTable.TREE_CROWN
        fun turn(b: SpriteOccluderTable.InkBox) =
            if (!turned) b else SpriteOccluderTable.InkBox(-b.contentRight, b.contentTop, -b.contentLeft, b.contentBottom, b.rowMax, b.columnMax)
        return listOf(turn(t[kind]), turn(t[kind + 4]), t[3])
    }

    /**
     * The PNGs' ink, read once in the test process and shared by every user of this base (the two classes and
     * [SceneObjectCullingTest]'s measure) and all their tests: every front, envelope and house measured reads the same few
     * drawings.
     */
    private companion object {
        val inkColumnsByRes = HashMap<Int, Pair<Int, Int>?>()
        val inkHalfByFamily = HashMap<BuildingFamily, Float>()
    }
}
