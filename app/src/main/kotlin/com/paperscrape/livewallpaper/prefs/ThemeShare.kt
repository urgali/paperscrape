package com.paperscrape.livewallpaper.prefs

import com.paperscrape.livewallpaper.engine.CustomThemeEntry
import com.paperscrape.livewallpaper.engine.CustomThemeRegistry
import com.paperscrape.livewallpaper.engine.addMissingSchool
import com.paperscrape.livewallpaper.engine.asSaved
import com.paperscrape.livewallpaper.engine.BuildingColourDice
import com.paperscrape.livewallpaper.engine.ObjectVariantConfig
import com.paperscrape.livewallpaper.engine.SceneCustomization
import com.paperscrape.livewallpaper.engine.SceneObjectCatalog
import com.paperscrape.livewallpaper.engine.SceneObjectLayout
import com.paperscrape.livewallpaper.engine.SceneTheme
import com.paperscrape.livewallpaper.engine.ThemeCatalog
import com.paperscrape.livewallpaper.engine.sceneCustomizationFromJson
import com.paperscrape.livewallpaper.engine.randomSourceIdFromJson
import com.paperscrape.livewallpaper.engine.sceneObjectLayoutFromJson
import com.paperscrape.livewallpaper.engine.sceneThemeFromJson
import com.paperscrape.livewallpaper.engine.toJson
import com.paperscrape.livewallpaper.engine.withStartingBuildingColours
import org.json.JSONObject

/**
 * One theme, packaged so somebody else can use it.
 *
 * ### Separate from the backup, on purpose
 *
 * A backup is *this user's whole app*; a shared theme is *one look*, meant to be posted in a
 * forum and opened by a stranger. They have different contents, different audiences and different
 * lifetimes, so they have **different schema versions** ([SCHEMA_VERSION] here,
 * [AppBackup.SCHEMA_VERSION] there) and different `kind` markers. Importing one where the other is
 * expected is refused by name rather than by a parse failure, so the app can say which file the
 * user picked.
 *
 * ### What it carries, and what it must not
 *
 * Everything needed to *draw* the theme and nothing about the person who made it: the scene's
 * colours ([SceneTheme]), what stands in it ([SceneObjectLayout]), and how it is customised
 * ([SceneCustomization]). **No global settings, no location, no weather API keys, no personal
 * preference of any kind** — `BackupAndThemeShareTest` (`a shared theme carries nothing
 * personal`) serialises a packaged theme and fails if any of those words appear in it.
 *
 * ### Why an exported theme is self-contained
 *
 * A theme exported today has to keep working when the built-in it came from is redrawn. So the
 * package carries the **resolved** theme and layout — the actual objects and colours at export
 * time — rather than a reference to a built-in id that a future release may define differently.
 * [sourceThemeId] is recorded for provenance only: it is displayed, never resolved against. That
 * is the difference between "a copy of Beach as it looked when I shared it" and "whatever Beach
 * happens to be on your phone", and only the first is shareable.
 *
 * **One id is used**: [randomSourceId], the random theme the look's street follows the month of, which the imported
 * theme follows too (decision 139). A random theme's street is made from its id
 * alone, so it is the same on every phone.
 *
 * ### A file without the buildings' colours
 *
 * A file keeps the colours it carries for the towers, the shops and the public buildings; a group the file gives no colours
 * to -- [colourlessGroups] -- starts, once imported, from the colours a theme that is not built in starts from: the die,
 * or a built-in's own where the file's sky and hills are that built-in's (`DESIGN_NOTES.md` §12, decision
 * 53).
 */
data class ThemeShare(
    val schemaVersion: Int,
    val appVersionName: String,
    val exportedAtMillis: Long,
    /** Where this look came from, for display. Never used to resolve anything. */
    val sourceThemeId: String,
    /** The name the author gave it. The importer may change it. */
    val name: String,
    val theme: SceneTheme,
    val layout: SceneObjectLayout,
    val customization: SceneCustomization,
    /** The random theme whose month the street follows ([CustomThemeEntry.randomSourceId]), or null. */
    val randomSourceId: String? = null,
    /**
     * The groups the file gives no colours to, a bit each ([BuildingColourDice.TOWERS], [BuildingColourDice.SHOPS],
     * [BuildingColourDice.PUBLICS]; [colourlessGroupsOf]): 0 for every file the app writes. Not written into a file.
     */
    val colourlessGroups: Int = 0,
) {
    companion object {
        /** This format's own version, unrelated to the backup's and to the store's. */
        const val SCHEMA_VERSION = 1

        /** What an export writes and an import demands. */
        const val DOCUMENT_KIND = "paperscrape-theme"

        /**
         * The longest theme name, typed in the app or read from a theme file: a longer one is cut to it ([cutToName]).
         * Far above a name a card can show, and it keeps a file padded to megabytes out of the saved themes, which the
         * app reads again at every change of one.
         */
        const val MAX_NAME_CHARS = 100

        /**
         * Packages the theme [sourceThemeId] currently resolves to, whatever kind it is.
         *
         * Works for a built-in, a built-in the user has overridden, and a standalone saved theme
         * alike, because all three resolve through the same catalogue and the same customization
         * lookup. [customization] is passed in rather than looked up so the caller can package
         * exactly what is on screen.
         */
        fun of(
            sourceThemeId: String,
            name: String,
            customization: SceneCustomization,
            appVersionName: String,
            nowMillis: Long,
        ): ThemeShare {
            val theme = ThemeCatalog.byId(sourceThemeId)
            return ThemeShare(
                schemaVersion = SCHEMA_VERSION,
                appVersionName = appVersionName,
                exportedAtMillis = nowMillis,
                sourceThemeId = sourceThemeId,
                name = name,
                theme = theme,
                // Without the scarecrows, which the importer's catalogue lays again on the snowmen the file carries ([asSaved]).
                layout = SceneObjectCatalog.layoutFor(sourceThemeId, theme.accentColor).asSaved(),
                customization = customization,
                randomSourceId = CustomThemeRegistry.randomSourceFor(sourceThemeId),
            )
        }
    }

    /**
     * Turns this package into a saved theme of the importer's own.
     *
     * **Always a new, independent theme; never an overwrite.** The id is freshly minted, so
     * importing the same file twice gives two themes rather than silently replacing one, and the
     * entry carries the packaged theme and layout rather than a pointer to a built-in. The format
     * records [sourceThemeId] as where the theme came from, and an import never uses it to replace
     * that theme: a replacement would have to be a thing the user asks for. [randomSourceId] goes with
     * it, so the new theme's street follows that random theme's month.
     */
    fun asNewCustomTheme(id: String, displayName: String = name): CustomThemeEntry {
        val newTheme = theme.copy(id = id, displayName = displayName)
        return CustomThemeEntry(
            id = id,
            name = displayName,
            theme = newTheme,
            layout = layout,
            customization = withStartingColoursWhereNone(customization, newTheme, colourlessGroups),
            randomSourceId = randomSourceId,
        )
    }

    /** A short line for the import confirmation: what this file is, without touching the app. */
    fun summary(): String =
        "\"$name\" — ${layout.staticObjects.size} objects, ${layout.cars.size} vehicles" +
            if (sourceThemeId.isNotBlank()) " (from $sourceThemeId)" else ""
}

/**
 * The groups of [customization] -- a theme file's `customization` block -- that the file gives no colours to: a group's own
 * block missing and every block it is read from missing too, as [sceneCustomizationFromJson] reads them (the shops from the
 * towers', the public buildings from the shops'). A file of a release before the shops' or the public buildings' block
 * drew them in the colours it carries, and keeps them.
 */
internal fun colourlessGroupsOf(customization: JSONObject?): Int {
    val towers = customization?.has("buildings") != true
    val shops = towers && customization?.has("shops") != true
    val publics = shops && customization?.has("publics") != true
    return (if (towers) 1 shl BuildingColourDice.TOWERS else 0) or
        (if (shops) 1 shl BuildingColourDice.SHOPS else 0) or
        (if (publics) 1 shl BuildingColourDice.PUBLICS else 0)
}

/**
 * [customization] with each group of [groups] ([colourlessGroupsOf]) in the colours [theme] starts from
 * ([withStartingBuildingColours]); its switch and amount, and every other group, as they are.
 */
internal fun withStartingColoursWhereNone(customization: SceneCustomization, theme: SceneTheme, groups: Int): SceneCustomization {
    if (groups == 0) return customization
    val start = customization.withStartingBuildingColours(theme)
    fun ObjectVariantConfig.coloursOf(from: ObjectVariantConfig) =
        copy(colorDay1 = from.colorDay1, colorNight1 = from.colorNight1, colorDay2 = from.colorDay2, colorNight2 = from.colorNight2)
    fun wants(group: Int) = groups and (1 shl group) != 0
    return customization.copy(
        buildings = if (wants(BuildingColourDice.TOWERS)) customization.buildings.coloursOf(start.buildings) else customization.buildings,
        shops = if (wants(BuildingColourDice.SHOPS)) customization.shops.coloursOf(start.shops) else customization.shops,
        publics = if (wants(BuildingColourDice.PUBLICS)) customization.publics.coloursOf(start.publics) else customization.publics,
    )
}

/** Why a theme file was refused. */
sealed interface ThemeImportError {
    data object NotJson : ThemeImportError

    /** Valid JSON but not a theme — most likely a whole-app backup. */
    data class WrongKind(val found: String?) : ThemeImportError
    data class TooNew(val fileVersion: Int, val supported: Int) : ThemeImportError
    data class Malformed(val what: String) : ThemeImportError
}

sealed interface ThemeParseResult {
    data class Ok(val share: ThemeShare) : ThemeParseResult
    data class Failed(val error: ThemeImportError) : ThemeParseResult
}

fun ThemeShare.toJsonString(): String = JSONObject().apply {
    put("kind", ThemeShare.DOCUMENT_KIND)
    put("schemaVersion", schemaVersion)
    put("appVersionName", appVersionName)
    put("exportedAtMillis", exportedAtMillis)
    put("sourceThemeId", sourceThemeId)
    put("name", name)
    put("theme", theme.toJson())
    put("layout", layout.toJson())
    put("customization", customization.toJson())
    randomSourceId?.let { put("randomSourceId", it) }
}.toString(2)

/**
 * Reads a shared theme, or says why it will not.
 *
 * Unknown keys are ignored, so a file from a later build still imports what this one understands.
 * A newer *schema version* is refused: ignoring unknown fields is only safe while the known ones
 * still mean what they meant.
 */
fun parseThemeShare(raw: String?): ThemeParseResult {
    if (raw.isNullOrBlank()) return ThemeParseResult.Failed(ThemeImportError.NotJson)
    val root = runCatching { JSONObject(raw) }.getOrNull()
        ?: return ThemeParseResult.Failed(ThemeImportError.NotJson)

    val kind = root.optString("kind").takeIf { it.isNotBlank() }
    if (kind != ThemeShare.DOCUMENT_KIND) {
        return ThemeParseResult.Failed(ThemeImportError.WrongKind(kind))
    }
    val version = root.optInt("schemaVersion", -1)
    if (version <= 0) return ThemeParseResult.Failed(ThemeImportError.Malformed("schemaVersion"))
    if (version > ThemeShare.SCHEMA_VERSION) {
        return ThemeParseResult.Failed(ThemeImportError.TooNew(version, ThemeShare.SCHEMA_VERSION))
    }

    val themeJson = root.optJSONObject("theme")
        ?: return ThemeParseResult.Failed(ThemeImportError.Malformed("theme"))
    val theme = runCatching { sceneThemeFromJson(themeJson) }.getOrNull()
        ?: return ThemeParseResult.Failed(ThemeImportError.Malformed("theme"))
    val layoutJson = root.optJSONObject("layout")
        ?: return ThemeParseResult.Failed(ThemeImportError.Malformed("layout"))
    // A street exported with no school gets the one the store gives a theme saved without it
    // (`addMissingSchool`). Guarded like the store's step: a street that cannot
    // be read whole is left as it came, and the line below decides whether it imports.
    val _ = runCatching { addMissingSchool(layoutJson.optJSONArray("staticObjects")) }
    val layout = runCatching { sceneObjectLayoutFromJson(layoutJson) }.getOrNull()
        ?: return ThemeParseResult.Failed(ThemeImportError.Malformed("layout"))
    val name = root.optString("name").takeIf { it.isNotBlank() }?.let(::cutToName)
        ?: return ThemeParseResult.Failed(ThemeImportError.Malformed("name"))
    // The customization block gets the same `runCatching` as the theme and the layout above, as in
    // `parseAppBackup`: unguarded, a malformed block would throw out of the import instead of
    // refusing it (`ImportParserFuzzTest`).
    val customization = runCatching { sceneCustomizationFromJson(root.optJSONObject("customization"), theme, layout) }
        .getOrNull()
        ?: return ThemeParseResult.Failed(ThemeImportError.Malformed("customization"))

    return ThemeParseResult.Ok(
        ThemeShare(
            schemaVersion = version,
            appVersionName = root.optString("appVersionName", ""),
            exportedAtMillis = root.optLong("exportedAtMillis", 0L),
            sourceThemeId = root.optString("sourceThemeId", ""),
            name = name,
            theme = theme,
            layout = layout,
            customization = customization,
            randomSourceId = randomSourceIdFromJson(root),
            colourlessGroups = colourlessGroupsOf(root.optJSONObject("customization")),
        ),
    )
}

/**
 * [name] at most [ThemeShare.MAX_NAME_CHARS] characters long, cut without a word. Never between the two halves of a
 * character outside the basic plane (an emoji), which cut there would end in half a character.
 */
fun cutToName(name: String): String {
    if (name.length <= ThemeShare.MAX_NAME_CHARS) return name
    val end = if (Character.isHighSurrogate(name[ThemeShare.MAX_NAME_CHARS - 1])) ThemeShare.MAX_NAME_CHARS - 1 else ThemeShare.MAX_NAME_CHARS
    return name.substring(0, end)
}

/**
 * A name that does not collide with a theme the user already has.
 *
 * "Beach" imported twice becomes "Beach" and "Beach (2)". Names are for humans and are not
 * identity — the id is — so a duplicate is a nuisance rather than an error, and this removes the
 * nuisance without refusing the import.
 */
fun uniqueThemeName(wanted: String, taken: Collection<String>): String {
    if (wanted !in taken) return wanted
    var n = 2
    while ("$wanted ($n)" in taken) n++
    return "$wanted ($n)"
}
