package com.paperscrape.livewallpaper.engine

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The edge displacement between the driver that is **running** and the GL references that are **committed**, held under
 * [GlGolden.EdgeDisplacement.CHARACTERISED_MAX_DISPLACED_FRACTION] on `gl-day`, `gl-lake-busy` and `gl-thunderstorm`.
 *
 * ## What it reads
 *
 * The committed `gl-*.png` are drawn on the BV6600's PowerVR Rogue GE8320, the driver this runs on, so it reads
 * **0.00%**, and keeps reading ~0 until a second GPU vendor exists. A reading other than ~0 on this device is not a driver
 * gap: it is the scene having moved, and the reference itself fails beside it.
 *
 * ## Why it is kept
 *
 * With its 2% limit, for two reasons: a run that reported nothing would be indistinguishable from a run that did not
 * happen, and on the day a second driver does appear this is the number that says whether its edges sit inside the band
 * two GPUs were measured in -- between a OnePlus 6T's Adreno 630 and references drawn by the emulator's software GL, 0.92
 * to 1.4% of the outline (2026-09).
 *
 * ## The decision this records
 *
 * The driver gap is closed **as a decision, not as a fix**: the two ways to remove it are per-driver reference sets, which
 * double the maintenance and make "the reference" ambiguous, or a shader change that takes away the driver's freedom at an
 * edge. Both cost more than a gap comfortably under the gate.
 */
@RunWith(AndroidJUnit4::class)
class GlDriverGapGuardTest {

    @Test
    fun theDriverGapIsStillTheOneThatWasCharacterised() {
        val limit = GlGolden.EdgeDisplacement.CHARACTERISED_MAX_DISPLACED_FRACTION
        val measured = LinkedHashMap<String, Double>()
        for (scene in listOf(SharedGoldenScenes.day(), SharedGoldenScenes.lakeBusy(), SharedGoldenScenes.thunderstorm())) {
            val golden = GlGolden.committed("gl-${scene.name}")
            val result = GlGolden.render(scene)
            try {
                measured[scene.name] = GlGolden.edgeDisplacement(golden, result.bitmap)
            } finally {
                result.bitmap.recycle()
            }
            golden.recycle()
        }
        val report = measured.entries.joinToString { "${it.key} ${"%.2f".format(it.value * 100)}%" }
        Log.i("GLDRIVERGAP", "edge displacement against the committed goldens: $report")
        for ((name, displaced) in measured) {
            assertTrue(
                "the driver gap on '$name' has grown to ${"%.2f".format(displaced * 100)}% of the " +
                    "outline, past the ${"%.0f".format(limit * 100)}% it was characterised within " +
                    "(${"%.0f".format(GlGolden.EdgeDisplacement.MAX_DISPLACED_FRACTION * 100)}% is " +
                    "where the golden itself starts failing). Measured this run: $report. The " +
                    "goldens are drawn on the BV6600's PowerVR GE8320, so the expected reading " +
                    "there is ~0: unless this device is not the one the goldens were drawn on, " +
                    "the scene moved.",
                displaced <= limit,
            )
        }
    }
}
