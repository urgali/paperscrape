package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **The endless street is served only once it is whole** (`EndlessStreet`): the street joins the stretches' builder in the last
 * `init` of its class, and from that moment the builder's thread can read every field of it. Kotlin sets a class's fields and runs
 * its `init` blocks in the order they are written, so a field declared after that `init` would still be unset -- null, 0 -- when
 * the builder first reads the street. No field of the class is declared after it: the lines between the last `init` and the
 * companion, comments taken out, declare none.
 */
class EndlessStreetFieldsFirstTest {
    @Test
    fun `no field of the street is declared after it joins the builder`() {
        val root = listOf(File("src/main/kotlin/com/paperscrape/livewallpaper"), File("app/src/main/kotlin/com/paperscrape/livewallpaper")).first { it.isDirectory }
        val lines = File(root, "engine/EndlessStreet.kt").readLines()
        val joins = lines.indexOfLast { it == "    init {" }
        val companion = lines.indexOfFirst { it == "    companion object {" }
        assertTrue("the street's last init, then its companion", joins in 0 until companion)
        // The street joins the builder once, and in that init: a join in an earlier one would serve it half set.
        val join = "serving.add(java.lang.ref.WeakReference(this))"
        assertEquals("lines joining the builder", 1, lines.count { it.trim() == join })
        assertTrue("the last init joins the builder", lines.subList(joins, companion).any { it.trim() == join })
        val field = Regex("""^    (?:@\S+\s+)*(?:(?:private|internal|protected|public|override|lateinit|open)\s+)*(?:val|var)\s""")
        val after = lines.subList(joins, companion).filter { field.containsMatchIn(it) }
        assertEquals("fields declared after the street joins the builder", emptyList<String>(), after)
        // Every field of the class is declared before it.
        assertTrue(lines.subList(0, joins).count { field.containsMatchIn(it) } >= 10)
    }
}
