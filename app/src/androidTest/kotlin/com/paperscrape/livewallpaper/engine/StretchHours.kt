package com.paperscrape.livewallpaper.engine

import androidx.test.platform.app.InstrumentationRegistry

/**
 * **The scenes the tests of the stretches' hours draw** ([EndlessBarWeatherTest], [EndlessOffScreenDoorwaysTest],
 * [RebuiltListDoorwaysTest], [DrawnRostersOnlyTest], [EndlessJumpBackDoorwaysTest]): a theme's street renderer drawn alone,
 * or drawing the endless street of seed [SEED] as the wallpaper's does (this one also builds its own street, which is
 * not drawn: [endless]), its frames drawn on [SceneGolden.BlankTarget] at [WIDTH] x [HEIGHT] by day. Which stretches a frame shows is set by the
 * ground's bias ([GroundGeometry.scrollTileBias]): 0 shows stretches -1 and 0, -1 shows 0 and 1, and a bias b shows -1 - b
 * and -b.
 */
internal object StretchHours {
    const val SEED = 77
    const val WIDTH = 720f
    const val HEIGHT = 1440f

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    /** Theme [theme]'s own street, drawn alone with [c]. */
    fun alone(theme: String, c: SceneCustomization): SceneObjectRenderer =
        SceneObjectRenderer(SceneObjectCatalog.layoutFor(theme, ThemeCatalog.byId(theme).accentColor), c, context, theme)

    /**
     * A renderer of [theme] with [c] drawing the endless street of [SEED], as the scene's does; built with
     * `streetDrawnByStretches` at its default, it also builds its own street, which the wallpaper's scene renderer does not.
     */
    fun endless(theme: String, c: SceneCustomization): SceneObjectRenderer = alone(theme, c).also {
        it.endless = EndlessStreet(it, context, theme, ThemeCatalog.byId(theme).accentColor, c, SEED)
    }

    /** One frame of [r] at scene time [t] and hour [hour], the ground biased by [bias] tiles. */
    fun frame(r: SceneObjectRenderer, t: Double, hour: Float, bias: Int = 0) {
        r.draw(SceneGolden.BlankTarget, GroundGeometry(0f, 2f * WIDTH, bias), 1f, SceneTime(t), WIDTH, HEIGHT, hour)
    }

    /** The stretches the last frame of [r] showed, left to right. */
    fun shownCopies(r: SceneObjectRenderer): List<Int> {
        val e = checkNotNull(r.endless) { "not an endless street" }
        return (0 until e.shown).map { e.copy(it) }
    }

    /** The renderer of stretch [copy] in the last frame of [r]. */
    fun stretch(r: SceneObjectRenderer, copy: Int): SceneObjectRenderer {
        val e = checkNotNull(r.endless) { "not an endless street" }
        for (j in 0 until e.shown) if (e.copy(j) == copy) return e.child(j)
        error("stretch $copy is not on the screen: ${shownCopies(r)}")
    }

    /**
     * Every doorway of [r] -- who is in, who walks out or in, from when, for how long, the glass at [t] -- and the flips its
     * bar's tables and shop window read, one line each: two renderers of one street at one moment give the same lines.
     */
    fun hours(r: SceneObjectRenderer, t: Double): List<String> {
        val lines = r.doorwaysForTest().map { d ->
            "in ${d.shown}, walker ${d.walker} leaving ${d.leaving} window ${d.window} way ${d.direction} from ${d.start} for ${d.duration}, glass ${d.glassAt(t)}"
        }
        val f = r.terraceForTest
        return lines + "tables in use ${f.on}, from and to ${use(f)}"
    }

    /** Every stretch of use the tables remember, from and to, the latest first. */
    fun use(f: BarTerrace.Flips): List<Pair<Double, Double>> = (0 until BarTerrace.STRETCHES).map { f.startOf(it) to f.endOf(it) }

    /**
     * Whether the ring of the endless street [r] draws holds [renderer]: a stretch its last frame showed, or one kept off
     * the screen ([EndlessStreet.keptOffScreen]).
     */
    fun inRing(r: SceneObjectRenderer, renderer: SceneObjectRenderer): Boolean {
        val e = checkNotNull(r.endless) { "not an endless street" }
        for (j in 0 until e.shown) if (e.child(j) === renderer) return true
        for (s in 0 until EndlessStreet.RING) if (e.keptOffScreen(s) === renderer) return true
        return false
    }

    /** How many of [r]'s doorways have somebody walking out or in. */
    fun walking(r: SceneObjectRenderer): Int = r.doorwaysForTest().count { it.walker >= 0 }

    /** The first line where [a] and [b] differ, for a failure's message. */
    fun firstDifference(a: List<String>, b: List<String>): String {
        if (a.size != b.size) return "${a.size} lines against ${b.size}"
        val i = a.indices.first { a[it] != b[it] }
        return "line $i: ${a[i]} | ${b[i]}"
    }

    /** The street [r] draws asks its builder for nothing more. */
    fun retire(vararg r: SceneObjectRenderer) {
        for (x in r) x.endless?.retire()
    }
}
