package com.paperscrape.livewallpaper.engine

import android.graphics.RectF
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.paperscrape.livewallpaper.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * When winter is on, everything with a roof wears snow; when it is off, nothing does.
 *
 * ### Why this exists
 *
 * Reading `drawStaticObject`'s branches one by one can confirm that every building type and every
 * plant carries a winter overlay, and it is exactly how a new building type would ship bare: nothing fails when a new variant's draw
 * function simply never mentions `winterColorsEnabled`. This test states the coverage as a rule
 * over [SceneSpace.SceneVariant] itself, so a variant added tomorrow fails here until somebody
 * either gives it snow or writes down why it has none.
 *
 * ### What is asserted
 *
 * The whole pipeline is driven end to end -- real [PaperRenderer], real [SceneObjectRenderer],
 * real stretches of the endless street, only the rasteriser swapped for a recorder -- twice per view: once with
 * `winterColorsEnabled` and once without. Every overlay the winter render blits must be registered to the building or plant
 * drawn just before it and be that one's (above the wall's roofline for a building, on the crown's upper half for a plant),
 * every variant in [SNOW_BY_VARIANT] and every one of the seven buildings of the places must wear its own somewhere in the
 * scans, and the plain render must blit no overlay from [ALL_ROOF_SNOW] at all. Every other variant must be named in [BARE_BY_DESIGN] with its
 * reason, so the enum is partitioned and a new entry lands in neither set -- which is the failure.
 *
 * The origin constants themselves are pinned by [TreeArtworkAlignmentTest] (cap on crown, pixel
 * for pixel) and `PreviewRendererAgreementTest` (renderer and gallery agree); this test pins that
 * the gate and the coverage exist at all, which neither of those can see.
 */
@RunWith(AndroidJUnit4::class)
class BuildingRoofSnowTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    /**
     * Every winter roof overlay the scene owns; the winter-off render may blit none of these.
     *
     * The buildings' half is **read out of [NeighbourhoodTable]** rather than listed, which is
     * what keeps this test honest while a building is a stack of pieces: a roof alternative
     * added tomorrow brings its own drift into this set without anybody remembering to add it,
     * and a building none of whose deals in the scans blits a drift fails [everyBuildingWearsSnowInWinterAndNoneWithoutIt]
     * (one alternative without a drift passes while another deal of its family wears one).
     */
    private val BUILDING_SNOW: Set<Int> = (NeighbourhoodTable.FAMILIES.values + NeighbourhoodTable.STOREFRONTS.values)
        .flatMap { it.slots }
        .flatMap { it.options + it.heights }
        .flatMap { piece -> piece.parts.filter { it.role == PartRole.SNOW }.map { it.res } }
        .toSet()

    /** The snow of the three kinds of leafy tree (decision 126), each on its own crown. */
    private val TREE_SNOW = setOf(
        R.drawable.tree_canopy_oak_snowcap,
        R.drawable.tree_canopy_drop_snowcap,
        R.drawable.tree_canopy_poplar_snowcap,
    )

    private val ALL_ROOF_SNOW = BUILDING_SNOW + TREE_SNOW + setOf(
        R.drawable.tree_fir_snow,
        R.drawable.palmtree_fronds_frost,
    )

    /** The snow a family may wear, and the piece whose blit anchors its roofline. */
    private fun buildingRoofed(variant: SceneSpace.SceneVariant): Roofed = familyRoofed(NeighbourhoodTable.FAMILIES.getValue(variant))

    private fun familyRoofed(family: BuildingFamily, walls: Boolean = false): Roofed {
        val snow = family.slots.flatMap { it.options + it.heights }
            .flatMap { piece -> piece.parts.filter { it.role == PartRole.SNOW }.map { it.res } }
            .toSet()
        // The ground floor (or the tower's body): the first fixed card of the first slot, which
        // every deal of the family places, so it is always on screen to measure against. The
        // tower's body is one of three heights by a coin of its own, so the reference is
        // whichever of the three the deal gave it.
        //
        // **A building among the houses is measured against its walls** (`walls`): the six are one
        // piece each, and the fire station's fixed card holds the lamp over its tower's roof, above the
        // snow on the roof's slopes; each wall mask -- the block's and the tower's -- ends at its roofline.
        val first = family.slots.first()
        val reference = if (walls) {
            (first.options + first.heights).flatMap { piece -> piece.parts.filter { it.role == PartRole.WALL_MASK }.map { it.res } }.toSet()
        } else {
            (first.options + first.heights)
                .map { piece -> piece.parts.first { it.role == PartRole.FIXED }.res }
                .toSet()
        }
        return Roofed(snow, reference, aboveTop = true)
    }

    /**
     * variant -> (its winter overlay, the sprite whose blit defines the roofline reference,
     * whether the overlay must clear the reference's top -- true for a building, whose wall top
     * *is* the roofline -- or merely land on its upper half -- the plants, whose snow lies on
     * tiers and fronds below their own apex).
     */
    private data class Roofed(val snow: Set<Int>, val reference: Set<Int>, val aboveTop: Boolean)

    private val SNOW_BY_VARIANT: Map<SceneSpace.SceneVariant, Roofed> =
        NeighbourhoodTable.FAMILIES.keys.associateWith { buildingRoofed(it) } + mapOf(
            SceneSpace.SceneVariant.TREE to
                Roofed(TREE_SNOW, setOf(R.drawable.tree_trunk_limbs), true),
            SceneSpace.SceneVariant.FIR to
                Roofed(setOf(R.drawable.tree_fir_snow), setOf(R.drawable.tree_fir), false),
            SceneSpace.SceneVariant.PALM_TREE to
                Roofed(setOf(R.drawable.palmtree_fronds_frost), setOf(R.drawable.palmtree_trunk), false),
        )

    /** Roofless by design, each with its reason. */
    private val BARE_BY_DESIGN: Map<SceneSpace.SceneVariant, String> = mapOf(
        SceneSpace.SceneVariant.PARASOL to
            "a parasol in the snow is a contradiction; every winter theme hides them instead",
        SceneSpace.SceneVariant.SNOWMAN to "is snow",
        SceneSpace.SceneVariant.GIFT to "a hand-placed decoration, set out rather than snowed on",
        SceneSpace.SceneVariant.PENGUIN to "an animal, not a structure",
        SceneSpace.SceneVariant.BUNNY to "an animal, not a structure",
        SceneSpace.SceneVariant.EASTER_EGG to "an Easter decoration; no theme shows it in winter",
        SceneSpace.SceneVariant.PUMPKIN to "a Halloween decoration; no theme shows it in winter",
        // The scarecrow: fixed art on a pole, as the pumpkin at its feet.
        SceneSpace.SceneVariant.SCARECROW to "a Halloween decoration; no theme shows it in winter",
    )

    @Test
    fun everyVariantIsEitherSnowedOrNamedBare() {
        for (variant in SceneSpace.SceneVariant.entries) {
            assertTrue(
                "$variant has neither a winter overlay in SNOW_BY_VARIANT nor a stated reason " +
                    "in BARE_BY_DESIGN -- a new variant must choose one before it ships",
                SNOW_BY_VARIANT.containsKey(variant) xor BARE_BY_DESIGN.containsKey(variant),
            )
        }
        assertEquals(
            "the two maps must partition the enum exactly",
            SceneSpace.SceneVariant.entries.size,
            SNOW_BY_VARIANT.size + BARE_BY_DESIGN.size,
        )
    }

    /**
     * **Every building and plant the street shows wears its snow in winter, and nothing wears any without it.** On the
     * endless street (decision 143) each stretch lays out its own street, so what stands is read off what is drawn: the
     * stretches of each scan in [SCANS] are scrolled half a stretch at a time, each view drawn with winter on and with it off.
     * In the winter frame every roof overlay is held to the building or plant drawn just before it -- a building draws its
     * ground floor, then its pieces, then their snow, and a plant its trunk before its crown -- which must be one whose snow it
     * is, the snow above its roofline and over it horizontally; the frame without winter may blit no overlay at all. A place
     * among the houses is told by its walls, whichever of the seven the dice rolled there ([BuildingDice]); the buildings
     * among the houses by their ground floor, the plants by their trunk. Every one of them must have worn its snow somewhere
     * in the scans, or the test names those that never did.
     */
    @Test
    fun everyBuildingWearsSnowInWinterAndNoneWithoutIt() {
        val owners: Map<String, Roofed> =
            SNOW_BY_VARIANT.filterKeys { it !in PLACES }.mapKeys { it.key.name } +
                Storefront.ALL.associate { it.name to familyRoofed(it.family, walls = true) }
        val ownersOf: Map<Int, List<String>> = owners.entries
            .flatMap { (key, roofed) -> roofed.reference.map { it to key } }
            .groupBy({ it.first }, { it.second })
        val snowed = LinkedHashSet<String>()
        var views = 0
        for (scan in SCANS) {
            val goal = scan.goal ?: owners.keys - SCANS.flatMap { it.goal.orEmpty() }.toSet()
            for (view in 0 until MAX_VIEWS) {
                if (snowed.containsAll(goal)) break
                views++
                // X = U + (f + c) T, U = -s W p, T = 2W: the quarter f of stretch c at the screen's middle.
                val offset = ((view / 2 + 0.25f + 0.5f * (view % 2)) * 2f - 0.5f) / PaperRenderer.HILL_PARALLAX
                val label = "${scan.themeId}${if (scan.christmas) " at Christmas" else ""}, view $view"
                val winter = render(scan.themeId, winter = true, christmas = scan.christmas, offset = offset)
                var ref: Blit? = null
                var refOwners = emptyList<String>()
                for (blit in winter) {
                    ownersOf[blit.resId]?.let { ref = blit; refOwners = it }
                    if (blit.resId !in ALL_ROOF_SNOW) continue
                    val under = ref ?: throw AssertionError("$label: ${nameOf(blit.resId)} is drawn before any building or plant")
                    val mine = refOwners.filter { blit.resId in owners.getValue(it).snow }
                    assertTrue(
                        "$label: ${nameOf(blit.resId)} follows ${nameOf(under.resId)} ($refOwners), whose snow it is not",
                        mine.isNotEmpty(),
                    )
                    val roofline = if (owners.getValue(mine.first()).aboveTop) under.rect.top else under.rect.centerY()
                    assertTrue(
                        "$label: ${nameOf(blit.resId)} top ${blit.rect.top} should clear its roofline $roofline " +
                            "(${nameOf(under.resId)}, $mine)",
                        blit.rect.top < roofline,
                    )
                    // Overlap, not containment: a crown is wider than the trunk that anchors it.
                    assertTrue(
                        "$label: ${nameOf(blit.resId)} should lie over its own ${nameOf(under.resId)} horizontally",
                        blit.rect.right > under.rect.left && blit.rect.left < under.rect.right,
                    )
                    snowed += mine
                }
                val stray = render(scan.themeId, winter = false, christmas = scan.christmas, offset = offset)
                    .filter { it.resId in ALL_ROOF_SNOW }
                assertTrue(
                    "$label: winter off must draw no roof snow at all, found ${stray.joinToString { nameOf(it.resId) }}",
                    stray.isEmpty(),
                )
            }
        }
        println("ROOF_SNOW ${snowed.size} of ${owners.size} wore their snow over $views views: $snowed")
        assertEquals("what wore its snow over $views views", owners.keys, snowed.toSet())
    }

    /**
     * A theme scrolled stretch after stretch, until every one of [goal] has worn its snow: the firs stand only at Christmas
     * (a roll of each tree), the palms where the theme plants them; the scan whose goal is null looks for everything else.
     */
    private class Scan(val themeId: String, val christmas: Boolean, val goal: Set<String>?)

    private val SCANS = listOf(
        Scan(THEME, christmas = false, goal = null),
        Scan(THEME, christmas = true, goal = setOf(SceneSpace.SceneVariant.FIR.name)),
        Scan("beach", christmas = false, goal = setOf(SceneSpace.SceneVariant.PALM_TREE.name)),
    )

    /** The places among the houses: each stands any of the seven buildings, told by its walls. */
    private val PLACES = setOf(SceneSpace.SceneVariant.RESTAURANT, SceneSpace.SceneVariant.SCHOOL, SceneSpace.SceneVariant.BAR)

    // ------------------------------------------------------------------ rendering

    private data class Blit(val resId: Int, val rect: RectF)

    /** [themeId] as it ships, scrolled to [offset], winter and the Christmas trimmings on or off: every sprite blit. */
    private fun render(themeId: String, winter: Boolean, christmas: Boolean, offset: Float): List<Blit> {
        val theme = ThemeCatalog.byId(themeId)
        val defaults = defaultCustomizationFor(themeId)
        val customization = defaults.copy(
            winterColorsEnabled = winter,
            fallColorsEnabled = false,
            christmasBuildingLightsEnabled = christmas, christmasTreeLightsEnabled = christmas, christmasFirsEnabled = christmas,
            halloweenEnabled = false,
            houses = defaults.houses.copy(visible = true, density = 1f),
            buildings = defaults.buildings.copy(visible = true, density = 1f),
            trees = defaults.trees.copy(visible = true, density = 1f),
            cars = defaults.cars.copy(visible = false),
            people = defaults.people.copy(visible = false),
        )
        val recorder = SpriteRecordingCanvas()
        val renderer = PaperRenderer(WIDTH, HEIGHT, context)
        renderer.theme = theme
        renderer.sceneCustomization = customization
        renderer.liveWeatherOverride = null
        renderer.homeScreenOffset = offset
        renderer.swipeScrollEnabled = true
        renderer.scrollSpeed = 0f
        renderer.parallaxStrength = 1f
        renderer.draw(recorder, SunPositionCalculator.compute(hour24 = 13f), SceneTime(50.0), 0f)
        return recorder.blits
    }

    private fun nameOf(resId: Int): String = context.resources.getResourceEntryName(resId)

    /**
     * A [SceneCanvas] that rasterises nothing and records every sprite blit in screen space, through the transform it is
     * drawn with ([MatrixTransformRecorder], as `FallingLeafContinuityTest`'s recorder keeps it).
     */
    private class SpriteRecordingCanvas : MatrixTransformRecorder() {
        val blits = mutableListOf<Blit>()

        override fun drawSprite(
            resId: Int,
            source: SpriteSource,
            left: Float,
            top: Float,
            tintColor: Int,
            alpha: Int,
            additive: Boolean,
        ) {
            // SCENE_UNITS art arrives through SpriteBlitter with its 1/3 grid scale already on
            // the canvas, so the rect is built in raw sprite pixels and mapped -- the same
            // convention note FallingLeafContinuityTest's recorder carries.
            val bitmap = source.bitmapFor(resId)
            val rect = RectF(left, top, left + bitmap.width, top + bitmap.height)
            matrix.mapRect(rect)
            blits.add(Blit(resId, rect))
        }
    }

    private companion object {
        /** The theme of the buildings' and the trees' scans. */
        const val THEME = "sunset"

        /** Views a scan may take, two a stretch, before it gives up on what it looks for. */
        const val MAX_VIEWS = 120
        const val WIDTH = 1080
        const val HEIGHT = 2400
    }
}
