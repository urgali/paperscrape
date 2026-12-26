package com.paperscrape.livewallpaper.engine

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * A falling leaf belongs to its tree, not to whatever else happens to be on screen.
 *
 * ### The defect this keeps out
 *
 * Swiping between home pages must not make the autumn scene look rebuilt, with leaves mid-fall
 * jumping to new positions. The clock runs straight through a swipe and the same renderer
 * survives it, so what can break this is the deal: a leaf given to a slot of the frame's
 * visible-crown array -- candidate `i` to crown `i % count` -- moves whenever the parallax
 * carries a tree across a screen edge, because the array reshuffles and **every** leaf goes to a
 * different tree. Each crown derives its leaves from its own stable identity instead.
 *
 * ### What is asserted
 *
 * The whole pipeline is driven end to end -- real [PaperRenderer], real
 * [SceneObjectRenderer], real layout resolution -- and only the rasteriser is swapped for a
 * recorder, so what is measured is what each backend is told to draw, not a re-derivation of the
 * formula. Two renders at the same clock, a step of scroll apart, keep one tree on the screen while
 * another enters or leaves it. Every leaf the staying tree shed in the first render must be drawn at
 * the identical spot, shifted with the street, in the second, because a swipe is precisely "other
 * trees enter and leave the view" and a leaf that moves when that happens is the defect. Under an
 * `i % count` rule the trees on the screen share the pool, and one entering or leaving deals the
 * staying tree's leaves again, so this fails loudly against any slot-based deal -- it is not
 * satisfiable by accident.
 *
 * A leaf is identified in the recording by its signature rather than by paint colour heuristics
 * on pixels: leaves are the only ovals the scene draws with the local rect (-4,-6,4,6). The tree
 * stands a second time in the near row below the road (decision 96), whose leaves fall below the
 * object band: the counts here are the street row's, the leaves above the band's bottom
 * ([streetLeaves]), while the near row is there and sheds too.
 */
@RunWith(AndroidJUnit4::class)
class FallingLeafContinuityTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun aTreesLeavesSurviveAnotherTreeScrollingOffScreen() {
        // The swipe, reduced to its essence: one street of six trees, scrolled a step at a time, several on the screen at once. On the endless street
        // (decision 143) each stretch lays its trees out itself, so which tree stands where is read off the crowns drawn, and
        // every step of the walk that keeps a tree T on the screen is held, whatever the others do: the trees whose leaves the
        // frame deals are those near the screen, in the order they are drawn, so a tree that comes or goes -- on the screen or
        // just beyond its edge -- renumbers the others under a slot-based deal. The walk must see trees both leave and come.
        val layout = WOOD.map { tree(it) }
        var before = renderRecording(layout, offset = 0f)
        var heldSteps = 0
        var leavingSteps = 0
        var enteringSteps = 0
        for (step in 1..SCROLL_STEPS) {
            val after = renderRecording(layout, offset = step * SCROLL_STEP)
            val held = heldAcross(before, after, "step $step")
            if (held != null) {
                heldSteps++
                if (held.first > 0) leavingSteps++
                if (held.second > 0) enteringSteps++
            }
            before = after
        }
        println("LEAF_CONTINUITY over $SCROLL_STEPS steps: $heldSteps held, $leavingSteps with a tree leaving, $enteringSteps with a tree coming")
        assertTrue("no step kept a tree on the screen, with the street moved by the step's shift", heldSteps > 0)
        assertTrue("no step held a tree while another left the screen", leavingSteps > 0)
        assertTrue("no step held a tree while another came on the screen", enteringSteps > 0)
    }

    /**
     * How many trees left and came over the step from [before] to [after], if it keeps a tree T on the screen (null
     * otherwise); for such a step, the assertion a slot-based deal fails, for every such T: every leaf T shed before the
     * step is drawn after it at the identical spot, rigidly shifted -- same candidates, same phases, same fall. Under an
     * `i % count` rule, or any slot-based assignment, a tree that came or went deals T's candidate indices again and the
     * leaves land at other phases of other falls.
     */
    private fun heldAcross(before: Recording, after: Recording, label: String): Pair<Int, Int>? {
        val leavesBefore = streetLeaves(before.leaves)
        val leavesAfter = streetLeaves(after.leaves)
        // The street's shift over the step: the scroll times its parallax (the hills' and the street's) times the strength,
        // a screen's width each. A tree that stays is told by its crown, moved by that shift, never by its leaves, which a
        // broken deal would move.
        val delta = -SCROLL_STEP * PaperRenderer.HILL_PARALLAX * PARALLAX_STRENGTH * WIDTH

        val crownsBefore = streetCrowns(before.crowns)
        val crownsAfter = streetCrowns(after.crowns)
        fun onScreen(r: RectF) = r.right > 0f && r.left < WIDTH
        fun partner(x: Float, crowns: List<RectF>) = crowns.firstOrNull { abs(it.centerX() - x) < 1f }
        val staying = crownsBefore.filter { onScreen(it) && partner(it.centerX() + delta, crownsAfter)?.let(::onScreen) == true }
        val leaving = crownsBefore.count { onScreen(it) && partner(it.centerX() + delta, crownsAfter)?.let(::onScreen) != true }
        val entering = crownsAfter.count { onScreen(it) && partner(it.centerX() - delta, crownsBefore)?.let(::onScreen) != true }

        // Each leaf is its nearest crown's, by x: the crowns of one street stand apart, and a leaf falls under its own.
        val byCrown = leavesBefore.groupBy { leaf -> crownsBefore.minBy { abs(it.centerX() - leaf.x) } }
        // Every tree that stays and sheds whole on the screen after the step is held: which one a slot-based deal renumbers
        // depends on the order the frame draws them in.
        val held = staying.filter { crown ->
            val own = byCrown[crown].orEmpty()
            own.size >= 3 && own.all { it.x + delta in LEAF_MARGIN..WIDTH - LEAF_MARGIN }
        }
        if (held.isEmpty()) return null
        for (t in held) {
            val tLeaves = byCrown.getValue(t)
            assertTrue("$label: a crown sheds a sane number of leaves, got ${tLeaves.size}", tLeaves.size in 3..14)
            for (leaf in tLeaves) {
                assertTrue(
                    "$label: the leaf at (${leaf.x}, ${leaf.y}) of the tree at ${t.centerX()} was dealt again " +
                        "($leaving tree(s) left the screen, $entering came)",
                    leavesAfter.any { abs(it.x - (leaf.x + delta)) < EPSILON && abs(it.y - leaf.y) < EPSILON },
                )
            }
        }
        println("LEAF_CONTINUITY $label: ${held.size} tree(s) kept ${held.sumOf { byCrown.getValue(it).size }} leaves, $leaving left, $entering came, delta $delta")
        return leaving to entering
    }

    /** The street row's crowns: above the object band's bottom, where the near row's never stand. */
    private fun streetCrowns(crowns: List<RectF>): List<RectF> =
        crowns.filter { it.centerY() < SceneSpace.OBJECT_BAND_BOTTOM_Y_FRACTION * HEIGHT }

    /**
     * **Zero leaves drawn on the crown's own paper.**
     *
     * A leaf spawned at the crown's centre spends the first 40 % of its fall inside the canopy --
     * invisible, or a dark blot lying on the foliage. Leaves detach at the bounding box's bottom
     * edge, with a margin covering the oval's own extent, and this drives the real renderer over
     * a whole fall cycle to prove no drawn leaf ever touches the crown: each leaf's disc is mapped back through the
     * transform the crown was drawn with -- its sway's rotation included -- onto the crown's bitmap, and not one opaque
     * pixel of it may lie under the disc. (Its rotated box is larger than its paper: a leaf under a lobe's round
     * bottom corner sits inside the box and off the paper.)
     *
     * ### Where 7.3 comes from
     *
     * It is the leaf's own bounding radius and nothing else: `drawFallingLeaves` draws every leaf
     * as `drawOval(-4,-6,4,6)` **unscaled**, so the furthest any of its pixels sits from the point
     * this recorder captures is `hypot(4,6) = 7.211`, and 7.3 rounds that up. It does not depend
     * on the canopy.
     *
     * The clearance is the spawn point's: `recordLeafSource` detaches a leaf at
     * `groundY + (centre + halfHeight + 4) * scale + 8`, i.e. 4 scene units plus 8 raw pixels
     * under the crown's content bottom, each kind's own ([TreeSpecies.CROWN_BOTTOM_Y]). The box is the crown's paper,
     * measured on its bitmap: the generator leaves a unit of guard round each crown, which is not leaves.
     * 8 px alone already clears 7.21 at any scale, so the property holds by construction rather
     * than by margin -- and the forty samples below still measure it, so a change to the spawn
     * point fails loudly here.
     */
    @Test
    fun noLeafIsEverDrawnOnItsCrownsPaper() {
        // Sample the full fall cycle: the slowest candidate cycles in 1/(0.06*0.7) ~ 23.8 s, so
        // forty samples half a second apart cover every phase of every leaf.
        var leavesSeen = 0
        for (step in 0 until 40) {
            val rec = renderRecording(listOf(tree(T_FRACTION)), atSeconds = 30.0 + step * 0.5)
            assertTrue("no crown recorded at step $step", rec.crowns.isNotEmpty())
            leavesSeen += rec.leaves.size
            for (leaf in rec.leaves) {
                for ((k, paper) in rec.papers.withIndex()) {
                    assertTrue(
                        "at t=${30.0 + step * 0.5}s a leaf at (${leaf.x}, ${leaf.y}) lies on the crown's paper (box ${rec.crowns[k]})",
                        !paper.touches(leaf.x, leaf.y, 7.3f),
                    )
                }
            }
        }
        // The assertion above is vacuous if nothing was drawn, so the fall itself is asserted:
        // forty samples of a shedding crown must produce hundreds of drawn leaves.
        assertTrue("only $leavesSeen leaves drawn across 40 samples", leavesSeen >= 100)
    }

    /** And the property that makes the leaves animate at all: the clock, not the frame, moves them. */
    @Test
    fun leavesMoveWithTheClockNotWithTheFrame() {
        val first = render(listOf(tree(T_FRACTION)))
        val same = render(listOf(tree(T_FRACTION)))
        val later = render(listOf(tree(T_FRACTION)), atSeconds = AT_SECONDS + 1.0)
        assertEquals("same clock, same frame: the effect is stateless", first, same)
        assertTrue(
            "a second later at least one leaf has fallen further",
            first.zip(later).any { (a, b) -> abs(a.y - b.y) > EPSILON },
        )
    }

    /**
     * **No leaf falls from a crown *Halloween* has stripped**: the leafy tree is bare limbs then and the palm dead fronds,
     * and a falling leaf would come down from the air where the leafy crown would be. A tree in leaf and a palm in leaf
     * still shed theirs; stripped, neither sheds one.
     */
    @Test
    fun noLeafFallsFromATreeOrAPalmHalloweenHasStripped() {
        for (type in listOf(SceneObjectType.TREE, SceneObjectType.PALM_TREE)) {
            val layout = listOf(StaticSceneObject(type, TREE_DEPTH, T_FRACTION))
            val inLeaf = renderRecording(layout).leaves
            assertTrue("a $type in leaf shed no leaf: the check below would be about nothing", inLeaf.isNotEmpty())
            val stripped = renderRecording(layout, customise = { it.copy(halloweenEnabled = true) }).leaves
            assertEquals("leaves falling from a $type that Halloween has stripped", 0, stripped.size)
        }
    }

    /**
     * **A theme of 167 objects sheds its leaves, and the wallpaper goes on.** A leaf's colour is its candidate's remainder
     * by the palette, and the candidate is the tree's identity times 13: the 167th object of a theme -- runtime index
     * 166, a tree in front of 166 houses -- takes it past `Int.MAX_VALUE`, and a negative remainder would read the
     * palette at -3, an exception on the render thread that ends the wallpaper's process (twice in ten seconds, and
     * Android puts its own wallpaper back). A built-in theme stands a few dozen objects; an imported one or one saved
     * again and again has no limit. Drawn as the phone draws it -- Autumn with its fall colours, on a Canvas target, 150 frames
     * -- and with a lone tree on the stretch to the left of the start too, whose copy is numbered -1. A stretch lays its
     * objects out itself (decision 143) and keeps the theme's 166 houses before its tree, so each is drawn where its stretch
     * stands the tree ([offsetShowingLeaves]).
     */
    @Test
    fun aThemeOf167ObjectsShedsItsLeavesAndGoesOn() {
        val houses = (0 until 166).map { StaticSceneObject(SceneObjectType.HOUSE, 0.30f + it * 0.0001f, (it % 50) / 50f) }
        val layouts = listOf(
            Triple("a tree in front of 166 houses", houses + StaticSceneObject(SceneObjectType.TREE, 0.95f, 0.5f), 0),
            Triple("a lone tree on the stretch left of the start", listOf(StaticSceneObject(SceneObjectType.TREE, 0.6f, 0.97f)), -1),
        )
        for ((name, layout, stretch) in layouts) {
            val theme = ThemeCatalog.byId(THEME_ID)
            val defaults = defaultCustomizationFor(THEME_ID)
            val customization = defaults.copy(
                houses = defaults.houses.copy(visible = true, density = 1f),
                trees = defaults.trees.copy(visible = true, density = 1f),
            )
            assertTrue("Autumn sheds its leaves as it ships", customization.fallColorsEnabled)
            installLayout(layout, defaults)
            val offset = offsetShowingLeaves(theme.copy(id = CUSTOM_ID), customization, stretch)
            assertTrue("$name: no quarter of stretch $stretch shows the tree's leaves", offset != null)
            val bitmap = Bitmap.createBitmap(PHONE_WIDTH, PHONE_HEIGHT, Bitmap.Config.ARGB_8888)
            val target = CanvasSceneTarget()
            target.bind(android.graphics.Canvas(bitmap))
            try {
                val renderer = PaperRenderer(PHONE_WIDTH, PHONE_HEIGHT, context)
                renderer.theme = theme.copy(id = CUSTOM_ID)
                renderer.sceneCustomization = customization
                renderer.scrollSpeed = 0f
                renderer.swipeScrollEnabled = true
                renderer.homeScreenOffset = offset!!
                renderer.lightningStrikesEnabled = false
                val phase = SunPositionCalculator.compute(hour24 = 12f)
                var clock = SceneTime(120.0)
                repeat(150) {
                    clock += 1f / 30f
                    renderer.draw(target, phase, clock, 1f / 30f)
                }
                val recorder = RecordingSceneCanvas()
                renderer.draw(recorder, phase, clock, 0f)
                assertTrue("$name: no leaf drawn, so the frames above drew none either", streetLeaves(recorder.leaves, PHONE_HEIGHT).isNotEmpty())
            } finally {
                target.unbind()
                bitmap.recycle()
                CustomThemeRegistry.update(CustomThemeData.EMPTY)
            }
        }
    }

    // ------------------------------------------------------------------ rendering

    private fun tree(xFraction: Float) = StaticSceneObject(SceneObjectType.TREE, TREE_DEPTH, xFraction)

    /**
     * The scroll that shows the street's tree on stretch [stretch] of the installed theme, on the phone's screen: the stretch's
     * quarters one after another, until one draws leaves in the street's row; null if none does. On the endless street
     * (decision 143) a stretch lays its objects out itself, so where the tree stands is read off a frame.
     */
    private fun offsetShowingLeaves(theme: SceneTheme, customization: SceneCustomization, stretch: Int): Float? {
        for (quarter in 0 until 4) {
            // X = U + (f + c) T, U = -s W p, T = 2W: the quarter's middle f of stretch c at the screen's middle.
            val offset = ((stretch + 0.125f + quarter * 0.25f) * 2f - 0.5f) / PaperRenderer.HILL_PARALLAX
            val renderer = PaperRenderer(PHONE_WIDTH, PHONE_HEIGHT, context)
            renderer.theme = theme
            renderer.sceneCustomization = customization
            renderer.scrollSpeed = 0f
            renderer.swipeScrollEnabled = true
            renderer.homeScreenOffset = offset
            renderer.lightningStrikesEnabled = false
            val recorder = RecordingSceneCanvas()
            renderer.draw(recorder, SunPositionCalculator.compute(hour24 = 12f), SceneTime(120.0), 0f)
            if (streetLeaves(recorder.leaves, PHONE_HEIGHT).isNotEmpty()) return offset
        }
        return null
    }

    /**
     * [layout] as a theme of the user's own, with [customization], so a renderer of [CUSTOM_ID] draws it: its trees as they
     * are. Saved over a built-in theme the catalogue would give it back the built-in's trees (`SceneObjectCatalog`,
     * decision 102); a theme of no built-in is given houses, towers, places and parasols, but keeps its own trees.
     */
    private fun installLayout(layout: List<StaticSceneObject>, customization: SceneCustomization) {
        val theme = ThemeCatalog.byId(THEME_ID).copy(id = CUSTOM_ID)
        CustomThemeRegistry.update(
            CustomThemeData(
                customThemes = listOf(
                    CustomThemeEntry(
                        id = CUSTOM_ID,
                        name = "Leaves",
                        theme = theme,
                        layout = SceneObjectLayout(staticObjects = layout, cars = emptyList()),
                        customization = customization,
                    ),
                ),
            ),
        )
    }

    private fun render(
        layout: List<StaticSceneObject>,
        atSeconds: Double = AT_SECONDS,
    ): List<Leaf> = streetLeaves(renderRecording(layout, atSeconds).leaves)

    /** The leaves of the street row: above the object band's bottom, where the near row's never fall. */
    private fun streetLeaves(leaves: List<Leaf>, height: Int = HEIGHT): List<Leaf> =
        leaves.filter { it.y < SceneSpace.OBJECT_BAND_BOTTOM_Y_FRACTION * height }

    private class Recording(val leaves: List<Leaf>, val crowns: List<RectF>, val papers: List<CrownPaper>)

    private fun renderRecording(
        layout: List<StaticSceneObject>,
        atSeconds: Double = AT_SECONDS,
        offset: Float = 0f,
        customise: (SceneCustomization) -> SceneCustomization = { it },
    ): Recording {
        val theme = ThemeCatalog.byId(THEME_ID)
        val defaults = defaultCustomizationFor(THEME_ID)
        val customization = customise(
            defaults.copy(
                fallColorsEnabled = true,
                trees = defaults.trees.copy(visible = true, density = 1f),
                cars = defaults.cars.copy(visible = false),
                people = defaults.people.copy(visible = false),
            ),
        )
        installLayout(layout, customization)
        try {
            val recorder = RecordingSceneCanvas()
            val renderer = PaperRenderer(WIDTH, HEIGHT, context)
            renderer.theme = theme.copy(id = CUSTOM_ID)
            renderer.sceneCustomization = customization
            renderer.liveWeatherOverride = null
            renderer.homeScreenOffset = offset
            renderer.swipeScrollEnabled = true
            renderer.scrollSpeed = 0f
            // The strongest parallax the settings allow: a step of the street walk moves the street far.
            renderer.parallaxStrength = PARALLAX_STRENGTH
            val phase = SunPositionCalculator.compute(hour24 = 13f)
            renderer.draw(recorder, phase, SceneTime(atSeconds), 0f)
            return Recording(recorder.leaves, recorder.crowns, recorder.papers)
        } finally {
            CustomThemeRegistry.update(CustomThemeData.EMPTY)
        }
    }

    private data class Leaf(val x: Float, val y: Float)

    /**
     * A crown as it was blitted: the inverse of the transform it was drawn with, where its top-left went in that frame, and
     * its bitmap -- so a point of the screen can be asked whether the crown's own paper is there.
     */
    private class CrownPaper(val inverse: Matrix, val left: Float, val top: Float, val bitmap: android.graphics.Bitmap) {
        /** Whether any opaque pixel of the crown lies within [radius] screen pixels of ([x], [y]). */
        fun touches(x: Float, y: Float, radius: Float): Boolean {
            val p = floatArrayOf(x, y)
            inverse.mapPoints(p)
            val r = inverse.mapRadius(radius)
            val cx = p[0] - left
            val cy = p[1] - top
            val x0 = kotlin.math.floor(cx - r).toInt().coerceAtLeast(0)
            val x1 = kotlin.math.ceil(cx + r).toInt().coerceAtMost(bitmap.width - 1)
            val y0 = kotlin.math.floor(cy - r).toInt().coerceAtLeast(0)
            val y1 = kotlin.math.ceil(cy + r).toInt().coerceAtMost(bitmap.height - 1)
            for (py in y0..y1) for (px in x0..x1) {
                val dx = px + 0.5f - cx
                val dy = py + 0.5f - cy
                if (dx * dx + dy * dy <= r * r && (bitmap.getPixel(px, py) ushr 24) > 8) return true
            }
            return false
        }
    }

    /**
     * A [SceneCanvas] that rasterises nothing and records where the leaves go.
     *
     * Tracks the full transform stack the way a backend would ([MatrixTransformRecorder]), so the recorded point is the
     * on-screen centre of each leaf's oval -- the number the defect is about -- and not its local
     * coordinates, which are constant by construction.
     */
    private class RecordingSceneCanvas : MatrixTransformRecorder() {
        private val inks = HashMap<Int, RectF>()

        /** The box of [bitmap]'s opaque pixels, in its own pixels, measured once a drawing. */
        fun inkBox(resId: Int, bitmap: android.graphics.Bitmap): RectF = inks.getOrPut(resId) {
            var l = bitmap.width; var t = bitmap.height; var r = -1; var b = -1
            for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
                if ((bitmap.getPixel(x, y) ushr 24) > 8) {
                    if (x < l) l = x
                    if (x > r) r = x
                    if (y < t) t = y
                    if (y > b) b = y
                }
            }
            RectF(l.toFloat(), t.toFloat(), (r + 1).toFloat(), (b + 1).toFloat())
        }

        val leaves = mutableListOf<Leaf>()
        val crowns = mutableListOf<RectF>()
        val papers = mutableListOf<CrownPaper>()
        private val point = FloatArray(2)

        override fun drawOval(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {
            // The falling leaves are the only ovals drawn with this local rect; everything else
            // that draws ovals does so at other sizes.
            if (left == -4f && top == -6f && right == 4f && bottom == 6f) {
                point[0] = 0f
                point[1] = 0f
                matrix.mapPoints(point)
                leaves.add(Leaf(point[0], point[1]))
            }
        }

        override fun drawSprite(
            resId: Int,
            source: SpriteSource,
            left: Float,
            top: Float,
            tintColor: Int,
            alpha: Int,
            additive: Boolean,
        ) {
            // The crown blits, mapped through the transform they are drawn with. SCENE_UNITS
            // art goes through SpriteBlitter, which has already pushed its own 1/3 grid scale
            // onto the canvas by the time drawSprite fires -- so the current matrix is in raw
            // sprite pixels and the rect must be built in raw pixels too. A rect built in units
            // would shrink the recorded box threefold and let a spawn-at-centre mutation slip
            // straight through the intersection test.
            if (resId !in CROWNS) return
            // The crown's paper, not its canvas: the generator leaves a unit of guard round each drawing (decision 126).
            val ink = inkBox(resId, source.bitmapFor(resId))
            val rect = RectF(left + ink.left, top + ink.top, left + ink.right, top + ink.bottom)
            matrix.mapRect(rect)
            crowns.add(rect)
            val inverse = Matrix()
            check(matrix.invert(inverse))
            papers.add(CrownPaper(inverse, left, top, source.bitmapFor(resId)))
        }
    }

    private companion object {
        const val WIDTH = 1080
        const val HEIGHT = 2400

        /** The BV6600's screen, for the frames drawn as the phone draws them. */
        const val PHONE_WIDTH = 720
        const val PHONE_HEIGHT = 1440
        const val THEME_ID = "autumn"
        const val CUSTOM_ID = "custom:leaves"
        const val AT_SECONDS = 50.0
        const val EPSILON = 0.01f

        /** One depth for every tree: with a stable sort the first listed keeps the lower identity. */
        const val TREE_DEPTH = 0.5f

        /** The strongest parallax the settings allow, so a step of scroll moves the street far. */
        const val PARALLAX_STRENGTH = 2f

        /** A scroll step of the street walk: with [PARALLAX_STRENGTH] 81 px of a 1080 px screen, about half a crown. */
        const val SCROLL_STEP = 0.25f

        /** The steps the street walk may take before it gives up finding a tree that stays while another comes or goes. */
        const val SCROLL_STEPS = 40

        /** How far inside the screen the staying tree's leaves must land after the step, a leaf's own reach and more. */
        const val LEAF_MARGIN = 16f

        /** A lone tree, as the user's theme places it: a stretch lays it out again (decision 143). */
        const val T_FRACTION = 0.25f

        /** The six trees of the street walk, as the user's theme places them. */
        val WOOD = listOf(0.01f, 0.25f, 0.42f, 0.58f, 0.75f, 0.9f)

        /** The crowns whose blits the recorder keeps: the three kinds of leafy tree (decision 126) and the palm's. */
        val CROWNS = setOf(
            com.paperscrape.livewallpaper.R.drawable.tree_canopy_oak,
            com.paperscrape.livewallpaper.R.drawable.tree_canopy_drop,
            com.paperscrape.livewallpaper.R.drawable.tree_canopy_poplar,
            com.paperscrape.livewallpaper.R.drawable.palmtree_fronds,
        )
    }
}
