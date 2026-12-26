package com.paperscrape.livewallpaper.engine

/**
 * The two clock times that bound today's light, and whether they came from a real position.
 *
 * ### Why these three values are one object
 *
 * The location path works them out on the main thread and [PaperWallpaperService]'s frame reads them on the **render**
 * thread. Three separate fields, `@Volatile` or not, are three separate publications: a reader landing between two
 * writes would take the new sunrise with the old sunset, a pair that belongs to no position. A fix moving from Florence
 * to Reykjavík would give the scene, for a frame, a day length neither city has, and `dayLengthHours` feeds the whole
 * day/night blend, the sun's arc and the terminator.
 *
 * So the three are one immutable object, published by the service in one `@Volatile` reference ([HeldSunTimes]) and
 * read by the frame in one read: it sees the whole previous day or the whole new one, never a mixture, and the volatile
 * reference gives the visibility edge as well.
 *
 * ### Why not `queueEvent`
 *
 * The renderer's own scene state goes through `GlRenderThread.queueEvent`. These three are not renderer state: they are
 * engine state that the frame callback consults on its way *into* the renderer, and the location path itself reads
 * [hasFix] on the main thread. Routing them through the render thread would mean the main thread could not ask "is there
 * a fix yet" without a round trip, for no gain -- an immutable snapshot is the cheapest safe way to share them.
 *
 * ### Cost
 *
 * A few small objects each time the times are worked out (the `SolarDay`, the [HeldSunTimes] that holds it) -- a fix
 * from the device, a settings change with a Custom position, a new day -- and one volatile read per frame. Nothing is
 * locked, and the draw path itself never sees any of it.
 */
internal class SolarDay private constructor(
    val sunriseHour: Float,
    val sunsetHour: Float,
    /** Whether [sunriseHour] and [sunsetHour] came from a position rather than from the defaults. */
    val hasFix: Boolean,
) {

    companion object {

        /**
         * No position known, and the day a fixed hour draws with ([SolarDaySchedule.sceneDay]): 6:00 and 20:00, carried
         * in the snapshot itself, so the reader makes one read and never chooses between a held hour and a literal.
         */
        val NONE = SolarDay(sunriseHour = 6f, sunsetHour = 20f, hasFix = false)

        /** Today's light at a known position. */
        fun located(sunriseHour: Float, sunsetHour: Float): SolarDay =
            SolarDay(sunriseHour, sunsetHour, hasFix = true)
    }
}
