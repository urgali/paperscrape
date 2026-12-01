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
 * formula. Two renders at the same clock differ in one thing: a second tree stands on the
 * screen. Every leaf the lone tree shed in the first render must be drawn at the identical spot
 * in the second, because a swipe is precisely "other trees enter and leave the view" and a leaf
 * that moves when that happens is the defect. Under an `i % count` rule the first render gives
 * the tree all the pool's leaves and the second deals half to the newcomer, so this fails loudly
 * against any slot-based deal -- it is not satisfiable by accident.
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
        // The swipe, reduced to its essence: one layout, two scroll offsets. U stands near the
        // left edge and the second offset carries it off screen; T stays on screen at both. The
        // per-leaf allotment makes the leaf counts themselves a precondition check, so a wrong
        // placement fails loudly here rather than weakening the real assertion below.
        // A crown's leaf count is proportional to its drawn size (3..13) and to its kind's crown (decision 126: T and U
        // may be an oak and a poplar), so each tree's count is measured off its lone render rather than taken from a
        // constant or from the other.
        val loneT = renderRecording(listOf(tree(T_FRACTION))).leaves
        val perTree = streetLeaves(loneT).size
        val perU = render(listOf(tree(U_FRACTION)), offset = 0f).size
        assertTrue("a crown sheds a sane number of leaves, got $perTree", perTree in 3..14)
        assertTrue("the other crown sheds a sane number of leaves, got $perU", perU in 3..14)
        assertTrue("the tree's copy in the near row shed no leaf below the band", loneT.size > perTree)
        val layout = listOf(tree(U_FRACTION), tree(T_FRACTION))
        val both = render(layout, offset = 0f)
        val uGone = render(layout, offset = 1f)
        assertEquals("both trees shed at offset 0", perTree + perU, both.size)
        assertEquals("U is off screen at offset 1, so only T sheds", perTree, uGone.size)

        // The layer's parallax shift between the two offsets, measured from a lone T rather than
        // assumed from the parallax constants: leaves pair one-to-one by their y (a leaf's fall is
        // untouched by horizontal scroll), and every pair must agree on one x delta.
        val loneT1 = render(listOf(tree(T_FRACTION)), offset = 0f)
        val loneT2 = render(listOf(tree(T_FRACTION)), offset = 1f)
        assertEquals("T sheds the same count at both offsets", loneT1.size, loneT2.size)
        val deltas = loneT1.map { a ->
            val b = loneT2.singleOrNull { abs(it.y - a.y) < EPSILON }
            assertTrue("leaf at y=${a.y} lost its partner across the scroll", b != null)
            b!!.x - a.x
        }
        val delta = deltas.first()
        assertTrue("the scroll is one rigid shift for the whole layer", deltas.all { abs(it - delta) < EPSILON })
        assertTrue("the two offsets really scroll the scene", abs(delta) > 10f)

        // **The assertion a slot-based deal fails.** T's own leaves at offset 0 are the cluster
        // around T's anchor, away from U's. After the scroll they must be exactly that cluster,
        // rigidly shifted -- same candidates, same phases, same fall. Under an `i % count` rule, or
        // any slot-based assignment, U's exit re-deals T's candidate indices and the leaves land at
        // other phases of other falls.
        val tCluster = both.filter { abs(it.x - T_FRACTION * TILE_WIDTH) < CLUSTER_RADIUS }
        assertEquals("T's own leaves are the cluster at its anchor", perTree, tCluster.size)
        for (leaf in tCluster) {
            assertTrue(
                "T's leaf at (${leaf.x}, ${leaf.y}) was re-dealt when U scrolled off screen",
                uGone.any { abs(it.x - (leaf.x + delta)) < EPSILON && abs(it.y - leaf.y) < EPSILON },
            )
        }
    }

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
     * -- and with a lone tree at the right edge of the tile too, whose copy a tile to the left is numbered -1.
     */
    @Test
    fun aThemeOf167ObjectsShedsItsLeavesAndGoesOn() {
        val houses = (0 until 166).map { StaticSceneObject(SceneObjectType.HOUSE, 0.30f + it * 0.0001f, (it % 50) / 50f) }
        val layouts = listOf(
            "a tree in front of 166 houses" to houses + StaticSceneObject(SceneObjectType.TREE, 0.95f, 0.5f),
            "a lone tree at the right edge of the tile" to listOf(StaticSceneObject(SceneObjectType.TREE, 0.6f, 0.97f)),
        )
        for ((name, layout) in layouts) {
            val theme = ThemeCatalog.byId(THEME_ID)
            val defaults = defaultCustomizationFor(THEME_ID)
            val customization = defaults.copy(
                houses = defaults.houses.copy(visible = true, density = 1f),
                trees = defaults.trees.copy(visible = true, density = 1f),
            )
            assertTrue("Autumn sheds its leaves as it ships", customization.fallColorsEnabled)
            installLayout(layout, defaults)
            val bitmap = Bitmap.createBitmap(PHONE_WIDTH, PHONE_HEIGHT, Bitmap.Config.ARGB_8888)
            val target = CanvasSceneTarget()
            target.bind(android.graphics.Canvas(bitmap))
            try {
                val renderer = PaperRenderer(PHONE_WIDTH, PHONE_HEIGHT, context)
                renderer.theme = theme.copy(id = CUSTOM_ID)
                renderer.sceneCustomization = customization
                renderer.scrollSpeed = 0f
                renderer.swipeScrollEnabled = false
                renderer.homeScreenOffset = 0f
                renderer.lightningStrikesEnabled = false
                val phase = SunPositionCalculator.compute(hour24 = 12f)
                var clock = SceneTime(120.0)
                repeat(150) {
                    clock += 1f / 30f
                    renderer.draw(target, phase, clock, 1f / 30f)
                }
                val recorder = RecordingSceneCanvas()
                renderer.draw(recorder, phase, clock, 0f)
                assertTrue("$name: no leaf drawn, so the frames above drew none either", recorder.leaves.isNotEmpty())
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
        offset: Float = 0f,
    ): List<Leaf> = streetLeaves(renderRecording(layout, atSeconds, offset).leaves)

    /** The leaves of the street row: above the object band's bottom, where the near row's never fall. */
    private fun streetLeaves(leaves: List<Leaf>): List<Leaf> =
        leaves.filter { it.y < SceneSpace.OBJECT_BAND_BOTTOM_Y_FRACTION * HEIGHT }

    private class Recording(val leaves: List<Leaf>, val crowns: List<RectF>, val colors: List<Int>, val papers: List<CrownPaper>)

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
            // The strongest parallax the settings allow, so one page of swipe moves the object
            // layer far enough to carry the edge tree off screen.
            renderer.parallaxStrength = 2f
            val phase = SunPositionCalculator.compute(hour24 = 13f)
            renderer.draw(recorder, phase, SceneTime(atSeconds), 0f)
            return Recording(recorder.leaves, recorder.crowns, recorder.colors, recorder.papers)
        } finally {
            CustomThemeRegistry.update(CustomThemeData.EMPTY)
        }
    }

    private data class Leaf(val x: Float, val y: Float)

    /**
     * A [SceneCanvas] that rasterises nothing and records where the leaves go.
     *
     * Tracks the full transform stack the way a backend would, so the recorded point is the
     * on-screen centre of each leaf's oval -- the number the defect is about -- and not its local
     * coordinates, which are constant by construction.
     */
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

    private class RecordingSceneCanvas : SceneCanvas {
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
        val colors = mutableListOf<Int>()
        private val stack = ArrayDeque<Matrix>()
        private var matrix = Matrix()
        private val point = FloatArray(2)

        override fun save() {
            stack.addLast(Matrix(matrix))
        }

        override fun restore() {
            matrix = stack.removeLast()
        }

        override fun translate(dx: Float, dy: Float) {
            matrix.preTranslate(dx, dy)
        }

        override fun scale(sx: Float, sy: Float) {
            matrix.preScale(sx, sy)
        }

        override fun rotate(degrees: Float) {
            matrix.preRotate(degrees)
        }

        override fun drawOval(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {
            // The falling leaves are the only ovals drawn with this local rect; everything else
            // that draws ovals does so at other sizes.
            if (left == -4f && top == -6f && right == 4f && bottom == 6f) {
                point[0] = 0f
                point[1] = 0f
                matrix.mapPoints(point)
                leaves.add(Leaf(point[0], point[1]))
                colors.add(paint.color)
            }
        }

        override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) = Unit
        override fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) = Unit
        override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) = Unit
        override fun drawDisc(resId: Int, source: SpriteSource, cx: Float, cy: Float, radius: Float, colour: Int, alpha: Int) = Unit
        override fun drawWedge(
            cx: Float,
            cy: Float,
            radius: Float,
            startAngle: Float,
            sweepAngle: Float,
            paint: Paint,
        ) = Unit

        override fun drawShape(shape: SceneShape, paint: Paint) = Unit
        override fun drawVerticalGradientShape(
            shape: SceneShape,
            gradientTopY: Float,
            gradientBottomY: Float,
            topColor: Int,
            bottomColor: Int,
            alpha: Int,
        ) = Unit

        override fun drawVerticalGradientRect(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            topColor: Int,
            bottomColor: Int,
        ) = Unit

        override fun drawRadialGlow(cx: Float, cy: Float, radius: Float, color: Int, centerAlpha: Int) = Unit
        // A sprite cut to a box (a person walking out of a window) is recorded as the blit it is.
        override fun drawSpriteClipped(
            resId: Int,
            source: SpriteSource,
            left: Float,
            top: Float,
            tintColor: Int,
            alpha: Int,
            additive: Boolean,
            clipLeft: Float,
            clipTop: Float,
            clipRight: Float,
            clipBottom: Float,
        ) = drawSprite(resId, source, left, top, tintColor, alpha, additive)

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

        /** One depth, both trees: with a stable sort the first listed keeps the lower identity. */
        const val TREE_DEPTH = 0.5f

        /** The object layer tiles at twice the screen width, so a fraction maps to `f x 2W`. */
        const val TILE_WIDTH = WIDTH * 2f

        /**
         * Wide enough to catch a crown's own leaves -- half a crown plus the full sway -- and
         * far inside the two anchors' separation, so the clusters cannot be confused.
         */
        const val CLUSTER_RADIUS = 260f

        /** Mid-screen: on screen at both offsets. */
        const val T_FRACTION = 0.25f

        /**
         * Near the left edge: on screen at offset 0, carried off by offset 1's shift with
         * parallaxStrength 2. The test's own leaf-count preconditions verify both placements
         * rather than trusting this comment.
         */
        const val U_FRACTION = 0.01f

        /** The crowns whose blits the recorder keeps: the three kinds of leafy tree (decision 126) and the palm's. */
        val CROWNS = setOf(
            com.paperscrape.livewallpaper.R.drawable.tree_canopy_oak,
            com.paperscrape.livewallpaper.R.drawable.tree_canopy_drop,
            com.paperscrape.livewallpaper.R.drawable.tree_canopy_poplar,
            com.paperscrape.livewallpaper.R.drawable.palmtree_fronds,
        )
    }
}
