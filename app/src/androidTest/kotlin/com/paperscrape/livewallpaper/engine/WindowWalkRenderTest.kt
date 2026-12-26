package com.paperscrape.livewallpaper.engine

import android.graphics.BitmapFactory
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * **On the real renderer, nobody at a window appears or disappears from one frame to the next** ([WindowWalk];
 * `DESIGN_NOTES.md` §12, decision 59): a person walks out of a window and into another, and at the hours walks out and
 * in.
 *
 * `WindowWalkTest` holds the model to it on the JVM; this holds the drawing: the scene drawn frame after
 * frame through a canvas that keeps the transform, and every window bust's fixed layer measured as it
 * reaches the screen -- its quad, cut to its box where it is cut -- so the **area of people in sight**
 * is read off the frame itself. A person who pops costs a whole bust in one frame; a walker, a sliver.
 * Across a roster's walk (Autumn at night, started where somebody walks) and across a closing (the
 * hour moved on a minute at a time as the real clock moves it, if many times faster), **each person's** area may
 * change by no more than half the smallest bust seen, frame to frame -- a person's blits, one a pane, added up, and the
 * person followed from one frame to the next by the centre of the quad within a few pixels, one that comes or goes
 * counted whole -- however many walk at once:
 * at an opening every shop and tower of a street lets its people in at once (decision 68), so the street's summed
 * area grows with how many buildings stand on the screen, not with how fast one person comes; and a walk is seen to
 * happen (cut blits counted). **Row by row**: the shops of the near row below the road (decisions 96 and 119) keep the same hours
 * and walk their own people, at the near row's sizes (each building at the size of its line of feet, 0.55 to 0.74 for
 * what has windows), so the street's busts and the near row's are each held to half their own
 * row's smallest bust, a bust told by where it ends: above the object band's bottom, the street's. A closing and an
 * opening must each show the near row a whole bust, so its half of the check cannot be skipped for want of one.
 */
@RunWith(AndroidJUnit4::class)
class WindowWalkRenderTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    /** The fixed layer of the four window busts: one blit of it is one person seen through one pane. */
    private val bustFixed: Set<Int> = PeopleLayerTable.WINDOW.map { it[PeopleLayerTable.FIXED] }.toSet()

    /** Keeps the transform, and adds up the screen area of every bust's fixed layer, cut or whole. */
    private inner class AreaRecorder : SceneCanvas {
        private val stack = ArrayList<FloatArray>()
        private var m = floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f) // a c / b d / tx ty: x' = a x + c y + tx
        private val sizes = HashMap<Int, IntArray>()
        /** The area in sight and the smallest whole bust seen, for the street's row (0) and the near row's (1). */
        val area = DoubleArray(2)
        val smallestBust = doubleArrayOf(Double.MAX_VALUE, Double.MAX_VALUE)
        var cut = 0
        /**
         * Each bust in sight this frame, row by row: the centre of its whole quad on the screen, the area of it in sight, its
         * drawing and the box it is cut to, on the screen (NaN, uncut). One person in a room is one blit a window of one
         * drawing, each cut to its pane (or uncut, inside one), all about one centre.
         */
        val busts = arrayOf(ArrayList<DoubleArray>(), ArrayList<DoubleArray>())

        fun reset() { area.fill(0.0); cut = 0; busts.forEach { it.clear() }; stack.clear(); m = floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f) }

        override fun save() { stack += m.copyOf() }
        override fun restore() { m = stack.removeAt(stack.size - 1) }
        override fun translate(dx: Float, dy: Float) { m[4] += m[0] * dx + m[2] * dy; m[5] += m[1] * dx + m[3] * dy }
        override fun scale(sx: Float, sy: Float) { m[0] *= sx; m[1] *= sx; m[2] *= sy; m[3] *= sy }
        override fun rotate(degrees: Float) {
            val r = Math.toRadians(degrees.toDouble()); val c = kotlin.math.cos(r).toFloat(); val s = kotlin.math.sin(r).toFloat()
            val a = m[0] * c + m[2] * s; val b = m[1] * c + m[3] * s; val cc = -m[0] * s + m[2] * c; val d = -m[1] * s + m[3] * c
            m[0] = a; m[1] = b; m[2] = cc; m[3] = d
        }
        private fun x(px: Float, py: Float) = m[0] * px + m[2] * py + m[4]
        private fun y(px: Float, py: Float) = m[1] * px + m[3] * py + m[5]

        private fun size(res: Int): IntArray = sizes.getOrPut(res) {
            val options = BitmapFactory.Options().apply { inScaled = false }
            val b = BitmapFactory.decodeResource(context.resources, res, options)
            intArrayOf(b.width, b.height).also { b.recycle() }
        }

        private fun add(res: Int, left: Float, top: Float, box: FloatArray?) {
            if (res !in bustFixed) return
            val (w, h) = size(res).let { it[0] to it[1] }
            var l = left; var t = top; var r = left + w; var b = top + h
            if (box != null) { l = max(l, box[0]); t = max(t, box[1]); r = min(r, box[2]); b = min(b, box[3]) }
            if (l >= r || t >= b) return
            val x0 = x(l, t); val x1 = x(r, b); val y0 = y(l, t); val y1 = y(r, b)
            val a = abs(x1 - x0).toDouble() * abs(y1 - y0)
            val row = if (max(y0, y1) > SceneSpace.OBJECT_BAND_BOTTOM_Y_FRACTION * HEIGHT) 1 else 0
            area[row] += a
            val cx = x(left + w / 2f, top + h / 2f).toDouble(); val cy = y(left + w / 2f, top + h / 2f).toDouble()
            // The box on the screen, as the pane is: two people cut to one pane share it, one person's two panes do not.
            busts[row] += if (box == null) doubleArrayOf(cx, cy, a, res.toDouble(), Double.NaN, Double.NaN, Double.NaN, Double.NaN)
            else doubleArrayOf(
                cx, cy, a, res.toDouble(),
                min(x(box[0], box[1]), x(box[2], box[3])).toDouble(), min(y(box[0], box[1]), y(box[2], box[3])).toDouble(),
                max(x(box[0], box[1]), x(box[2], box[3])).toDouble(), max(y(box[0], box[1]), y(box[2], box[3])).toDouble(),
            )
            if (box == null) smallestBust[row] = min(smallestBust[row], a)
        }

        override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) = Unit
        override fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) = Unit
        override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) = Unit
        override fun drawDisc(resId: Int, source: SpriteSource, cx: Float, cy: Float, radius: Float, colour: Int, alpha: Int) = Unit
        override fun drawOval(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) = Unit
        override fun drawWedge(cx: Float, cy: Float, radius: Float, startAngle: Float, sweepAngle: Float, paint: Paint) = Unit
        override fun drawShape(shape: SceneShape, paint: Paint) = Unit
        override fun drawVerticalGradientShape(shape: SceneShape, gradientTopY: Float, gradientBottomY: Float, topColor: Int, bottomColor: Int, alpha: Int) = Unit
        override fun drawVerticalGradientRect(left: Float, top: Float, right: Float, bottom: Float, topColor: Int, bottomColor: Int) = Unit
        override fun drawRadialGlow(cx: Float, cy: Float, radius: Float, color: Int, centerAlpha: Int) = Unit
        override fun drawSprite(resId: Int, source: SpriteSource, left: Float, top: Float, tintColor: Int, alpha: Int, additive: Boolean) =
            add(resId, left, top, null)
        override fun drawSpriteClipped(
            resId: Int, source: SpriteSource, left: Float, top: Float, tintColor: Int, alpha: Int, additive: Boolean,
            clipLeft: Float, clipTop: Float, clipRight: Float, clipBottom: Float,
        ) {
            if (resId in bustFixed) cut++
            add(resId, left, top, floatArrayOf(clipLeft, clipTop, clipRight, clipBottom))
        }
    }

    private fun renderer(customise: (SceneCustomization) -> SceneCustomization = { it }) = PaperRenderer(WIDTH, HEIGHT, context).apply {
        theme = ThemeCatalog.byId("autumn")
        sceneCustomization = customise(defaultCustomizationFor("autumn"))
        lightningStrikesEnabled = false
        scrollSpeed = 0f
    }

    /** Whether the last [watch] saw a whole bust in the near row, its houses or its shops: a closing or an opening has to show one. */
    private var nearRowSeen = false

    /**
     * The people of one frame: the blits of one drawing about one centre (within [SAME_PERSON_PX]), each cut to a pane of its
     * own, are one person, their areas in sight added up. Two drawings are two people, though their centres meet: a person
     * walking along a row of windows passes one who stands at hers. So are two blits of one drawing cut to one pane, its box
     * on the screen, and an uncut blit and any other: one person is seen through a pane once, and one drawn uncut is wholly
     * inside one pane.
     */
    private fun people(busts: List<DoubleArray>): List<DoubleArray> {
        val out = ArrayList<DoubleArray>()
        val members = ArrayList<MutableList<DoubleArray>>()
        for (b in busts) {
            val k = out.indices.firstOrNull { i ->
                abs(out[i][0] - b[0]) <= SAME_PERSON_PX && abs(out[i][1] - b[1]) <= SAME_PERSON_PX &&
                    members[i].all { it[3] == b[3] && !it[4].isNaN() && !b[4].isNaN() && !sameBox(it, b) }
            }
            if (k == null) { out += doubleArrayOf(b[0], b[1], b[2]); members += mutableListOf(b) } else { out[k][2] += b[2]; members[k] += b }
        }
        return out
    }

    /** Whether two cut blits are cut to the same box on the screen, within a tenth of a pixel. */
    private fun sameBox(a: DoubleArray, b: DoubleArray): Boolean = (4..7).all { i -> abs(a[i] - b[i]) < 0.1 }

    /**
     * The most one person's area in sight changed between two frames: each person of [now] taken with the unclaimed person of
     * [before] whose centre is nearest within [FOLLOW_PX] (a walker moves about a pixel a frame; one who turns is drawn
     * mirrored, or in another drawing, about the same centre); one with none came, one left over went, each counted whole.
     */
    private fun worstPerPerson(beforeBusts: List<DoubleArray>, nowBusts: List<DoubleArray>, where: StringBuilder): Double {
        val before = people(beforeBusts)
        val now = people(nowBusts)
        val claimed = BooleanArray(before.size)
        var worst = 0.0
        fun note(change: Double, text: String) {
            if (change > worst) { worst = change; where.setLength(0); where.append(text) }
        }
        for (b in now) {
            var best = -1
            var bestDistance = Double.MAX_VALUE
            for ((k, p) in before.withIndex()) {
                if (claimed[k]) continue
                val dx = abs(p[0] - b[0]); val dy = abs(p[1] - b[1])
                if (dx > FOLLOW_PX || dy > FOLLOW_PX) continue
                if (dx + dy < bestDistance) { bestDistance = dx + dy; best = k }
            }
            if (best < 0) note(b[2], "a person came at %.1f,%.1f, %.1f px2".format(b[0], b[1], b[2]))
            else note(abs(b[2] - before[best][2]), "a person at %.1f,%.1f went from %.1f to %.1f px2".format(b[0], b[1], before[best][2], b[2]))
            if (best >= 0) claimed[best] = true
        }
        for ((k, p) in before.withIndex()) if (!claimed[k]) note(p[2], "a person went from %.1f,%.1f, %.1f px2".format(p[0], p[1], p[2]))
        return worst
    }

    /** Draws [frames] frames from [start], [phaseAt] the day phase of each, and checks each person's area in sight frame to frame. */
    private fun watch(label: String, r: PaperRenderer, start: Double, frames: Int, phaseAt: (Int) -> SunPositionCalculator.DayPhase): Int {
        val rec = AreaRecorder()
        var time = SceneTime(start)
        val previous = doubleArrayOf(-1.0, -1.0)
        val previousBusts = arrayOf(ArrayList<DoubleArray>(), ArrayList<DoubleArray>())
        var cutFrames = 0
        val worst = DoubleArray(2)
        val worstSum = DoubleArray(2)
        val worstWhere = arrayOf("", "")
        val where = StringBuilder()
        for (i in 0 until frames) {
            time += FRAME
            rec.reset()
            r.draw(rec, phaseAt(i), time, FRAME)
            if (rec.cut > 0) cutFrames++
            for (row in 0..1) {
                if (previous[row] >= 0) {
                    worstSum[row] = max(worstSum[row], abs(rec.area[row] - previous[row]))
                    val w = worstPerPerson(previousBusts[row], rec.busts[row], where)
                    if (w > worst[row]) { worst[row] = w; worstWhere[row] = "frame $i: $where" }
                }
                previous[row] = rec.area[row]
                previousBusts[row].clear(); previousBusts[row].addAll(rec.busts[row])
            }
        }
        val seen = (0..1).joinToString("; ") { row ->
            "${ROWS[row]}: worst change of one person ${"%.1f".format(worst[row])} px2 a frame (of all together " +
                "${"%.1f".format(worstSum[row])}; ${worstWhere[row]}), smallest bust ${"%.1f".format(rec.smallestBust[row])} px2"
        }
        println("WindowWalkRenderTest $label: $seen, $cutFrames frames with a cut bust")
        GlGolden.outputDir().resolve("window_walk_$label.txt").writeText("$seen, $cutFrames frames with a cut bust\n")
        nearRowSeen = rec.smallestBust[1] != Double.MAX_VALUE
        for (row in 0..1) {
            // A row with no bust in sight has nothing to change.
            if (rec.smallestBust[row] == Double.MAX_VALUE) continue
            assertTrue(
                "$label, ${ROWS[row]}: a person in sight changed by ${worst[row]} px2 in one frame, a bust is ${rec.smallestBust[row]}",
                worst[row] <= rec.smallestBust[row] / 2,
            )
        }
        return cutFrames
    }

    @Test
    fun aRosterWalkIsSeenWholeFromWindowToWindow() {
        val night = SunPositionCalculator.compute(hour24 = 23f)
        // Where somebody walks: the first second at which a cut bust is drawn.
        val probe = AreaRecorder()
        val scout = renderer()
        var start = -1.0
        for (second in 30..900) {
            probe.reset()
            scout.draw(probe, night, SceneTime(second.toDouble()), FRAME)
            if (probe.cut > 0) { start = second.toDouble(); break }
        }
        assertTrue("nobody walked in 15 minutes", start > 0)
        val r = renderer()
        // A fresh renderer settles, then the frames run across the walk: twenty seconds from just before it.
        val cutFrames = watch("roster", r, start - 3.0, 600) { night }
        assertTrue("the walk was not drawn ($cutFrames frames)", cutFrames > 30)
    }

    @Test
    fun aClosingIsWalkedOutOneAtATime() {
        val r = renderer {
            it.copy(shopHoursEnabled = true, shopOpenHour = 9f, shopCloseHour = 20f, towerHoursEnabled = true, towerOpenHour = 9f, towerCloseHour = 20f)
        }
        // From 18:40 to 20:10, a minute every fifteen frames: the closing of every shop, bar and tower (the school keeps the
        // public buildings' hours, off here) -- the first six seconds of the walking out.
        val minutes = (0..90).map { SunPositionCalculator.compute(hour24 = 18f + (40 + it) / 60f) }
        val cutFrames = watch("closing", r, 0.0, minutes.size * 15) { minutes[it / 15] }
        assertTrue("nobody walked out ($cutFrames frames)", cutFrames > 30)
        assertTrue("the near row showed nobody at a window", nearRowSeen)
    }

    @Test
    fun anOpeningIsWalkedInOneAtATime() {
        val r = renderer {
            it.copy(shopHoursEnabled = true, shopOpenHour = 9f, shopCloseHour = 20f, towerHoursEnabled = true, towerOpenHour = 9f, towerCloseHour = 20f)
        }
        // From 08:50 to 10:30, a minute every fifteen frames.
        val minutes = (0..100).map { SunPositionCalculator.compute(hour24 = 8f + (50 + it) / 60f) }
        val cutFrames = watch("opening", r, 0.0, minutes.size * 15) { minutes[it / 15] }
        assertTrue("nobody walked in ($cutFrames frames)", cutFrames > 30)
        assertTrue("the near row showed nobody at a window", nearRowSeen)
    }

    private companion object {
        const val WIDTH = 720
        const val HEIGHT = 1440
        const val FRAME = 1f / 30f
        /** How far a bust may move between two frames and still be the same person: a walker moves about a pixel. */
        const val FOLLOW_PX = 4.0
        /** How close two blits' centres are when they are one person seen through two panes: they share it. */
        const val SAME_PERSON_PX = 0.5
        val ROWS = arrayOf("the street", "the near row")
    }
}
