package com.paperscrape.livewallpaper.engine

/**
 * Halloween's night sky by day (decision 82, on as the Halloween theme ships): the phase every layer of a frame is
 * drawn with while it is in force ([SceneCustomization.nightOverDayActive]) and the frame's own is not night -- full
 * night, the moon on the sun's path:
 *
 * - `dayBlend` 0 and no sun, so the sky, the landscape and the town take their night colours, the windows light, the
 *   stars come out and the night amounts of cars and people hold, as at midnight;
 * - the sun's place on its arc ([SunPositionCalculator.DayPhase.celestialX], `celestialY`) for the moon, which the
 *   renderer draws at night: full, as the carved moon always is;
 * - the frame's own hour ([SunPositionCalculator.DayPhase.hour24]) and day ([SunPositionCalculator.DayPhase.progress]),
 *   so the opening hours of the shops and the people at the windows keep the clock's, real or fixed.
 *
 * It darkens nothing that the night does not already darken: the fixed art and the people stay as drawn at every hour
 * (decision 36). Pure: the renderer keeps
 * one instance a phase it is given.
 */
internal object NightOverDay {

    /** [phase] made night, or [phase] itself where it is night already. */
    fun of(phase: SunPositionCalculator.DayPhase): SunPositionCalculator.DayPhase =
        if (phase.dayBlend <= 0f && !phase.isSunVisible) {
            phase
        } else {
            SunPositionCalculator.DayPhase(
                progress = phase.progress,
                dayBlend = 0f,
                celestialX = phase.celestialX,
                celestialY = phase.celestialY,
                isSunVisible = false,
                hour24 = phase.hour24,
                moonPhase = phase.moonPhase,
            )
        }
}
