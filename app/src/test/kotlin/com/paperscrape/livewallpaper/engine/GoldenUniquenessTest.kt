package com.paperscrape.livewallpaper.engine

import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The scene determines the PNG: two goldens that describe the same scene must share one PNG.**
 *
 * ### The derivation
 *
 * A golden is an assertion against a *committed PNG*. If two goldens describe the same scene, their
 * two PNGs come out byte-identical — and the second one then has no way to fail that the first does
 * not already have. Its whole-frame assertion carries no information: any change that moves it moves
 * the other in the same instant, by the same pixels, for the same reason.
 *
 * What *does* carry information in that situation is the [GoldenFocus] — and a focus is an assertion
 * over a rectangle of **the same frame**, so it needs no second PNG to live on. Hence the property:
 * one scene, one PNG, however many focus rectangles that scene has earned.
 *
 * This is not a tidiness preference. It is a statement about the information content of an
 * assertion, and it is checkable by hashing files, which is what this does.
 *
 * ### Why the check is over the whole directory
 *
 * The goldens are asserted by several classes (`SceneGoldenTest`, `PeopleGoldenTest`,
 * `SkyWaterGoldenTest`, `SettingsGateScenesTest`, …) and committed into one folder. A class can keep
 * its own scenes apart — `PeopleGoldenTest.people-window` stands on `spring` rather than `sunset`,
 * which is what `day` draws, because two goldens of one frame under two names would double the
 * maintenance and halve the coverage — but two goldens of one scene can also sit in two different
 * classes, and from inside either file that pair is not visible.
 *
 * So the check is deliberately **over the committed directory rather than over one suite**. A guard
 * that only looked at its own class would pass with a pair split between two classes.
 *
 * ### Why this is a JVM test
 *
 * It is a property of the files in the repository, not of anything rendered: no device, no scene, no
 * backend. Running it here means it runs under `:app:testDebugUnitTest`, which is the first gate
 * anyone runs, rather than only when a phone is plugged in. Several JVM tests already read the
 * repository this way — `SpriteGeometryTest`, `SpriteCanvasConventionTest`,
 * `SpriteMeasurementClaimTest` — and this uses their idiom.
 *
 * ### There is no allowlist, and there must not be one
 *
 * An exception here would be a scene claiming to be two scenes. If a pair ever needs to be excused,
 * the pair is the defect and the fix is to make the two scenes actually differ or to merge them —
 * not to teach this test to look away. A guard with an escape hatch stops being evidence.
 */
class GoldenUniquenessTest {

    @Test
    fun `no two committed goldens are byte-identical`() {
        val dir = goldenDir()
        val pngs = dir.listFiles { f -> f.name.endsWith(".png") }?.sortedBy { it.name }.orEmpty()
        assertTrue("no goldens found in ${dir.path}", pngs.size >= 20)

        val byDigest = LinkedHashMap<String, MutableList<String>>()
        for (png in pngs) {
            val digest = MessageDigest.getInstance("SHA-256").digest(png.readBytes())
            val hex = digest.joinToString("") { "%02x".format(it) }
            byDigest.getOrPut(hex) { mutableListOf() } += png.name
        }

        val collisions = byDigest.filterValues { it.size > 1 }
        val report = collisions.entries.joinToString("; ") { (hex, names) ->
            "${names.joinToString(" = ")} (${hex.take(12)})"
        }
        assertTrue(
            "these goldens are byte-identical, so all but one of each group asserts nothing the " +
                "others do not already assert: $report. Two goldens with identical pixels are one " +
                "scene described twice: give them one PNG and put both sets of focus rectangles on " +
                "it, or make the scenes genuinely differ. Do not add an exception here -- see this " +
                "class's own doc for why there is no allowlist.",
            collisions.isEmpty(),
        )
    }

    private fun goldenDir(): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, prefix + "src/androidTest/assets/golden")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "could not locate src/androidTest/assets/golden from ${File(".").absolutePath}",
        )
    }
}
