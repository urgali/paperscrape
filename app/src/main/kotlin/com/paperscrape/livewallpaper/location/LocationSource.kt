package com.paperscrape.livewallpaper.location

import com.paperscrape.livewallpaper.prefs.WallpaperSettings

/**
 * Where the coordinates currently in use came from.
 *
 * The sources are mutually exclusive by preference, and at runtime this says *which* one a held
 * fix belongs to, not only that one is held. Knowing only that, a custom location would survive a
 * switch to device location: the device path would see "a fix already exists", never start the
 * provider, and keep fetching the other place's weather. A fix is only valid for the source
 * that produced it, and this is what says so.
 *
 * [GPS] and [NETWORK] are two values, and not for cosmetic reasons: they cost
 * different amounts of battery, need different permissions, and a fix from one is not
 * interchangeable with a fix from the other for the purposes of "has the source changed, and must
 * everything held be thrown away".
 */
enum class LocationSource {

    /** No source is on. Sunrise/sunset fall back to their fixed defaults. */
    NONE,

    /** A coarse fix from cell towers and Wi-Fi. The GNSS receiver is never used. */
    NETWORK,

    /** A precise fix from the GNSS receiver. */
    GPS,

    /** Coordinates the user entered or picked, straight out of the settings. */
    CUSTOM,
    ;

    /** The device positioning kind this source needs, or `null` if it needs none. */
    val deviceKind: DeviceLocationKind?
        get() = when (this) {
            NETWORK -> DeviceLocationKind.NETWORK
            GPS -> DeviceLocationKind.GPS
            NONE, CUSTOM -> null
        }

    companion object {

        /**
         * Pure, so the exclusivity rule is pinned by a test rather than by reading the collector.
         *
         * No read gives both flags set: the setters write one at a time, and the store and a backup
         * are read with the device's winning a stored pair ([WallpaperSettings.keptCustomLocation],
         * extends decision 162). Settings built in code with both on are not worth crashing over:
         * Custom wins, the explicit choice over the inferred one.
         */
        fun of(settings: WallpaperSettings): LocationSource = when {
            settings.useCustomLocation -> CUSTOM
            settings.useLocationForSunTimes -> when (settings.deviceLocationKind) {
                DeviceLocationKind.GPS -> GPS
                DeviceLocationKind.NETWORK -> NETWORK
            }
            else -> NONE
        }
    }
}
