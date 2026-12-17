package com.paperscrape.livewallpaper.engine

import com.paperscrape.livewallpaper.R
import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The vehicles' and the shops' invariants, each tied to the drawing it is a statement about.
 *
 * Each guards a number against drifting away from the drawing it describes: a shadow drawn at the
 * vehicle frame's origin, which is not the vehicle's ground, lies 37 units above the road; a roof
 * accessory placed without the roof's measured span hangs over the windscreen. Freezing the *look*
 * would be worthless -- the look is a judgement and it is allowed to change. What these pin is the
 * relationship: where the roof is, the accessory goes; what the cab window measures, the occupant
 * constants say.
 *
 * So the artwork is read (the SVG sources and the shipped PNGs) rather than restated, and the call
 * sites are read out of the renderer rather than duplicated as a list here.
 */
class VehicleAndShopFrontTest {

    // ---------------------------------------------------------------- vehicles

    /**
     * The wheels touch the road at [SceneObjectRenderer.VEHICLE_GROUND_Y_UNITS], and the shadow is
     * drawn there.
     *
     * The constant is only trustworthy if it is the wheels' own number, so the chain that puts a
     * wheel's bottom on it is read off the source, whole lines with the comments taken off: each
     * family's centre is the ground line less its radius, every wheel `drawCar` draws is drawn at
     * that centre with that radius, and `drawWheel` centres there the wheel drawing of that radius. The
     * shadow's placement is read off the source because *where the call sits* is the whole property
     * -- `drawGroundShadow` draws on the origin, and in `drawCar` the origin is the beltline, so
     * `drawVehicleShadow` puts it back down on the road first.
     */
    @Test
    fun `a vehicle's shadow is drawn on the road and not at its beltline`() {
        val body = codeLines(drawCarSource())
        // Whatever radius a family's wheel has, its bottom is the road.
        for ((radius, family) in listOf("FIRE_TRUCK_WHEEL_RADIUS_UNITS" to "the fire engine", "CAR_WHEEL_RADIUS_UNITS" to "the cars")) {
            assertTrue(
                "$family: the wheel centre must be derived from the ground line and the radius",
                body.contains("val wheelY = VEHICLE_GROUND_Y_UNITS - $radius"),
            )
        }
        val wheels = body.filter { it.startsWith("drawWheel(") }
        assertEquals("the fire engine's three wheels, the ambulance's two and a car's front and rear ones: $wheels", 7, wheels.size)
        for (wheel in wheels) {
            assertTrue(
                "a wheel drawn off the ground line's centre or the radius: $wheel",
                wheel.endsWith(", wheelY, FIRE_TRUCK_WHEEL_RADIUS_UNITS, turn, turnCos, turnSin)") ||
                    wheel.endsWith(", wheelY, CAR_WHEEL_RADIUS_UNITS, turn, turnCos, turnSin)"),
            )
        }
        // The wheels of a vehicle share their turn's cosine and sine, worked out once from that same turn, as the canvas
        // would work them out from the degrees.
        assertEquals(
            "the three families (the fire engine, the ambulance, the cars) take the turn's cosine and sine from the turn",
            listOf(3, 3),
            listOf("val turnCos = SceneTransform.cosOf(turn)", "val turnSin = SceneTransform.sinOf(turn)").map { line -> body.count { it == line } },
        )
        assertTrue(
            "a parked car's still wheels take the cosine and the sine of no turn, as the canvas takes them",
            codeLines(rendererSource().readText()).containsAll(
                listOf("private val STILL_COS = SceneTransform.cosOf(0f)", "private val STILL_SIN = SceneTransform.sinOf(0f)"),
            ),
        )
        assertTrue(
            "the cut turns by the degrees with their kept cosine and sine",
            codeLines(drawSource("drawWheel")).contains("canvas.rotate(turnDegrees, turnCos, turnSin)"),
        )
        // The wheel is its drawing, a disc of the radius about its centre with a unit of guard: blitted at minus its reach
        // after a translate to the centre, its centre lands on the centre the ground line sets.
        val wheel = codeLines(drawSource("drawWheel"))
        assertTrue("the wheel is turned about its centre", wheel.contains("canvas.translate(cx, cy)"))
        assertTrue(
            "the wheel's drawing is blitted at minus its reach",
            wheel.contains("drawSprite(canvas, if (fireTruck) R.drawable.vehicle_wheel_fire_truck else R.drawable.vehicle_wheel, -reach, -reach)"),
        )
        assertTrue(
            "the fire engine's drawing and reach go to the fire engine's radius, the car's to every other",
            wheel.containsAll(
                listOf(
                    "val fireTruck = radius == FIRE_TRUCK_WHEEL_RADIUS_UNITS",
                    "val reach = if (fireTruck) FIRE_TRUCK_WHEEL_SPRITE_REACH_UNITS else CAR_WHEEL_SPRITE_REACH_UNITS",
                ),
            ),
        )
        for ((radius, reach, png) in listOf(
            Triple(SceneObjectRenderer.CAR_WHEEL_RADIUS_UNITS, SceneObjectRenderer.CAR_WHEEL_SPRITE_REACH_UNITS, "vehicle_wheel"),
            Triple(SceneObjectRenderer.FIRE_TRUCK_WHEEL_RADIUS_UNITS, SceneObjectRenderer.FIRE_TRUCK_WHEEL_SPRITE_REACH_UNITS, "vehicle_wheel_fire_truck"),
        )) {
            assertEquals("$png reaches its radius and a unit", kotlin.math.ceil(radius) + 1f, reach)
            val image = javax.imageio.ImageIO.read(locate("src/main/res/drawable-nodpi/$png.png", listOf("", "app/")))
            assertEquals("$png is its reach both ways, on the 3-px grid", (2 * reach * SpriteBlitter.SPRITE_PIXELS_PER_UNIT).toInt(), image.width)
            assertEquals("$png is square", image.width, image.height)
        }
        val lift = body.indexOf("canvas.translate(0f, -VEHICLE_GROUND_Y_UNITS)")
        val shadow = body.indexOfFirst { it.startsWith("drawVehicleShadow(") }
        assertTrue("drawCar must still lift the vehicle onto its own frame", lift >= 0)
        assertTrue("the shadow is drawn after the lift", shadow > lift)
        val drawShadow = codeLines(drawSource("drawVehicleShadow"))
        val drop = drawShadow.indexOf("canvas.translate(0f, VEHICLE_GROUND_Y_UNITS)")
        val ground = drawShadow.indexOfFirst { it.startsWith("drawGroundShadow(") }
        assertTrue("the shadow must be put back down on the road first", drop in 0 until ground)
    }

    /**
     * A car's frames are one drawing (`car_frames_*`, `vehicles/build_cars.py`), blitted at the body's frames offset: the drawing
     * covers every pane of its body and the frame's width round it; the bus, whose drawing would pass the texture ceiling, keeps
     * the frames drawn as shapes.
     */
    @Test
    fun everyCarsFramesDrawingCoversItsPanes() {
        for (shell in CarShell.entries) {
            if (shell == CarShell.BUS) {
                assertEquals("the bus has no frames drawing", NO_FRAMES_DRAWING, shell.framesRes)
                continue
            }
            val png = "car_frames_" + shell.name.lowercase()
            val image = ImageIO.read(locate("src/main/res/drawable-nodpi/$png.png", listOf("", "app/")))
            val left = shell.framesXUnits
            val top = shell.framesYUnits
            val right = left + image.width / SpriteBlitter.SPRITE_PIXELS_PER_UNIT
            val bottom = top + image.height / SpriteBlitter.SPRITE_PIXELS_PER_UNIT
            val w = SceneObjectRenderer.CAR_FRAME_HALF_WIDTH_UNITS
            for (pane in shell.panes) {
                for (k in pane.indices step 2) {
                    val x = pane[k]
                    val y = pane[k + 1]
                    assertTrue("$png covers $shell's pane corner ($x, $y) and its frame", x - w >= left && x + w <= right && y - w >= top && y + w <= bottom)
                }
            }
        }
    }

    /**
     * The four bodies are the drawings the criteria were measured against.
     *
     * Every occupant number -- pillar light, head gap, pane fill, zero pixels
     * outside the glass -- was measured on *these* pixels. Pinning them by a hash of their
     * pixels is what makes those measurements mean something later: a redraw that moves a
     * pillar by two units would keep every constant valid and every criterion stale. The
     * pixels and not the file: a PNG's bytes change with the zlib that compressed it
     * (`tools/assets` `raster.encode_png`), the drawing does not. The hash is the SHA-256 of the
     * RGBA bytes row by row, the `pixels_sha256` of `tools/assets/reports/runtime-inventory.json`.
     *
     * If this fails because a body was redrawn on purpose, re-hash it here in the same change
     * and re-run the criteria sweep -- that is the point of the test, not an obstacle to it.
     */
    @Test
    fun `the four bodies are the drawings the criteria were measured against`() {
        val expected = mapOf(
            // The three cars and the bus `build_cars.py` draws, the occupant criteria measured on them.
            "car_body_compact.png" to "a1703e7f158a272d1c56edb124ac7f42de35758f1d00c2868d50907544dcda1a",
            "car_body_saloon.png" to "c1f27ca0a87cfa707227dd5e4fdbadbf0412e702079451a7862f48ff926269a9",
            "car_body_estate.png" to "5903952fd48c9528d0ed38a67c4d81c6ad68584558ce476f73775a04d4453d3e",
            "bus_body.png" to "007b617cb8bdf692e52518a0cfd35288a5f9000dc95e93888927308f8ae260c1",
        )
        for ((name, sha) in expected) {
            val image = ImageIO.read(File(drawableDir(), name))
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            for (y in 0 until image.height) {
                for (x in 0 until image.width) {
                    val argb = image.getRGB(x, y)
                    digest.update(byteArrayOf((argb shr 16).toByte(), (argb shr 8).toByte(), argb.toByte(), (argb ushr 24).toByte()))
                }
            }
            assertEquals("$name changed", sha, digest.digest().joinToString("") { "%02x".format(it) })
        }
    }

    /**
     * The light bar stands on the roof `car_body` actually draws.
     *
     * The roof is measured rather than restated ([carRoofSpanFromArtwork]), so it moves if the
     * artwork's cabin moves: a bar placed off that run hangs over the windscreen or the boot.
     */
    @Test
    fun `the police light bar lies on the cabin roof`() {
        // A police car is always the saloon, so the bar is measured against that body's roof.
        val (front, rear) = carRoofSpanFromArtwork(CarShell.SALOON)
        assertTrue(
            "the declared roof centre must be on the roof the artwork draws",
            CarShell.SALOON.roofCentreXUnits in front..rear,
        )
        val left = SceneObjectRenderer.POLICE_LIGHTBAR_X_UNITS
        val right = left + SceneObjectRenderer.POLICE_LIGHTBAR_WIDTH_UNITS
        assertTrue("the bar must not overhang the windscreen", left >= front)
        assertTrue("the bar must not overhang the boot", right <= rear)
        assertEquals(
            "and it must sit centred on the roof rather than at one end",
            (front + rear) / 2f,
            (left + right) / 2f,
            1f,
        )
        assertTrue(
            "the call site must place it from the derived origin, not a literal",
            "drawSprite(canvas, R.drawable.police_lightbar, POLICE_LIGHTBAR_X_UNITS, POLICE_LIGHTBAR_Y_UNITS)" in
                codeLines(drawSource("drawPoliceLivery")),
        )
    }

    /**
     * **The body is a few flat papers and nothing else.** A body is a white cabin over a light grey
     * slab, a band along the sill and an under-paper showing at the cut edges, each one flat grey --
     * the colour is the tint's -- with no panels, no door lines and no beltline spear: at the scale
     * a car is drawn on this road none of them is a pixel wide.
     *
     * So the property is the absence, stated as something that can fail: four greys -- the papers
     * -- carry at least [BODY_PAPERS_MIN_SHARE] of the whole-paper (opaque) pixels, and every other
     * one is a grey between the darkest and the lightest paper, the antialiasing where two papers
     * meet. A panel
     * line, or a colour, fails here.
     */
    @Test
    fun `the body is a few flat papers whose only other pixels are their edges`() {
        for (shell in CarShell.entries) {
            val image = ImageIO.read(File(drawableDir(), spriteFileName(shell.bodyRes)))
            val greys = HashMap<Int, Int>()
            var opaque = 0
            for (y in 0 until image.height) {
                for (x in 0 until image.width) {
                    val argb = image.getRGB(x, y)
                    // Whole paper only: a pixel the cut edge leaves partly transparent rounds its grey.
                    if ((argb ushr 24) < 255) continue
                    val r = (argb shr 16) and 0xFF
                    val g = (argb shr 8) and 0xFF
                    val b = argb and 0xFF
                    assertTrue("$shell: a coloured pixel ($r, $g, $b) at $x, $y", r == g && g == b)
                    greys[r] = (greys[r] ?: 0) + 1
                    opaque++
                }
            }
            val papers = greys.entries.sortedByDescending { it.value }.take(4).map { it.key }
            val share = papers.sumOf { greys.getValue(it) }.toFloat() / opaque
            assertTrue("$shell: the four papers ${papers.sorted()} carry ${"%.3f".format(share)} of the ink", share >= BODY_PAPERS_MIN_SHARE)
            val stray = greys.keys.filter { it < papers.min() || it > papers.max() }
            assertEquals("$shell: greys outside the papers' range ${papers.min()}..${papers.max()}", emptyList<Int>(), stray)
        }
    }

    /**
     * The appliance's cab window is the pane its occupant constants are measured from.
     *
     * The cab glass is painted into `firetruck_body` rather than blitted, so the coupling
     * between the drawing and [SceneObjectRenderer.FIRE_TRUCK_GLASS_HEIGHT_UNITS] has nothing
     * enforcing it but this. A redraw of the cab moves every number here, so they are read back
     * off the drawing rather than restated.
     */
    @Test
    fun `the appliance cab window is the pane the occupant constants are measured from`() {
        // The cab window is a **hole in the red paper**, not a pane painted on top of it, so it
        // is the second subpath of the body's own even-odd outline. The glass sheet behind it
        // would be half a unit out on every side, because the sheet is grown so no seam can open
        // along the cut -- the same construction the cars use.
        val svg = svgSource("firetruck_body.svg").readText()
        val outline = Regex("""<path fill-rule="evenodd" d="([^"]+)" fill="#D6362E"/>""").find(svg)
        assertTrue("the appliance's outline must be in the drawing", outline != null)
        val subpaths = outline!!.groupValues[1].split("M").filter { it.isNotBlank() }
        assertEquals("the outline must be a shell with one hole in it", 2, subpaths.size)
        val g = Regex("""(-?[\d.]+) (-?[\d.]+)""").findAll(subpaths[1])
            .flatMap { m -> sequenceOf(m.groupValues[1].toFloat(), m.groupValues[2].toFloat()) }
            .toList()
        assertTrue("the cab window path must be in the drawing", g.size >= 8)
        val cabYs = g.filterIndexed { i, _ -> i % 2 == 1 }
        val sill = cabYs.max()
        val top = cabYs.min()
        assertEquals(
            "the sill is the pane's bottom edge",
            sill, SceneObjectRenderer.FIRE_TRUCK_SILL_Y_UNITS, 0.001f,
        )
        assertEquals(
            "the pane's own height is the glass height the bust is scaled against",
            sill - top, SceneObjectRenderer.FIRE_TRUCK_GLASS_HEIGHT_UNITS, 0.001f,
        )
        val cabXs = g.filterIndexed { i, _ -> i % 2 == 0 }
        val cabLeft = cabXs.min()
        val cabRight = cabXs.max()
        assertTrue(
            "the driver must sit inside the pane, forward of its centre",
            SceneObjectRenderer.FIRE_TRUCK_HEAD_X_UNITS in cabLeft..cabRight &&
                SceneObjectRenderer.FIRE_TRUCK_HEAD_X_UNITS < (cabLeft + cabRight) / 2f,
        )
    }

    /**
     * The ladder is carried on the body roof, and it is what sets the vehicle's height.
     *
     * Its lower rail has to land on the roof rather than hover above it, and its top has to be
     * the tallest point, because [SceneSpace.FIRE_TRUCK_SPRITE_UNITS_TALL] is measured to it.
     */
    @Test
    fun `the ladder sits on the body roof and sets the vehicle's height`() {
        val ladder = ImageIO.read(File(drawableDir(), "firetruck_ladder.png"))
        val heightUnits = ladder.height / SpriteBlitter.SPRITE_PIXELS_PER_UNIT
        val bottom = SceneObjectRenderer.FIRE_TRUCK_LADDER_Y_UNITS + heightUnits
        assertEquals(
            "its lower rail lands on the body roof",
            SceneObjectRenderer.FIRE_TRUCK_BODY_Y_UNITS + 0.5f, bottom, 1.5f,
        )
        assertEquals(
            "and its top is the height the height table declares",
            SceneSpace.FIRE_TRUCK_SPRITE_UNITS_TALL,
            SceneObjectRenderer.VEHICLE_GROUND_Y_UNITS - SceneObjectRenderer.FIRE_TRUCK_LADDER_Y_UNITS,
            0.001f,
        )
        val right = SceneObjectRenderer.FIRE_TRUCK_LADDER_X_UNITS +
            ladder.width / SpriteBlitter.SPRITE_PIXELS_PER_UNIT
        assertTrue(
            "nor reach past the widest point the vehicle declares, which is what the cull extent " +
                "and the A/B crop are both measured against",
            right <= SceneObjectRenderer.FIRE_TRUCK_HALF_WIDTH_UNITS,
        )
    }

    /**
     * The appliance rides a twin rear axle, with real daylight between the tyres.
     *
     * Overlapping wheels make the inner one a crescent with its hub eaten, so the geometry is a
     * real tandem's: the centres well over a diameter apart, and visible gap between the tyres.
     * The rendered-pixel half of the criterion lives in the instrumented `TwinAxleSpacingTest`,
     * which measures the drawn circles rather than the constants.
     */
    @Test
    fun `the appliance rides a twin rear axle spaced like a tandem`() {
        assertTrue(
            "the fire-truck branch must draw the inner rear wheel",
            codeLines(drawCarSource()).contains(
                "drawWheel(canvas, FIRE_TRUCK_INNER_WHEEL_X_UNITS, wheelY, FIRE_TRUCK_WHEEL_RADIUS_UNITS, turn, turnCos, turnSin)",
            ),
        )
        val spacing = SceneObjectRenderer.FIRE_TRUCK_WHEEL_X_UNITS -
            SceneObjectRenderer.FIRE_TRUCK_INNER_WHEEL_X_UNITS
        val diameter = 2f * SceneObjectRenderer.FIRE_TRUCK_WHEEL_RADIUS_UNITS
        // **1.12 diameters.** The axle centres are where `firetruck_body.svg` bakes the wheels'
        // own shadows, and with the shipped tyres they are 1.121 diameters apart. A ratio copied
        // from real lorries is a proxy anyway; what it stands for is the daylight, and that is
        // asserted twice below -- in units, and in the pixels the daylight is actually worth in
        // the near lane, which is the reading that decides whether the twin axle is visible at all.
        assertTrue(
            "centre spacing ${spacing}u must be at least 1.12 diameters (${1.12f * diameter}u)",
            spacing >= 1.12f * diameter,
        )
        assertTrue(
            "and the tyres must show daylight: gap ${(spacing - diameter)}u",
            spacing - diameter >= 2f,
        )
        val nearLanePx = (spacing - diameter) * SceneSpace.FIRE_TRUCK_BASE_SCALE *
            SceneSpace.perspectiveScaleAt(SceneSpace.ROAD_LANE_NEAR_Y_FRACTION) *
            SceneSpace.sceneScale(1440f)
        assertTrue(
            "and it must survive the reduction: ${nearLanePx}px of daylight in the near lane",
            nearLanePx >= 2f,
        )
    }

    /** The step that makes it a truck: the body stands proud of the cab. */
    @Test
    fun `the appliance's body roof stands above its cab roof`() {
        assertTrue(
            "a flat roof from nose to tail is a scaled-up car, which is what this was",
            SceneObjectRenderer.FIRE_TRUCK_BODY_Y_UNITS < SceneObjectRenderer.FIRE_TRUCK_CAB_ROOF_Y_UNITS - 2f,
        )
    }

    /**
     * **The paper is cut away only round the wheels**, in the drawing and not only in paint.
     *
     * A wheel is a whole disc of card glued *in front of* the body paper, standing in an arch the
     * paper cuts round it: at a row through the arches the floor line is three runs of paper, nose
     * to arch, arch to arch, arch to tail, each gap centred on its wheel and no wider than the disc
     * and a unit of road each side. And every hole in the paper between the belt and the floor is
     * part of an arch: within [CAR_ARCH_REACH_UNITS] of a wheel's centre. A hole anywhere else would show
     * road through the middle of the car.
     *
     * It is the drawing that is measured and not a constant: the shipped PNG's own alpha.
     */
    @Test
    fun `no shell is cut away but round its wheels, because the discs lie in front of it`() {
        val px = SpriteBlitter.SPRITE_PIXELS_PER_UNIT
        val radius = SceneObjectRenderer.CAR_WHEEL_RADIUS_UNITS
        val wheelY = SceneObjectRenderer.VEHICLE_GROUND_Y_UNITS - radius
        for (shell in CarShell.entries) {
            val image = ImageIO.read(File(drawableDir(), spriteFileName(shell.bodyRes)))
            val wheels = listOf(shell.wheelFrontXUnits, shell.wheelRearXUnits)
            // Three units under the wheels' centres: through the arches, clear of the antialiased floor.
            val rowY = wheelY - 3f
            val row = ((rowY - shell.bodyYUnits) * px).toInt()
            val opaque = { x: Int, y: Int -> (image.getRGB(x, y) ushr 24) >= 200 }
            val runs = mutableListOf<Pair<Int, Int>>()
            var x = 0
            while (x < image.width) {
                if (!opaque(x, row)) { x++; continue }
                val start = x
                while (x < image.width && opaque(x, row)) x++
                runs.add(start to x - 1)
            }
            assertEquals("$shell: the floor line must be three runs of paper round the two arches, found $runs", 3, runs.size)
            val chord = 2f * kotlin.math.sqrt(radius * radius - 9f)
            for (k in 0..1) {
                val from = shell.bodyXUnits + (runs[k].second + 1) / px
                val to = shell.bodyXUnits + runs[k + 1].first / px
                assertEquals("$shell: the arch $from..$to is centred on its wheel", wheels[k], (from + to) / 2f, 1.5f)
                assertTrue("$shell: the arch $from..$to is wider than its disc and a unit of road", to - from <= chord + 2f)
            }
            // Every hole in the paper between the belt and the floor is an arch's.
            for (y in 0 until image.height) {
                val ly = shell.bodyYUnits + (y + 0.5f) / px
                if (ly <= shell.beltYUnits + 0.5f || ly >= wheelY + 2.5f) continue
                val inks = (0 until image.width).filter { opaque(it, y) }
                if (inks.isEmpty()) continue
                for (hx in inks.first()..inks.last()) {
                    if (opaque(hx, y)) continue
                    val lx = shell.bodyXUnits + (hx + 0.5f) / px
                    val reach = wheels.minOf { kotlin.math.hypot((lx - it).toDouble(), (ly - wheelY).toDouble()) }
                    assertTrue("$shell: a hole in the paper at ($lx, $ly), ${"%.2f".format(reach)} from a wheel", reach <= CAR_ARCH_REACH_UNITS)
                }
            }
        }
    }

    /**
     * Each wheel is a **whole disc standing on the road**, in an arch that hugs its crown.
     *
     * The paper's floor over the wheel's own column is the arch's top: at or below the disc's crown,
     * so no daylight opens between the two, and within [CAR_ARCH_CROWN_GAP_UNITS] of it, so the arch is
     * the wheel's and not a hole. Beside the arches the paper's floor, the sill, leaves a third to a
     * half of the disc below it, the wheel standing in the body rather than under it.
     *
     * The floors are read off the **drawing**, so a redraw that raised or dropped the body's bottom
     * edge or its arches is caught here rather than in a constant that would have gone on agreeing
     * with itself.
     */
    @Test
    fun `each wheel is a whole disc standing in an arch that hugs its crown`() {
        val px = SpriteBlitter.SPRITE_PIXELS_PER_UNIT
        val radius = SceneObjectRenderer.CAR_WHEEL_RADIUS_UNITS
        val crown = SceneObjectRenderer.VEHICLE_GROUND_Y_UNITS - 2f * radius
        for (shell in CarShell.entries) {
            val image = ImageIO.read(File(drawableDir(), spriteFileName(shell.bodyRes)))
            fun floorAt(lx: Float): Float {
                val cx = ((lx - shell.bodyXUnits) * px).toInt().coerceIn(0, image.width - 1)
                val floorPx = (image.height - 1 downTo 0).first { (image.getRGB(cx, it) ushr 24) >= 200 }
                return shell.bodyYUnits + (floorPx + 1) / px
            }
            for (wx in listOf(shell.wheelFrontXUnits, shell.wheelRearXUnits)) {
                val arch = floorAt(wx)
                assertTrue("$shell: the arch over the wheel at $wx ends at $arch, below the disc's crown at $crown", arch >= crown)
                assertTrue("$shell: the arch over the wheel at $wx ends at $arch, more than $CAR_ARCH_CROWN_GAP_UNITS over its crown", arch - crown <= CAR_ARCH_CROWN_GAP_UNITS)
            }
            // The sill midway between the wheels.
            val sill = floorAt((shell.wheelFrontXUnits + shell.wheelRearXUnits) / 2f)
            val below = (SceneObjectRenderer.VEHICLE_GROUND_Y_UNITS - sill) / (2f * radius)
            assertTrue("$shell: $below of the disc below the sill at $sill, wanted 0.30..0.50", below in 0.30f..0.50f)
        }
    }

    /**
     * The livery band lies on paper for its whole width.
     *
     * `police_stripe` and `taxi_checker` are blitted onto the shell, and a band running past the
     * paper would hang over the road: the chamfered nose and tail are what can swallow it -- the
     * band is 40 units on a compact 92 units long. Checked on the two bodies that actually wear a
     * livery, the saloon (police) and the compact (taxi), because those are the only door lines
     * the two sprites have to fit.
     */
    @Test
    fun `the livery band lies on the shell for its whole width`() {
        // The band's last row of ink, at the body's livery line ([CarShell.liveryYUnits]).
        val stripe = ImageIO.read(File(drawableDir(), "police_stripe.png"))
        val lastRow = (stripe.height - 1 downTo 0).first { y -> (0 until stripe.width).any { (stripe.getRGB(it, y) ushr 24) > 0 } }
        for (shell in listOf(CarShell.SALOON, CarShell.COMPACT)) {
            val image = ImageIO.read(File(drawableDir(), spriteFileName(shell.bodyRes)))
            val px = SpriteBlitter.SPRITE_PIXELS_PER_UNIT
            val left = SceneObjectRenderer.CAR_LIVERY_X_UNITS
            val right = left + SceneObjectRenderer.CAR_LIVERY_WIDTH_UNITS
            val bandBottom = shell.liveryYUnits + (lastRow + 0.5f) / px
            val row = ((bandBottom - shell.bodyYUnits) * px).toInt().coerceIn(0, image.height - 1)
            var x = ((left - shell.bodyXUnits) * px).toInt()
            val end = ((right - shell.bodyXUnits) * px).toInt()
            while (x <= end) {
                assertTrue(
                    "$shell: the shell is missing under the livery band at column $x",
                    (image.getRGB(x.coerceIn(0, image.width - 1), row) ushr 24) >= 200,
                )
                x++
            }
        }
    }

    /** The band is also the width of the doors rather than the width of the car. */
    @Test
    fun `the livery band is the door run, not the whole flank`() {
        val shipped = ImageIO.read(File(drawableDir(), "police_stripe.png")).width /
            SpriteBlitter.SPRITE_PIXELS_PER_UNIT
        assertEquals(
            "the drawing and the constant are the same band",
            SceneObjectRenderer.CAR_LIVERY_WIDTH_UNITS, shipped, 0.001f,
        )
        assertEquals(
            "and the chequer is the same band as the stripe",
            shipped,
            ImageIO.read(File(drawableDir(), "taxi_checker.png")).width / SpriteBlitter.SPRITE_PIXELS_PER_UNIT,
            0.001f,
        )
    }

    /**
     * The taxi has a roof sign, and it stands on the roof rather than over the windscreen.
     *
     * Same rule the light bar is held to, measured off the same artwork, because it is the same
     * roof. Without it a taxi is a yellow car with a chequered band, which at the size a car is
     * drawn is a yellow car.
     */
    @Test
    fun `the taxi carries a roof sign centred on the roof`() {
        assertTrue(
            "the taxi branch must blit the sign",
            "drawSprite(canvas, R.drawable.taxi_sign, TAXI_SIGN_X_UNITS, TAXI_SIGN_Y_UNITS)" in codeLines(drawSource("drawTaxiLivery")),
        )
        // A taxi is always the compact, so the sign is measured against that body's roof.
        val (front, rear) = carRoofSpanFromArtwork(CarShell.COMPACT)
        val left = SceneObjectRenderer.TAXI_SIGN_X_UNITS
        val right = left + SceneObjectRenderer.TAXI_SIGN_WIDTH_UNITS
        assertTrue("the sign must not overhang the windscreen", left >= front)
        assertTrue("nor the boot", right <= rear)
        assertEquals("and must sit centred", (front + rear) / 2f, (left + right) / 2f, 1f)
        assertEquals(
            "the declared width is the drawing's",
            SceneObjectRenderer.TAXI_SIGN_WIDTH_UNITS,
            ImageIO.read(File(drawableDir(), "taxi_sign.png")).width / SpriteBlitter.SPRITE_PIXELS_PER_UNIT,
            0.001f,
        )
    }

    /**
     * The lamps are dark by day, come up with the windows, and stop short of being a light source.
     *
     * The ramp is the vehicles' own ([SceneObjectRenderer.vehicleLampRamp]); the ceiling is below its full strength, so
     * a lamp stays a lamp. Zero until the night's glow reaches 0.35 is what makes the feature free
     * at noon, and every call site is behind that zero.
     */
    @Test
    fun `vehicle lamps are dark by day and lit by night`() {
        assertEquals("nothing at midday", 0, litVehicleAlphaAt(0f))
        assertEquals("still nothing in the early evening", 0, litVehicleAlphaAt(0.3f))
        assertTrue("coming up by mid-evening", litVehicleAlphaAt(0.6f) > 0)
        val full = litVehicleAlphaAt(1f)
        assertTrue("lit at night, $full", full in 150..220)
        assertTrue(
            "and never at the ramp's full strength: a lamp, not a light source",
            full < vehicleLampRampAt(1f),
        )
        assertTrue(
            "a car takes the shared lamp pair too",
            drawCarSource().contains("drawVehicleLamps("),
        )
        assertTrue(
            "the appliance takes the same shared pair, so the gate is the shared one",
            drawSource("drawFireTruck").contains("drawVehicleLamps("),
        )
        assertTrue(
            "and that is where the gate lives",
            drawSource("drawVehicleLamps").contains("if (lit > 0)"),
        )
    }

    /**
     * Every body and every glass sheet is blitted at its own viewBox minimum.
     *
     * Each drawing is cropped to itself and authored in the car's local units, so the blit origin
     * is doing the registering: the body, the glass behind it and the pane cut into the paper must
     * agree to the unit, and if any one file is re-cropped without its origin moving with it, this
     * fails instead of that part of the car sliding sideways.
     */
    @Test
    fun `every shell is blitted at its own viewBox minimum`() {
        // Each drawing is authored in local scene coordinates, so its blit origin *is* its own
        // viewBox minimum. Asserting it per body is what keeps a re-crop of any one file from
        // sliding that car sideways while the other two stay put.
        for (shell in CarShell.entries) {
            val body = viewBox(svgSource(spriteFileName(shell.bodyRes).replace(".png", ".svg")).readText())
            assertEquals("$shell body x", body[0], shell.bodyXUnits, 0.001f)
            assertEquals("$shell body y", body[1], shell.bodyYUnits, 0.001f)
            val glass = viewBox(svgSource(spriteFileName(shell.glassRes).replace(".png", ".svg")).readText())
            assertEquals("$shell glass x", glass[0], shell.glassSpriteXUnits, 0.001f)
            assertEquals("$shell glass y", glass[1], shell.glassSpriteYUnits, 0.001f)
            // And the sprite really is the sheet behind the paper, not the pane: two to three
            // units wider than the hole. Were they equal, the glass would stop covering the cut
            // edge and a seam would open along it.
            val margin = shell.paneXUnits - shell.glassSpriteXUnits
            assertTrue("$shell: the glass sheet starts $margin outside the pane, not 2 to 3 units", margin in 2f..3f)
        }
    }

    /**
     * The snow on each body's roof (decision 116) is blitted at its own viewBox minimum, as the body and the glass are,
     * and lies on the roof: its canvas spans the roof's run the artwork draws and ends above the glass, so the winter
     * palette never covers a pane or a person behind it.
     */
    @Test
    fun `every roof's snow is blitted at its own viewBox minimum, over the roof and above the glass`() {
        for (shell in CarShell.entries) {
            val box = viewBox(svgSource(spriteFileName(shell.bodyRes).replace(".png", "_snow.svg")).readText())
            assertEquals("$shell snow x", box[0], shell.snowXUnits, 0.001f)
            assertEquals("$shell snow y", box[1], shell.snowYUnits, 0.001f)
            val (front, rear) = carRoofSpanFromArtwork(shell)
            assertTrue("$shell: the snow starts before the roof ($front)", box[0] <= front)
            assertTrue("$shell: the snow covers the roof's run (to $rear)", box[0] + box[2] >= rear)
            assertTrue("$shell: the roof's centre is under the snow", shell.roofCentreXUnits in box[0]..(box[0] + box[2]))
            assertTrue("$shell: the snow ends above the glass", box[1] + box[3] <= shellGlassTop(shell))
        }
        // Drawn on every body after the glass, under the winter palette alone ([drawCarShell]), and the shell before the
        // taxi's sign and the police light bar.
        val shellBody = codeLines(drawSource("drawCarShell"))
        val snow = shellBody.indexOf("if (customization.winterColorsEnabled) drawSnowSprite(canvas, shell.snowRes, shell.snowXUnits, shell.snowYUnits)")
        val glass = shellBody.indexOf("drawSprite(canvas, shell.glassRes, shell.glassSpriteXUnits, shell.glassSpriteYUnits)")
        assertTrue("the roof's snow is drawn", snow >= 0)
        assertTrue("after the glass", glass in 0 until snow)
        val body = codeLines(drawCarSource())
        val drawnShell = body.indexOf("drawCarShell(canvas, shell, bodyColor)")
        val police = body.indexOf("CarType.POLICE -> drawPoliceLivery(canvas, shell, nightGlow)")
        val taxi = body.indexOf("CarType.TAXI -> drawTaxiLivery(canvas, shell, nightGlow)")
        assertTrue("the shell is drawn", drawnShell >= 0)
        assertTrue("before the taxi's sign and the police light bar", drawnShell < police && drawnShell < taxi)
    }

    /** The top of [shell]'s panes: the highest point of their outlines ([CarShell.panes]). */
    private fun shellGlassTop(shell: CarShell): Float {
        var top = Float.MAX_VALUE
        for (pane in shell.panes) for (k in 1 until pane.size step 2) top = minOf(top, pane[k])
        return top
    }

    /**
     * **The fire truck carries no snow on its roof** (decision 116): in `drawCar` the fire truck's branch draws the
     * appliance and returns before `drawCarShell`, which draws the roof's snow, and `drawFireTruck` draws no snow of its
     * own. Whole lines, comments off; the braces of the branch counted to find where it ends.
     */
    @Test
    fun `the fire truck carries no roof snow`() {
        val body = codeLines(drawCarSource())
        val branch = body.indexOf("if (isFireTruck) {")
        assertTrue("drawCar's fire truck branch", branch >= 0)
        // It lifts the appliance by its own bounce (decision 121) and draws it first.
        assertEquals("the branch lifts the appliance", "canvas.save()", body[branch + 1])
        assertEquals("by the fire engine's bounce", "canvas.translate(0f, -fireTruckBounceUnits(driven))", body[branch + 2])
        assertEquals("the branch draws the appliance first", "drawFireTruck(canvas, nightGlow)", body[branch + 3])
        var depth = 1
        var end = branch + 1
        while (end < body.size) {
            depth += body[end].count { it == '{' } - body[end].count { it == '}' }
            if (depth <= 0) break
            end++
        }
        assertTrue("the branch closes", end < body.size)
        assertEquals("and returns before the cars' drawing", "return", body[end - 1])
        assertTrue("no shell drawn in the branch", body.subList(branch, end).none { "drawCarShell(" in it || "drawSnowSprite(" in it })
        val shell = body.indexOf("drawCarShell(canvas, shell, bodyColor)")
        assertTrue("the cars' shell, with its snow, is drawn after the branch", shell > end)
        assertEquals("the roof's snow drawn once, in drawCarShell", 1, codeLines(drawSource("drawCarShell")).count { "drawSnowSprite(" in it })
        val truck = codeLines(drawSource("drawFireTruck"))
        assertTrue("drawFireTruck draws no snow", truck.none { "drawSnowSprite(" in it || "snowRes" in it || "_snow" in it })
    }

    /**
     * The lamp lenses are cards glued on the corners, mostly on the paper and slightly proud.
     *
     * One amber sprite and one red sprite are shared across the three bodies and the fire engine,
     * so registration is not a property of one file pair: each body says where the lenses go, and
     * a lens in the wrong place would sit in the middle of a door. Measured on the shipped pixels
     * rather than on the numbers, so a redraw of either part is caught.
     *
     * The shells bake no housing, and "Cut-out" sets each lens half a unit past the nose or the
     * tail so it reads as the lamp *on* the corner rather than as a sticker behind it: part of a
     * lens's ink is over the chamfer and off the paper, which in the near lane is the corner pixel
     * and not a floating lamp. What must hold is that the lens is a lamp and not a decal: most of
     * it on the paper, and its inner half on the body.
     */
    @Test
    fun `both lamp lenses are glued on the corner the body ends at`() {
        val front = ImageIO.read(File(drawableDir(), "car_lamp_front.png"))
        val rear = ImageIO.read(File(drawableDir(), "car_lamp_rear.png"))
        val px = SpriteBlitter.SPRITE_PIXELS_PER_UNIT
        for (shell in CarShell.entries) {
            val body = ImageIO.read(File(drawableDir(), spriteFileName(shell.bodyRes)))
            for ((lens, ox, oy) in listOf(
                Triple(front, shell.lampFrontXUnits, shell.lampFrontYUnits),
                Triple(rear, shell.lampRearXUnits, shell.lampRearYUnits),
            )) {
                val x0 = ((ox - shell.bodyXUnits) * px).toInt()
                val y0 = ((oy - shell.bodyYUnits) * px).toInt()
                var ink = 0
                var outside = 0
                var innerEdgeOnShell = true
                for (y in 0 until lens.height) {
                    for (x in 0 until lens.width) {
                        if ((lens.getRGB(x, y) ushr 24) < 128) continue
                        ink++
                        val bx = x0 + x
                        val by = y0 + y
                        val onShell = bx in 0 until body.width && by in 0 until body.height &&
                            (body.getRGB(bx, by) ushr 24) >= 200
                        if (!onShell) {
                            outside++
                            // The half of the lens that faces into the car must be on paper: a
                            // lens hanging off there would be a lamp in mid-air rather than a
                            // lamp on a corner.
                            val facesInward = if (ox < 0f) x >= lens.width / 2 else x < lens.width / 2
                            if (facesInward) innerEdgeOnShell = false
                        }
                    }
                }
                assertTrue(
                    "$shell: ${outside * 100 / ink}% of a lens is off the paper -- a lamp is a card " +
                        "on the corner, not one beside the car",
                    outside * 2 < ink,
                )
                assertTrue("$shell: the lens's inner half must lie on the paper", innerEdgeOnShell)
            }
        }
    }

    // ---------------------------------------------------------------- shop fronts

    /**
     * **A shop is told apart from an unfinished rectangle by its outline, and the two shops from
     * each other.** The shops are cut-out figures dealt from [NeighbourhoodTable]: none of the
     * three may fill 92 % or more of its own canvas, and no two of them may be the same drawing.
     *
     * What a figure holds is checked where it is drawn: the generator refuses to render a card that
     * leaves its host face (`tools/assets/tests/test_neighbourhood.py`), and a window's frame is in
     * the piece's fixed layer with the glass a separate mask summed over it, so one tint cannot
     * wash both out.
     */
    @Test
    fun `the two shops are told apart from each other and from a plain rectangle`() {
        val figures = listOf("restaurant_pavilion_fx", "bar_signboard_fx", "bar_chamfer_fx")
        val shapes = figures.associateWith { ImageIO.read(File(drawableDir(), "$it.png")) }
        for ((name, image) in shapes) {
            // A shop that fills its own bounding box is the rectangle this test exists to refuse.
            var opaque = 0
            for (y in 0 until image.height) {
                for (x in 0 until image.width) {
                    if ((image.getRGB(x, y) ushr 24) >= 128) opaque++
                }
            }
            val fill = opaque.toFloat() / (image.width * image.height)
            assertTrue(
                "$name fills ${(fill * 100).toInt()}% of its canvas, so its outline is a rectangle",
                fill < 0.92f,
            )
        }
        // And no two of the three are the same drawing.
        for (a in figures.indices) {
            for (b in a + 1 until figures.size) {
                val x = shapes.getValue(figures[a])
                val y = shapes.getValue(figures[b])
                assertTrue(
                    "${figures[a]} and ${figures[b]} must not be the same drawing",
                    x.width != y.width || x.height != y.height,
                )
            }
        }
    }

    /**
     * Both shops are glazed at street level, and somebody can be behind the glass.
     *
     * A frontage with no glass reads as a slab with a door in it, and one with no window shows
     * nobody: the same question asked of every piece of both families -- does this figure have
     * glass, and does it declare a window a bust fits in.
     */
    @Test
    fun `both shop figures are glazed and populatable`() {
        for (variant in listOf(SceneSpace.SceneVariant.RESTAURANT, SceneSpace.SceneVariant.BAR)) {
            val family = NeighbourhoodTable.FAMILIES.getValue(variant)
            assertEquals(
                "a shop follows opening hours, so it must not be classed as a house",
                WindowBuildingKind.COMMERCIAL, family.kind,
            )
            for (slot in family.slots) {
                for (piece in slot.options) {
                    assertTrue(
                        "$variant has a figure with no glass mask: a slab with a door in it",
                        piece.parts.any { it.role == PartRole.GLASS_MASK },
                    )
                    assertTrue(
                        "$variant has a figure nobody can stand in",
                        piece.windows.isNotEmpty(),
                    )
                }
            }
        }
    }

    /**
     * The appliance carries three silver equipment lockers along its body.
     *
     * They are what stops the body reading as one flat red slab, and they are the detail that
     * says "appliance" rather than "van" at scene scale. Counted on the shipped pixels as runs
     * of cool grey along the locker row, so a redraw that dropped one, or filled the row solid,
     * fails here.
     */
    @Test
    fun `the appliance carries three equipment lockers along its body`() {
        val image = ImageIO.read(File(drawableDir(), "firetruck_body.png"))
        val px = SpriteBlitter.SPRITE_PIXELS_PER_UNIT
        // The locker row, in the body's own local units, read through its blit origin.
        // The locker row sits ABOVE the cream stripe: below it the wheel arches rise into the
        // row and would cut two of the three panels.
        val row = ((4f - SceneObjectRenderer.FIRE_TRUCK_BODY_Y_UNITS) * px).toInt()
        var runs = 0
        var inRun = false
        for (x in 0 until image.width) {
            val argb = image.getRGB(x, row)
            val r = (argb shr 16) and 0xFF
            val g = (argb shr 8) and 0xFF
            val b = argb and 0xFF
            // The locker steel is #C9CDD2, a *cool* grey: b is a few points above r. The paper
            // rim is a neutral grey, so requiring the blue lift is what tells them apart.
            val silver = (argb ushr 24) >= 200 && r in 185..215 && b > r + 4 && b - r < 20
            if (silver && !inRun) runs++
            inRun = silver
        }
        assertEquals("three lockers along the body, found $runs", 3, runs)
    }


    // ---------------------------------------------------------------- helpers

    private fun litVehicleAlphaAt(nightGlow: Float): Int = SceneObjectRenderer.litVehicleAlpha(nightGlow)

    private fun vehicleLampRampAt(nightGlow: Float): Int = SceneObjectRenderer.vehicleLampRamp(nightGlow)

    private fun luminanceAt(image: java.awt.image.BufferedImage, x: Int, y: Int): Int {
        val argb = image.getRGB(x, y)
        return ((argb shr 16) and 0xFF) * 30 / 100 + ((argb shr 8) and 0xFF) * 59 / 100 + (argb and 0xFF) * 11 / 100
    }

    private fun spriteUnits(name: String): Pair<Float, Float> {
        val image = ImageIO.read(File(drawableDir(), "$name.png"))
        return image.width / SpriteBlitter.SPRITE_PIXELS_PER_UNIT to
            image.height / SpriteBlitter.SPRITE_PIXELS_PER_UNIT
    }

    private fun contentTopUnits(image: java.awt.image.BufferedImage): Float {
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                if ((image.getRGB(x, y) ushr 24) >= 8) return y / SpriteBlitter.SPRITE_PIXELS_PER_UNIT
            }
        }
        error("empty sprite")
    }

    /** `viewBox="minX minY w h"`, which is what an SVG coordinate has to be measured against. */
    private fun viewBox(svg: String): FloatArray {
        val raw = Regex("""viewBox="([-\d. ]+)"""").find(svg)?.groupValues?.get(1)
            ?: error("no viewBox")
        return raw.trim().split(Regex("\\s+")).map { it.toFloat() }.toFloatArray()
    }

    /**
     * The run of roof a given body actually draws, in the local units the renderer places
     * accessories in: the columns whose shell reaches the drawing's highest row. That is the cabin
     * top plus the shoulder pixels either side of it, which is exactly the surface something can be
     * mounted on, and it moves if the artwork's cabin moves.
     *
     * The estate is excluded by its callers rather than by this helper: its highest row is the
     * roof rack, not the roof, and it carries no roof accessory anyway.
     */
    private fun carRoofSpanFromArtwork(shell: CarShell): Pair<Float, Float> {
        val image = ImageIO.read(File(drawableDir(), spriteFileName(shell.bodyRes)))
        val tops = IntArray(image.width) { x ->
            (0 until image.height).firstOrNull { (image.getRGB(x, it) ushr 24) >= 200 } ?: image.height
        }
        val highest = tops.min()
        // **Within one unit of the highest row, not exactly on it.** A "Cut-out" roof is a cut
        // edge: it carries a per-vertex wobble and the saloon's own roof line falls from front to
        // back, so the single topmost *row* is reached by one end of the run and not by the
        // other, and an exact-row reading misses part of the roof. One unit is the wobble's own
        // amplitude, and the run read at that tolerance contains the declared roof.
        val tolerance = SpriteBlitter.SPRITE_PIXELS_PER_UNIT.toInt()
        val columns = tops.indices.filter { tops[it] <= highest + tolerance }
        val toLocal = { px: Int ->
            shell.bodyXUnits + px / SpriteBlitter.SPRITE_PIXELS_PER_UNIT
        }
        return toLocal(columns.first()) to toLocal(columns.last() + 1)
    }

    /** The three bodies' sprite files, by the resource each [CarShell] declares. */
    private fun spriteFileName(res: Int): String = when (res) {
        R.drawable.car_body_compact -> "car_body_compact.png"
        R.drawable.car_body_saloon -> "car_body_saloon.png"
        R.drawable.car_body_estate -> "car_body_estate.png"
        R.drawable.car_window_compact -> "car_window_compact.png"
        R.drawable.car_window_saloon -> "car_window_saloon.png"
        R.drawable.car_window_estate -> "car_window_estate.png"
        R.drawable.bus_body -> "bus_body.png"
        R.drawable.bus_window -> "bus_window.png"
        else -> error("no file mapped for resource $res")
    }

    private fun drawCarSource(): String = drawSource("drawCar")

    private companion object {
        /** The least share of a body's ink its four papers carry; the rest is antialiasing between them. */
        const val BODY_PAPERS_MIN_SHARE = 0.95f

        /** How far from a wheel's centre the paper's arch round it reaches: the disc's radius and the road round it. */
        const val CAR_ARCH_REACH_UNITS = SceneObjectRenderer.CAR_WHEEL_RADIUS_UNITS + 4f

        /** How far over a wheel's crown its arch may end. */
        const val CAR_ARCH_CROWN_GAP_UNITS = 1.5f
    }

    /** [text]'s lines, trimmed, without comments: a line comment cut off, a KDoc or block comment line dropped. */
    private fun codeLines(text: String): List<String> =
        text.lines().map { it.trim() }
            .filterNot { it.startsWith("*") || it.startsWith("/*") || it.startsWith("//") }
            .map { it.substringBefore(" //").trim() }
            .filter { it.isNotEmpty() }

    private fun drawSource(function: String): String =
        rendererSource().readText()
            .substringAfter("private fun $function(")
            .substringBefore("\n    private fun ")

    private fun rendererSource(): File = locate(
        "src/main/kotlin/com/paperscrape/livewallpaper/engine/SceneObjectRenderer.kt",
        listOf("", "app/"),
    )

    private fun svgSource(name: String): File = locate("tools/assets/sources/svg/$name", listOf("", "../"))

    private fun drawableDir(): File = locate("src/main/res/drawable-nodpi", listOf("", "app/"))

    private fun locate(suffix: String, prefixes: List<String>): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "$prefix$suffix")
                if (candidate.exists()) return candidate
            }
            dir = dir.parentFile
        }
        error("could not locate $suffix")
    }
}
