package com.paperscrape.livewallpaper.engine

import kotlin.math.abs

/**
 * Whether a line the scene draws is a falling drop of rain: it runs down the screen, and a quarter of its fall to the left,
 * as every falling drop [GroundedPrecipitation] draws does. The splashes' strokes run up the screen, and the rings'
 * sides never slant a quarter of their fall to the left.
 */
internal fun isRainDrop(startX: Float, startY: Float, stopX: Float, stopY: Float): Boolean {
    val fall = stopY - startY
    return fall > 0f && abs((stopX - startX) + 0.25f * fall) <= 0.01f
}
