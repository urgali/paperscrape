package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Nobody appears or disappears as the roster moves people from window to window, the longest of the window walks' tests: a
 * class of its own beside [WindowWalkTest] so that the two run in two of the test processes GitHub runs side by side.
 */
class WindowWalkContinuityTest : WindowWalkScene() {
    @Test
    fun `a person never appears or disappears as the roster moves them`() {
        val figures = WindowWalk.Figures()
        var walksSeen = 0
        var framesWalking = 0
        for (b in buildings) {
            val p = b.plan
            if (p.people == 0) continue
            val before = FloatArray(p.people)
            val now = FloatArray(p.people)
            // Every change forward and the turn back, into the room and back too, frame by frame from just before it until
            // its walk is over (the building's longest move, the walk into or out of the room and a second more), then once
            // just before the next change, at least half a minute away: in between nobody moves.
            for (tick in 1L..(WindowRoster.STEPS + 3L)) {
                val t0 = WindowRoster.tickTime(p, tick)
                val last = t0 + p.period - 0.5
                val walkOver = t0 + minOf(p.period - 0.5, b.layout.longestMove + WindowWalk.ROOM_WALK_MARGIN_SECONDS + 1.0)
                var t = t0 - 0.5
                WindowWalk.figuresAt(p, b.layout, SceneTime(t), null, figures)
                inSight(b, figures, before)
                var walked = false
                while (t < walkOver) {
                    t += frame
                    WindowWalk.figuresAt(p, b.layout, SceneTime(t), null, figures)
                    inSight(b, figures, now)
                    if ((0 until figures.count).any { figures.still[it] < 0 }) { walked = true; framesWalking++ }
                    for (person in 0 until p.people) {
                        assertTrue(
                            "${b.theme} ${b.kind} tick $tick at ${"%.3f".format(t - t0)} s: person $person went from " +
                                "${before[person]} to ${now[person]} units in sight in one frame",
                            kotlin.math.abs(now[person] - before[person]) <= step,
                        )
                    }
                    now.copyInto(before)
                }
                if (walkOver < last) {
                    WindowWalk.figuresAt(p, b.layout, SceneTime(last), null, figures)
                    inSight(b, figures, now)
                    for (person in 0 until p.people) {
                        assertEquals(
                            "${b.theme} ${b.kind} tick $tick: person $person moved between the end of the walk and the next change",
                            before[person], now[person], 0f,
                        )
                    }
                }
                if (walked) walksSeen++
            }
            // Between changes everybody stands, and every one of them not in the room is whole in sight.
            WindowWalk.figuresAt(p, b.layout, SceneTime(WindowRoster.tickTime(p, 2) - 1.0), null, figures)
            assertEquals("${b.theme}: all of them at their windows", (0 until p.people).count { p.seat(1, it) >= 0 }, figures.count)
            assertTrue("${b.theme}: all standing", (0 until figures.count).all { figures.still[it] >= 0 })
        }
        assertTrue("walks seen: $walksSeen, frames walking: $framesWalking", walksSeen > 500 && framesWalking > 50_000)
    }
}
