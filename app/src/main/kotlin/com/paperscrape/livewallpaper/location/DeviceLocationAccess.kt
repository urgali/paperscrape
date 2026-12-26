package com.paperscrape.livewallpaper.location

import android.Manifest

/**
 * What the phone lets PaperScrape do with its position, for one [DeviceLocationKind] -- read from the
 * phone, never from the preferences (decision 41).
 *
 * Read from the preferences alone, the GPS and Network choices would stay "GPS" chosen and working-looking
 * after a permission taken away in the phone's settings, the phone's location switched off, or an app backup
 * restored on a new phone, and the wallpaper would go on using the last position it had saved -- for the
 * sunrise, and for every weather request it sent -- for good. So the settings screen reads this every time
 * the Weather & time page comes to the front, and the wallpaper on every pass of its loop.
 *
 * Pure, so every combination is asserted on the JVM (`DeviceLocationAccessTest`): the project's phone is
 * Android 10, and taking a permission away from it is a change to the phone's settings that the tests
 * do not make.
 */
enum class DeviceLocationAccess {

    /** The permission the kind needs is held and the phone's location is on. */
    ALLOWED,

    /** Neither location permission is held: refused, taken away, or never asked on this phone. */
    NOT_ALLOWED,

    /**
     * GPS chosen, and only the approximate location allowed. From Android 12 the permission dialog
     * offers "Approximate" beside "Precise", and the phone's settings can take the precise one away;
     * the GPS receiver needs the precise one. (Network needs only the approximate one, so it is never
     * in this state.)
     */
    APPROXIMATE_ONLY,

    /** The permission is held, and the phone's own location switch is off. */
    LOCATION_OFF,
    ;

    /**
     * Whether the wallpaper may use a position from the phone at all -- a fresh one, or the last one it
     * saved.
     *
     * **Not while the permission is missing**: a user who took it away said no to PaperScrape knowing
     * where the phone is, and the last saved position must not go on being sent to the weather
     * service every hour. **Yes while the location switch is off**: that is the phone not giving
     * positions right now -- to any app, often to save battery -- the same as no signal, and the last
     * one it gave is still the town the phone is in. The settings screen says which
     * (`SettingsUiModel.deviceLocationRow`).
     */
    val mayUsePosition: Boolean
        get() = this == ALLOWED || this == LOCATION_OFF

    companion object {

        /**
         * What the phone allows for [kind]. [fineGranted] and [coarseGranted] are the two location
         * permissions as the phone holds them; [locationOn] is the phone's location switch
         * (`LocationManagerCompat.isLocationEnabled`). The permission is said first, because it is put
         * right on the settings screen itself (the dialog), and the location switch only in the phone's
         * settings.
         */
        fun of(
            kind: DeviceLocationKind,
            fineGranted: Boolean,
            coarseGranted: Boolean,
            locationOn: Boolean,
        ): DeviceLocationAccess {
            val permitted = when (kind) {
                DeviceLocationKind.GPS -> fineGranted
                DeviceLocationKind.NETWORK -> coarseGranted || fineGranted
            }
            return when {
                permitted -> if (locationOn) ALLOWED else LOCATION_OFF
                kind == DeviceLocationKind.GPS && coarseGranted -> APPROXIMATE_ONLY
                else -> NOT_ALLOWED
            }
        }

        /**
         * The permissions a choice of [kind] asks for, in one request.
         *
         * **GPS asks for the precise and the approximate location together.** From Android 12 an app
         * that targets 31 or later and asks for `ACCESS_FINE_LOCATION` alone has the request ignored --
         * the system logs that the precise location must be requested with the approximate one, and
         * grants neither. PaperScrape targets 37, so asking for the precise one alone
         * ([DeviceLocationKind.GPS]'s permission) would make choosing GPS fail on Android 12 and later.
         * Below Android 12 asking for both shows the same single dialog. Network asks for the
         * approximate one only.
         */
        fun permissionsToRequest(kind: DeviceLocationKind): List<String> = when (kind) {
            DeviceLocationKind.GPS ->
                listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            DeviceLocationKind.NETWORK -> listOf(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }
}
