package com.paperscrape.livewallpaper.prefs

import com.paperscrape.livewallpaper.engine.CUSTOM_THEME_SCHEMA_VERSION
import com.paperscrape.livewallpaper.engine.CustomThemeData
import com.paperscrape.livewallpaper.engine.CalendarSpan
import com.paperscrape.livewallpaper.engine.CalendarWindow
import com.paperscrape.livewallpaper.engine.EasterSpan
import com.paperscrape.livewallpaper.engine.SeasonalCalendar
import com.paperscrape.livewallpaper.engine.seasonalCalendarFromJsonString
import com.paperscrape.livewallpaper.engine.toJsonString
import com.paperscrape.livewallpaper.engine.CustomThemeEntry
import com.paperscrape.livewallpaper.engine.ObjectVariantConfig
import com.paperscrape.livewallpaper.engine.SceneCustomization
import com.paperscrape.livewallpaper.engine.SceneObjectCatalog
import com.paperscrape.livewallpaper.engine.SceneObjectLayout
import com.paperscrape.livewallpaper.engine.SceneObjectRenderer
import com.paperscrape.livewallpaper.engine.SceneObjectType
import com.paperscrape.livewallpaper.engine.SceneSpace
import com.paperscrape.livewallpaper.engine.StaticSceneObject
import com.paperscrape.livewallpaper.engine.asSaved
import com.paperscrape.livewallpaper.engine.customThemeDataFromJsonString
import com.paperscrape.livewallpaper.engine.staticSceneObjectFromJson
// aliased: this package has its own `toJsonString` for the two file formats.
import com.paperscrape.livewallpaper.engine.toJsonString as themeDataToJsonString
import com.paperscrape.livewallpaper.engine.ThemeCatalog
import com.paperscrape.livewallpaper.engine.defaultCustomizationFor
import com.paperscrape.livewallpaper.engine.withChristmasLights
import com.paperscrape.livewallpaper.location.DeviceLocationKind
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.paperscrape.livewallpaper.engine.keptCars
import com.paperscrape.livewallpaper.engine.legacyKeepCar

/**
 * The two file formats: a whole-app backup, and a single shareable theme.
 *
 * They are tested together because the most important thing about them is that they are **not the
 * same format** — separate `kind` markers, separate schema versions, and different contents, with
 * the theme file carrying nothing personal. Half the assertions below are about that boundary.
 *
 * **No test in this file prints an API key.** The key values used are obvious fakes, and where a
 * test needs to prove a key round-tripped it compares rather than logs.
 */
class BackupAndThemeShareTest {

    // ------------------------------------------------------------------ fixtures

    private val busySettings = WallpaperSettings(
        themeId = "beach",
        syncWithRealTime = false,
        // The Custom place, as its setter leaves the pair: the device's flag off (a pair with both on reads as the device's,
        // extends decision 162). The device's pair round trips in its own case below.
        useLocationForSunTimes = false,
        useCustomLocation = true,
        deviceLocationKind = DeviceLocationKind.GPS,
        customLocationLatitude = 41.9028f,
        customLocationLongitude = 12.4964f,
        customLocationLabel = "Rome",
        liveWeatherEnabled = true,
        liveWeatherApiKey = "fake-openmeteo-key",
        weatherProviderId = "weatherapi_com",
        weatherApiComApiKey = "fake-weatherapi-key",
        openWeatherApiKey = "fake-openweather-key",
        automaticUpdateCheckEnabled = true,
        fixedHour = 6f, // A whole hour, as the slider writes it (a fixed hour reads at the nearest whole hour).
        parallaxStrength = 1.7f,
        scrollBackground = true,
        swipeScroll = false,
        paperGrain = false, // not the default, so the round trip proves it is carried
        scrollSpeed = 0.42f,
        autoThemeByDate = true,
        seasonalCalendar = SeasonalCalendar.DEFAULT
            .withSpan(CalendarWindow.HALLOWEEN, CalendarSpan(10, 15, 11, 2))
            .withEaster(EasterSpan(daysBefore = 5, daysAfter = 3)),
        // Runtime state a backup must not carry, set to something distinctive.
        resolvedGpsLatitude = 12f,
        resolvedGpsLongitude = 34f,
        deviceFixTakenAtMillis = 998L,
        refreshAskedAtMillis = 997L,
        liveWeatherStatus = "ok",
        themeCustomizations = mapOf(
            // Opaque, as the colour picker writes every colour (a colour that is not is read opaque).
            "beach" to defaultCustomizationFor("beach").copy(
                houses = ObjectVariantConfig(true, 0.21f, 0xFF000001.toInt(), 0xFF000002.toInt(), 0xFF000003.toInt(), 0xFF000004.toInt()),
                hillsColorDay = 0xFF223344.toInt(),
            ),
            "winter" to defaultCustomizationFor("winter").copy(hillsColorNight = 0xFF667788.toInt()),
        ),
    )

    private fun entry(id: String, source: String, name: String) = CustomThemeEntry(
        id = id,
        name = name,
        theme = ThemeCatalog.byId(source).copy(id = id, displayName = name),
        // As a theme is saved: without the scarecrows, which the catalogue lays again at the load.
        layout = SceneObjectCatalog.layoutFor(source, ThemeCatalog.byId(source).accentColor).asSaved(),
        customization = defaultCustomizationFor(source).copy(hillsVariation = 0.33f),
    )

    private val savedThemes = CustomThemeData(
        overrides = mapOf("christmas" to entry("christmas", "christmas", "My Christmas")),
        customThemes = listOf(entry("custom:1", "beach", "Seaside"), entry("custom:2", "city", "Downtown")),
    )

    private fun backup() = AppBackup.from(busySettings, savedThemes, "4.3", 1_700_000_000_000L)

    // -------------------------------------------------------------------------- embedded schema

    /**
     * A backup records which theme schema its entries are in, and honours it on the way back.
     *
     * The embedded entries are `CustomThemeEntry.toJson` documents -- the theme store's own shape --
     * so the import runs the store's migrations on them. Parsed directly, they would be silently wrong:
     * a version 2 payload would be read as the current version, every step after 2 skipped.
     */
    @Test
    fun `a backup records the theme schema its entries are written in`() {
        val json = JSONObject(backup().toJsonString())
        assertEquals(
            CUSTOM_THEME_SCHEMA_VERSION,
            json.optInt("customThemeSchemaVersion", -1),
        )
    }

    /**
     * **The dangerous half is the default, and this is the test that pins it.**
     *
     * The `1 -> 2` migration divides every static object's `scale` by its category base scale, and
     * it is not idempotent. Defaulting an unversioned backup to the legacy version would run that
     * division a second time on every backup users have, shrinking every object in every saved
     * theme. Absent therefore never means the legacy version: it means schema 3 (the test below).
     */
    @Test
    fun `a backup written before the field existed is not migrated from legacy`() {
        val json = JSONObject(backup().toJsonString())
        json.remove("customThemeSchemaVersion")
        val parsed = parseAppBackup(json.toString())
        assertTrue("an unversioned backup must still parse", parsed is BackupParseResult.Ok)
        val restored = (parsed as BackupParseResult.Ok).backup.customThemeData
        for ((id, original) in savedThemes.overrides) {
            val back = restored.overrides.getValue(id)
            for ((i, obj) in original.layout.staticObjects.withIndex()) {
                assertEquals(
                    "override $id object $i must not be migrated a second time",
                    obj.scale,
                    back.layout.staticObjects[i].scale,
                    1e-5f,
                )
            }
        }
    }

    /**
     * **And it is not read as current either**: absent means schema 3, the schema of every backup
     * written without the field, so the 3 -> 4 repair and the 4 -> 5 school run. Read
     * as current, a street saved without its school would come back without it, where the same
     * street kept in the store is given one.
     */
    @Test
    fun `a backup written before the field existed gets the steps after schema 3`() {
        val json = JSONObject(backup().toJsonString())
        json.remove("customThemeSchemaVersion")
        val objects = json.getJSONObject("overrides").getJSONObject("christmas")
            .getJSONObject("layout").getJSONArray("staticObjects")
        // Take the school out: the shape of a street stored at a schema below 5, which has none.
        var removed = 0
        for (i in objects.length() - 1 downTo 0) {
            val o = staticSceneObjectFromJson(objects.getJSONObject(i))
            if (isSchool(o)) { objects.remove(i); removed++ }
        }
        assertEquals("the fixture must have had exactly one school to take out", 1, removed)
        val parsed = parseAppBackup(json.toString())
        assertTrue(parsed is BackupParseResult.Ok)
        val back = (parsed as BackupParseResult.Ok).backup.customThemeData.overrides.getValue("christmas")
        assertEquals(
            "an unversioned backup's street must be given the school the store would give it",
            1, back.layout.staticObjects.count { isSchool(it) },
        )
    }

    private fun isSchool(o: StaticSceneObject) =
        o.type == SceneObjectType.SKYSCRAPER && SceneObjectRenderer.variantFor(o) == SceneSpace.SceneVariant.SCHOOL

    @Test
    fun `a backup that declares an older theme schema is migrated on the way in`() {
        // The case the field exists for. Version 1 asks for the scale migration, so the restored
        // objects must come back *divided* by their base scale -- proof the step actually ran.
        val json = JSONObject(backup().toJsonString())
        json.put("customThemeSchemaVersion", 1)
        val parsed = parseAppBackup(json.toString())
        assertTrue(parsed is BackupParseResult.Ok)
        val restored = (parsed as BackupParseResult.Ok).backup.customThemeData
        val original = savedThemes.overrides.getValue("christmas").layout.staticObjects
        val back = restored.overrides.getValue("christmas").layout.staticObjects
        val changed = original.indices.any { kotlin.math.abs(original[it].scale - back[it].scale) > 1e-4f }
        assertTrue("declaring version 1 must actually run the scale migration", changed)
    }

    // ------------------------------------------------------------------ backup round trip

    @Test
    fun `a backup round trips every setting it carries`() {
        val parsed = parseAppBackup(backup().toJsonString())
        assertTrue(parsed is BackupParseResult.Ok)
        assertEquals(backup().settings, (parsed as BackupParseResult.Ok).backup.settings)
        // The device's pair, the other one the setters write.
        val onTheDevice = AppBackup.from(
            busySettings.copy(useLocationForSunTimes = true, useCustomLocation = false), savedThemes, "4.3", 1_700_000_000_000L,
        )
        val device = parseAppBackup(onTheDevice.toJsonString())
        assertTrue(device is BackupParseResult.Ok)
        assertEquals(onTheDevice.settings, (device as BackupParseResult.Ok).backup.settings)
        assertTrue(device.backup.settings.useLocationForSunTimes)
    }

    @Test
    fun `a backup carries the holiday calendar, and an untouched one as nothing`() {
        // Without this the feature would look complete and lose every date edit on a phone swap,
        // which is the failure mode a backup exists to prevent.
        val parsed = (parseAppBackup(backup().toJsonString()) as BackupParseResult.Ok).backup
        assertEquals(
            seasonalCalendarFromJsonString(busySettings.seasonalCalendar.toJsonString()),
            seasonalCalendarFromJsonString(parsed.settings.seasonalCalendarJson),
        )
        // An untouched calendar travels as the empty string, not as a document that agrees with
        // today's defaults -- restoring it must leave the install free to follow a future default.
        val plain = AppBackup.from(WallpaperSettings(), CustomThemeData.EMPTY, "5.1", 0L)
        assertEquals("", plain.settings.seasonalCalendarJson)
    }

    @Test
    fun `a backup taken before the calendar existed restores as the factory calendar`() {
        val document = JSONObject(backup().toJsonString())
        document.getJSONObject("settings").remove("seasonalCalendar")
        val parsed = parseAppBackup(document.toString())
        assertTrue(parsed is BackupParseResult.Ok)
        assertEquals("", (parsed as BackupParseResult.Ok).backup.settings.seasonalCalendarJson)
    }

    @Test
    fun `a backup round trips every theme customization`() {
        val parsed = (parseAppBackup(backup().toJsonString()) as BackupParseResult.Ok).backup
        assertEquals(busySettings.themeCustomizations.keys, parsed.themeCustomizations.keys)
        for ((id, expected) in busySettings.themeCustomizations) {
            assertEquals("customization for $id", expected, parsed.themeCustomizations[id])
        }
    }

    @Test
    fun `a backup round trips overrides and standalone themes`() {
        val parsed = (parseAppBackup(backup().toJsonString()) as BackupParseResult.Ok).backup
        assertEquals(setOf("christmas"), parsed.customThemeData.overrides.keys)
        assertEquals(
            listOf("custom:1", "custom:2"),
            parsed.customThemeData.customThemes.map { it.id }.sorted(),
        )
        assertEquals(
            savedThemes.customThemes.first { it.id == "custom:1" }.customization,
            parsed.customThemeData.customThemes.first { it.id == "custom:1" }.customization,
        )
    }

    @Test
    fun `default settings round trip as faithfully as customised ones`() {
        val plain = AppBackup.from(WallpaperSettings(), CustomThemeData.EMPTY, "4.3", 0L)
        val parsed = (parseAppBackup(plain.toJsonString()) as BackupParseResult.Ok).backup
        assertEquals(plain.settings, parsed.settings)
        assertTrue(parsed.themeCustomizations.isEmpty())
        assertTrue(parsed.customThemeData.customThemes.isEmpty())
    }

    /** Keys are user settings and must survive; the assertion compares, it does not print. */
    @Test
    fun `weather api keys survive a backup round trip`() {
        val parsed = (parseAppBackup(backup().toJsonString()) as BackupParseResult.Ok).backup
        assertEquals(busySettings.liveWeatherApiKey, parsed.settings.liveWeatherApiKey)
        assertEquals(busySettings.weatherApiComApiKey, parsed.settings.weatherApiComApiKey)
        assertEquals(busySettings.openWeatherApiKey, parsed.settings.openWeatherApiKey)
        assertTrue("a backup with keys must declare itself sensitive", parsed.hasSecrets())
        assertFalse(
            "a backup without keys must not",
            AppBackup.from(WallpaperSettings(), CustomThemeData.EMPTY, "4.3", 0L).hasSecrets(),
        )
    }

    @Test
    fun `a custom location survives a backup round trip`() {
        val parsed = (parseAppBackup(backup().toJsonString()) as BackupParseResult.Ok).backup
        assertEquals(41.9028f, parsed.settings.customLocationLatitude, 0.0001f)
        assertEquals(12.4964f, parsed.settings.customLocationLongitude, 0.0001f)
        assertEquals("Rome", parsed.settings.customLocationLabel)
        assertEquals(DeviceLocationKind.GPS, DeviceLocationKind.fromStorageId(parsed.settings.deviceLocationKind))
    }

    /** Runtime state is not a setting, and a backup restored onto another phone must not carry it. */
    @Test
    fun `a backup carries no runtime state`() {
        val json = backup().toJsonString()
        for (forbidden in listOf(
            "resolvedGps", "deviceFixTimestamp", "device_fix_at", "deviceFixTakenAt", "device_fix_taken_at", "refreshAskedAt", "refresh_asked_at",
            "liveWeatherStatus",
            "pendingCustomization", "updatePrefs", "pendingInstall",
        )) {
            assertFalse("a backup must not carry $forbidden", json.contains(forbidden))
        }
    }

    // ------------------------------------------------------------------ backup import safety

    @Test
    fun `corrupt json is refused without a partial read`() {
        assertEquals(
            BackupImportError.NotJson,
            (parseAppBackup("{ not json at all") as BackupParseResult.Failed).error,
        )
        assertEquals(
            BackupImportError.NotJson,
            (parseAppBackup("") as BackupParseResult.Failed).error,
        )
        assertEquals(
            BackupImportError.NotJson,
            (parseAppBackup(null) as BackupParseResult.Failed).error,
        )
    }

    @Test
    fun `a shared theme file is refused as a backup, by name`() {
        val theme = ThemeShare.of("beach", "Seaside", defaultCustomizationFor("beach"), "4.3", 0L)
        val error = (parseAppBackup(theme.toJsonString()) as BackupParseResult.Failed).error
        assertEquals(BackupImportError.WrongKind(ThemeShare.DOCUMENT_KIND), error)
    }

    @Test
    fun `a backup from a newer schema is refused rather than half-read`() {
        val newer = JSONObject(backup().toJsonString())
            .put("schemaVersion", AppBackup.SCHEMA_VERSION + 1).toString()
        val error = (parseAppBackup(newer) as BackupParseResult.Failed).error
        assertEquals(BackupImportError.TooNew(AppBackup.SCHEMA_VERSION + 1, AppBackup.SCHEMA_VERSION), error)
    }

    @Test
    fun `a backup missing its settings block is refused`() {
        val broken = JSONObject(backup().toJsonString()).apply { remove("settings") }.toString()
        assertEquals(
            BackupImportError.Malformed("settings"),
            (parseAppBackup(broken) as BackupParseResult.Failed).error,
        )
    }

    /** Forward compatibility: a field this build has never heard of must not break the import. */
    @Test
    fun `unknown fields from a future build are ignored, not rejected`() {
        val withExtras = JSONObject(backup().toJsonString()).apply {
            put("somethingFromTheFuture", "hello")
            getJSONObject("settings").put("aSettingThatDoesNotExistYet", 42)
        }.toString()
        val parsed = parseAppBackup(withExtras)
        assertTrue("a future field made the import fail", parsed is BackupParseResult.Ok)
        assertEquals(backup().settings, (parsed as BackupParseResult.Ok).backup.settings)
    }

    /** A field the file omits falls back to the running default rather than to zero. */
    @Test
    fun `an incomplete settings block falls back to defaults, field by field`() {
        val stripped = JSONObject(backup().toJsonString()).apply {
            getJSONObject("settings").remove("scrollSpeed")
            getJSONObject("settings").remove("swipeScroll")
            // a backup written without *Paper grain* comes back with it on, the setting's default
            getJSONObject("settings").remove("paperGrain")
        }.toString()
        val parsed = (parseAppBackup(stripped) as BackupParseResult.Ok).backup
        assertEquals(WallpaperSettings().scrollSpeed, parsed.settings.scrollSpeed, 0.0001f)
        // the fixture's speed is not the default, so the fallback is seen
        assertEquals(0.42f, backup().settings.scrollSpeed, 0.0001f)
        assertEquals(WallpaperSettings().swipeScroll, parsed.settings.swipeScroll)
        assertTrue(WallpaperSettings().paperGrain)
        assertEquals(true, parsed.settings.paperGrain)
        // and everything present is still exactly what the file said
        assertEquals("Rome", parsed.settings.customLocationLabel)
    }

    // ------------------------------------------------------------------ theme share

    @Test
    fun `three different built-in themes round trip whole`() {
        for (id in listOf("beach", "winter", "halloween")) {
            val custom = defaultCustomizationFor(id).copy(
                hillsColorDay = 0xFF0B0C0D.toInt(),
                cars = ObjectVariantConfig(true, 0.5f, 0xFF000009.toInt(), 0xFF000008.toInt(), 0xFF000007.toInt(), 0xFF000006.toInt()),
                santaEnabled = true,
            )
            val share = ThemeShare.of(id, "Shared $id", custom, "4.3", 7L)
            val parsed = parseThemeShare(share.toJsonString())
            assertTrue("$id did not parse", parsed is ThemeParseResult.Ok)
            val back = (parsed as ThemeParseResult.Ok).share
            assertEquals("$id name", "Shared $id", back.name)
            assertEquals("$id source", id, back.sourceThemeId)
            assertEquals("$id customization", custom, back.customization)
            assertEquals("$id sky", share.theme.skyDay.toList(), back.theme.skyDay.toList())
            assertEquals("$id static objects", share.layout.staticObjects.size, back.layout.staticObjects.size)
            assertEquals("$id cars", share.layout.cars.size, back.layout.cars.size)
        }
    }

    @Test
    fun `a standalone custom theme round trips whole`() {
        val source = entry("custom:1", "beach", "Seaside")
        val share = ThemeShare(
            schemaVersion = ThemeShare.SCHEMA_VERSION,
            appVersionName = "4.3",
            exportedAtMillis = 1L,
            sourceThemeId = source.id,
            name = source.name,
            theme = source.theme,
            layout = source.layout,
            customization = source.customization,
        )
        val back = (parseThemeShare(share.toJsonString()) as ThemeParseResult.Ok).share
        assertEquals(source.customization, back.customization)
        assertEquals(source.layout.staticObjects.size, back.layout.staticObjects.size)
        assertEquals(source.theme.accentColor, back.theme.accentColor)
    }

    /**
     * Every field of a customization, not a sample of them.
     *
     * The reader rebuilds a missing field from the defaults, so a field left at its default would
     * pass even if the writer dropped it. [movedEverywhere] moves every leaf of the whole tree off
     * its default, by reflection over the data classes, so a field added later is moved too without
     * anybody remembering to list it; and the test first checks that no leaf is left where it
     * started.
     */
    @Test
    fun `every scene customization property survives a theme round trip`() {
        val start = defaultCustomizationFor("beach")
        val everything = movedHours(movedEverywhere(start), start)
        val unmoved = leavesEqual(start, everything, "customization")
        assertTrue("these fields were not moved, so the round trip cannot see them go: $unmoved", unmoved.isEmpty())
        val share = ThemeShare.of("beach", "Everything", everything, "4.3", 0L)
        val back = (parseThemeShare(share.toJsonString()) as ThemeParseResult.Ok).share
        // Every boolean moved puts the Halloween and the Christmas decorations on together, and the houses and the buildings
        // off: with no house or shop to hang on, the Halloween decorations hold nothing (decisions 77 and 83), so the
        // reader keeps them as written. It puts *Blood rain* and *Turn rain to snow* on together too, which no reader keeps
        // (decision 140): Beach ships neither, so Turn rain to snow stays and Blood rain comes back off. And *Fall Colors*
        // with *Winter Colors*, which every reader keeps as Winter (extends decision 162): Fall Colors comes back off.
        val expectedBack = everything.copy(bloodRainEnabled = false, fallColorsEnabled = false)
        assertEquals("fields that did not survive: ${leavesDiffering(expectedBack, back.customization, "customization")}", expectedBack, back.customization)
        // And Blood rain's own field survives where Turn rain to snow is off.
        val bloodSide = everything.copy(rainToSnowEnabled = false)
        val backBlood = (parseThemeShare(ThemeShare.of("beach", "Everything", bloodSide, "4.3", 0L).toJsonString()) as ThemeParseResult.Ok).share
        val expectedBlood = bloodSide.copy(fallColorsEnabled = false)
        assertEquals("fields that did not survive: ${leavesDiffering(expectedBlood, backBlood.customization, "customization")}", expectedBlood, backBlood.customization)
        // And Fall Colors' own field survives where Winter Colors is off.
        val autumnSide = everything.copy(winterColorsEnabled = false, bloodRainEnabled = false)
        val backAutumn = (parseThemeShare(ThemeShare.of("beach", "Everything", autumnSide, "4.3", 0L).toJsonString()) as ThemeParseResult.Ok).share
        assertEquals("fields that did not survive: ${leavesDiffering(autumnSide, backAutumn.customization, "customization")}", autumnSide, backAutumn.customization)
        // With the houses back, both hang, and no reader keeps the two on together (decision 77): Beach ships neither, so the
        // Christmas ones stay and the Halloween ones come back off.
        val withHouses = everything.copy(houses = everything.houses.copy(visible = true))
        val backWithHouses = (parseThemeShare(ThemeShare.of("beach", "Everything", withHouses, "4.3", 0L).toJsonString()) as ThemeParseResult.Ok).share
        val expected = withHouses.copy(halloweenDecorationsEnabled = false, bloodRainEnabled = false, fallColorsEnabled = false)
        assertEquals("fields that did not survive: ${leavesDiffering(expected, backWithHouses.customization, "customization")}", expected, backWithHouses.customization)
        // And the Halloween decorations' own field survives where the Christmas ones are off.
        val halloweenSide = everything.withChristmasLights(false).copy(bloodRainEnabled = false, fallColorsEnabled = false)
        val backHalloween = (parseThemeShare(ThemeShare.of("beach", "Everything", halloweenSide, "4.3", 0L).toJsonString()) as ThemeParseResult.Ok).share
        assertEquals("fields that did not survive: ${leavesDiffering(halloweenSide, backHalloween.customization, "customization")}", halloweenSide, backHalloween.customization)
    }

    /**
     * [moved] with the six opening hours moved a quarter hour from [start]'s instead: the sliders store an hour at the
     * quarter, and a reader keeps one that is not at the nearest quarter (extends decision 162).
     */
    private fun movedHours(moved: SceneCustomization, start: SceneCustomization): SceneCustomization {
        fun quarterOff(hour: Float) = if (hour < 12f) hour + 0.25f else hour - 0.25f
        return moved.copy(
            shopOpenHour = quarterOff(start.shopOpenHour), shopCloseHour = quarterOff(start.shopCloseHour),
            towerOpenHour = quarterOff(start.towerOpenHour), towerCloseHour = quarterOff(start.towerCloseHour),
            publicOpenHour = quarterOff(start.publicOpenHour), publicCloseHour = quarterOff(start.publicCloseHour),
        )
    }

    /** A copy of [value] with every leaf moved to a different valid value, recursively. */
    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> movedEverywhere(value: T): T = when (value) {
        is Boolean -> (!value) as T
        // Within [0, 1] either way, and never onto a value a reader would clamp: 0.05 of a density or a colour weight is
        // inside every range the settings use. The opening hours, which a reader keeps at the quarter hour, are moved by
        // [movedHours].
        is Float -> (if (value < 0.5f) value + 0.05f else value - 0.05f) as T
        is Int -> (value xor 0x00030507) as T
        is Enum<*> -> value.javaClass.enumConstants!!.let { it[(value.ordinal + 1) % it.size] } as T
        is List<*> -> value.map { movedEverywhere(it!!) } as T
        else -> {
            val type = value.javaClass
            val fields = type.declaredFields.filter { !java.lang.reflect.Modifier.isStatic(it.modifiers) && !it.isSynthetic }
            val constructor = type.declaredConstructors.first { c ->
                c.parameterCount == fields.size && c.parameterTypes.toList() == fields.map { it.type }
            }
            fields.forEach { it.isAccessible = true }
            constructor.isAccessible = true
            constructor.newInstance(*fields.map { movedEverywhere(it.get(value)) }.toTypedArray()) as T
        }
    }

    /** The leaves where [a] and [b] are equal (for the "every field moved" check). */
    private fun leavesEqual(a: Any, b: Any, path: String): List<String> = leaves(a, b, path, equal = true)

    /** The leaves where [a] and [b] differ (for the failure message). */
    private fun leavesDiffering(a: Any, b: Any, path: String): List<String> = leaves(a, b, path, equal = false)

    private fun leaves(a: Any, b: Any, path: String, equal: Boolean): List<String> = when {
        a is Boolean || a is Float || a is Int || a is Enum<*> -> if ((a == b) == equal) listOf(path) else emptyList()
        a is List<*> && b is List<*> ->
            if (a.size != b.size) (if (equal) emptyList() else listOf("$path.size"))
            else a.indices.flatMap { leaves(a[it]!!, b[it]!!, "$path[$it]", equal) }
        else -> a.javaClass.declaredFields
            .filter { !java.lang.reflect.Modifier.isStatic(it.modifiers) && !it.isSynthetic }
            .flatMap { f -> f.isAccessible = true; leaves(f.get(a)!!, f.get(b)!!, "$path.${f.name}", equal) }
    }

    /** The file must be shareable without sharing anything about its author. */
    @Test
    fun `a shared theme carries nothing personal`() {
        val json = ThemeShare.of("beach", "Seaside", defaultCustomizationFor("beach"), "4.3", 0L).toJsonString()
        for (forbidden in listOf(
            "ApiKey", "apiKey", "customLocation", "Latitude", "Longitude",
            "scrollSpeed", "swipeScroll", "paperGrain", "parallax", "autoThemeByDate",
            "automaticUpdateCheck", "liveWeather", "syncWithRealTime",
        )) {
            assertFalse("a shared theme must not carry $forbidden", json.contains(forbidden))
        }
    }

    @Test
    fun `a backup file is refused as a theme, by name`() {
        val error = (parseThemeShare(backup().toJsonString()) as ThemeParseResult.Failed).error
        assertEquals(ThemeImportError.WrongKind(AppBackup.DOCUMENT_KIND), error)
    }

    @Test
    fun `a theme from a newer schema is refused`() {
        val newer = JSONObject(
            ThemeShare.of("beach", "S", defaultCustomizationFor("beach"), "4.3", 0L).toJsonString(),
        ).put("schemaVersion", ThemeShare.SCHEMA_VERSION + 1).toString()
        assertEquals(
            ThemeImportError.TooNew(ThemeShare.SCHEMA_VERSION + 1, ThemeShare.SCHEMA_VERSION),
            (parseThemeShare(newer) as ThemeParseResult.Failed).error,
        )
    }

    @Test
    fun `a theme missing its scene is refused`() {
        val base = ThemeShare.of("beach", "S", defaultCustomizationFor("beach"), "4.3", 0L).toJsonString()
        assertEquals(
            ThemeImportError.Malformed("theme"),
            (parseThemeShare(JSONObject(base).apply { remove("theme") }.toString()) as ThemeParseResult.Failed).error,
        )
        assertEquals(
            ThemeImportError.Malformed("layout"),
            (parseThemeShare(JSONObject(base).apply { remove("layout") }.toString()) as ThemeParseResult.Failed).error,
        )
    }

    @Test
    fun `unknown fields in a theme file are ignored`() {
        val share = ThemeShare.of("beach", "Seaside", defaultCustomizationFor("beach"), "4.3", 0L)
        val withExtras = JSONObject(share.toJsonString()).put("futureField", listOf(1, 2, 3).toString()).toString()
        val parsed = parseThemeShare(withExtras)
        assertTrue(parsed is ThemeParseResult.Ok)
        assertEquals(share.customization, (parsed as ThemeParseResult.Ok).share.customization)
    }

    // ------------------------------------------------------------------ importing a theme

    /**
     * An imported theme is a new theme, and it stays working when the built-in it came from moves.
     *
     * The second half is the point of shipping the resolved scene rather than a reference: the
     * entry's own theme and layout are compared with the *packaged* ones, not looked up again.
     */
    @Test
    fun `an imported theme is new, independent and never an overwrite`() {
        val share = ThemeShare.of("beach", "Seaside", defaultCustomizationFor("beach").copy(hillsColorDay = 7), "4.3", 0L)
        val imported = share.asNewCustomTheme("custom:99")

        assertEquals("custom:99", imported.id)
        assertNotEquals("an import must not reuse the source id", share.sourceThemeId, imported.id)
        assertEquals("custom:99", imported.theme.id)
        assertEquals(share.customization, imported.customization)
        assertEquals(share.layout.staticObjects.size, imported.layout.staticObjects.size)
        assertEquals(share.theme.skyNight.toList(), imported.theme.skyNight.toList())
    }

    @Test
    fun `a duplicate name is disambiguated rather than refused`() {
        assertEquals("Seaside", uniqueThemeName("Seaside", emptyList()))
        assertEquals("Seaside (2)", uniqueThemeName("Seaside", listOf("Seaside")))
        assertEquals("Seaside (3)", uniqueThemeName("Seaside", listOf("Seaside", "Seaside (2)")))
        assertEquals("Other", uniqueThemeName("Other", listOf("Seaside", "Seaside (2)")))
    }

    // ------------------------------------------------------ the car inventory travels whole

    /**
     * A theme saved at a low car density must not arrive somewhere else with an empty road.
     *
     * A thinned car list is a stored override's damage (`repairBuiltInOverrides`), not either file format's — but both formats
     * carry a `SceneObjectLayout`, so both are places a thinned car list could be laundered into
     * looking canonical. The assertion is the same on each side: the inventory is whole, the
     * customization still says 10%, and `hasRoad` is true.
     */
    @Test
    fun `a theme saved at a low car density keeps its whole car inventory through a share round trip`() {
        val thinned = defaultCustomizationFor("beach").let { it.copy(cars = it.cars.copy(density = 0.1f)) }
        val raw = SceneObjectCatalog.layoutFor("beach", ThemeCatalog.byId("beach").accentColor)
        val share = ThemeShare.of("beach", "Thinned beach", thinned, "4.3", 0L)

        val back = (parseThemeShare(share.toJsonString()) as ThemeParseResult.Ok).share
        assertEquals("the shared car inventory was thinned", raw.cars.size, back.layout.cars.size)
        assertEquals("the shared density was not preserved", 0.1f, back.customization.cars.density, 0.0001f)
        assertTrue("a shared theme arrived without a road", back.layout.cars.isNotEmpty())

        val imported = back.asNewCustomTheme("custom:imported")
        assertEquals("the imported theme lost its car inventory", raw.cars.size, imported.layout.cars.size)
        assertEquals("the imported theme lost the density", 0.1f, imported.customization.cars.density, 0.0001f)
        assertTrue("the imported theme has no road", imported.layout.cars.isNotEmpty())
        // and it still shows only the 10% of traffic the author had on screen
        assertTrue(
            "the import put all the traffic back",
            imported.customization.keptCars(imported.layout.cars, imported.theme.id.hashCode()).size < raw.cars.size,
        )
    }

    /** The same, through a whole-app backup, which carries overrides and standalone themes. */
    @Test
    fun `a backup preserves a saved theme's whole car inventory`() {
        val thinned = defaultCustomizationFor("beach").let { it.copy(cars = it.cars.copy(density = 0.1f)) }
        val raw = SceneObjectCatalog.layoutFor("beach", ThemeCatalog.byId("beach").accentColor)
        val entry = CustomThemeEntry(
            id = "beach",
            name = "Beach",
            theme = ThemeCatalog.byId("beach"),
            layout = raw,
            customization = thinned,
        )
        val withTheme = AppBackup.from(
            WallpaperSettings(),
            CustomThemeData(overrides = mapOf("beach" to entry), customThemes = listOf(entry.copy(id = "custom:1"))),
            "4.3",
            0L,
        )
        val parsed = (parseAppBackup(withTheme.toJsonString()) as BackupParseResult.Ok).backup
        assertEquals(raw.cars.size, parsed.customThemeData.overrides.getValue("beach").layout.cars.size)
        assertEquals(raw.cars.size, parsed.customThemeData.customThemes.single().layout.cars.size)
        assertEquals(
            0.1f,
            parsed.customThemeData.overrides.getValue("beach").customization.cars.density,
            0.0001f,
        )
    }

    /**
     * A backup carrying a *thinned* override is repaired on load too.
     *
     * An override's car list can be stored thinned (`repairBuiltInOverrides` says how), and a backup taken from such an install is how
     * one arrives on an install that never had the damage itself. The repair runs where every reader goes through,
     * so restoring is enough — nothing in `BackupRepository` needs to know about it.
     */
    @Test
    fun `a thinned override restored from a backup is repaired on load`() {
        val raw = SceneObjectCatalog.layoutFor("beach", ThemeCatalog.byId("beach").accentColor)
        // Half the cars left, and none: at 0 % the filtered list is empty.
        for (density in listOf(0.5f, 0f)) {
            val thinned = defaultCustomizationFor("beach").let { it.copy(cars = it.cars.copy(density = density)) }
            // Exactly the thinned list the repair recognises: the filtered list and the density it filtered with.
            val damaged = CustomThemeEntry(
                id = "beach",
                name = "Beach",
                theme = ThemeCatalog.byId("beach"),
                layout = SceneObjectLayout(
                    staticObjects = raw.staticObjects,
                    // legacyKeepCar: the threshold selection a thinned list was filtered with, the one the
                    // repair re-derives to recognise it; rendering selects cars by count.
                    cars = raw.cars.filter { thinned.legacyKeepCar(it) },
                ),
                customization = thinned,
            )
            assertTrue("the fixture is not thinned", damaged.layout.cars.size < raw.cars.size && damaged.layout.cars.isEmpty() == (density == 0f))

            val backup = AppBackup.from(
                WallpaperSettings(),
                CustomThemeData(overrides = mapOf("beach" to damaged)),
                "4.4",
                0L,
            )
            val parsed = (parseAppBackup(backup.toJsonString()) as BackupParseResult.Ok).backup
            // What the next read of the store produces, which is where the repair lives.
            val reloaded = customThemeDataFromJsonString(parsed.customThemeData.themeDataToJsonString())
            val restored = reloaded.overrides.getValue("beach")
            assertEquals("the inventory thinned at $density was not restored", raw.cars.size, restored.layout.cars.size)
            assertEquals("the restore rewrote the density", density, restored.customization.cars.density, 0.0001f)
            assertEquals("the restore rewrote the customization", thinned, restored.customization)
        }
    }

    /**
     * **A backup never prints the user's keys.** A generated `toString` of the data classes would
     * print all three, and a log line or an assertion message that interpolated a backup, its
     * settings or an `ImportResult.Applied` would show them.
     */
    @Test
    fun `a backup and everything holding one print the keys only as their length`() {
        val secrets = listOf("SECRETOMKEY1234", "SECRETWAKEY5678", "SECRETOWKEY9012")
        val backup = AppBackup.from(
            WallpaperSettings(
                themeId = "beach",
                liveWeatherApiKey = secrets[0],
                weatherApiComApiKey = secrets[1],
                openWeatherApiKey = secrets[2],
            ),
            CustomThemeData(),
            "5.8",
            0L,
        )
        for (printed in listOf(
            backup.toString(),
            backup.settings.toString(),
            BackupRepository.ImportResult.Applied(backup).toString(),
        )) {
            for (secret in secrets) {
                assertFalse("a key was printed: $secret", printed.contains(secret))
            }
            assertTrue("the rest must still be printed: $printed", printed.contains("themeId=beach"))
        }
    }
}
