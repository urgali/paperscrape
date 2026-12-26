package com.paperscrape.livewallpaper.location

/**
 * The user has just picked GPS or Network: the phone is asked at once, past the throttle's wait ([LocationRequestThrottle]),
 * until it has really been consulted for that choice ([DeviceFixAnswer.consulted]), so a choice made with location switched
 * off is answered when it comes on.
 *
 * **One for the process, like the throttle**: with two engines (home and lock screen apart) the choice is one, and the first
 * search that consults the phone answers it for both; an engine's own would have the second search again right after the
 * first. Set only by a change after an engine's first settings (`SolarDaySchedule.userChoseSource`), never by an engine
 * starting. Main thread, like the settings collectors that set it and the engines' search, which spends it.
 */
internal object DeviceSourceChoice {
    var pending = false
}
