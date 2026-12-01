package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * The paper stars' turns are worked out when the pool is laid out ([StarField]'s `turnCos`/`turnSin`), not at every star of
 * every frame, and the GPU target turns its matrix by them ([SceneCanvas.rotate] with the cosine and the sine): the matrix
 * must be the one `rotate(degrees)` makes, to the bit, and the kept turns must follow the pool when it is laid out again on
 * a new screen or a new sky.
 */
class StarTurnTest {

    private fun matrix(t: SceneTransform) = listOf(t.a, t.b, t.c, t.d, t.tx, t.ty).map { it.toRawBits() }

    @Test
    fun `a turn by its kept cosine and sine is the turn by its degrees, to the bit`() {
        for (step in -720..720) {
            val degrees = step * 0.73f
            val byDegrees = SceneTransform().apply { translate(13.5f, 401.25f); scale(0.4f, 0.4f); rotate(17f); rotate(degrees) }
            val byKept = SceneTransform().apply {
                translate(13.5f, 401.25f); scale(0.4f, 0.4f); rotate(17f)
                rotateBy(SceneTransform.cosOf(degrees), SceneTransform.sinOf(degrees))
            }
            assertEquals("$degrees degrees", matrix(byDegrees), matrix(byKept))
        }
    }

    /**
     * And against the turn written out as the canvas has always worked it out -- the degrees to radians in a float, then a
     * float cosine and sine, then the four products -- so a change shared by `rotate` and `rotateBy` is seen too.
     */
    @Test
    fun `a turn by its kept cosine and sine is the turn written out`() {
        val degToRad = (Math.PI / 180.0).toFloat()
        for (step in -720..720) {
            val degrees = step * 0.73f
            val t = SceneTransform().apply { translate(13.5f, 401.25f); scale(0.4f, 0.4f) }
            val a = t.a; val b = t.b; val c = t.c; val d = t.d
            val rad = degrees * degToRad
            val cs = kotlin.math.cos(rad)
            val sn = kotlin.math.sin(rad)
            t.rotateBy(SceneTransform.cosOf(degrees), SceneTransform.sinOf(degrees))
            assertEquals("$degrees degrees", listOf(a * cs + c * sn, b * cs + d * sn, c * cs - a * sn, d * cs - b * sn).map { it.toRawBits() },
                listOf(t.a, t.b, t.c, t.d).map { it.toRawBits() })
        }
    }

    @Test
    fun `every star keeps the cosine and the sine of its own turn`() {
        val field = StarField()
        field.ensure(720, 1440, ThemeCatalog.byId("autumn").starSky, 1f)
        assertKept(field)
    }

    @Test
    fun `the kept turns are worked out again with the pool, on a new sky and a new screen`() {
        val field = StarField()
        field.ensure(720, 1440, ThemeCatalog.byId("autumn").starSky, 1f)
        val before = FloatArray(StarAmount.MOST) { field.turnCosOf(it) }
        field.ensure(720, 1440, ThemeCatalog.byId("winter").starSky, 1f)
        assertKept(field)
        assertNotEquals("a new sky turns its stars otherwise", before.toList(), List(StarAmount.MOST) { field.turnCosOf(it) })
        field.ensure(1080, 2340, ThemeCatalog.byId("winter").starSky, 1f)
        assertKept(field)
    }

    private fun assertKept(field: StarField) {
        for (i in 0 until StarAmount.MOST) {
            val turn = if (field.kindOf(i) == StarField.CROSS) field.phaseOf(i) * 4f else field.phaseOf(i) * 9f
            assertEquals("star $i's turn", turn.toRawBits(), field.turnOf(i).toRawBits())
            assertEquals("star $i's cosine", SceneTransform.cosOf(turn).toRawBits(), field.turnCosOf(i).toRawBits())
            assertEquals("star $i's sine", SceneTransform.sinOf(turn).toRawBits(), field.turnSinOf(i).toRawBits())
        }
    }

    /**
     * The paper stars are drawings (`star_paper_cross`, `star_paper_five`, `scene/build_scene.py`), ten of their units to the
     * star's radius, blitted at minus their reach about the star's centre: a square of twice the reach on the 3-px grid.
     */
    @Test
    fun `the star drawings are their reach both ways, ten units to the radius`() {
        assertEquals("ten drawing units to the radius", 1f, StarField.SPRITE_PER_RADIUS * 10f, 1e-6f)
        for (png in listOf("star_paper_cross", "star_paper_five")) {
            var dir: java.io.File? = java.io.File(".").absoluteFile
            var file: java.io.File? = null
            while (dir != null && file == null) {
                file = listOf("", "app/").map { java.io.File(dir, "${it}src/main/res/drawable-nodpi/$png.png") }.firstOrNull { it.exists() }
                dir = dir.parentFile
            }
            val image = javax.imageio.ImageIO.read(file!!)
            assertEquals("$png is its reach both ways", (2 * StarField.SPRITE_REACH * SpriteBlitter.SPRITE_PIXELS_PER_UNIT).toInt(), image.width)
            assertEquals("$png is square", image.width, image.height)
            // The paper itself: centred on the drawing, and its farthest point ten units from the centre, so that scaled by
            // SPRITE_PER_RADIUS the star drawn reaches its radius.
            val unit = SpriteBlitter.SPRITE_PIXELS_PER_UNIT.toDouble()
            val centre = StarField.SPRITE_REACH * unit
            var area = 0.0
            var sx = 0.0
            var sy = 0.0
            var tip = 0.0
            for (y in 0 until image.height) for (x in 0 until image.width) {
                val a = ((image.getRGB(x, y) ushr 24) and 0xFF) / 255.0
                if (a == 0.0) continue
                area += a; sx += a * (x + 0.5); sy += a * (y + 0.5)
                tip = maxOf(tip, kotlin.math.hypot(x + 0.5 - centre, y + 0.5 - centre))
            }
            assertEquals("$png is centred across", centre, sx / area, 0.3)
            assertEquals("$png is centred down", centre, sy / area, 0.3)
            assertEquals("$png's tips are ten units out, the radius at SPRITE_PER_RADIUS", 1.0, tip / unit * StarField.SPRITE_PER_RADIUS, 0.05)
        }
    }

    /**
     * Two backends turn a paper star, and each by its own road: the GPU target by the kept cosine and sine, the Canvas by the
     * degrees `StarField.draw` hands [SceneCanvas.rotate] beside them. The degrees must be [StarField.turnOf]'s, kind by kind,
     * or the two would turn the stars apart while the kept turns stay right; and each kind is scaled to its radius and blitted
     * at minus its reach. Whole lines of the source, comments taken off.
     */
    @Test
    fun `the canvas turns each star by the degrees its kept turn is made of`() {
        var dir: java.io.File? = java.io.File(".").absoluteFile
        var file: java.io.File? = null
        while (dir != null && file == null) {
            file = listOf("", "app/").map { java.io.File(dir, "${it}src/main/kotlin/com/paperscrape/livewallpaper/engine/StarField.kt") }.firstOrNull { it.exists() }
            dir = dir.parentFile
        }
        val lines = file!!.readLines().map { it.substringBefore("//").trim() }
        val turnOf = lines.single { it.startsWith("internal fun turnOf(i: Int): Float = ") }
        val turn = Regex("""^internal fun turnOf\(i: Int\): Float = if \(kind\[i\] == CROSS\) (.+) else (.+)$""").matchEntire(turnOf)
        requireNotNull(turn) { "turnOf is no longer one kind test: $turnOf" }
        val (crossDegrees, fiveDegrees) = turn.destructured
        val start = lines.indexOfFirst { it == "fun draw(" }
        val body = lines.drop(start)
        val cross = body.indexOfFirst { it == "CROSS -> {" }
        val five = body.indexOfFirst { it == "else -> {" }
        assertEquals("the cross turns by turnOf's degrees", "canvas.rotate($crossDegrees, turnCos[i], turnSin[i])", body[cross + 3])
        assertEquals("the five-pointed star turns by turnOf's degrees", "canvas.rotate($fiveDegrees, turnCos[i], turnSin[i])", body[five + 3])
        for ((at, png) in listOf(cross to "star_paper_cross", five to "star_paper_five")) {
            assertEquals("$png is scaled to its radius", "canvas.scale(s * SPRITE_PER_RADIUS, s * SPRITE_PER_RADIUS)", body[at + 4])
            assertEquals(
                "$png is blitted at minus its reach",
                "sprites.drawTinted(canvas, R.drawable.$png, -SPRITE_REACH, -SPRITE_REACH, SpriteScale.SCENE_UNITS, colour[i], alpha)",
                body[at + 5],
            )
        }
    }
}
