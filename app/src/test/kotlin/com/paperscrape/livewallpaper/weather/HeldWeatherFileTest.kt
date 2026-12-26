package com.paperscrape.livewallpaper.weather

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * **The held answer's file ([HeldWeatherStore], `weather_held`) holds exactly the entries spelt out here, and a file of
 * those entries reads back as the answer kept.** Android writes a SharedPreferences file from its entries, each with its
 * name, type and value, so the same entries are the same file: [entries] is the file one answer of WeatherAPI.com makes,
 * written by [HeldWeatherStore.keep] and read by [HeldWeatherStore.read]. A file of another schema, or without a provider
 * this build knows, a key mark or a place, is not read.
 *
 * The store is given a context whose preferences are a map in memory ([MapPreferences]), each entry kept with the type it
 * was put with and read back only with that type, as Android's are; the store's own context is put back after each test.
 */
class HeldWeatherFileTest {

    /** SharedPreferences over a map: an entry read with another type than it was put with throws, as on the phone. */
    private class MapPreferences(initial: Map<String, Any?> = emptyMap()) : SharedPreferences {
        val stored: MutableMap<String, Any?> = LinkedHashMap(initial)

        override fun getAll(): MutableMap<String, *> = LinkedHashMap(stored)
        override fun getString(key: String, defValue: String?): String? = if (key in stored) stored[key] as String? else defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            if (key in stored) stored[key] as MutableSet<String>? else defValues
        override fun getInt(key: String, defValue: Int): Int = if (key in stored) stored[key] as Int else defValue
        override fun getLong(key: String, defValue: Long): Long = if (key in stored) stored[key] as Long else defValue
        override fun getFloat(key: String, defValue: Float): Float = if (key in stored) stored[key] as Float else defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = if (key in stored) stored[key] as Boolean else defValue
        override fun contains(key: String): Boolean = key in stored
        override fun edit(): SharedPreferences.Editor = MapEditor()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        /** Its changes land together when applied, a clear first, as an Android editor's do. */
        private inner class MapEditor : SharedPreferences.Editor {
            private val changes = LinkedHashMap<String, Any?>()
            private var clearing = false

            private fun put(key: String, value: Any?): SharedPreferences.Editor {
                changes[key] = value
                return this
            }

            override fun putString(key: String, value: String?) = put(key, value)
            override fun putStringSet(key: String, values: MutableSet<String>?) = put(key, values)
            override fun putInt(key: String, value: Int) = put(key, value)
            override fun putLong(key: String, value: Long) = put(key, value)
            override fun putFloat(key: String, value: Float) = put(key, value)
            override fun putBoolean(key: String, value: Boolean) = put(key, value)
            override fun remove(key: String) = put(key, null)
            override fun clear(): SharedPreferences.Editor {
                clearing = true
                return this
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearing) stored.clear()
                for ((key, value) in changes) {
                    if (value == null) stored -= key else stored[key] = value
                }
            }
        }
    }

    /** The application's context as the store sees it: [preferences] for any file, each file asked for noted in [opened]. */
    private class PreferencesContext(private val preferences: SharedPreferences) : ContextWrapper(null) {
        val opened = mutableListOf<Pair<String, Int>>()

        override fun getApplicationContext(): Context = this

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            opened += name to mode
            return preferences
        }
    }

    private val storeContext = HeldWeatherStore::class.java.getDeclaredField("appContext").apply { isAccessible = true }
    private var contextBefore: Any? = null

    @Before
    fun rememberTheStoreContext() {
        contextBefore = storeContext.get(null)
    }

    @After
    fun putTheStoreContextBack() {
        storeContext.set(null, contextBefore)
    }

    private fun bits(value: Double): Long = java.lang.Double.doubleToRawLongBits(value)

    /** The answer kept: rain from WeatherAPI.com, which reports no showers and no snow. */
    private val observation = WeatherObservation(
        temperatureCelsius = 21.5,
        cloudCoverPercent = 75,
        precipitationMm = 1.4,
        rainMm = 1.4,
        condition = WeatherCondition.RAIN,
        observedAtMillis = 1_800_000_000_000L,
    )

    /**
     * The file [observation] makes, asked of WeatherAPI.com with the key "abc" at 43.7712, 11.2549: the place at two
     * decimals, the doubles as their raw bits in longs, an amount not reported left out.
     */
    private val entries: Map<String, Any> = mapOf(
        "schema" to 2,
        "provider" to "WEATHER_API_COM",
        "key" to 96_354, // "abc".hashCode()
        "lat" to bits(43.77),
        "lon" to bits(11.25),
        "temp" to bits(21.5),
        "cloud" to 75,
        "precip" to bits(1.4),
        "rain" to bits(1.4),
        "condition" to "RAIN",
        "at" to 1_800_000_000_000L,
    )

    @Test
    fun `an answer kept is written as these entries and nothing else, and a failure writes nothing`() {
        val preferences = MapPreferences(mapOf("showers" to bits(9.0), "stale" to "an earlier file's entry"))
        val context = PreferencesContext(preferences)
        HeldWeatherStore.attach(context)

        HeldWeatherStore.keep(WeatherProviderId.WEATHER_API_COM, "abc", 43.7712, 11.2549, WeatherFetchResult.Success(observation))
        assertEquals(listOf("weather_held" to Context.MODE_PRIVATE), context.opened)
        assertEquals(entries, preferences.stored)

        HeldWeatherStore.keep(WeatherProviderId.OPEN_METEO, "", 1.0, 2.0, WeatherFetchResult.Failed(WeatherFailure.NETWORK))
        assertEquals("a failure keeps the answer held", entries, preferences.stored)
    }

    /**
     * **A key rejected is noted beside the answer kept before it**, counted on while the key and the provider are the same, and
     * gone at the next answer; any other failure notes nothing.
     */
    @Test
    fun `the rejections of a key are counted beside the answer kept and go with the next answer`() {
        val preferences = MapPreferences(entries)
        HeldWeatherStore.attach(PreferencesContext(preferences))
        assertNull(HeldWeatherStore.readRejection())
        val rejected = WeatherFetchResult.Failed(WeatherFailure.UNAUTHORIZED)
        fun keep(key: String, result: WeatherFetchResult) = HeldWeatherStore.keep(WeatherProviderId.WEATHER_API_COM, key, 43.7712, 11.2549, result)
        for (failure in WeatherFailure.entries - WeatherFailure.UNAUTHORIZED) keep("abc", WeatherFetchResult.Failed(failure))
        assertEquals(entries, preferences.stored)
        val before = System.currentTimeMillis()
        for (times in 1..3) {
            keep("abc", rejected)
            val noted = HeldWeatherStore.readRejection()!!
            assertEquals(times, noted.inARow)
            assertTrue(noted.isOf(WeatherProviderId.WEATHER_API_COM, "abc") && !noted.isOf(WeatherProviderId.OPEN_WEATHER, "abc"))
            assertTrue(noted.atMillis in before..System.currentTimeMillis())
        }
        assertEquals("the answer kept stays", observation, HeldWeatherStore.read()!!.observation)
        keep("abd", rejected)
        assertEquals("another key starts its own count", 1, HeldWeatherStore.readRejection()!!.inARow)
        keep("abc", WeatherFetchResult.Success(observation))
        assertEquals("an answer clears it", entries, preferences.stored)
    }

    /**
     * **The answer kept is handed back only from the moment given on** ([WeatherRepository.kept]): what the user asked for is not
     * answered by one that came before; with its age.
     */
    @Test
    fun `an answer kept before the moment asked is not handed back`() {
        HeldWeatherStore.attach(PreferencesContext(MapPreferences()))
        val at = System.currentTimeMillis() - 10 * 60_000L
        HeldWeatherStore.keep(WeatherProviderId.WEATHER_API_COM, "abc", 43.77, 11.25, WeatherFetchResult.Success(observation.copy(observedAtMillis = at)))
        fun kept(since: Long) = WeatherRepository.kept(WeatherProviderId.WEATHER_API_COM, 43.77, 11.25, "abc", since)
        assertNull(kept(at + 1))
        assertTrue("a moment still to come is a clock put back", kept(System.currentTimeMillis() + 3_600_000L) != null)
        val taken = kept(at)!!
        assertTrue("${taken.heldAgeMillis}", taken.heldAgeMillis in 10 * 60_000L..11 * 60_000L)
        assertEquals(at, (taken.result as WeatherFetchResult.Success).observation.observedAtMillis)
    }

    /**
     * **Two requests that would leave together are one**: the hidden hour's job, waiting while a request is under way, decides
     * once its answer is kept, and asks nothing.
     */
    @Test
    fun `the job decides once the request under way has been answered`() = runBlocking {
        HeldWeatherStore.attach(PreferencesContext(MapPreferences()))
        val order = mutableListOf<String>()
        val underWay = CompletableDeferred<Unit>()
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            val lock = WeatherRepository::class.java.getDeclaredField("oneAtATime").apply { isAccessible = true }.get(WeatherRepository) as Mutex
            lock.withLock {
                underWay.await()
                order += "answered"
            }
        }
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            assertNull(WeatherRepository.fetchHidden(WeatherProviderId.OPEN_METEO, "") { order += "decides"; null })
        }
        yield()
        assertEquals(emptyList<String>(), order)
        underWay.complete(Unit)
        first.join()
        job.join()
        assertEquals(listOf("answered", "decides"), order)
    }

    @Test
    fun `a file of these entries is read as the answer kept`() {
        HeldWeatherStore.attach(PreferencesContext(MapPreferences(entries)))
        val held = HeldWeatherStore.read()!!
        assertEquals(WeatherProviderId.WEATHER_API_COM, held.provider)
        assertEquals(96_354, held.keyMark)
        assertEquals(43.77, held.latitude, 0.0)
        assertEquals(11.25, held.longitude, 0.0)
        assertEquals(observation, held.observation)
        assertTrue(held.isFor(WeatherProviderId.WEATHER_API_COM, "abc", 43.7712, 11.2549))
    }

    /** An answer of Open-Meteo, which reports showers and snow beside the rain, each a different amount. */
    private val showersAndSnow = WeatherObservation(
        temperatureCelsius = -1.5,
        cloudCoverPercent = 100,
        precipitationMm = 3.1,
        rainMm = 0.4,
        showersMm = 0.6,
        snowfallCm = 2.1,
        condition = WeatherCondition.SNOW,
        observedAtMillis = 1_800_000_360_000L,
    )

    /** The file [showersAndSnow] makes, asked of Open-Meteo with no key at 45.4642, 9.19: the showers and the snow each in its own entry. */
    private val showersAndSnowEntries: Map<String, Any> = mapOf(
        "schema" to 2,
        "provider" to "OPEN_METEO",
        "key" to 0, // "".hashCode()
        "lat" to bits(45.46),
        "lon" to bits(9.19),
        "temp" to bits(-1.5),
        "cloud" to 100,
        "precip" to bits(3.1),
        "rain" to bits(0.4),
        "showers" to bits(0.6),
        "snow" to bits(2.1),
        "condition" to "SNOW",
        "at" to 1_800_000_360_000L,
    )

    @Test
    fun `an answer with showers and snow keeps each in its own entry and reads each back from it`() {
        val preferences = MapPreferences()
        HeldWeatherStore.attach(PreferencesContext(preferences))
        HeldWeatherStore.keep(WeatherProviderId.OPEN_METEO, "", 45.4642, 9.19, WeatherFetchResult.Success(showersAndSnow))
        assertEquals(showersAndSnowEntries, preferences.stored)

        HeldWeatherStore.attach(PreferencesContext(MapPreferences(showersAndSnowEntries)))
        val held = HeldWeatherStore.read()!!
        assertEquals(WeatherProviderId.OPEN_METEO, held.provider)
        assertEquals(0.6, held.observation.showersMm!!, 0.0)
        assertEquals(2.1, held.observation.snowfallCm!!, 0.0)
        assertEquals(showersAndSnow, held.observation)
    }

    @Test
    fun `a file of another schema, or without a provider this build knows, a key mark or a place, is not read`() {
        val unread = listOf(
            entries + ("schema" to 1),
            entries + ("provider" to "A_PROVIDER_NOT_IN_THIS_BUILD"),
            entries - "provider",
            entries - "key",
            entries - "lat",
            entries - "lon",
        )
        for (file in unread) {
            HeldWeatherStore.attach(PreferencesContext(MapPreferences(file)))
            assertNull("$file", HeldWeatherStore.read())
        }
    }
}
