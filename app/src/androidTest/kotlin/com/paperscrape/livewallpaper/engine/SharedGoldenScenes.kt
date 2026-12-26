package com.paperscrape.livewallpaper.engine

import com.paperscrape.livewallpaper.weather.LiveWeatherSnapshot

/**
 * The scenes more than one class draws: three that both golden suites render, and the two warmed-up
 * traffic scenes.
 *
 * [SceneGoldenTest] draws them through `CanvasSceneTarget` and compares each with its committed
 * PNG; [GlSceneGoldenTest] draws three of them, [day], [lakeBusy] and [thunderstorm], the *same
 * definitions*, through the shipped `GlSceneTarget` and compares that against the same PNG. The
 * second comparison only means anything if both suites describe an identical scene — two copies of
 * "a busy lake" that drifted apart by one density value would turn a real GL regression into a
 * scene difference nobody could tell it from. Defining them once is what makes the GL suite's claim
 * ("the two backends draw the same picture") checkable at all.
 *
 * Only three are shared **with the GL suite**, because those three are enough for it: between
 * them they cover the geometries the two backends build by genuinely different routes — a
 * radial gradient against a triangle fan, a linear gradient against stepped columns, and analytic
 * arcs against tessellated ones. The other Canvas goldens are defined by the class that asserts
 * them, except the two traffic scenes, which other classes measure too.
 *
 * (This paragraph names the rule rather than counting those others: a count written here would
 * have to be kept in step by hand, and goes stale silently.)
 */
object SharedGoldenScenes {

    /**
     * The sun's glow, named as a region so the GL suite can measure it on its own.
     *
     * `drawRadialGlow` is the one effect the whole-frame gates provably cannot police: it is drawn
     * at alpha 90 over a bright sky, so destroying its shape entirely moves no pixel by more than
     * 15/255 and reaches only 0.47% of the frame at `>=8` -- under the 0.88% two correct drivers
     * already differ by. Measured against the glow's own bounding box instead of the frame's, the
     * same regression is an order of magnitude clear of the noise.
     *
     * The rectangle is the disc the renderer actually draws, read off the call the scene makes:
     * centre (180,96) with radius 127 at this frame size, its top clamped to the frame's.
     */
    private val SUN_GLOW = GoldenFocus(left = 53, top = 0, right = 307, bottom = 223, label = "sun glow")

    fun day() = GoldenScene(
        name = "day",
        dayPhase = GoldenScene.day(),
        focus = listOf(SUN_GLOW),
    )

    /** Every lane occupied, which is where depth ordering and batching are both under load. */
    fun lakeBusy() = GoldenScene(
        name = "lake-busy",
        dayPhase = GoldenScene.day(),
        customise = {
            it.copy(
                lake = it.lake.copy(
                    visible = true,
                    height = 0.8f,
                    sailboatsVisible = true,
                    sailboatsDensity = 1f,
                    dolphinsVisible = true,
                    dolphinsDensity = 1f,
                ),
            )
        },
    )

    /**
     * Thirteen seconds of wallpaper, which is what it takes for traffic to reach the road.
     *
     * Shared rather than declared inside `SceneGoldenTest` because [VehiclePresence] and the
     * deliberate-regression checks in `TrafficGoldenTest` have to describe the *same* frame the
     * golden pins — two copies that drifted by a frame would compare different pictures.
     *
     * See `SceneGoldenTest.trafficDay` for why the count is 390 and why it is deterministic.
     */
    const val TRAFFIC_WARM_UP_FRAMES = 390

    /** Midday, with four vehicles on the road and none of them clipped by a frame edge. */
    fun trafficDay() = GoldenScene(
        name = "traffic-day",
        dayPhase = GoldenScene.day(),
        warmUpFrames = TRAFFIC_WARM_UP_FRAMES,
    )

    /** The same traffic at night: the road is darker and the vehicles carry their own lit parts. */
    fun trafficNight() = GoldenScene(
        name = "traffic-night",
        dayPhase = GoldenScene.night(),
        warmUpFrames = TRAFFIC_WARM_UP_FRAMES,
    )

    /** The storm minus the bolt: darkened sky, darkened cloud band, attenuated sun, full rain. */
    fun thunderstorm() = GoldenScene(
        name = "thunderstorm",
        dayPhase = GoldenScene.day(),
        weather = LiveWeatherSnapshot(
            precipitationType = PrecipitationType.RAIN,
            precipitationIntensity = 1f,
            cloudCoverFraction = 1f,
            isThunderstorm = true,
            fetchedAtMillis = 0L,
        ),
    )
}
