package com.paperscrape.livewallpaper.engine

/**
 * **The row below the road, planned with the street: one city** (decision 147; the maintainer, 2026-12-18: «Una città
 * sola, pensata insieme»). One plan decides a stretch's two rows together:
 * - **Decision 105's quantities**: the row below holds exactly what [SceneObjectCatalog.nearRowOf] gives it (houses, trees,
 *   palms, decorations, two places), with their depths, so the same levels (decision 119), the same switches and the same
 *   quantities (each thing keeps its candidate's coin, `keepCandidate`).
 * - **In spots of its own**: each thing stands where the plan puts it, not a third of a stretch on from the one above; a
 *   tree's drawing is dealt by its spot, and the houses and the seven buildings by the dice the two rows share (decision 60).
 * - **Planned together**: the two places below stand half a stretch apart (105) and as far from a place above as
 *   [SHOP_TRIES] tries find, [SHOP_APART] of the stretch enough: the buildings mostly alternate on the two sides of the road
 *   (one place below in seven still stands within [SHOP_APART] of one above, against nearly one in two with 105's copy).
 * - **Free fronts** (decisions 102 and 141, as 105 reads them below the road): nothing nearer than a place below stands
 *   across its front; a place keeps from the stretch's ends as far as the widest thing reaches.
 * - **The meadow**: two houses do not hide each other for more than half of the narrower (105), and what is not a
 *   decoration keeps a smallest distance, as the free places do.
 *
 * All at the size of the row below's plan, as 105, each tree by its crown as drawn and by the palm the *Palms* switch can put
 * there ([SceneObjectCatalog.drawnNearExtent]). Only when a stretch is built, on the
 * stretch builder's thread ([EndlessStreet]): never in a frame.
 */
object EndlessNearRow {

    /** The near row of the stretch whose street is [top], planned with it from [salt]. */
    fun planTogether(top: SceneObjectLayout, salt: Int): SceneObjectCatalog.NearRowPlan {
        val base = SceneObjectCatalog.nearRowOf(top)
        val rnd = java.util.Random(salt.toLong() xor 0x2545F4914F6CDD1DL)
        var reach = 0f
        fun extent(o: StaticSceneObject): FloatArray = SceneObjectCatalog.drawnNearExtent(o) ?: ZERO
        // A tree's crown and a house's drawing are dealt by their x: the widest reach over a few positions, a tenth more.
        for (e in base.objects) for (i in 0 until 8) {
            val x = extent(e.spec.copy(tileFractionX = (i + 0.5f) / 8f)); reach = maxOf(reach, -x[0] * 1.1f, x[1] * 1.1f)
        }
        for (s in base.shops) { val x = extent(s); reach = maxOf(reach, -x[0], x[1]) }
        val margin = reach / TILE_PX
        val topPlaces = StorefrontStreet.places(top).map { it.tileFractionX }

        // The two places first: half a tile apart and inside the stretch by the widest reach (never broken: the first try
        // that keeps it is the floor), as far from a place of the street above as the tries find, [SHOP_APART] enough.
        val shopSpecs = ArrayList<StaticSceneObject>()
        if (base.shops.isNotEmpty()) {
            var best: List<StaticSceneObject>? = null
            var bestApart = -Float.MAX_VALUE
            var fallback: List<StaticSceneObject>? = null
            var fallbackInside = -Float.MAX_VALUE
            for (t in 0 until SHOP_TRIES) {
                val x0 = rnd.nextFloat()
                val specs = base.shops.indices.map { k ->
                    base.shops[k].copy(tileFractionX = wrap(x0 + k * 0.5f + (rnd.nextFloat() - 0.5f) * 2f * SHOP_JITTER))
                }
                var inside = Float.MAX_VALUE
                var apart = Float.MAX_VALUE
                for (sp in specs) {
                    val ext = extent(sp)
                    inside = minOf(inside, sp.tileFractionX + ext[0] / TILE_PX - margin, 1f - margin - sp.tileFractionX - ext[1] / TILE_PX)
                    for (p in topPlaces) apart = minOf(apart, ringDistance(sp.tileFractionX, p))
                }
                if (inside > fallbackInside) { fallbackInside = inside; fallback = specs }
                if (inside >= 0f && apart > bestApart) { bestApart = apart; best = specs }
                if (best != null && bestApart >= SHOP_APART) break
            }
            shopSpecs += (best ?: fallback!!).sortedBy { it.tileFractionX }
        }
        val shopSources = if (base.shops.isEmpty()) emptyList() else bestOrder(base, shopSpecs)
        val fronts = shopSpecs.map { s -> val f = extent(s); floatArrayOf(s.tileFractionX * TILE_PX + f[0], s.tileFractionX * TILE_PX + f[1]) }

        // Then the rest, the widest first: each at the first of a shuffled row of spots that keeps the rules.
        val spots = (0 until SPOTS).map { (it + rnd.nextFloat()) / SPOTS }.shuffled(rnd)
        val entries = base.objects.sortedByDescending { val x = extent(it.spec); x[1] - x[0] }
        val notDecor = base.objects.count { spaced(it.spec.type) }
        val gap = if (notDecor > 0) MIN_GAP / notDecor else 0f
        val placed = ArrayList<SceneObjectCatalog.NearRowEntry>()
        var dropped = 0
        for (e in entries) {
            val isHouse = e.spec.type == SceneObjectType.HOUSE
            val spaced = spaced(e.spec.type)
            var chosen = Float.NaN
            for (pass in 0 until 2) {
                for (x in spots) {
                    if (x < 0.01f || x > 0.99f) continue
                    // Measured where it would stand: a tree's crown and a house's drawing are dealt by their x.
                    val ext = extent(e.spec.copy(tileFractionX = x))
                    // A house drawn wholly inside its stretch: the next stretch's houses are not known here, and two houses
                    // either side of the seam then never cover each other (decision 105).
                    if (isHouse && (x * TILE_PX + ext[0] < 0f || x * TILE_PX + ext[1] > TILE_PX)) continue
                    if (crossesAFront(x, ext, e.spec.depthFraction, shopSpecs, fronts)) continue
                    if (isHouse && hidesAHouse(x, ext, placed)) continue
                    if (pass == 0 && spaced && placed.any { p -> spaced(p.spec.type) && ringDistance(p.spec.tileFractionX, x) < gap }
                    ) continue
                    chosen = x
                    break
                }
                if (!chosen.isNaN()) break
            }
            if (chosen.isNaN()) { dropped++; continue }
            placed += SceneObjectCatalog.NearRowEntry(e.source, e.spec.copy(tileFractionX = chosen))
        }
        lastDropped = dropped
        return SceneObjectCatalog.NearRowPlan(placed.sortedBy { it.spec.tileFractionX }, shopSpecs, shopSources)
    }

    /** For the tests and the probes, never for drawing: how many things the last [planTogether] left out. */
    @Volatile var lastDropped = 0; private set

    /** The places' sources in the order of [shops] (each shop is its source's copy, matched by everything but x). */
    private fun bestOrder(base: SceneObjectCatalog.NearRowPlan, shops: List<StaticSceneObject>): List<StaticSceneObject> {
        val left = base.shops.indices.toMutableList()
        return shops.map { s ->
            val k = left.first { base.shops[it].copy(tileFractionX = s.tileFractionX) == s }
            left.remove(k)
            base.shopSources[k]
        }
    }

    /** Whether something at [x], [ext] wide, nearer than a place below, stands across that place's front. */
    internal fun crossesAFront(x: Float, ext: FloatArray, depth: Float, shops: List<StaticSceneObject>, fronts: List<FloatArray>): Boolean {
        for (k in shops.indices) {
            if (depth <= shops[k].depthFraction) continue
            if (overlap(x * TILE_PX + ext[0], x * TILE_PX + ext[1], fronts[k][0], fronts[k][1]) > 0f) return true
        }
        return false
    }

    /** Whether a house at [x] and one already placed cover each other for more than half of the narrower (decision 105). */
    private fun hidesAHouse(x: Float, ext: FloatArray, placed: List<SceneObjectCatalog.NearRowEntry>): Boolean {
        for (p in placed) {
            if (p.spec.type != SceneObjectType.HOUSE) continue
            val o = SceneObjectCatalog.drawnNearExtent(p.spec) ?: continue
            val narrower = minOf(ext[1] - ext[0], o[1] - o[0])
            val px = p.spec.tileFractionX * TILE_PX
            if (overlap(x * TILE_PX + ext[0], x * TILE_PX + ext[1], px + o[0], px + o[1]) > narrower / 2f) return true
        }
        return false
    }

    /**
     * The pixels two spans share, the spans also taken a stretch along either way: the near row's places and houses stand
     * inside their stretch, so across the seam this finds nothing of theirs; it keeps a tree reaching past the end off a
     * place's front at the other end of the same stretch, the margin [crossesAFront] keeps from the next one's.
     */
    internal fun overlap(a0: Float, a1: Float, b0: Float, b1: Float): Float {
        var best = 0f
        for (shift in floatArrayOf(-TILE_PX, 0f, TILE_PX)) best = maxOf(best, minOf(a1, b1 + shift) - maxOf(a0, b0 + shift))
        return best
    }

    /** Houses, trees and palms keep a distance between them; the seasonal decorations and the parasols do not. */
    private fun spaced(t: SceneObjectType): Boolean = t == SceneObjectType.HOUSE || t == SceneObjectType.TREE || t == SceneObjectType.PALM_TREE

    private fun wrap(x: Float): Float = ((x % 1f) + 1f) % 1f
    private fun ringDistance(a: Float, b: Float): Float { val d = kotlin.math.abs(a - b) % 1f; return minOf(d, 1f - d) }

    /** The stretch in the plan's pixels ([EndlessStreets.TILE_REF]: two of `SceneObjectCatalog`'s reference 1080). */
    const val TILE_PX = EndlessStreets.TILE_REF
    /** How far a place below keeps from a place above, as a share of the stretch. */
    const val SHOP_APART = 0.06f
    private const val SHOP_JITTER = 0.05f
    private const val SHOP_TRIES = 200
    private const val SPOTS = 256
    /** The share of the stretch the things that are not decorations keep between them, divided by how many there are. */
    private const val MIN_GAP = 0.6f
    private val ZERO = floatArrayOf(0f, 0f)
}
