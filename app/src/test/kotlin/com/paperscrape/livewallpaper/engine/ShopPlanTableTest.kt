package com.paperscrape.livewallpaper.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * [ShopPlanTable] is the plan of the places, to the bit.
 *
 * The app does not compute the plan when it starts: that costs ~566 ms of the main thread on
 * the BV6600 at every start of the wallpaper, for an answer that depends only on constants of the
 * code. [SceneObjectCatalog.planStreets] is the authority; this test runs it and
 * holds the table to its output -- where each street's five places stand and where each tree
 * the plan moved stands. Anything that moves a place -- a street's generator, a building's
 * width, an occluder -- fails here first, with the table it should now be written to
 * `app/build/shop-plan/ShopPlanTable.kt`, to be copied over the committed one.
 */
class ShopPlanTableTest {

    @Test
    fun `the committed table is the plan the planner computes, bit for bit`() {
        val planned = SceneObjectCatalog.planStreets()
        val folder = File("build/shop-plan").apply { mkdirs() }
        val written = File(folder, "ShopPlanTable.kt")
        written.writeText(ShopPlanTableSource.render(planned))
        val problems = ArrayList<String>()
        for ((id, plan) in planned) {
            val table = ShopPlanTable.planFor(id)
            when {
                plan == null && table != null -> problems += "$id: the planner parks its places by the fallback, the table places them"
                plan != null && table == null -> problems += "$id: the planner places its places, the table has no row for it"
                plan != null && table != null -> {
                    if (!plan.placeX.map { it.toRawBits() }.equals(table.placeX.map { it.toRawBits() })) {
                        problems += "$id: places planned ${plan.placeX.joinToString()} against the table's ${table.placeX.joinToString()}"
                    }
                    if (!plan.movedIndex.contentEquals(table.movedIndex) ||
                        !plan.movedX.map { it.toRawBits() }.equals(table.movedX.map { it.toRawBits() })
                    ) {
                        problems += "$id: moved ${plan.movedIndex.joinToString()} to ${plan.movedX.joinToString()} " +
                            "against the table's ${table.movedIndex.joinToString()} to ${table.movedX.joinToString()}"
                    }
                }
            }
        }
        for (id in ShopPlanTable.SHOP_X.keys - planned.keys) problems += "$id: in the table, not a built-in street"
        if (problems.isNotEmpty()) {
            fail(
                "ShopPlanTable is not the plan (${problems.size}):\n" + problems.joinToString("\n") +
                    "\nThe table it should be is in ${written.absolutePath}; copy it over " +
                    "app/src/main/kotlin/com/paperscrape/livewallpaper/engine/ShopPlanTable.kt.",
            )
        }
    }

    /**
     * **The 29 other streets of each theme** ([SceneDay.STREETS], one a day) are the plans the planner computes for
     * them, to the bit: [ShopPlanDays], written by this test to `app/build/shop-plan/ShopPlanDays.kt` when it is not.
     * Street 0 is [ShopPlanTable], held above.
     */
    @Test
    fun `the 29 other streets are the plans the planner computes, bit for bit`() {
        // On every core: a street's plan reads nothing another street's writes, and the bits are held below anyway.
        val rows = java.util.stream.IntStream.range(1, SceneDay.STREETS).parallel()
            .mapToObj { ShopPlans.render(SceneObjectCatalog.planStreets(SceneDay.planSalt(it))) }
            .collect(java.util.stream.Collectors.toList())
        val unplanned = rows.withIndex().flatMap { (i, row) -> row.lines().filter { it.endsWith(";-") }.map { "street ${i + 1}: ${it.substringBefore(';')}" } }
        assertEquals("every theme's street is placed by the plan, on every one of its streets", emptyList<String>(), unplanned)
        val folder = File("build/shop-plan").apply { mkdirs() }
        val written = File(folder, "ShopPlanDays.kt")
        written.writeText(ShopPlanDaysSource.render(rows))
        val problems = ArrayList<String>()
        if (ShopPlanDays.STREETS.size != rows.size) problems += "the table has ${ShopPlanDays.STREETS.size} streets, the planner ${rows.size}"
        for ((i, row) in rows.withIndex()) {
            if (ShopPlanDays.STREETS.getOrNull(i) != row) problems += "street ${i + 1} is not the planner's"
        }
        // Read back, each row is the plan it was written from: the reader and the writer agree.
        for ((i, row) in rows.withIndex()) {
            assertEquals("street ${i + 1} read back", row, ShopPlans.render(ShopPlans.parse(row)))
        }
        if (problems.isNotEmpty()) {
            fail(
                "ShopPlanDays is not the plan (${problems.size}):\n" + problems.joinToString("\n") +
                    "\nThe table it should be is in ${written.absolutePath}; copy it over " +
                    "app/src/main/kotlin/com/paperscrape/livewallpaper/engine/ShopPlanDays.kt.",
            )
        }
    }

    /**
     * The streets the app lays out from the table are the streets the planner would have laid out:
     * every static object of every built-in theme, every field, in order. The positions above could
     * agree while the table were applied to the wrong object; this is what would catch it. A layout is
     * the street followed by the theme's decorations (`layoutFor` appends them), so the street is its
     * first part.
     */
    @Test
    fun `every built-in street laid out from the table is the street the planner lays out`() {
        val planned = SceneObjectCatalog.plannedStreets()
        assertEquals(12, planned.size)
        for ((id, objects) in planned) {
            val laidOut = SceneObjectCatalog.layoutFor(id, 0xFF8899AA.toInt()).staticObjects
            assertTrue("$id: a layout shorter than its street", laidOut.size >= objects.size)
            assertEquals("$id: the street laid out from ShopPlanTable", objects, laidOut.subList(0, objects.size))
        }
    }
}

/** The source of [ShopPlanTable] for a plan: what the first test writes out. */
internal object ShopPlanTableSource {
    fun render(planned: Map<String, SceneObjectCatalog.StreetPlan?>): String = buildString {
        fun floats(x: FloatArray) = x.joinToString(", ") { "Float.fromBits(0x%08x) /* %s */".format(it.toRawBits(), it.toString()) }
        appendLine("package com.paperscrape.livewallpaper.engine")
        appendLine()
        appendLine("/**")
        appendLine(" * Where the places among the houses of each built-in street stand, and where each tree")
        appendLine(" * the plan moved to make room for them stands: [SceneObjectCatalog.planStreets]'s answer, computed")
        appendLine(" * when this table was generated instead of at every start of the app.")
        appendLine(" *")
        appendLine(" * **Generated by `ShopPlanTableTest`; do not edit by hand.** A theme's [SHOP_X] row is its places'")
        appendLine(" * `tileFractionX`, deepest first; its [MOVED_INDEX] row the indices, in the street as generated, of")
        appendLine(" * the trees the plan moved, and its [MOVED_X] row where each now stands. A theme the")
        appendLine(" * plan could not place has no row, and its street parks its places the way the planner does then.")
        appendLine(" * The test fails whenever this is not the planner's output to the bit, and writes the table it")
        appendLine(" * should be to `app/build/shop-plan/ShopPlanTable.kt`. Each value is the float's exact bits, with")
        appendLine(" * the decimal beside it for a reader.")
        appendLine(" */")
        appendLine("internal object ShopPlanTable {")
        appendLine("    val SHOP_X: Map<String, FloatArray> = mapOf(")
        for ((id, plan) in planned) if (plan != null) appendLine("        \"$id\" to floatArrayOf(${floats(plan.placeX)}),")
        appendLine("    )")
        appendLine()
        appendLine("    val MOVED_INDEX: Map<String, IntArray> = mapOf(")
        for ((id, plan) in planned) if (plan != null) appendLine("        \"$id\" to intArrayOf(${plan.movedIndex.joinToString(", ")}),")
        appendLine("    )")
        appendLine()
        appendLine("    val MOVED_X: Map<String, FloatArray> = mapOf(")
        for ((id, plan) in planned) if (plan != null) appendLine("        \"$id\" to floatArrayOf(${floats(plan.movedX)}),")
        appendLine("    )")
        appendLine()
        appendLine("    /** [id]'s plan, or null for a street the table does not place. */")
        appendLine("    fun planFor(id: String): SceneObjectCatalog.StreetPlan? {")
        appendLine("        val x = SHOP_X[id] ?: return null")
        appendLine("        return SceneObjectCatalog.StreetPlan(x, MOVED_INDEX.getValue(id), MOVED_X.getValue(id))")
        appendLine("    }")
        appendLine("}")
    }
}

/** The source of [ShopPlanDays] for the 29 rows: what the test above writes out. */
internal object ShopPlanDaysSource {
    fun render(rows: List<String>): String = buildString {
        appendLine("package com.paperscrape.livewallpaper.engine")
        appendLine()
        appendLine("/**")
        appendLine(" * The places among the houses of streets 1 to 29 of each built-in theme, and where each tree the plan moved")
        appendLine(" * for them stands ([SceneObjectCatalog.planStreets] of each street; street 0 is [ShopPlanTable]). One string a street,")
        appendLine(" * read by [ShopPlans.parse] when the scene first shows it: a theme a line, `id;places;moved indices;moved x`, each float")
        appendLine(" * as its bits in hexadecimal, `id;-` for a street the plan could not place.")
        appendLine(" *")
        appendLine(" * **Generated by `ShopPlanTableTest`; do not edit by hand.** The test fails whenever this is not the planner's output to")
        appendLine(" * the bit, and writes the table it should be to `app/build/shop-plan/ShopPlanDays.kt`.")
        appendLine(" */")
        appendLine("internal object ShopPlanDays {")
        appendLine("    /** Which candidates (`SceneDay.candidateSalt`) streets 1 to 29 are: the first 29 that keep street 0's rules for the seven buildings. */")
        appendLine("    val CANDIDATES: IntArray = intArrayOf(${ShopPlanDays.CANDIDATES.joinToString(", ")})")
        appendLine()
        appendLine("    val STREETS: Array<String> = arrayOf(")
        for (row in rows) {
            appendLine("        \"\"\"")
            for (line in row.trimEnd('\n').split('\n')) appendLine(line)
            appendLine("\"\"\".trimStart('\\n'),")
        }
        appendLine("    )")
        appendLine("}")
    }
}
