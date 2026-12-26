package com.paperscrape.livewallpaper.weather

import com.paperscrape.livewallpaper.location.DeviceLocationKind
import com.paperscrape.livewallpaper.location.LocationSource
import com.paperscrape.livewallpaper.prefs.WallpaperSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When a change has to produce a request **now** rather than at the next hourly refresh, and what
 * the settings screen is told about the outcome.
 *
 * The guarantee: turning Live Weather on with a location already available must not wait for the
 * hourly refresh. What this pins is the rule that makes it so, [LiveWeatherInputs.changed]: every
 * setting that decides whether a request can be made and to which provider -- the switch, the provider and the selected
 * provider's key, for every provider and every key.
 */
class LiveWeatherRefreshTest {

    private val withLocation = WallpaperSettings(
        useCustomLocation = true,
        customLocationLatitude = 43.77925f,
        customLocationLongitude = 11.24626f,
    )

    // -- what forces an immediate fetch --------------------------------------------------------------

    @Test
    fun `switching Live Weather on forces a fetch`() {
        val off = withLocation.copy(liveWeatherEnabled = false)
        assertTrue(LiveWeatherInputs.changed(off, off.copy(liveWeatherEnabled = true)))
    }

    @Test
    fun `switching Live Weather off is also a change`() {
        val on = withLocation.copy(liveWeatherEnabled = true)
        assertTrue(LiveWeatherInputs.changed(on, on.copy(liveWeatherEnabled = false)))
    }

    /**
     * The selected provider's key counts: entering the WeatherAPI.com key with WeatherAPI.com selected is the one thing
     * that turns "no requests are being made" into "requests can be made". Another provider's key does not: no request
     * reads it, so typing it neither asks again nor drops the forecast on screen (decision 108).
     */
    @Test
    fun `only the selected provider's key forces a fetch`() {
        val keys = listOf<(WallpaperSettings, String) -> WallpaperSettings>(
            { s, k -> s.copy(liveWeatherApiKey = k) },
            { s, k -> s.copy(weatherApiComApiKey = k) },
            { s, k -> s.copy(openWeatherApiKey = k) },
        )
        val keyOf = mapOf(
            WeatherProviderId.OPEN_METEO to 0,
            WeatherProviderId.WEATHER_API_COM to 1,
            WeatherProviderId.OPEN_WEATHER to 2,
        )
        for (provider in WeatherProviderId.entries) {
            val on = withLocation.copy(liveWeatherEnabled = true, weatherProviderId = provider.storageId)
            keys.forEachIndexed { index, withKey ->
                val selected = keyOf.getValue(provider) == index
                // Entered, changed and cleared: each of the three is a change of that key.
                val entered = withKey(on, "test-key")
                val changed = withKey(entered, "test-key-2")
                for ((before, after) in listOf(on to entered, entered to changed, entered to on)) {
                    assertEquals(
                        "provider ${provider.storageId}, key $index",
                        selected,
                        LiveWeatherInputs.changed(before, after),
                    )
                }
            }
        }
    }

    /** A change of provider is a change whatever the keys hold: the conditions on screen came from the other service. */
    @Test
    fun `a change of provider forces a fetch with every key as it was`() {
        val keyed = withLocation.copy(
            liveWeatherEnabled = true,
            liveWeatherApiKey = "test-key",
            weatherApiComApiKey = "test-key",
            openWeatherApiKey = "test-key",
        )
        for (from in WeatherProviderId.entries) for (to in WeatherProviderId.entries) {
            if (from == to) continue
            for (base in listOf(withLocation.copy(liveWeatherEnabled = true), keyed)) {
                assertTrue(
                    "${from.storageId} -> ${to.storageId}",
                    LiveWeatherInputs.changed(base.copy(weatherProviderId = from.storageId), base.copy(weatherProviderId = to.storageId)),
                )
            }
        }
    }

    @Test
    fun `nothing else forces a fetch`() {
        val on = withLocation.copy(liveWeatherEnabled = true)
        assertFalse(LiveWeatherInputs.changed(on, on))
        assertFalse(LiveWeatherInputs.changed(on, on.copy(themeId = "beach")))
        assertFalse(LiveWeatherInputs.changed(on, on.copy(scrollSpeed = 0.5f)))
        // A moved location is handled by the loop's own comparison against the coordinates the
        // last fetch was made for, not here -- otherwise a fetch would be forced twice.
        assertFalse(LiveWeatherInputs.changed(on, on.copy(customLocationLatitude = 45.46f)))
        // Published by the service itself. Treating it as an input would make every status write
        // force another fetch, which would write another status.
        assertFalse(LiveWeatherInputs.changed(on, on.copy(liveWeatherStatus = LiveWeatherStatus.OK.storageId)))
    }

    // -- location source ----------------------------------------------------------------------------

    /**
     * Each choice is its own source, so a held fix is known to belong to one: without it, selecting
     * Phone after Custom keeps fetching the custom location's coordinates.
     */
    @Test
    fun `each location choice has its own source`() {
        assertEquals(LocationSource.NONE, LocationSource.of(WallpaperSettings()))
        assertEquals(
            "a stored device flag with no kind, as older installs saved it, means Network",
            LocationSource.NETWORK,
            LocationSource.of(WallpaperSettings(useLocationForSunTimes = true)),
        )
        assertEquals(
            LocationSource.GPS,
            LocationSource.of(
                WallpaperSettings(useLocationForSunTimes = true, deviceLocationKind = DeviceLocationKind.GPS),
            ),
        )
        assertEquals(
            LocationSource.CUSTOM,
            LocationSource.of(WallpaperSettings(useCustomLocation = true)),
        )
    }

    /**
     * GPS and Network are different sources, so switching between them has to invalidate the held
     * fix exactly as switching to or from Custom does -- otherwise picking Network after GPS would
     * keep serving the GNSS coordinates the user just opted out of.
     */
    @Test
    fun `switching between the two device systems is a change of source`() {
        val gps = LocationSource.of(
            WallpaperSettings(useLocationForSunTimes = true, deviceLocationKind = DeviceLocationKind.GPS),
        )
        val network = LocationSource.of(
            WallpaperSettings(useLocationForSunTimes = true, deviceLocationKind = DeviceLocationKind.NETWORK),
        )
        assertNotEquals(gps, network)
    }

    @Test
    fun `only the device sources reach a positioning system`() {
        assertEquals(DeviceLocationKind.GPS, LocationSource.GPS.deviceKind)
        assertEquals(DeviceLocationKind.NETWORK, LocationSource.NETWORK.deviceKind)
        assertEquals(null, LocationSource.CUSTOM.deviceKind)
        assertEquals(null, LocationSource.NONE.deviceKind)
    }

    /**
     * The whole point of the Network mode: a user who picks it has said no to the GNSS receiver,
     * and no code path may substitute it.
     */
    @Test
    fun `the network mode never names the GPS provider`() {
        assertEquals(android.location.LocationManager.NETWORK_PROVIDER, DeviceLocationKind.NETWORK.providerName)
        assertNotEquals(android.location.LocationManager.GPS_PROVIDER, DeviceLocationKind.NETWORK.providerName)
        assertEquals(
            "Network mode must ask for the coarse permission, never the precise one",
            android.Manifest.permission.ACCESS_COARSE_LOCATION,
            DeviceLocationKind.NETWORK.permission,
        )
    }

    @Test
    fun `a stored positioning kind round-trips, and anything else falls back to network`() {
        for (kind in DeviceLocationKind.entries) {
            assertEquals(kind, DeviceLocationKind.fromStorageId(kind.storageId))
        }
        assertEquals(DeviceLocationKind.NETWORK, DeviceLocationKind.fromStorageId(null))
        assertEquals(DeviceLocationKind.NETWORK, DeviceLocationKind.fromStorageId("something else"))
    }

    /** Both flags set is a state prefs prevents, but an old install's pair must not crash. */
    @Test
    fun `an impossible pair resolves to the explicit choice`() {
        assertEquals(
            LocationSource.CUSTOM,
            LocationSource.of(WallpaperSettings(useCustomLocation = true, useLocationForSunTimes = true)),
        )
    }

    // -- status --------------------------------------------------------------------------------------

    @Test
    fun `off is off whatever else is true`() {
        assertEquals(
            LiveWeatherStatus.OFF,
            LiveWeatherStatus.of(
                enabled = false,
                hasLocation = true,
                result = WeatherFetchResult.MissingApiKey,
                hasSnapshotInEffect = true,
                previous = LiveWeatherStatus.OK,
            ),
        )
    }

    @Test
    fun `on with nowhere to check says so`() {
        assertEquals(
            LiveWeatherStatus.NO_LOCATION,
            LiveWeatherStatus.of(true, hasLocation = false, result = null, hasSnapshotInEffect = false, previous = LiveWeatherStatus.OFF),
        )
    }

    @Test
    fun `a missing key is its own state and not a failure`() {
        val status = LiveWeatherStatus.of(
            enabled = true,
            hasLocation = true,
            result = WeatherFetchResult.MissingApiKey,
            hasSnapshotInEffect = false,
            previous = LiveWeatherStatus.OFF,
        )
        assertEquals(LiveWeatherStatus.MISSING_API_KEY, status)
        assertTrue(status.isRunningOnThemeWeather)
    }

    /**
     * The distinction that keeps a dropped request from flickering the scene back to the theme's
     * own weather: with a snapshot still in effect the state is stale, not failed.
     */
    @Test
    fun `a failure with data still showing is stale, without it is failed`() {
        val failure = WeatherFetchResult.Failed(WeatherFailure.NETWORK)
        assertEquals(
            LiveWeatherStatus.STALE,
            LiveWeatherStatus.of(true, true, failure, hasSnapshotInEffect = true, previous = LiveWeatherStatus.OK),
        )
        assertEquals(
            LiveWeatherStatus.FAILED,
            LiveWeatherStatus.of(true, true, failure, hasSnapshotInEffect = false, previous = LiveWeatherStatus.OK),
        )
        assertFalse(LiveWeatherStatus.STALE.isRunningOnThemeWeather)
        assertTrue(LiveWeatherStatus.FAILED.isRunningOnThemeWeather)
    }

    /**
     * **A rejected key is not an unreachable service.**
     *
     * The banner of [LiveWeatherStatus.FAILED] and [STALE] says the provider "could not be reached".
     * An HTTP 401 is a service that answered promptly and refused the credential -- OpenWeather
     * answers an invalid key with `401 {"cod":401, "message": "Invalid API key..."}` -- so folded into
     * those states it would blame the network for a wrong key.
     */
    @Test
    fun `a rejected key is its own state, not an unreachable provider`() {
        val rejected = WeatherFetchResult.Failed(WeatherFailure.UNAUTHORIZED)

        // Whether an earlier observation happens to still be on screen does not change what the
        // user has to do, so -- exactly like MISSING_API_KEY -- it does not change the state.
        assertEquals(
            LiveWeatherStatus.REJECTED_API_KEY,
            LiveWeatherStatus.of(true, true, rejected, hasSnapshotInEffect = false, previous = LiveWeatherStatus.OK),
        )
        assertEquals(
            LiveWeatherStatus.REJECTED_API_KEY,
            LiveWeatherStatus.of(true, true, rejected, hasSnapshotInEffect = true, previous = LiveWeatherStatus.OK),
        )
    }

    /**
     * 403 is the same fact as 401 -- the key will not work -- so it must reach the same state, and
     * it does because [WeatherHttp.statusToFailure] maps both to [WeatherFailure.UNAUTHORIZED].
     */
    @Test
    fun `both rejection statuses reach the rejected-key state`() {
        for (status in intArrayOf(401, 403)) {
            val result = WeatherFetchResult.Failed(WeatherHttp.statusToFailure(status))
            assertEquals(
                "HTTP $status",
                LiveWeatherStatus.REJECTED_API_KEY,
                LiveWeatherStatus.of(true, true, result, hasSnapshotInEffect = false, previous = LiveWeatherStatus.OK),
            )
        }
    }

    /**
     * The failures where "could not be reached" is true stay stale or failed. A rejected key, a
     * provider's limit and a refused request are the three where it is false: the provider answered
     * (`ProviderLimitMessageTest`, `RefusedRequestStatusTest`).
     */
    @Test
    fun `every other failure still reports as a failure`() {
        val untouched = listOf(
            WeatherFailure.NETWORK,
            WeatherFailure.HTTP_ERROR,
            WeatherFailure.MALFORMED_RESPONSE,
        )
        for (reason in untouched) {
            val result = WeatherFetchResult.Failed(reason)
            assertEquals(
                reason.name,
                LiveWeatherStatus.STALE,
                LiveWeatherStatus.of(true, true, result, hasSnapshotInEffect = true, previous = LiveWeatherStatus.OK),
            )
            assertEquals(
                reason.name,
                LiveWeatherStatus.FAILED,
                LiveWeatherStatus.of(true, true, result, hasSnapshotInEffect = false, previous = LiveWeatherStatus.OK),
            )
        }
    }

    /** The scene is not being driven by a provider that is refusing to answer. */
    @Test
    fun `a rejected key is not driving the scene`() {
        assertFalse(LiveWeatherStatus.REJECTED_API_KEY.isDrivingTheScene)
        assertTrue(LiveWeatherStatus.REJECTED_API_KEY.isRunningOnThemeWeather)
    }

    @Test
    fun `a success is ok`() {
        val success = WeatherFetchResult.Success(
            WeatherObservation(condition = WeatherCondition.CLEAR, observedAtMillis = 1L),
        )
        assertEquals(
            LiveWeatherStatus.OK,
            LiveWeatherStatus.of(true, true, success, hasSnapshotInEffect = true, previous = LiveWeatherStatus.FAILED),
        )
    }

    /**
     * A tick where no fetch was due knows nothing new, so it must not overwrite what the last one
     * found. Recomputing from the snapshot alone would turn a remembered failure into an OK.
     */
    @Test
    fun `a tick with no fetch keeps the previous state`() {
        assertEquals(
            LiveWeatherStatus.MISSING_API_KEY,
            LiveWeatherStatus.of(true, true, result = null, hasSnapshotInEffect = false, previous = LiveWeatherStatus.MISSING_API_KEY),
        )
        assertEquals(
            LiveWeatherStatus.STALE,
            LiveWeatherStatus.of(true, true, result = null, hasSnapshotInEffect = true, previous = LiveWeatherStatus.STALE),
        )
    }

    @Test
    fun `status ids round-trip and an unknown one reads as off`() {
        for (status in LiveWeatherStatus.entries) {
            assertEquals(status, LiveWeatherStatus.fromStorageId(status.storageId))
        }
        assertEquals(LiveWeatherStatus.OFF, LiveWeatherStatus.fromStorageId("something_else"))
        assertEquals(LiveWeatherStatus.OFF, LiveWeatherStatus.fromStorageId(null))
    }
}
