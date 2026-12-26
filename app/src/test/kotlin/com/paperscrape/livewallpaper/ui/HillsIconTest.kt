package com.paperscrape.livewallpaper.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ***Hills*' icon is its own drawing** (decision 107: each row's icon is the thing of its row; decision 161: the drawing
 * the maintainer approved). `ui/icons/Hills.kt` draws [APPROVED] -- a ground line under two round hills, the near one in
 * front, the far one coming out from behind it -- call for call and number for number to three decimals, as one stroke 2
 * units wide with butt ends, mitred corners and no fill, inside the 24 x 24 of the Material icons beside it. The *Hills*
 * row draws it and the *Mountains* row Material's outlined Terrain, [MATERIAL_TERRAIN], which is the library's outlined
 * Landscape too: the two rows' drawings differ, and Mountains and the main page's row draw the library's pixels.
 * The path takes those five arguments and no others, inside no group. The sources are read as text with their comments
 * taken off: a call commented out does not count.
 */
class HillsIconTest {

    @Test
    fun `the icon is the approved path, one stroke 2 units wide with no fill, to three decimals`() {
        val code = codeOf(HILLS)
        val expected = svgCalls(APPROVED)
        val drawn = kotlinCalls(code)
        assertEquals("the path's calls, in their order", expected.map { it.first }, drawn.map { it.first })
        for (i in expected.indices) {
            assertEquals("call $i: its numbers", expected[i].second.size, drawn[i].second.size)
            for (j in expected[i].second.indices) {
                assertEquals("call $i ${expected[i].first}, number $j", expected[i].second[j], drawn[i].second[j], 0.0005)
            }
        }
        // One path, stroked: a `materialPath` fills its shape, and a filled ground line would be a bar.
        assertEquals("one path call", 1, Regex("""\bpath\s*\(""").findAll(code).count())
        assertTrue("no filled path", "materialPath" !in code)
        val args = pathArguments(code)
        // These five and no more: an alpha, a miter limit or a group around the path would change the drawing too.
        assertEquals("the path's arguments", setOf("fill", "stroke", "strokeLineWidth", "strokeLineCap", "strokeLineJoin"), args.keys)
        assertTrue("no group", !Regex("""\bgroup\s*\(""").containsMatchIn(code))
        assertEquals("no fill", "null", args["fill"])
        assertEquals("a stroke the row's tint colours", "SolidColor(Color.Black)", args["stroke"])
        assertEquals("2 units wide", 2.0, args["strokeLineWidth"]?.removeSuffix("f")?.toDoubleOrNull() ?: Double.NaN, 0.0)
        assertEquals("butt ends", "StrokeCap.Butt", args["strokeLineCap"])
        assertEquals("mitred corners", "StrokeJoin.Miter", args["strokeLineJoin"])
    }

    @Test
    fun `the icon and its stroke stand inside the 24 x 24`() {
        val code = codeOf(HILLS)
        val half = (pathArguments(code)["strokeLineWidth"]?.removeSuffix("f")?.toDoubleOrNull() ?: Double.NaN) / 2
        val drawn = kotlinCalls(code)
        assertTrue("a path is drawn", drawn.isNotEmpty())
        for ((name, numbers) in drawn) {
            assertTrue("$name: absolute, each number a place in the grid", !name.endsWith("Relative"))
            for (v in numbers) assertTrue("$name $v, half the stroke either side, inside 0..24", v - half >= 0.0 && v + half <= 24.0)
        }
    }

    @Test
    fun `the Hills row draws Hills, the Mountains row Material's Terrain`() {
        val world = codeOf(WORLD).lines().map { it.trim() }
        assertTrue("WorldSceneScreen imports the icon", world.contains("import com.paperscrape.livewallpaper.ui.icons.Hills"))
        assertTrue("the Hills row draws Hills", row(world, "Hills").contains("icon = Hills,"))
        assertTrue("the Mountains row draws Terrain", row(world, "Mountains").contains("icon = Icons.Outlined.Terrain,"))
    }

    @Test
    fun `Hills is not Mountains' drawing, and Mountains and the main page's row keep Material's Terrain`() {
        val outlined = codeOf(OUTLINED)
        val material = svgCalls(MATERIAL_TERRAIN)
        val terrain = drawingOf(outlined, "Terrain")
        assertEquals("Mountains' icon: Material's outlined Terrain", material, terrain)
        assertEquals("the main page's Landscape: the same path", material, drawingOf(outlined, "Landscape"))
        assertNotEquals("Hills and Mountains, the same drawing", terrain, kotlinCalls(codeOf(HILLS)))
    }

    /** The lines of the World & scene row titled [title], from its title to its tap. */
    private fun row(lines: List<String>, title: String): List<String> {
        val first = lines.indexOf("title = \"$title\",")
        assertTrue("one row titled $title", first >= 0 && lines.lastIndexOf("title = \"$title\",") == first)
        val end = (first until lines.size).first { lines[it].startsWith("onClick = ") }
        return lines.subList(first, end + 1)
    }

    /**
     * The path calls `Icons.Outlined.[name]` draws in [code]: those of its own getter, or, where the getter is another
     * outlined icon of the file, that icon's.
     */
    private fun drawingOf(code: String, name: String): List<Pair<String, List<Double>>> {
        val start = code.indexOf("internal val Icons.Outlined.$name: ImageVector")
        assertTrue("Icons.Outlined.$name is declared", start >= 0)
        val body = code.substring(start).substringAfter(": ImageVector").substringBefore("internal val ")
        val other = Regex("""get\(\) = Icons\.Outlined\.(\w+)""").find(body)?.groupValues?.get(1)
        return if (other != null && other != name) drawingOf(code, other) else kotlinCalls(body)
    }

    /** The named arguments of the one `path` call in [code], each name to its value as written. */
    private fun pathArguments(code: String): Map<String, String> =
        code.substringAfter("path(", "").substringBefore(") {").split(",")
            .map { it.trim() }.filter { it.isNotEmpty() }
            .associate { it.substringBefore("=").trim() to it.substringAfter("=").trim() }

    /** The `PathBuilder` calls of [code] in their order, each with its numbers. */
    private fun kotlinCalls(code: String): List<Pair<String, List<Double>>> =
        Regex("""\b(moveTo|lineTo|horizontalLineTo|verticalLineTo|curveTo|reflectiveCurveTo|quadTo|reflectiveQuadTo|arcTo|close)(Relative)?\(([^()]*)\)""")
            .findAll(code)
            .map { m ->
                m.groupValues[1] + m.groupValues[2] to m.groupValues[3].split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    .map { it.removeSuffix("f").toDoubleOrNull() ?: Double.NaN }
            }
            .toList()

    /** [d], an SVG path of the commands M, L, H, V, C and Z in either case, each letter before its numbers, as `PathBuilder` calls. */
    private fun svgCalls(d: String): List<Pair<String, List<Double>>> {
        val names = mapOf('M' to "moveTo", 'L' to "lineTo", 'H' to "horizontalLineTo", 'V' to "verticalLineTo", 'C' to "curveTo", 'Z' to "close")
        val arity = mapOf('M' to 2, 'L' to 2, 'H' to 1, 'V' to 1, 'C' to 6, 'Z' to 0)
        return Regex("""([MLHVCZmlhvcz])([^MLHVCZmlhvcz]*)""").findAll(d).map { m ->
            val letter = m.groupValues[1][0]
            val numbers = Regex("""-?[0-9]*\.?[0-9]+""").findAll(m.groupValues[2]).map { it.value.toDouble() }.toList()
            assertEquals("$letter's numbers in $d", arity.getValue(letter.uppercaseChar()), numbers.size)
            val relative = letter.isLowerCase() && letter != 'z'
            names.getValue(letter.uppercaseChar()) + (if (relative) "Relative" else "") to numbers
        }.toList()
    }

    /** [path]'s text with its comments taken off, `//` to the line's end and every block comment, nested ones too. */
    private fun codeOf(path: String): String {
        val text = repoFile(path).readText()
        val out = StringBuilder(text.length)
        var depth = 0
        var i = 0
        while (i < text.length) {
            val next = text.getOrNull(i + 1)
            when {
                text[i] == '/' && next == '*' -> { depth++; i += 2 }
                depth > 0 && text[i] == '*' && next == '/' -> { depth--; i += 2 }
                depth > 0 -> { if (text[i] == '\n') out.append('\n'); i++ }
                text[i] == '/' && next == '/' -> { while (i < text.length && text[i] != '\n') i++ }
                else -> { out.append(text[i]); i++ }
            }
        }
        return out.toString()
    }

    private fun repoFile(path: String): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val f = File(dir, path)
            if (f.isFile) return f
            dir = dir.parentFile
        }
        error("not found: $path")
    }

    private companion object {
        /**
         * *Hills*' icon as the maintainer approved it (decision 161), in the 24 x 24 grid: the ground line at y = 17 from
         * x = 1 to 23; the near hill from x = 1 to 15, up to y = 11; the far hill from x = 7 to 23, up to y = 8.5, its line
         * beginning where it comes out from behind the near hill.
         */
        const val APPROVED =
            "M1 17H23M1 17C4.5 17 4.5 11 8 11C11.5 11 11.5 17 15 17M11.476 11.754C12.34 10.008 13.315 8.5 15 8.5C19 8.5 19 17 23 17"

        /** Material's outlined Terrain, `material-icons-extended` 1.7.8, the same path as its outlined Landscape. */
        const val MATERIAL_TERRAIN = "M14 6l-4.22 5.63l1.25 1.67L14 9.33L19 16h-8.46l-4.01-5.37L1 18h22L14 6zM5 16l1.52-2.03L8.04 16H5z"

        const val HILLS = "app/src/main/kotlin/com/paperscrape/livewallpaper/ui/icons/Hills.kt"
        const val WORLD = "app/src/main/kotlin/com/paperscrape/livewallpaper/ui/WorldSceneScreen.kt"
        const val OUTLINED = "app/src/main/kotlin/com/paperscrape/livewallpaper/ui/icons/outlined/OutlinedIcons.kt"
    }
}
