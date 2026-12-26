package com.paperscrape.livewallpaper.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The building windows' occupant rule, pinned at its source.
 *
 * The rule is about buildings only. Vehicle occupants cannot share it: a share of the glass and the
 * height table cannot agree by construction, and a car's people sized by the window rule come out 22%
 * smaller than a child pedestrian at the same depth. The vehicles are sized off the table (see
 * [SceneObjectRenderer.CAR_OCCUPANT_SCALE] and OccupantHeadFitTest); the buildings keep the window
 * share, and this file keeps it honest.
 *
 * ### Why this test exists
 *
 * One rule, not two. `drawWindowOccupant` sizes house, shop and tower occupants by
 * `winW * 0.85 / 60`, which puts a **head** at 51.9% of its pane and leaves the rest
 * glass. A bust sized by `glass / content` instead fills 100% of the pane and puts the head
 * at 72.6% -- every head in a vehicle would touch the roof line of its own window by
 * construction, on every vehicle and at every depth. Measured against the vehicle instead of the
 * pane, the same head sprite would be 31.3% of a sedan and 14.9% of a fire engine.
 *
 * Two such numbers are never compared unless something compares them. That is this file.
 *
 * ### Why the head and not the bust
 *
 * The two bust families do not carry the same amount of head in their canvases: matching *busts* would size the heads
 * apart. What a viewer compares is the head.
 *
 * ### What it pins
 *
 * [SceneObjectRenderer.OCCUPANT_HEAD_PANE_SHARE] is *derived* from the window rule rather than
 * typed, so the two cannot drift apart by editing the constant. What could still drift is the
 * window rule itself: someone changing `0.85` or the divisor inside `drawWindowOccupant` would move
 * the house occupants away from the constant. So the expression is read back out of the source,
 * the way `VehiclePedestrianScaleTest` reads the door accessories' blit. The pane's width cancels
 * out of the share (`winW * 0.85 / DIVISOR` scales the bust, the head is `WINDOW_HEAD_HEAD_UNITS`
 * of it), so it holds for every pane the pieces declare, whatever its size.
 */
class OneOccupantRuleTest {

    @Test
    fun `the window rule in the source is the share the constant declares`() {
        val (paneFraction, divisor) = windowOccupantRuleFromSource()
        assertEquals("drawWindowOccupant's pane fraction", 0.85f, paneFraction, 0.0001f)
        assertEquals(
            "drawWindowOccupant's divisor",
            SceneObjectRenderer.WINDOW_OCCUPANT_DIVISOR_UNITS,
            divisor,
            0.0001f,
        )
        assertEquals(
            "the buildings' share, read off the window's own expression",
            paneFraction * SceneObjectRenderer.WINDOW_HEAD_HEAD_UNITS / divisor,
            SceneObjectRenderer.OCCUPANT_HEAD_PANE_SHARE,
            0.0001f,
        )
        assertEquals("and that share is 51.9%", 0.5194f, SceneObjectRenderer.OCCUPANT_HEAD_PANE_SHARE, 0.0005f)
    }

    /**
     * And the shipped call site takes them from there, rather than from a seed.
     *
     * Read out of `drawCar`'s own source, the way this file reads the window rule: the property is
     * *where the choice is made*. A hash of the candidate's fields would pass the test above on any
     * day its ten values happened to land well.
     */
    @Test
    fun `drawCar deals its occupants instead of hashing them`() {
        val source = drawCarSource()
        // The cars' and the bus's people are seated by `drawCarOccupants`, handed the vehicle's own candidate and whether
        // the type its card deals seats two ([VehicleDeck], decision 123).
        assertTrue(
            "drawCar must hand its candidate to drawCarOccupants",
            source.lines().any { it.trim() == "drawCarOccupants(canvas, c.spec, shell, seasonIdx, type.seatsTwo)" },
        )
        val occupants = drawCarOccupantsSource()
        for (call in listOf(
            "SeatedOccupants.driverKind(spec)",
            "SeatedOccupants.driverSkin(spec)",
            "SeatedOccupants.passengerKind(spec)",
            "SeatedOccupants.passengerSkin(spec)",
            "SeatedOccupants.driverOutfit(spec)",
            "SeatedOccupants.passengerOutfit(spec)",
        )) {
            assertTrue("drawCarOccupants must take its occupants from $call", occupants.contains(call))
        }
        // The fire engine's driver, seated in drawCar itself, the same way.
        for (call in listOf("SeatedOccupants.driverKind(c.spec)", "SeatedOccupants.driverOutfit(c.spec)", "SeatedOccupants.driverSkin(c.spec)")) {
            assertTrue("drawCar must take the fire engine's driver from $call", source.contains(call))
        }
        assertTrue(
            "the seed hash that made every driver a woman must not come back",
            !source.contains("val driverSeed") && !occupants.contains("val driverSeed"),
        )

        // And the table the indices address really is [kind][season] with the two adult families
        // first, so "the driver is an adult" means the first two rows. The skin axis is not in the
        // table -- a seated figure is dealt a tone from `PeopleColours.SKIN` and the drawing is
        // fixed art plus masks -- but the family axis, the one this sentence is about, is an axis
        // of the table.
        val table = layerTableSource().readText()
            .substringAfter("val CAR = arrayOf(")
            .substringBefore("\n    )")
        val families = Regex("""person_(man|woman|boy|girl)_summer_head_car_fx""")
            .findAll(table).map { it.groupValues[1] }.toList()
        assertEquals(
            "the first two rows of the occupant table must be the two adults",
            listOf("man", "woman"), families.take(2),
        )
    }

    private companion object {
        /** `val s = (winW * 0.85f) / WINDOW_OCCUPANT_DIVISOR_UNITS`, read from the renderer. */
        fun windowOccupantRuleFromSource(): Pair<Float, Float> {
            val source = rendererSource().readText()
            val match = Regex("val s = \\(winW \\* ([0-9.]+)f\\) / ([A-Za-z_]+)").find(source)
                ?: error("drawWindowOccupant's scale expression has changed shape")
            val divisor = when (val name = match.groupValues[2]) {
                "WINDOW_OCCUPANT_DIVISOR_UNITS" -> SceneObjectRenderer.WINDOW_OCCUPANT_DIVISOR_UNITS
                else -> error("unexpected divisor $name")
            }
            return match.groupValues[1].toFloat() to divisor
        }

        /** `drawCar`'s body, so a rule can be read where it is written. */
        fun drawCarSource(): String = rendererSource().readText()
            .substringAfter("private fun drawCar(")
            .substringBefore("\n    private fun ")

        fun drawCarOccupantsSource(): String = rendererSource().readText()
            .substringAfter("private fun drawCarOccupants(")
            .substringBefore("\n    private fun ")

        /** `PeopleLayerTable.kt`, which is where the seated family lives. */
        fun layerTableSource(): File =
            sourceFile("src/main/kotlin/com/paperscrape/livewallpaper/engine/PeopleLayerTable.kt")

        fun rendererSource(): File =
            sourceFile("src/main/kotlin/com/paperscrape/livewallpaper/engine/SceneObjectRenderer.kt")

        fun sourceFile(suffix: String): File {
            var dir: File? = File(".").absoluteFile
            while (dir != null) {
                for (prefix in listOf("", "app/")) {
                    val candidate = File(dir, "$prefix$suffix")
                    if (candidate.isFile) return candidate
                }
                dir = dir.parentFile
            }
            error("could not locate $suffix")
        }
    }
}
