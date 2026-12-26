package com.paperscrape.livewallpaper.engine

import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.update

/**
 * Holds the latest known [CustomThemeData] in memory so [ThemeCatalog.byId] and
 * [SceneObjectCatalog.layoutFor] can consult it synchronously.
 *
 * Filled from outside (see [com.paperscrape.livewallpaper.engine.PaperWallpaperService] and
 * `rememberCustomThemeData` in `SettingsScreen.kt`, both of which collect
 * `CustomThemeStore.dataFlow` and call [update]) --
 * this object itself has no knowledge of DataStore/Context, keeping the engine package free of
 * Android persistence concerns.
 *
 * Starts empty, so there is always a safe, well-defined fallback (the hardcoded built-in
 * themes) before the first DataStore read completes.
 */
object CustomThemeRegistry {

    private val current = AtomicReference(CustomThemeData.EMPTY)
    private val generations = kotlinx.coroutines.flow.MutableStateFlow(0)

    /**
     * [generation] as it changes: what `WallpaperPrefs.settingsFlow` reads the preferences again
     * on. A theme's stored settings are read against the theme they belong to -- its starting colours,
     * and how a store without the public buildings' colours carries its shops' to them -- and a
     * theme of the user's own is known only once its store has reached this registry, which a separate
     * collector delivers in no fixed order with the preferences.
     */
    val generationFlow: kotlinx.coroutines.flow.StateFlow<Int> get() = generations

    /**
     * Publishes [data], and bumps the generation **only if it is different**.
     *
     * Two places collect the same store flow -- the engine and the settings screen -- and each calls
     * this on every emission, so whenever the two coexist (the picker's preview beside the open
     * settings screen, which is the normal way a user edits a theme) a generation bumped on every call
     * would count one store write twice and rebuild `SceneObjectRenderer` twice for one change.
     *
     * `CustomThemeData` is a data class, so the comparison is structural -- except that
     * [SceneTheme] compares by id alone, so a saved theme whose colours alone
     * changed does not bump the generation -- the object renderer does not use them; the other reader,
     * `WallpaperPrefs.settingsFlow` ([generationFlow]), reads a saved theme's sky and hills for
     * its starting colours, and a saved theme's sky changes only when "Replace with current" puts another
     * theme in its place, whose layout differs and does bump it -- and a second collector delivering the
     * identical document is free. So the generation counts *changes*, not deliveries, which is what
     * every reader of it assumes.
     */
    fun update(data: CustomThemeData) {
        val previous = current.getAndSet(data)
        if (previous == data) return
        generations.update { it + 1 }
    }

    /**
     * Increments every time [update] publishes a document different from the one it held.
     * Anything that caches rendering state derived from a saved theme and keyed by theme id (e.g.
     * [PaperRenderer]'s object renderer, built from [SceneObjectCatalog.layoutFor]) must also key
     * on this, because overriding/resetting a built-in theme changes what that *same* id resolves
     * to without the id itself changing -- an id-only cache would miss it.
     */
    fun generation(): Int = generations.value

    fun overrideThemeFor(builtinId: String): SceneTheme? = current.get().overrides[builtinId]?.theme

    fun overrideLayoutFor(builtinId: String): SceneObjectLayout? = current.get().overrides[builtinId]?.layout

    fun customEntry(id: String): CustomThemeEntry? = current.get().customThemes.firstOrNull { it.id == id }

    /**
     * The random theme whose stretches [themeId] has ([CustomThemeEntry.randomSourceId], decision 150): [themeId] itself for a
     * random theme, a saved theme's or an override's field, or null for a theme whose street is its own.
     */
    fun randomSourceFor(themeId: String): String? =
        if (RandomSceneGenerator.isRandomThemeId(themeId)) themeId
        else entryFor(themeId)?.randomSourceId

    /** The saved entry (override or standalone custom theme) for this id, if any, from one reading of the data. */
    private fun entryFor(id: String): CustomThemeEntry? =
        current.get().let { it.overrides[id] ?: it.customThemes.firstOrNull { e -> e.id == id } }

    /**
     * Which [SceneCustomization] applies to [themeId] right now, its automatic day/night pairs worked out
     * ([activeCustomizationAsStored] says which): what is drawn and what the settings show.
     */
    fun resolveActiveCustomization(
        themeId: String,
        pendingCustomization: SceneCustomization,
        pendingThemeId: String?,
        themeCustomizations: Map<String, SceneCustomization> = emptyMap(),
    ): SceneCustomization =
        // **The one place automatic day/night pairs are worked out.** Every consumer -- the
        // renderer, the settings screen and the theme gallery -- resolves through this function
        // already, so deriving here means the three cannot disagree about what a pair currently
        // looks like, and none of them derives anything per frame. See
        // [SceneCustomization.withResolvedDayNightColors] for why nothing is written back.
        activeCustomizationAsStored(themeId, pendingCustomization, pendingThemeId, themeCustomizations).withResolvedDayNightColors()

    /**
     * The [SceneCustomization] that applies to [themeId] right now, as the user stored it: what a theme saved or exported
     * carries, since the colour a pair does not use (the night's under *Day sets night*) is still the user's. Priority:
     *  1. If [themeId] is the theme currently being live-edited ([pendingThemeId] matches it),
     *     the in-progress [pendingCustomization] always wins -- even if this theme already has a
     *     saved override/custom entry, since the user is actively editing *that exact* theme
     *     right now and needs to see their changes reflected immediately, and "Replace with
     *     current" needs to actually pick up what they just changed rather than re-saving a stale
     *     snapshot from a previous edit.
     *  2. Otherwise, the theme's own persisted customization, if it has one: a per-theme edit kept
     *     *only* in the scratch space rule 1 reads would be gone the moment another theme was
     *     touched. It sits above
     *     the saved entry because it is the more recent of the two -- a user who edits a theme
     *     after saving it means the edit.
     *  3. Otherwise, a saved theme (override or standalone custom) uses its own baked-in
     *     customization from when it was last saved -- editing scene objects for a *different*
     *     theme must never change how this one already looks.
     *  4. Otherwise, the theme's untouched default look.
     */
    fun activeCustomizationAsStored(
        themeId: String,
        pendingCustomization: SceneCustomization,
        pendingThemeId: String?,
        themeCustomizations: Map<String, SceneCustomization> = emptyMap(),
    ): SceneCustomization =
        if (themeId == pendingThemeId) pendingCustomization
        else themeCustomizations[themeId] ?: entryFor(themeId)?.customization ?: defaultCustomizationFor(themeId)

    /** The customization a saved entry carries, if this id names one. */
    fun savedCustomizationFor(themeId: String): SceneCustomization? = entryFor(themeId)?.customization
}
