package com.paperscrape.livewallpaper.location

/**
 * When the wallpaper may make a real request for the phone's position -- the radio, up to
 * [DeviceLocationProvider.REQUEST_TIMEOUT_MS] of search (a minute for *Update location now*) -- whoever asks.
 *
 * **One an hour while the phone answers**, as the lines under GPS and Network say ("once an
 * hour"). Without this, the weather loop would ask the phone on every weather attempt -- every 2, 4, 8
 * minutes during a weather outage, and **every two minutes, with up to 20 s of search each time, while no
 * position has ever arrived** -- because a request follows whenever the system's cached position is older
 * than fifteen minutes.
 *
 * **And after a search that finds nothing, again after 5, 15 and 30 minutes** (decision 41), even
 * with a position already held: neither a request every 20 seconds nor a whole hour without one. So a real request that
 * ends **without a position** -- the 20 s search run out, the provider answering nothing -- is tried again 5 minutes
 * after it was made; if that one finds nothing too, 15 minutes after it; then 30; then the hour
 * ([RETRY_LADDER_MILLIS]). The hour's request failing is a new failure, and starts the 5, 15, 30 again: with a GPS that
 * never answers, the requests go out at 0, 5, 20, 50, 110, 115, 130, 160 ... minutes (`LocationRetryLadderTest` counts
 * them on a clock it moves). A request that brings a position, or a fresh position the system already has
 * ([positionArrived]), puts it back on the hour at once.
 *
 * **Whether a position is held does not matter**: the last one, or the saved one, stands in while the
 * retries go on, and the wallpaper's loop asks for a retry that is due whatever else it holds
 * (`SolarDaySchedule.onTick`, [retryDue]). **Nor is anything here a failure that is not a request**:
 * without the permission, or with the phone's location off, the phone is not asked at all
 * ([DeviceLocationProvider.currentFix] stops before this), the settings screen says what to do, and
 * no try is counted.
 *
 * One for the whole process ([shared]), because the two engines a wallpaper process can run -- the home
 * screen's and the picker's preview -- and a wallpaper service recreated by a rebind share one radio.
 * A new process (a phone restart, an app update) may ask at once: a wallpaper that has just started
 * needs a position, and the times are counted on [now], the monotonic clock, from then.
 *
 * [tryAcquire]'s `force` is a choice the user has just made -- GPS or Network picked on the settings
 * screen, or *Update location now* tapped there ([DeviceLocationProvider.positionNow]) -- which is
 * answered at once, whatever the wait says, and starts the tries afresh.
 */
class LocationRequestThrottle(private val now: () -> Long) {
    private var lastRequestAt = Long.MIN_VALUE / 4

    /** Real requests in a row that ended without a position, since the last one that brought one. */
    private var failures = 0

    /** How long after [lastRequestAt] the next real request may be made. */
    private fun waitAfterLast(): Long =
        if (failures == 0) MIN_INTERVAL_MILLIS else RETRY_LADDER_MILLIS[(failures - 1) % RETRY_LADDER_MILLIS.size]

    /** Whether a real request may be made now; if so, it is counted from now. */
    @Synchronized
    fun tryAcquire(force: Boolean = false): Boolean {
        val t = now()
        val elapsed = t - lastRequestAt
        if (!force && elapsed in 0 until waitAfterLast()) return false
        // A choice the user has just made is a new start: if it finds nothing, the next try is the
        // first of the ladder, not whichever rung the old source had reached.
        if (force) failures = 0
        lastRequestAt = t
        return true
    }

    /** The real request [tryAcquire] let through has ended, with a position or without one. */
    @Synchronized
    fun requestEnded(gotPosition: Boolean) {
        failures = if (gotPosition) 0 else failures + 1
    }

    /**
     * Makes the real request [tryAcquire] let through and tells this throttle how it ended ([requestEnded])
     * -- **also when it is cancelled part-way**, an engine destroyed during the 20 s search: that is a
     * request made that brought no position, a failure, so the next try is 5 minutes away and not an
     * hour.
     */
    suspend fun <T : Any> counted(request: suspend () -> T?): T? {
        var got: T? = null
        try {
            got = request()
            return got
        } finally {
            requestEnded(gotPosition = got != null)
        }
    }

    /**
     * A position fresh enough to stand for a request arrived without one -- the system's own, which
     * another app or an earlier request left younger than [DeviceLocationProvider.FRESH_ENOUGH_MS].
     * That is what the tries were for, so they stop; the hour still counts from the last real request.
     */
    @Synchronized
    fun positionArrived() {
        failures = 0
    }

    /** Whether the last real request found nothing and the time for trying again has come. */
    @Synchronized
    fun retryDue(): Boolean {
        if (failures == 0) return false
        val elapsed = now() - lastRequestAt
        return elapsed < 0 || elapsed >= waitAfterLast()
    }

    /**
     * How long the wallpaper's loop may wait before its next pass, given its usual [checkIntervalMillis]:
     * shorter only when a try falls due before then, so it is made on time -- 5 minutes after, not at
     * the next two-minute pass after that. Never zero: a try that is due and not taken (the location
     * switched off, a fixed hour) leaves the loop on its usual interval, not spinning.
     */
    @Synchronized
    fun passDelay(checkIntervalMillis: Long): Long {
        if (failures == 0) return checkIntervalMillis
        val untilRetry = waitAfterLast() - (now() - lastRequestAt)
        return if (untilRetry in 1 until checkIntervalMillis) untilRetry else checkIntervalMillis
    }

    companion object {
        /** One hour: the weather's own refresh, and the wait after a request that brought a position. */
        const val MIN_INTERVAL_MILLIS = 60 * 60 * 1000L

        /**
         * The waits after the first, second, third and fourth failed request in a row: 5, 15 and 30
         * minutes, then the hour (decision 41). A fifth failure is the hour's
         * try failing, and waits 5 minutes again: the ladder goes round.
         */
        val RETRY_LADDER_MILLIS = longArrayOf(5 * 60 * 1000L, 15 * 60 * 1000L, 30 * 60 * 1000L, MIN_INTERVAL_MILLIS)

        /** The process's one throttle, on `SystemClock.elapsedRealtime`. */
        val shared = LocationRequestThrottle({ android.os.SystemClock.elapsedRealtime() })
    }
}
