package com.paperscrape.livewallpaper.engine

/**
 * **The street of a stretch** (decisions 143 and 144): where each stretch's objects come from, and where they stand.
 *
 * Where they come from, by the kind of theme:
 * - **built-in**, and **saved from a built-in** ([SceneObjectCatalog.builtInSourceOf]): the built-in theme's candidates
 *   made with the stretch's salt (houses, trees or palms, towers, the five places, the holidays' decorations); a saved theme
 *   keeps its colours, switches and quantities, which its customization carries;
 * - **random**, and **saved from a random theme** ([CustomThemeRegistry.randomSourceFor]): the random theme's street made with
 *   the stretch's salt;
 * - **saved or imported with no origin**: its own objects.
 *
 * Where they stand: never where the theme put them. Every object goes to a new x on every stretch ([freed]), kind by kind with
 * a smallest gap, its kind, depth, size and drawing kept; then the places are moved where their fronts are free ([layoutFor],
 * decisions 102 and 141). Built on the stretch builder's thread ([EndlessStreet]), never in a frame.
 */
object EndlessStreets {

    /**
     * Stretch [salt]'s street, with the fronts of its places free (decision 102: no front covered for more than 40 % by what
     * stands nearer, measured against each tree's crown as drawn and against the palm the *Palms* switch would put there). A
     * street that breaks it is made again with the next salt of a fixed sequence, at most [FRONT_TRIES] times; when every try
     * fails the least covered one stands, [lastFallback] says so and the count of such stretches goes up ([fallbacks]): never
     * silently. "Free" holds against the stretch's own objects and against its neighbours': a place's fronts keep away from the
     * stretch's ends by the widest reach of any object of the street ([seamMargin]).
     */
    fun layoutFor(themeId: String, accentColor: Int, salt: Int): SceneObjectLayout = layoutWithin(themeId, accentColor, salt, FRONT_LIMIT)

    /** [layoutFor] with the share a front may be covered at [limit]: the app's is [FRONT_LIMIT]; a test gives another. */
    internal fun layoutWithin(themeId: String, accentColor: Int, salt: Int, limit: Float): SceneObjectLayout {
        var best: SceneObjectLayout? = null
        var bestCover = Float.MAX_VALUE
        for (t in 0 until FRONT_TRIES) {
            val trySalt = if (t == 0) salt else SceneSalt.mix(salt + t * TRY_STEP)
            val l = clearFronts(freed(sourceOf(themeId, accentColor, trySalt), trySalt), trySalt)
            val cover = worstFront(l)
            if (cover <= limit) { lastNow()[0] = t + 1; return l }
            if (cover < bestCover) { bestCover = cover; best = l }
        }
        lastNow()[0] = -FRONT_TRIES
        fallbacks.incrementAndGet()
        return best!!
    }

    /**
     * The last [layoutFor] on the calling thread: how many tries it took, negative when all failed. One a thread, since the
     * stretches' thread and the drawing thread can both build a stretch at once, and each logs its own.
     */
    private val last: ThreadLocal<IntArray> = ThreadLocal.withInitial { IntArray(1) }

    /** The calling thread's [last], which [ThreadLocal.withInitial] never leaves null. */
    private fun lastNow(): IntArray = last.get()!!

    /** How many tries the calling thread's last [layoutFor] took: for the tests. */
    val lastTries: Int get() = kotlin.math.abs(lastNow()[0])

    /** Whether every try of the calling thread's last [layoutFor] failed and the least covered one stands. */
    val lastFallback: Boolean get() = lastNow()[0] < 0

    /** How many stretches stood on their least covered try since the process started. */
    val fallbacks = java.util.concurrent.atomic.AtomicInteger()

    /** Each object in front of a place as it is drawn: a leafy tree by its own crown, the rest as the plan reads them. */
    private fun boxesOf(o: StaticSceneObject, palms: Boolean): List<FloatArray> =
        SceneObjectCatalog.drawnOccluderBoxes(if (palms) swap(o) else o)

    /**
     * The worst covered share of a place's fronts in [l], with the trees as they stand and with the other species the *Palms*
     * switch can put in their places; 1 more when a trunk stands across a front (decision 102's second rule), so a street
     * without one ranks first and among those with one the least covered does; 2 when a front comes nearer a stretch's end
     * than [seamMargin].
     */
    fun worstFront(l: SceneObjectLayout): Float {
        val objs = l.staticObjects
        val margin = seamMargin(objs)
        var worst = 0f
        var trunk = false
        for (shop in StorefrontStreet.places(l)) {
            if (SceneObjectCatalog.frontRects(shop).any { it[0] < margin || it[2] > TILE_REF - margin }) return 2f
            if (trunkAcross(objs, shop)) trunk = true
            worst = maxOf(worst, coverOf(objs, shop))
        }
        return if (trunk) 1f + worst else worst
    }

    /**
     * How far past its own stretch the farthest-reaching object of a street can cover, less the 0.01 of the stretch every
     * object keeps from its ends: the widest reach of an occluder from its x, over every object of [objs] and both species,
     * plus a tenth for a neighbour whose objects are a little larger.
     */
    private fun seamMargin(objs: List<StaticSceneObject>): Float {
        var reach = 0f
        for (o in objs) {
            val x = o.tileFractionX * TILE_REF
            for (palms in BOTH_SPECIES) for (b in boxesOf(o, palms)) reach = maxOf(reach, x - b[0], b[2] - x)
        }
        return (reach * 1.1f - 0.01f * TILE_REF).coerceAtLeast(0f)
    }

    /**
     * The places' fronts made free: each place moved inward until its fronts keep [seamMargin] from the stretch's ends, no two
     * places' fronts on the same pixels; then, for a place still covered over [FRONT_LIMIT] or with a trunk across it
     * ([trunkAcross]), the objects in front of it that are not places, the most overlapping first, each moved to the first
     * spot of a shuffled row of [SPOTS] where none of its boxes crosses a farther place's fronts (nor, so, its trunk).
     * Kinds, depths, sizes and drawings stay; only x moves.
     */
    fun clearFronts(l: SceneObjectLayout, salt: Int): SceneObjectLayout {
        val objs = l.staticObjects.toMutableList()
        val margin = seamMargin(objs)
        val places = objs.indices.filter { SceneObjectCatalog.isShop(objs[it]) }
        fun move(i: Int, dx: Float) { objs[i] = objs[i].copy(tileFractionX = objs[i].tileFractionX + dx / TILE_REF) }
        for (i in places) {
            val (lo, hi) = spanOf(objs[i])
            var dx = 0f
            if (lo < margin) dx = margin - lo
            if (hi + dx > TILE_REF - margin) dx = TILE_REF - margin - hi
            if (dx != 0f) move(i, dx)
        }
        // Then no two places' fronts on the same pixels: left to right each place starts where the one before ends; past the
        // right margin, right to left the other way.
        val byX = places.sortedBy { objs[it].tileFractionX }
        for (k in 1 until byX.size) {
            val over = spanOf(objs[byX[k - 1]])[1] - spanOf(objs[byX[k]])[0]
            if (over > 0f) move(byX[k], over)
        }
        for (k in byX.indices.reversed()) {
            val limit = if (k == byX.lastIndex) TILE_REF - margin else spanOf(objs[byX[k + 1]])[0]
            val over = spanOf(objs[byX[k]])[1] - limit
            if (over > 0f) move(byX[k], -over)
        }
        val rnd = java.util.Random(salt.toLong() xor 0x5DEECE66DL)
        // Each spot anywhere in its 64th of the stretch: on a fixed row the objects moved would stand on the same few points,
        // and a sparse street's screens would come out alike (`EndlessStretchesTest`).
        val spots = (0 until SPOTS).map { (it + rnd.nextFloat()) / SPOTS }.shuffled(rnd)
        for (i in places) {
            if (coverOf(objs, objs[i]) <= FRONT_LIMIT && !trunkAcross(objs, objs[i])) continue
            val span = spanOf(objs[i])
            val nearer = objs.indices.filter { j ->
                j !in places && objs[j].depthFraction > objs[i].depthFraction &&
                    BOTH_SPECIES.any { palms -> boxesOf(objs[j], palms).any { it[2] > span[0] && it[0] < span[1] } }
            }.sortedByDescending { j ->
                boxesOf(objs[j], false).sumOf { b -> maxOf(0f, minOf(b[2], span[1]) - maxOf(b[0], span[0])).toDouble() }
            }
            for (j in nearer) {
                if (coverOf(objs, objs[i]) <= FRONT_LIMIT && !trunkAcross(objs, objs[i])) break
                val o = objs[j]
                val farther = places.filter { objs[it].depthFraction < o.depthFraction }.map { spanOf(objs[it]) }
                for (x in spots) {
                    if (x < 0.01f || x > 0.99f) continue
                    // Measured where it would stand: a tree's crown is dealt by its x. Its trunk is one of the boxes it is
                    // measured by (`TrunkAmongDrawnBoxesTest`), so boxes clear of the farther places' spans keep the trunk clear.
                    val moved = o.copy(tileFractionX = x)
                    val clear = BOTH_SPECIES.all { palms ->
                        boxesOf(moved, palms).all { b -> farther.none { sp -> b[2] > sp[0] && b[0] < sp[1] } }
                    }
                    if (clear) { objs[j] = moved; break }
                }
            }
        }
        return SceneObjectLayout(objs, l.cars, l.densityScheme)
    }

    /** The place [shop]'s worst covered front among [objs], with either species standing. */
    private fun coverOf(objs: List<StaticSceneObject>, shop: StaticSceneObject): Float {
        var worst = 0f
        for (palms in BOTH_SPECIES) {
            val boxes = ArrayList<FloatArray>()
            for (o in objs) if (o !== shop && o.depthFraction > shop.depthFraction) boxes.addAll(boxesOf(o, palms))
            for (f in SceneObjectCatalog.frontRects(shop)) worst = maxOf(worst, SceneObjectCatalog.coveredShare(f, boxes))
        }
        return worst
    }

    /**
     * Whether a trunk of something nearer than [shop] in [objs] stands across its front, with the trees as they stand or the
     * other species the *Palms* switch can put there ([SceneObjectCatalog.verticalMemberBox], decision 102's second rule).
     * Within the stretch: a neighbour's trunks are kept off by [seamMargin].
     */
    internal fun trunkAcross(objs: List<StaticSceneObject>, shop: StaticSceneObject): Boolean {
        val f = SceneObjectCatalog.frontRect(shop)
        for (o in objs) {
            if (o === shop || o.depthFraction <= shop.depthFraction) continue
            for (palms in BOTH_SPECIES) {
                val b = SceneObjectCatalog.verticalMemberBox(if (palms) swap(o) else o) ?: continue
                if (b[2] > f[0] && b[0] < f[2] && b[3] > f[1] && b[1] < f[3]) return true
            }
        }
        return false
    }

    private fun swap(o: StaticSceneObject): StaticSceneObject = when (o.type) {
        SceneObjectType.TREE -> o.copy(type = SceneObjectType.PALM_TREE)
        SceneObjectType.PALM_TREE -> o.copy(type = SceneObjectType.TREE)
        else -> o
    }

    /** The horizontal span of every front a place can show, reference pixels. */
    private fun spanOf(shop: StaticSceneObject): FloatArray {
        val fr = SceneObjectCatalog.frontRects(shop)
        return floatArrayOf(fr.minOf { it[0] }, fr.maxOf { it[2] })
    }

    private val BOTH_SPECIES = booleanArrayOf(false, true)
    private const val SPOTS = 64
    internal const val FRONT_TRIES = 12
    /** Decision 102's 40 %, less a hundredth for the 1 px grid the tests measure with. */
    private const val FRONT_LIMIT = 0.39f
    private const val TRY_STEP = 0x61C88647
    /** The stretch in the plan's reference pixels (`SceneObjectCatalog`: two screens of 1080). */
    internal const val TILE_REF = 2160f

    /** The objects stretch [salt] of [themeId] is made of, before [freed] places them. */
    private fun sourceOf(themeId: String, accentColor: Int, salt: Int): SceneObjectLayout {
        CustomThemeRegistry.randomSourceFor(themeId)?.let { return randomStreet(it, accentColor, salt) }
        builtInOf(themeId)?.let { return builtInStreet(it, salt) }
        val saved = CustomThemeRegistry.overrideLayoutFor(themeId) ?: CustomThemeRegistry.customEntry(themeId)?.layout
        saved?.let { SceneObjectCatalog.builtInSourceOf(it) }?.let { return builtInStreet(it, salt) }
        // A street of its own (a theme an old release saved from a random one): it holds the objects that stood, so each keeps
        // the coin of the place it was saved in, and as many stand on every stretch as on the street saved (decision 150).
        val own = SceneObjectCatalog.layoutFor(themeId, accentColor)
        return own.copy(staticObjects = own.staticObjects.map { it.copy(savedTileX = it.tileFractionX) })
    }

    /** A built-in id that no saved override replaces: null for any other theme. */
    private fun builtInOf(themeId: String): String? {
        if (CustomThemeRegistry.overrideLayoutFor(themeId) != null) return null
        return SceneObjectCatalog.BUILT_IN_STREETS.firstOrNull { it.first == themeId }?.first
    }

    /**
     * Built-in [id]'s candidates with [salt]: its street and its decorations, where they were generated. Their places'
     * frontages are not kept apart here: [freed] gives every object a new x and keeps them apart there, so doing it here
     * too would be work thrown away, a fifth of a stretch's time.
     */
    fun builtInStreet(id: String, salt: Int): SceneObjectLayout {
        val tree = SceneObjectCatalog.BUILT_IN_STREETS.first { it.first == id }.second
        val statics = SceneObjectCatalog.streetBeforeShops(id, tree, salt) +
            SceneObjectCatalog.seasonalDecorationCandidates(id, salt)
        return SceneObjectLayout(staticObjects = statics, cars = emptyList())
    }

    /**
     * Random theme [id]'s street with [salt]: the objects its stretch is born with ([RandomSceneGenerator.born], which reads
     * no colour), with trees and every category ([SceneObjectCatalog.withEveryCategory]) and its decorations; no car, as
     * [builtInStreet].
     */
    fun randomStreet(id: String, accentColor: Int, salt: Int): SceneObjectLayout {
        val born = SceneObjectLayout(RandomSceneGenerator.born(id, salt).staticObjects, emptyList())
        val full = SceneObjectCatalog.withEveryCategory(SceneObjectCatalog.withTrees(born, id, random = true, salt = salt), id, accentColor, salt)
        return SceneObjectLayout(full.staticObjects + SceneObjectCatalog.seasonalDecorationCandidates(id, salt), emptyList())
    }

    /** The smallest gap between two objects of one kind, as a share of the stretch (two screens). */
    private fun gapOf(type: SceneObjectType): Float = when (type) {
        SceneObjectType.SKYSCRAPER -> 0.05f
        SceneObjectType.TREE, SceneObjectType.PALM_TREE, SceneObjectType.PARASOL -> 0.03f
        else -> 0.02f
    }

    /**
     * **The free places** (decision 144): every object of [layout] at a new x, its kind, depth, size and drawing kept. Group
     * by group ([kindOf]) the objects are spread over the stretch at random with a smallest gap -- `n` sorted uniform draws
     * squeezed into what the gaps leave, each object to a spot in a shuffled order, so depth and x are not tied -- and kept off
     * the stretch's two ends by half a gap, so two stretches side by side keep the gap too. The places' frontages are then kept
     * apart ([SceneObjectCatalog.separateShopFrontages]).
     */
    fun freed(layout: SceneObjectLayout, salt: Int): SceneObjectLayout {
        val rnd = java.util.Random(salt.toLong() * 0x9E3779B97F4A7C15uL.toLong())
        val out = layout.staticObjects.toMutableList()
        val byKind = out.indices.groupBy { kindOf(out[it]) }
        for ((kind, indices) in byKind.toSortedMap()) {
            val n = indices.size
            // At most [MAX_HELD] of the stretch held by the gaps: the rest is the play that keeps the points out of a row.
            val gap = minOf(gapOfKind(kind, out[indices.first()].type), MAX_HELD / n)
            val free = (1f - gap - (n - 1) * gap).coerceAtLeast(0f)
            val u = FloatArray(n) { rnd.nextFloat() * free }.also { it.sort() }
            val spots = FloatArray(n) { gap / 2f + it * gap + u[it] }
            val order = indices.shuffled(rnd)
            for (j in 0 until n) out[order[j]] = out[order[j]].copy(tileFractionX = spots[j].coerceIn(0.01f, 0.99f))
        }
        // Keeping the places' frontages apart can move a tree or a place across the stretch's end (it wraps, as on a theme's
        // own tile): put back within 0.01 of the end, the margin every object keeps ([seamMargin] counts on it), so
        // nothing of this stretch reaches the next one's places further than [seamMargin] allows.
        val apart = SceneObjectCatalog.separateShopFrontages(out).map { o ->
            if (o.tileFractionX in 0.01f..0.99f) o else o.copy(tileFractionX = o.tileFractionX.coerceIn(0.01f, 0.99f))
        }
        return SceneObjectLayout(apart, layout.cars, layout.densityScheme)
    }

    /**
     * The groups [freed] spreads one by one: the houses and the places among them together (so a house never stands on a
     * place's spot -- `EndlessOverlapTest`); the towers behind them; trees and palms; the parasols; each decoration.
     */
    private fun kindOf(o: StaticSceneObject): Int = when (o.type) {
        SceneObjectType.HOUSE -> 0
        SceneObjectType.SKYSCRAPER -> if (SceneObjectCatalog.isShop(o)) 0 else 1
        SceneObjectType.TREE, SceneObjectType.PALM_TREE -> 2
        SceneObjectType.PARASOL -> 3
        else -> 10 + o.type.ordinal
    }

    private fun gapOfKind(kind: Int, type: SceneObjectType): Float = if (kind == 0) HOUSES_AND_PLACES_GAP else gapOf(type)

    /** The smallest gap between two of the houses and places, as a share of the stretch: 0.055 x 1440 = 79 px on the BV6600. */
    private const val HOUSES_AND_PLACES_GAP = 0.055f

    /** The most of a stretch the gaps of one group may hold. */
    private const val MAX_HELD = 0.6f
}
