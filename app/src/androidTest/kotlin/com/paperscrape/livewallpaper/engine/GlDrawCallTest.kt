package com.paperscrape.livewallpaper.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A crowded frame is **one** draw call (`glDrawElements`), and a person drawn in five layers does not change that.
 *
 * ### The claim, and why it is counted rather than reasoned about
 *
 * A person is drawn as fixed art plus up to four weight masks. The obvious estimate -- *"a pedestrian
 * in layers is three draws, and with twelve people that is twenty-four more draw calls a frame"* -- is
 * wrong, because of where the batch is cut.
 *
 * [GlSceneTarget] accumulates vertices in one batch and empties it **only when the texture changes**.
 * Every sprite the scene draws lives in a single atlas (`GlAtlasOccupancyTest` keeps it so) and there
 * are no standalone textures, so
 * the texture never changes; a flat fill samples a white texel from that same atlas. A layer more is
 * therefore six vertices in the batch that was already open, and no draw call at all.
 *
 * Two things make that true rather than lucky, and both are deliberate:
 *
 *  - the additive contribution travels in the **sign of the vertex alpha**, not in a blend state.
 *    `glBlendFunc(GL_ONE, GL_ONE)` would be the obvious way to add, and it would empty
 *    the batch at every layer -- two draws per pedestrian, which is exactly the cost the estimate expects;
 *  - the masks are in the atlas like everything else, because they are ordinary sprites.
 *
 * Where the batch is cut decides the count, and an estimate of it is easy to get wrong, so this counts
 * on the device instead ([GlSceneTarget.drawCalls]).
 */
@RunWith(AndroidJUnit4::class)
class GlDrawCallTest {

    @Test
    fun aCrowdedFrameIsASingleDrawCall() {
        val worst = mutableListOf<String>()
        for (scene in crowded()) {
            val counted = GlGolden.countDrawCalls(scene)
            worst += "${scene.name}: ${counted.drawCalls} draw(s), ${counted.vertices} triangle corners, " +
                "${counted.written} vertices written, ${counted.sprites} sprite blits"
            assertEquals(
                "${scene.name} took ${counted.drawCalls} draw calls. A person is drawn in layers " +
                    "and the batch must still survive them: see this class's own doc for the two " +
                    "things that keep that true",
                1,
                counted.drawCalls,
            )
        }
        // Printed once every scene has passed (a failing one names its own count in the assertion): the number is the measurement the release reports.
        println("GlDrawCallTest: " + worst.joinToString(" | "))
        java.io.File(GlGolden.outputDir(), "gl_draw_counts.txt").appendText("crowded: " + worst.joinToString(" | ") + "\n")
        assertTrue("no crowded scene was rendered", worst.isNotEmpty())
    }

    /**
     * **The batch is drawn with an index, and every shared corner is written once**: the triangles, their order and
     * their floats are the ones a vertex for every corner would draw -- a primitive names one corner for each vertex that
     * would write, and the batch is cut at the same places -- while a quad writes its four corners once and a fan its
     * centre and each rim point once. One primitive at a time, then a crowded frame, where every sprite and disc is a
     * quad: fewer vertices written than corners named, the triangles a whole number, one draw.
     */
    @Test
    fun theBatchWritesASharedCornerOnceAndDrawsTheSameTriangles() {
        val fill = android.graphics.Paint().apply { color = 0xFF336699.toInt(); style = android.graphics.Paint.Style.FILL }
        val stroke = android.graphics.Paint().apply { color = 0xFF993366.toInt(); style = android.graphics.Paint.Style.STROKE; strokeWidth = 4f }
        val line = android.graphics.Paint().apply { color = 0xFF669933.toInt(); strokeWidth = 3f; strokeCap = android.graphics.Paint.Cap.SQUARE }
        val seen = ArrayList<String>()
        fun check(name: String, corners: Long, written: Long, draw: (SceneCanvas) -> Unit) {
            val c = GlGolden.countPrimitive(draw)
            seen += "$name: ${c.vertices} corners, ${c.written} written"
            assertEquals("$name: triangle corners", corners, c.vertices)
            assertEquals("$name: vertices written", written, c.written)
            assertEquals("$name: draws", 1, c.drawCalls)
        }
        check("a filled rectangle", 6, 4) { it.drawRect(10f, 10f, 110f, 60f, fill) }
        check("a stroked rectangle, four quads", 24, 16) { it.drawRect(10f, 10f, 110f, 60f, stroke) }
        check("a line with square ends", 6, 4) { it.drawLine(10f, 10f, 200f, 90f, line) }
        // The sky's gradient rectangle, drawn once a frame, writes a vertex for each of its six corners.
        check("a gradient rectangle", 6, 6) { it.drawVerticalGradientRect(0f, 0f, 360f, 200f, 0xFF000000.toInt(), 0xFFFFFFFF.toInt()) }
        // A shape of n points is a fan from its first point: 3(n - 2) corners, each point written once -- a five-pointed
        // star of the night sky (its centre and eleven points), a quad of a pane's frame, a mountain's arch.
        val star = SceneShape(16).apply {
            moveTo(180f, 300f)
            for (i in 0..10) {
                val a = (-90.0 + 36.0 * i) * Math.PI / 180.0
                val r = if (i % 2 == 0) 40.0 else 18.0
                lineTo(180f + (r * Math.cos(a)).toFloat(), 300f + (r * Math.sin(a)).toFloat())
            }
            close()
        }
        check("a five-pointed star, a fan of twelve points", 30, 12) { it.drawShape(star, fill) }
        val frame = SceneShape(8).apply { moveTo(10f, 10f); lineTo(60f, 12f); lineTo(58f, 20f); lineTo(12f, 18f); close() }
        check("a four-point shape", 6, 4) { it.drawShape(frame, fill) }
        // A wedge of n slices, as a parasol's: 3n corners, its centre and n + 1 rim points written.
        val wedge = GlGolden.countPrimitive { it.drawWedge(180f, 300f, 50f, 200f, 140f, fill) }
        seen += "a wedge: ${wedge.vertices} corners, ${wedge.written} written"
        assertEquals("a wedge: whole triangles", 0L, wedge.vertices % 3)
        assertEquals("a wedge: the centre and the rim once each", wedge.vertices / 3 + 2, wedge.written)
        // A fan of n slices: 3n corners, its centre and n + 1 rim points written.
        for ((name, draw) in listOf<Pair<String, (SceneCanvas) -> Unit>>(
            "a circle" to { it.drawCircle(180f, 300f, 40f, fill) },
            "an oval" to { it.drawOval(100f, 100f, 260f, 180f, fill) },
            "a radial glow" to { it.drawRadialGlow(180f, 300f, 60f, 0xFFFFDD88.toInt(), 200) },
        )) {
            val c = GlGolden.countPrimitive(draw)
            seen += "$name: ${c.vertices} corners, ${c.written} written"
            assertEquals("$name: whole triangles", 0L, c.vertices % 3)
            assertEquals("$name: the centre and the rim once each", c.vertices / 3 + 2, c.written)
        }
        for (scene in crowded()) {
            val c = GlGolden.countDrawCalls(scene)
            seen += "${scene.name}: ${c.vertices} corners, ${c.written} written, ${c.drawCalls} draw(s)"
            assertEquals("${scene.name}: whole triangles", 0L, c.vertices % 3)
            assertTrue("${scene.name}: ${c.written} vertices written for ${c.vertices} corners", c.written < c.vertices)
            assertEquals(1, c.drawCalls)
        }
        println("GlDrawCallTest indexed: " + seen.joinToString(" | "))
        java.io.File(GlGolden.outputDir(), "gl_draw_counts.txt").appendText("indexed: " + seen.joinToString(" | ") + "\n")
    }

    /**
     * **And a person walking out of a window, cut to its pane, is still in the one batch**: a
     * cut sprite is a smaller quad from the same atlas entry ([SceneCanvas.drawSpriteClipped]), so it
     * changes no state. Autumn at night, at the first second somebody is seen walking -- found by
     * drawing the scene as the golden harness configures it, a second at a time, until a frame has a
     * cut bust -- counted on the device like the crowds above.
     */
    @Test
    fun aFrameWithSomebodyWalkingIsStillASingleDrawCall() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        fun scene(seconds: Double) = GoldenScene(name = "walking-autumn", dayPhase = GoldenScene.night(23f), themeId = "autumn", sceneSeconds = seconds)
        val counter = CutCounter()
        val renderer = PaperRenderer(GlGolden.WIDTH, GlGolden.HEIGHT, context)
        scene(0.0).configure(renderer)
        var walking = -1.0
        for (second in 1..900) {
            counter.cut = 0
            renderer.draw(counter, scene(0.0).dayPhase, SceneTime(second.toDouble()), 0f)
            if (counter.cut > 0) { walking = second + 1.0; break }
        }
        assertTrue("nobody walked in 15 minutes of Autumn", walking > 0)
        // A second on: still walking (the shortest walk the roster makes takes 3.8 s), and seen to be so --
        // the frame counted is the frame this canvas is drawn, at the same moment by the same rules.
        counter.cut = 0
        renderer.draw(counter, scene(0.0).dayPhase, SceneTime(walking), 0f)
        assertTrue("nobody was walking in the frame counted", counter.cut > 0)
        val counted = GlGolden.countDrawCalls(scene(walking))
        println("GlDrawCallTest walking at $walking s: ${counted.drawCalls} draw(s), ${counted.vertices} vertices, ${counted.sprites} sprite blits")
        assertEquals("a frame with somebody walking took ${counted.drawCalls} draw calls", 1, counted.drawCalls)
    }

    /** Counts the sprites cut to a box, and draws nothing. */
    private class CutCounter : SceneCanvas {
        var cut = 0
        override fun save() = Unit
        override fun restore() = Unit
        override fun translate(dx: Float, dy: Float) = Unit
        override fun scale(sx: Float, sy: Float) = Unit
        override fun rotate(degrees: Float) = Unit
        override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: android.graphics.Paint) = Unit
        override fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: android.graphics.Paint) = Unit
        override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: android.graphics.Paint) = Unit
        override fun drawDisc(resId: Int, source: SpriteSource, cx: Float, cy: Float, radius: Float, colour: Int, alpha: Int) = Unit
        override fun drawOval(left: Float, top: Float, right: Float, bottom: Float, paint: android.graphics.Paint) = Unit
        override fun drawWedge(cx: Float, cy: Float, radius: Float, startAngle: Float, sweepAngle: Float, paint: android.graphics.Paint) = Unit
        override fun drawShape(shape: SceneShape, paint: android.graphics.Paint) = Unit
        override fun drawVerticalGradientShape(shape: SceneShape, gradientTopY: Float, gradientBottomY: Float, topColor: Int, bottomColor: Int, alpha: Int) = Unit
        override fun drawVerticalGradientRect(left: Float, top: Float, right: Float, bottom: Float, topColor: Int, bottomColor: Int) = Unit
        override fun drawRadialGlow(cx: Float, cy: Float, radius: Float, color: Int, centerAlpha: Int) = Unit
        override fun drawSprite(resId: Int, source: SpriteSource, left: Float, top: Float, tintColor: Int, alpha: Int, additive: Boolean) = Unit
        override fun drawSpriteClipped(
            resId: Int, source: SpriteSource, left: Float, top: Float, tintColor: Int, alpha: Int, additive: Boolean,
            clipLeft: Float, clipTop: Float, clipRight: Float, clipBottom: Float,
        ) {
            cut++
        }
    }

    /**
     * **And while the places among the houses come and go**: each crowded scene swept by the swipe
     * offset across three tiles of the street, sixty frames, so each of the five places leaves the screen
     * and comes back as another copy, with the building the street deals that copy, three times -- every
     * frame one draw.
     */
    @Test
    fun aFrameAsThePlacesComeBackIsStillASingleDrawCall() {
        val tile = 2f / PaperRenderer.HILL_PARALLAX
        val offsets = FloatArray(60) { 3f * tile * it / 60 }
        val seen = mutableListOf<String>()
        for (scene in crowded()) {
            val sweep = GlGolden.countDrawCallsAcross(scene, offsets)
            val calls = sweep.calls
            seen += "${scene.name}: ${calls.min()}..${calls.max()} draws over ${calls.size} frames, at most ${sweep.vertices.max()} vertices"
            assertTrue("${scene.name} swept across the street: ${calls.toList()}", calls.all { it == 1 })
        }
        println("GlDrawCallTest sweep: " + seen.joinToString(" | "))
    }

    /**
     * **And a Christmas street**: the roofs' strings, the wreaths, the towers' stars, the sill strings, the fir
     * A's lights, the trees' -- Christmas as a fresh install leaves it, and Autumn and Winter with the three Christmas
     * switches on -- by day and at one in the morning, with the theme's snow and the night's stars, swept across three tiles of
     * the street as above: one draw everywhere. And with everything on (the people at their most, the distant houses at
     * 50 % with their bulbs, the three groups' hours 13:00-20:00 so every building that keeps hours is shut, blinds and
     * shutters -- the fire and the police station never close), by day
     * and at night, in Christmas, Autumn and Winter; and at night with everything at its very most -- the snow falling
     * at 100 %, every star, the distant houses at 100 % -- in Christmas and Winter. One draw everywhere. The
     * last two again with Santa's sleigh held in the middle of its crossing above them, and Halloween at 22:00 with its
     * lit moon and the sleigh: the sleigh, its cords, Rudolph's nose, the reindeer in all four of their
     * poses and the gifts falling -- the sweep's clock moves a pose a frame there ([GlGolden.SLEIGH_SWEEP_STEP_SECONDS]),
     * and the test checks the poses went by and gifts fell (with the clock still, the sweep would draw two poses and
     * no gift).
     *
     * Every bulb, every snowflake and every point star is a disc ([SceneCanvas.drawDisc]: a quad of the atlas sampling
     * `deco_bulb`, 6 vertices) and every wreath a quad of `deco_wreath`, not drawn shapes (24 to 36). Drawn as shapes,
     * the sill strings alone take Christmas at night past the batch's [GlSceneTarget.MAX_VERTICES] at 16 offsets
     * of these 60, at the factory settings (13 956 vertices, measured on the BV6600); and with
     * everything on, the theme's snow (2 592 vertices of a frame) and the stars (1 320) do at 4 to 6 (12 672) unless
     * they are discs too. The most vertices a frame takes is printed, which is what this test is for.
     */
    @Test
    fun aChristmasStreetIsStillASingleDrawCall() {
        val tile = 2f / PaperRenderer.HILL_PARALLAX
        val offsets = FloatArray(60) { 3f * tile * it / 60 }
        val seen = mutableListOf<String>()
        for (scene in christmas()) {
            val sleigh = scene.name.contains("-sleigh-")
            val sweep = GlGolden.countDrawCallsAcross(scene, offsets, sleighInFlight = sleigh)
            val calls = sweep.calls
            seen += "${scene.name}: swept ${calls.min()}..${calls.max()} draws, at most ${sweep.vertices.max()} vertices" +
                if (sleigh) ", at most ${sweep.giftsFalling.max()} gifts falling" else ""
            assertTrue("${scene.name} swept across the street: ${calls.toList()}", calls.all { it == 1 })
            if (sleigh) {
                // The reindeer's four poses went by -- Rudolph's and the second's, picked from each frame's clock as the
                // drawer picks them -- and gifts fell. That the four are drawn is held where the drawn sprites can be seen,
                // in the atlas (`GlAtlasOccupancyTest`, `GlTextureCache.holds`).
                val poses = sweep.clocks.flatMap { t ->
                    SantaSleighDrawer.DEER_PHASE.map { phase -> SceneTime(t).frameIndex(SantaSleighDrawer.POSES_PER_SECOND, phase, 4) }
                }.toSet()
                assertEquals("${scene.name}: the reindeer's poses the sweep's clock went through", setOf(0, 1, 2, 3), poses)
                assertTrue("${scene.name}: no gift fell in the sweep", sweep.giftsFalling.max() > 0)
            }
        }
        println("GlDrawCallTest Christmas: " + seen.joinToString(" | "))
    }

    /**
     * **Halloween with everything on is one draw**: the theme as it ships -- the scarecrows, a cobweb a roof and the
     * jack-o'-lanterns, the laughing moon, the night by day -- with the people at their most and the Headless Horseman in
     * flight through his four poses throwing his pumpkins on fire from his hand, at 22:00 and at noon (night, by the night
     * by day), and once more with Santa's sleigh flying too. Swept along the street and the clock, as the Christmas street
     * above. **Under heavy rain** the blood rain is the same drops thicker: at every position it is one draw, as the theme's
     * own rain is, and it draws exactly the triangle corners the theme's rain draws. The two sweeps draw the same street at the
     * same moments, the clock still, so nothing but the rain tells them apart, and a drop is one quad of 6 corners however
     * thick ([GlSceneTarget.drawLine], square ends): a count, not a picture, so no tolerance -- a drop drawn twice, or one
     * drop more, is 6 corners apart.
     */
    @Test
    fun aHalloweenStreetWithItsNewThingsIsStillASingleDrawCall() {
        val tile = 2f / PaperRenderer.HILL_PARALLAX
        val offsets = FloatArray(60) { 3f * tile * it / 60 }
        val seen = mutableListOf<String>()
        val most: (SceneCustomization) -> SceneCustomization = { base ->
            base.copy(
                people = base.people.copy(visible = true, density = 1f),
                peopleNightDensity = 1f,
                scarecrows = base.scarecrows.copy(visible = true, density = 1f),
                pumpkins = base.pumpkins.copy(visible = true, density = 1f),
                distantHouses = DistantHousesConfig(visible = true, density = 1f),
            )
        }
        for (hour in listOf(22f, 12f)) for (santa in listOf(false, true)) {
            val scene = GoldenScene(
                name = "halloween-most-${hour.toInt()}" + if (santa) "-sleigh" else "",
                dayPhase = if (hour < 18f) GoldenScene.day(hour) else GoldenScene.night(hour),
                themeId = "halloween",
                sceneSeconds = 66.5,
                customise = { base -> most(base).copy(santaEnabled = santa) },
            )
            val sweep = GlGolden.countDrawCallsAcross(scene, offsets, sleighInFlight = santa, horsemanInFlight = true)
            seen += "${scene.name}: swept ${sweep.calls.min()}..${sweep.calls.max()} draws, at most ${sweep.vertices.max()} vertices, " +
                "at most ${sweep.pumpkinsFalling.max()} pumpkins falling"
            assertTrue("${scene.name} swept across the street: ${sweep.calls.toList()}", sweep.calls.all { it == 1 })
            assertTrue("${scene.name}: no pumpkin fell in the sweep", sweep.pumpkinsFalling.max() > 0)
            val poses = sweep.clocks.map { t -> SceneTime(t).frameIndex(HeadlessHorsemanDrawer.POSES_PER_SECOND, 0f, 4) }.toSet()
            assertEquals("${scene.name}: the horse's poses the sweep's clock went through", setOf(0, 1, 2, 3), poses)
        }
        // Heavy rain, the theme's and the blood's: one draw and the same corners at every position.
        for (hour in listOf(22f, 12f)) {
            val rainy: (Boolean) -> GoldenScene = { blood ->
                GoldenScene(
                    name = "halloween-rain-${hour.toInt()}-" + if (blood) "blood" else "theme",
                    dayPhase = if (hour < 18f) GoldenScene.day(hour) else GoldenScene.night(hour),
                    themeId = "halloween",
                    sceneSeconds = 66.5,
                    customise = { base ->
                        most(base).copy(
                            bloodRainEnabled = blood,
                            precipitation = base.precipitation.copy(visible = true, type = PrecipitationType.RAIN, intensity = 1f),
                        )
                    },
                )
            }
            // The clock still (no flyer held): the two sweeps draw the same street at the same moments, the rain alone apart.
            val theme = GlGolden.countDrawCallsAcross(rainy(false), offsets)
            val blood = GlGolden.countDrawCallsAcross(rainy(true), offsets)
            seen += "halloween-rain-${hour.toInt()}: the theme's rain ${theme.calls.min()}..${theme.calls.max()} draws " +
                "(at most ${theme.vertices.max()} vertices), the blood rain ${blood.calls.min()}..${blood.calls.max()} " +
                "(at most ${blood.vertices.max()})"
            assertTrue("the theme's rain at ${hour.toInt()}:00 swept across the street: ${theme.calls.toList()}", theme.calls.all { it == 1 })
            assertTrue("the blood rain at ${hour.toInt()}:00 swept across the street: ${blood.calls.toList()}", blood.calls.all { it == 1 })
            assertEquals(
                "the blood rain draws the theme rain's triangle corners at every position, at ${hour.toInt()}:00",
                theme.vertices.toList(),
                blood.vertices.toList(),
            )
        }
        println("GlDrawCallTest Halloween: " + seen.joinToString(" | "))
    }

    /**
     * **The fireworks' finale is one draw, at its fullest** (decision 70: the batch's size is not raised for it): the
     * show run alone, then the street warmed up for [SharedGoldenScenes.TRAFFIC_WARM_UP_FRAMES] frames drawn and not
     * counted, so the cars and their people are on the road, the two together reaching half a second before the first
     * finale's first rocket (a second and a half before its first burst); then drawn frame by frame, at the wallpaper's 30
     * a second, to [FireworkFinale.END_SECONDS] -- the seven bursts and their rockets, with the single bursts and salvos
     * around them, every piece a disc of the atlas or a four-point shape and the light's glows fans of its white point. On
     * a seeded source whose first finale holds a burst of the light ([FireworkFinale]), and a glow is seen drawn in the
     * counted frames.
     *
     * On New Year's Eve at one in the morning, as it ships; and on Christmas at night with everything at its very most --
     * the decorations, the people, the distant houses at 100 %, the snow at 100 %, every star, the three groups' hours --
     * **with *Fireworks* switched on, which Christmas ships off**, the street swept across three tiles as the frames go by,
     * so the fireworks' fullest moments meet the street's busiest. Santa's sleigh is off there: it draws from the same
     * source, and its first flight in the warm-up would deal the fireworks another show than the seed's. The most corners
     * a frame took is printed.
     */
    @Test
    fun theFireworksFinaleIsStillASingleDrawCall() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val tile = 2f / PaperRenderer.HILL_PARALLAX
        val offsets = FloatArray(60) { 3f * tile * it / 60 }
        val christmasMost = christmas().single { it.name == "christmas-most-christmas-1" }
        val scenes = listOf(
            GoldenScene(name = "fireworks-finale-new-year-1", dayPhase = GoldenScene.night(1f), themeId = "new_year") to false,
            GoldenScene(
                name = "fireworks-finale-christmas-most-1",
                dayPhase = christmasMost.dayPhase,
                themeId = "christmas",
                // Everything at its most, the fireworks among it; the sleigh off (see the doc).
                customise = { base -> christmasMost.customise(base).copy(fireworksEnabled = true, santaEnabled = false) },
            ) to true,
        )
        val seen = mutableListOf<String>()
        for ((scene, sweep) in scenes) {
            val warm = SharedGoldenScenes.TRAFFIC_WARM_UP_FRAMES
            val lead = FireworkFinale.frames(FireworkEffect.FIRST_FINALE_AT - FireworkEffect.RISE - 0.5) - warm
            val counted = FireworkFinale.frames(FireworkFinale.END_SECONDS) - lead - warm
            val calls = IntArray(counted)
            val vertices = LongArray(counted)
            var mostAlive = 0
            var glows = 0
            FireworkFinale.seeded {
                GlGolden.countPrimitive { canvas ->
                    val gl = canvas as GlSceneTarget
                    // The GL target itself, with the fireworks' glows counted on their way to it.
                    val counting = object : SceneCanvas by gl {
                        override fun drawFadingGlow(cx: Float, cy: Float, radius: Float, color: Int, centerAlpha: Int) {
                            glows++
                            gl.drawFadingGlow(cx, cy, radius, color, centerAlpha)
                        }
                    }
                    val renderer = PaperRenderer(GlGolden.WIDTH, GlGolden.HEIGHT, context)
                    scene.configure(renderer)
                    if (sweep) renderer.swipeScrollEnabled = true
                    renderer.advanceFireworksForTest(lead)
                    var clock = SceneTime(scene.sceneSeconds)
                    // The warm-up: drawn on the same target, at the same cadence, the show going on through it.
                    repeat(warm) {
                        clock += FireworkEffect.FRAME_SECONDS
                        gl.beginFrame()
                        renderer.draw(gl, scene.dayPhase, clock, FireworkEffect.FRAME_SECONDS)
                        gl.endFrame()
                    }
                    for (i in 0 until counted) {
                        if (sweep) renderer.homeScreenOffset = offsets[i % offsets.size]
                        clock += FireworkEffect.FRAME_SECONDS
                        gl.beginFrame()
                        renderer.draw(counting, scene.dayPhase, clock, FireworkEffect.FRAME_SECONDS)
                        gl.endFrame()
                        calls[i] = gl.drawCalls
                        vertices[i] = gl.drawnVertices
                        mostAlive = maxOf(mostAlive, renderer.fireworksAliveForTest())
                    }
                }
            }
            seen += "${scene.name}: ${calls.min()}..${calls.max()} draws over $counted frames, at most ${vertices.max()} corners, " +
                "at most $mostAlive fireworks in the sky, $glows glows (seed ${FireworkFinale.seed})"
            assertTrue("${scene.name}: the finale's seven were never in the sky together ($mostAlive at most)", mostAlive >= 7)
            assertTrue("${scene.name}: the finale's light drew no glow in the counted frames", glows > 0)
            assertTrue("${scene.name} through the finale: ${calls.toList()}", calls.all { it == 1 })
        }
        println("GlDrawCallTest fireworks: " + seen.joinToString(" | "))
        java.io.File(GlGolden.outputDir(), "gl_draw_counts.txt").appendText("fireworks: " + seen.joinToString(" | ") + "\n")
    }

    private fun christmas(): List<GoldenScene> {
        val asInstalled = listOf("christmas", "autumn", "winter").flatMap { theme ->
            listOf(12f to GoldenScene.day(12f), 1f to GoldenScene.night(1f)).map { (hour, phase) ->
                GoldenScene(
                    name = "christmas-lights-$theme-${hour.toInt()}",
                    dayPhase = phase,
                    themeId = theme,
                    customise = { base -> base.copy(christmasBuildingLightsEnabled = true, christmasTreeLightsEnabled = true, christmasFirsEnabled = true) },
                )
            }
        }
        val everything = listOf("christmas", "autumn", "winter").flatMap { theme ->
            listOf(12f to GoldenScene.day(12f), 1f to GoldenScene.night(1f)).map { (hour, phase) ->
                GoldenScene(
                    name = "christmas-everything-$theme-${hour.toInt()}",
                    dayPhase = phase,
                    themeId = theme,
                    customise = { base ->
                        base.copy(
                            christmasBuildingLightsEnabled = true, christmasTreeLightsEnabled = true, christmasFirsEnabled = true,
                            people = base.people.copy(visible = true, density = 1f),
                            peopleNightDensity = 1f,
                            distantHouses = DistantHousesConfig(visible = true, density = 0.5f),
                            shopHoursEnabled = true, shopOpenHour = 13f, shopCloseHour = 20f,
                            publicHoursEnabled = true, publicOpenHour = 13f, publicCloseHour = 20f,
                            towerHoursEnabled = true, towerOpenHour = 13f, towerCloseHour = 20f,
                        )
                    },
                )
            }
        }
        val atItsMost = listOf("christmas", "winter").map { theme ->
            GoldenScene(
                name = "christmas-most-$theme-1",
                dayPhase = GoldenScene.night(1f),
                themeId = theme,
                customise = { base ->
                    base.copy(
                        christmasBuildingLightsEnabled = true, christmasTreeLightsEnabled = true, christmasFirsEnabled = true,
                        // The fireworks, which a switch lights on every theme (decision 103).
                        fireworksEnabled = true,
                        people = base.people.copy(visible = true, density = 1f),
                        peopleNightDensity = 1f,
                        distantHouses = DistantHousesConfig(visible = true, density = 1f),
                        precipitation = base.precipitation.copy(visible = true, type = PrecipitationType.SNOW, intensity = 1f),
                        stars = StarsConfig(visible = true, density = 1f),
                        shopHoursEnabled = true, shopOpenHour = 13f, shopCloseHour = 20f,
                        publicHoursEnabled = true, publicOpenHour = 13f, publicCloseHour = 20f,
                        towerHoursEnabled = true, towerOpenHour = 13f, towerCloseHour = 20f,
                    )
                },
            )
        }
        // The same streets at their most with Santa's sleigh held in flight above them -- its
        // reindeer, cords and sleigh in the batch, and its gifts falling (the sweep's clock moves) -- and Halloween
        // at night with its moon lit and the sleigh too.
        val withTheSleigh = atItsMost.map { scene ->
            GoldenScene(
                name = scene.name.replace("christmas-most-", "christmas-most-sleigh-"),
                dayPhase = scene.dayPhase,
                themeId = scene.themeId,
                customise = { base -> scene.customise(base).copy(santaEnabled = true) },
            )
        } + GoldenScene(
            name = "halloween-sleigh-night-22",
            dayPhase = GoldenScene.night(22f),
            themeId = "halloween",
            customise = { base -> base.copy(santaEnabled = true, people = base.people.copy(visible = true, density = 1f), peopleNightDensity = 1f) },
        )
        return asInstalled + everything + atItsMost + withTheSleigh
    }

    /**
     * Three streets at full density, on three themes: the city, spring and winter.
     *
     * People **and** cars, because a car's seated busts are drawn in layers too and the batch has to
     * survive a person alternating with a vehicle, a building and a tree -- which is the case a
     * scene of nothing but pedestrians would not exercise.
     */
    private fun crowded() = listOf("city", "spring", "winter").map { theme ->
        GoldenScene(
            name = "crowd-$theme",
            dayPhase = GoldenScene.day(),
            themeId = theme,
            customise = { base ->
                base.copy(
                    people = base.people.copy(visible = true, density = 1f),
                    peopleNightDensity = 1f,
                )
            },
        )
    }
}
