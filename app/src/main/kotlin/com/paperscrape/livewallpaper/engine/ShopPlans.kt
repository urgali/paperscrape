package com.paperscrape.livewallpaper.engine

/**
 * **The plans of the [SceneDay.STREETS] streets of each built-in theme** ([SceneObjectCatalog.planStreets] of each
 * street number): street 0 is [ShopPlanTable]; streets 1 to 29 are [ShopPlanDays], generated
 * with it by `ShopPlanTableTest` and read here a street at a time, when the scene first shows it -- a few hundred
 * characters parsed, so a start does not parse all thirty.
 */
internal object ShopPlans {

    /** Each street's plans once read; an atomic array, as the settings screen and the render thread can read one together. */
    private val parsed = java.util.concurrent.atomic.AtomicReferenceArray<Map<String, SceneObjectCatalog.StreetPlan?>>(SceneDay.STREETS)

    /** [id]'s plan on street [street], or null for a street the plan could not place, whose places the fallback parks. */
    fun planFor(id: String, street: Int): SceneObjectCatalog.StreetPlan? =
        if (street == 0) ShopPlanTable.planFor(id) else plansOf(street)[id]

    private fun plansOf(street: Int): Map<String, SceneObjectCatalog.StreetPlan?> =
        parsed.get(street) ?: synchronized(parsed) {
            parsed.get(street) ?: parse(ShopPlanDays.STREETS[street - 1]).also { parsed.set(street, it) }
        }

    /**
     * One street's row of [ShopPlanDays]: a theme a line, `id;places;moved indices;moved x`, each float as its bits in
     * hexadecimal; `id;-` for a theme whose street the plan could not place.
     */
    internal fun parse(row: String): Map<String, SceneObjectCatalog.StreetPlan?> {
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

    /** [parse]'s row for [plans]: what `ShopPlanTableTest` writes into [ShopPlanDays]. */
    internal fun render(plans: Map<String, SceneObjectCatalog.StreetPlan?>): String = buildString {
        fun floats(x: FloatArray) = x.joinToString(",") { "%08x".format(it.toRawBits()) }
        for ((id, plan) in plans) {
            if (plan == null) append(id).append(";-\n")
            else append(id).append(';').append(floats(plan.placeX)).append(';')
                .append(plan.movedIndex.joinToString(",")).append(';').append(floats(plan.movedX)).append('\n')
        }
    }
}
