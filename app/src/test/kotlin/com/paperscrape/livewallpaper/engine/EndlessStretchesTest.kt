package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **No two stretches of the street alike** (`DESIGN_NOTES.md` §12, decisions 143 and 144): the maintainer's «non ha edifici
 * uguali negli stessi punti né decorazioni uguali negli stessi punti». Two screens of the street are "the same" when, along a
 * screen of each (720 px on the BV6600, a stretch is 1440), the same kinds stand within [N_PX] of the same points -- a place,
 * a house, a tree or palm, a tower, each seasonal decoration, and the near row's places, houses and trees -- whatever building
 * or shape stands there. Every screen centred on a place is compared with every other in the run ([sameScreens]).
 *
 * And the places stand free (decision 144): their points are not on the tenths of a stretch a street is laid on
 * ([slotRegularity]).
 *
 * Here [STRETCHES_TEST] stretches, in seconds. The long count -- 30 days at the factory speed (1 167 stretches) and at the
 * fastest (15 552) -- is the same code, run with the environment variable `PAPERSCRAPE_LONG_STRETCHES=1`; it takes hours, so
 * it is not in the CI: it runs at the seal, on the host.
 */
class EndlessStretchesTest {

    /**
     * One thing standing on a stretch, as the comparison reads it: its kind and where, in pixels along the street, and what
     * of it is known before it is drawn ([ident]: its type, the silhouette the street dealt it and its size). Which of the
     * seven buildings stands in a place, and which shape a house takes, is the dice's when it comes on the screen
     * ([BuildingDice]): no count here reads it, so two screens counted alike with [ident] can still differ on the phone.
     */
    private class Thing(val kind: Int, val x: Float, val ident: Int)

    private fun identOf(o: StaticSceneObject): Int = (o.type.ordinal * 31 + o.silhouette) * 1009 + Math.round(o.scale * 100f)

    /**
     * The twelve built-ins, random:127 (a theme of more than one car, whose cars' colours need Android: its stretches, which
     * keep no car, build here as on the phone) and the first two random themes whose whole street builds here, cars too.
     */
    private val themes: List<String> by lazy {
        val whole = (1..400).map { "random:$it" }.filter { id ->
            runCatching { RandomSceneGenerator.generateLayout(id, ACCENT) }.isSuccess
        }.take(2)
        SceneObjectCatalog.BUILT_IN_STREETS.map { it.first } + "random:127" + whole
    }

    /** What stands on stretch [k] of [themeId] at its factory amounts, the near row too, in px along the street. */
    private fun things(themeId: String, k: Int, seed: Int): List<Thing> {
        val accent = if (themeId.startsWith("random:")) ACCENT else ThemeCatalog.byId(themeId).accentColor
        val salt = SceneSalt.stretchSalt(seed, SceneSalt.LAYER_STREET, k)
        val layout = EndlessStreets.layoutFor(themeId, accent, salt)
        val c = defaultCustomizationFor(if (themeId.startsWith("random:")) "sunset" else themeId)
        val out = ArrayList<Thing>()
        val places = StorefrontStreet.places(layout)
        val origin = k * STRETCH_PX
        for (o in layout.staticObjects) {
            if (o.type == SceneObjectType.PARASOL || !c.keepCandidate(o, layout.densityScheme)) continue
            out += Thing(kindOf(o, places.any { it === o }, near = false), origin + o.tileFractionX * STRETCH_PX, identOf(o))
        }
        val near = EndlessNearRow.planTogether(layout, SceneSalt.stretchSalt(seed, SceneSalt.LAYER_NEAR, k))
        for (e in near.objects) {
            if (e.source.type == SceneObjectType.PARASOL || !c.keepCandidate(e.source, layout.densityScheme)) continue
            out += Thing(kindOf(e.spec, false, near = true), origin + e.spec.tileFractionX * STRETCH_PX, identOf(e.spec))
        }
        for (s in near.shops) out += Thing(KIND_NEAR_PLACE, origin + s.tileFractionX * STRETCH_PX, identOf(s))
        return out
    }

    private fun kindOf(o: StaticSceneObject, place: Boolean, near: Boolean): Int {
        val k = when {
            place -> KIND_PLACE
            o.type == SceneObjectType.HOUSE -> 1
            o.type == SceneObjectType.TREE || o.type == SceneObjectType.PALM_TREE -> 2
            o.type == SceneObjectType.SKYSCRAPER -> 3
            else -> 10 + o.type.ordinal
        }
        return if (near) k + 100 else k
    }

    /**
     * The pairs of screens alike among [run] (every stretch's things, in order along the street): for each place, the
     * screen centred on it; two such screens alike when the kinds and the points of everything in them match one to one
     * within [n] px -- and, with [identity], what is known of each before it is drawn ([Thing.ident]) too. Two screens whose
     * centres are within one screen of each other are not compared: they overlap, so they share their things.
     */
    private fun sameScreens(run: List<Thing>, n: Float, identity: Boolean = false): Int {
        val sorted = run.sortedBy { it.x }
        val xs = FloatArray(sorted.size) { sorted[it].x }
        val anchors = sorted.indices.filter { sorted[it].kind == KIND_PLACE }
        class Screen(val at: Float, val things: List<Triple<Int, Float, Int>>, val key: String)
        val screens = anchors.map { a ->
            val cx = xs[a]
            var lo = java.util.Arrays.binarySearch(xs, cx - SCREEN_PX / 2).let { if (it < 0) -it - 1 else it }
            while (lo > 0 && xs[lo - 1] >= cx - SCREEN_PX / 2) lo--
            val list = ArrayList<Triple<Int, Float, Int>>()
            var i = lo
            while (i < xs.size && xs[i] <= cx + SCREEN_PX / 2) { list += Triple(sorted[i].kind, xs[i] - cx, sorted[i].ident); i++ }
            // Only the counts by kind go in the key: two alike screens have the same counts.
            val key = list.groupingBy { it.first }.eachCount().toSortedMap().toString()
            Screen(cx, list.sortedWith(compareBy({ it.first }, { it.second })), key)
        }
        var same = 0
        for ((_, group) in screens.groupBy { it.key }) {
            for (i in group.indices) for (j in i + 1 until group.size) {
                val a = group[i]
                val b = group[j]
                if (kotlin.math.abs(a.at - b.at) < SCREEN_PX) continue
                if (alike(a.things, b.things, n, identity)) same++
            }
        }
        return same
    }

    private fun alike(a: List<Triple<Int, Float, Int>>, b: List<Triple<Int, Float, Int>>, n: Float, identity: Boolean): Boolean {
        if (a.size != b.size) return false
        for (i in a.indices) {
            if (a[i].first != b[i].first) return false
            if (identity && a[i].third != b[i].third) return false
            if (kotlin.math.abs(a[i].second - b[i].second) > n) return false
        }
        return true
    }

    /**
     * How regular the points are: the places', houses' and trees' x on a period of a tenth of a stretch (a street's slot), as
     * a mean resultant length -- 1 when every point stands at one phase of the slot, near 0 when they are spread.
     */
    private fun slotRegularity(run: List<Thing>): Double {
        var sx = 0.0
        var sy = 0.0
        var n = 0
        for (t in run) {
            if (t.kind != 1 && t.kind != 2 && t.kind != KIND_PLACE) continue
            val a = 2 * Math.PI * (t.x / (STRETCH_PX / 10.0))
            sx += Math.cos(a)
            sy += Math.sin(a)
            n++
        }
        return if (n == 0) 0.0 else Math.hypot(sx, sy) / n
    }

    private fun run(themeId: String, stretches: Int, seed: Int): List<Thing> = (0 until stretches).flatMap { things(themeId, it, seed) }

    @Test
    fun `no two screens of the street alike over a run of stretches, and the places off the slots`() {
        for (theme in themes) {
            val r = run(theme, STRETCHES_TEST, SEED)
            // The screens are compared at the places: a theme whose stretches lost them would compare none and pass.
            if (!theme.startsWith("random:")) {
                assertTrue("$theme: places to compare the screens at", r.count { it.kind == KIND_PLACE } >= STRETCHES_TEST)
            }
            assertEquals("$theme: screens alike within ${N_PX.toInt()} px", 0, sameScreens(r, N_PX))
            val reg = slotRegularity(r)
            assertTrue("$theme: the points stand on a street's slots, regularity $reg", reg < 0.15)
        }
    }

    @Test
    fun `two scenes' seeds lay two different streets`() {
        for (theme in themes.take(3)) {
            val a = run(theme, 4, SEED).map { it.kind to it.x }
            val b = run(theme, 4, SEED + 1).map { it.kind to it.x }
            assertTrue("$theme: the same street for two seeds", a != b)
        }
    }

    /**
     * The long count, on request (`PAPERSCRAPE_LONG_STRETCHES=1`): 30 days at the factory speed and at the fastest. No screens
     * alike where decision 143 promises none: the built-in themes at both speeds, the random ones at the factory speed. A random
     * theme's street holds few things, and at the fastest some of its screens show the same kinds on the same points (80 to 90
     * in 15 552 stretches, measured 2026-12-18); the maintainer, told so, kept it: those are written, not failed.
     */
    @Test
    fun `long count, on request`() {
        // Skipped, and reported so, unless asked for.
        org.junit.Assume.assumeTrue("the long count is asked for with PAPERSCRAPE_LONG_STRETCHES=1", System.getenv("PAPERSCRAPE_LONG_STRETCHES") == "1")
        val report = StringBuilder()
        val failures = ArrayList<String>()
        for ((label, stretches) in listOf("factory speed, 30 days" to FACTORY_30_DAYS, "fastest, 30 days" to FASTEST_30_DAYS)) {
            for (theme in themes) {
                val t0 = System.nanoTime()
                val r = run(theme, stretches, SEED)
                val same = sameScreens(r, N_PX)
                val same48 = sameScreens(r, 2 * N_PX)
                val sameIdent = sameScreens(r, N_PX, identity = true)
                report.append(
                    "$label $theme: $stretches stretches, alike within 24 px = $same, within 48 px = $same48, " +
                        "within 24 px and the same types, deals and sizes = $sameIdent, " +
                        "regularity ${"%.3f".format(slotRegularity(r))}, ${"%.0f".format((System.nanoTime() - t0) / 1e9)} s\n",
                )
                java.io.File("build").mkdirs()
                java.io.File("build/endless_long_count.txt").writeText(report.toString())
                val promised = !theme.startsWith("random:") || stretches == FACTORY_30_DAYS
                if (promised && same > 0) failures += "$label $theme: $same screens alike ($sameIdent with the same types, deals and sizes)"
            }
        }
        assertEquals("screens alike (the whole count in build/endless_long_count.txt)", emptyList<String>(), failures)
    }

    companion object {
        const val STRETCH_PX = 1440f
        const val SCREEN_PX = 720f
        const val N_PX = 24f
        const val KIND_PLACE = 0
        const val KIND_NEAR_PLACE = 100
        const val STRETCHES_TEST = 60
        const val FACTORY_30_DAYS = 1167
        const val FASTEST_30_DAYS = 15552
        const val SEED = 0x6A1B
        const val ACCENT = 0xFF336699.toInt()
    }
}
