package com.paperscrape.livewallpaper.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.paperscrape.livewallpaper.engine.MountainLayerConfig
import com.paperscrape.livewallpaper.engine.ObjectVariantConfig
import com.paperscrape.livewallpaper.engine.StorefrontGroup
import com.paperscrape.livewallpaper.engine.defaultCustomizationFor
import com.paperscrape.livewallpaper.prefs.ObjectCategory
import com.paperscrape.livewallpaper.prefs.WallpaperPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The line under a *Show X* switch whose amount is at 0 %, where nothing is drawn: the switch reads off
 * there, and this line says why (decision 40). See
 * [SettingsUiModel.amountSwitch]; the tap that brings them back is [applyAmountTap].
 */
internal const val NONE_AT_ZERO_LINE = "None at 0% density - tap to bring them back"

/**
 * Writes what [SettingsUiModel.amountTap] decided: the switch's own flag, or -- turning it on at
 * 0 % -- the amount back to the theme's own and then the flag, so the thing appears instead of the
 * tap changing nothing. Two writes, in that order: in between, the scene is at most what it was.
 * On a theme whose street has none of the category, nothing.
 */
internal fun CoroutineScope.applyAmountTap(
    tap: AmountTap,
    setVisible: suspend (Boolean) -> Unit,
    setAmount: suspend (Float) -> Unit,
) = launch {
    when (tap) {
        is AmountTap.SetVisible -> setVisible(tap.visible)
        is AmountTap.Restore -> {
            setAmount(tap.amount)
            setVisible(true)
        }
        AmountTap.NoneOnThisTheme -> Unit
    }
}

/** The theme's own density for [category], which is what a tap at 0 % restores. */
internal fun defaultDensityOf(category: ObjectCategory, forThemeId: String): Float {
    val d = defaultCustomizationFor(forThemeId)
    return when (category) {
        ObjectCategory.HOUSES -> d.houses
        ObjectCategory.BUILDINGS -> d.buildings
        ObjectCategory.SHOPS -> d.shops
        ObjectCategory.PUBLICS -> d.publics
        ObjectCategory.CARS -> d.cars
        ObjectCategory.PARASOLS -> d.parasols
        ObjectCategory.TREES -> d.trees
        ObjectCategory.PEOPLE -> d.people
        ObjectCategory.SNOWMEN -> d.snowmen
        ObjectCategory.GIFTS -> d.gifts
        ObjectCategory.PENGUINS -> d.penguins
        ObjectCategory.BUNNIES -> d.bunnies
        ObjectCategory.EASTER_EGGS -> d.easterEggs
        ObjectCategory.PUMPKINS -> d.pumpkins
        ObjectCategory.SCARECROWS -> d.scarecrows
    }.density
}

/**
 * Visibility, density, two day/night colour pairs and a reset for one object category.
 *
 * With the automatic day/night colour modes, and the optional switch, label and night-twin slot
 * below. Each of the six seasonal categories shows it behind its season, reached deliberately,
 * exactly like every Scene Objects category: expanded inline, one after another, on a single
 * screen, they would be about sixty controls in one scroll, with each category's own season
 * named in a heading far above it.
 */
@Composable
internal fun ObjectCategorySection(
    title: String,
    config: ObjectVariantConfig,
    category: ObjectCategory,
    forThemeId: String,
    prefs: WallpaperPrefs,
    scope: CoroutineScope,
    onEditColor: (label: String, color: Int, onChange: (Int) -> Unit) -> Unit,
    showTitle: Boolean = true,
    /**
     * Whether to draw the "Show X" switch, for the same reason [showTitle] exists: the caller has
     * already drawn one.
     *
     * The six seasonal decorations reach this block through `SeasonsScreen.DecorationRows`, which
     * puts the category's switch on the season's own screen and a "X options -- Density and
     * colours" row directly under it. Drawn here too, the switch would be rendered twice for one
     * `config.visible` and one `setCategoryVisible`, one tap apart, and the second one would
     * contradict the row that led to it. The World & scene categories have no such outer switch --
     * there the parent row only summarises -- so they keep it, and the default is `true`.
     */
    showVisibilitySwitch: Boolean = true,
    /**
     * The category's own switch row, drawn where the *Show X* switch would be: the cars', which reads both densities
     * as the people's does and has *Keep the road* under it. Null draws the plain *Show X*.
     */
    visibilitySwitch: (@Composable () -> Unit)? = null,
    /** What the density slider calls itself -- "Day density" where a night twin sits beside it. */
    densityLabel: String = "Density",
    /**
     * How the density slider prints its value: the per cent, or the caller's words for an end that
     * means something else.
     */
    densityValue: (Float) -> String = { "${(it * 100).toInt()}%" },
    /** The line under *Show X* when it is not the 0 % one: "X can appear in every theme", or the caller's. */
    switchSubtitle: String? = null,
    /**
     * Whether at 0 % density the wallpaper draws none of this category -- houses, towers, trees, parasols,
     * the six decorations -- so the switch reads off there and says so (decision 40). Not the cars, whose
     * switch reads both densities on its own row.
     */
    noneAtZero: Boolean = false,
    /**
     * Whether one of the category stands at its density on this theme ([StandingObjects]), for a [noneAtZero] category:
     * above 0 % a theme's street can keep none, and the switch then reads off too and says so. Read by those alone: the
     * other categories' switch is their flag.
     */
    stands: Boolean,
    /**
     * Whether the theme's street has one of the category at all ([StandingObjects.themeHasTrees] and the three like it; for
     * the towers, [StandingObjects.themeHasTowers]): where it has none, no amount brings one, so the switch reads
     * off and locked, says the theme has none, and writes nothing. The slider stays as its switch's stored state makes it.
     */
    onTheme: Boolean,
    /** Rendered directly under the density slider -- the cars put their night twin here, so the
     * pair reads as a pair instead of being split by the colour section. */
    afterDensity: @Composable () -> Unit = {},
    /**
     * The line over the two colour pairs: what the colours are for. Buildings says they are the
     * towers' since the shops have their own, Houses that the distant houses wear them too while their *Same colours as
     * Houses* is on (decision 135).
     */
    colourLine: String = "Each one randomly uses Color 1 or Color 2, and blends into its night version as it gets dark.",
    /**
     * Whether the category has colours of the user's: not the scarecrows, whose drawing is fixed art -- as the
     * people's, which World & scene draws without this block.
     */
    showColours: Boolean = true,
    /** The density locked though the switch is stored on: what stops the category is outside it (the parasols' shore). */
    densityLocked: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showTitle) SectionTitle(title)

        if (visibilitySwitch != null) {
            visibilitySwitch()
        } else if (showVisibilitySwitch) {
            val shown = SettingsUiModel.amountSwitch(config.visible, config.density, stands, onTheme)
            val atZero = noneAtZero && shown.noneAtZero
            val noneOnTheme = shown.noneOnThisTheme
            SettingSwitchRow(
                title = "Show $title",
                subtitle = when {
                    noneOnTheme -> SettingsUiModel.noneOnThisThemeLine(title.lowercase())
                    atZero -> NONE_AT_ZERO_LINE
                    noneAtZero && shown.noneAtThisAmount -> SettingsUiModel.noneAtThisAmountLine(config.density)
                    else -> switchSubtitle ?: "$title can appear in every theme"
                },
                checked = if (noneOnTheme) false else if (noneAtZero) shown.shownOn else config.visible,
                enabled = !noneOnTheme,
                // On a street with none of the category the switch is locked, and a tap writes nothing either way: the
                // stored choice stays ([AmountTap.NoneOnThisTheme]).
                onCheckedChange = { wanted ->
                    if (noneAtZero) {
                        scope.applyAmountTap(
                            SettingsUiModel.amountTap(wanted, config.density, defaultDensityOf(category, forThemeId), stands, onTheme),
                            setVisible = { prefs.setCategoryVisible(category, it, forThemeId) },
                            setAmount = { prefs.setCategoryDensity(category, it, forThemeId) },
                        )
                    } else if (!noneOnTheme) {
                        scope.launch { prefs.setCategoryVisible(category, wanted, forThemeId) }
                    }
                },
            )
        }

        // **Locked while the switch is off**: there it would move and draw nothing. Not
        // at 0 %, where the switch reads off because of it and it is how the amount comes back.
        val densityLive = SettingsUiModel.amountSliderEnabled(config.visible) && !densityLocked
        PreferenceSlider(
            label = { shown -> Text("$densityLabel: ${densityValue(shown)}", style = MaterialTheme.typography.bodyMedium) },
            value = config.density,
            onCommit = { committed -> scope.launch { prefs.setCategoryDensity(category, committed, forThemeId) } },
            valueRange = 0f..1f,
            enabled = densityLive,
        )
        if (!densityLive && !showVisibilitySwitch) {
            // The switch is a screen back (the season's), so the reason is said here.
            Text(
                "$title are off on the season's screen. Turn them on there to set this; your choice is kept until then.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        afterDensity()

        if (showColours) {
            Text(
                colourLine,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            DayNightColorPair(
                dayLabel = "Day Color 1", nightLabel = "Night Color 1",
                dayColor = config.colorDay1, nightColor = config.colorNight1, mode = config.autoMode1,
                onEditDay = { onEditColor("$title - Day Color 1", config.colorDay1) { c -> scope.launch { prefs.setCategoryColorDay1(category, c, forThemeId) } } },
                onEditNight = { onEditColor("$title - Night Color 1", config.colorNight1) { c -> scope.launch { prefs.setCategoryColorNight1(category, c, forThemeId) } } },
                onModeChange = { scope.launch { prefs.setCategoryAutoMode1(category, it, forThemeId) } },
            )
            DayNightColorPair(
                dayLabel = "Day Color 2", nightLabel = "Night Color 2",
                dayColor = config.colorDay2, nightColor = config.colorNight2, mode = config.autoMode2,
                onEditDay = { onEditColor("$title - Day Color 2", config.colorDay2) { c -> scope.launch { prefs.setCategoryColorDay2(category, c, forThemeId) } } },
                onEditNight = { onEditColor("$title - Night Color 2", config.colorNight2) { c -> scope.launch { prefs.setCategoryColorNight2(category, c, forThemeId) } } },
                onModeChange = { scope.launch { prefs.setCategoryAutoMode2(category, it, forThemeId) } },
            )
        }

        // Also the palms, on the Trees page: `WallpaperPrefs.resetCategory`.
        OutlinedButton(
            onClick = { scope.launch { prefs.resetCategory(category, forThemeId) } },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Reset $title to default")
        }
    }
}

/**
 * The page of one group of the buildings among the houses (`DESIGN_NOTES.md` §12, decisions 62 and 63:
 * four rows in *Landscape*, each with its page): the shops -- the restaurant, the bar and the shop --
 * or the public buildings -- the school, the fire station, the police station and the hospital.
 *
 * **Its switch, a line, the group's opening hours, its colours and a reset** (decision 109). *Show Shops* or *Show
 * Public buildings*, at the top, says whether the group's buildings stand among the houses, below the road too, where
 * the dice gives a place one of the seven (decision 60); off, a place the dice gives one of them stays empty and the
 * line under it says the choices below are kept, the colours staying
 * editable as every category's do while its switch is off. No amount: the places are never thinned. "Reset Shops to
 * default" and "Reset Public buildings to default" each put back their own group's switch, colours and hours
 * ([WallpaperPrefs.resetCategory]).
 */
@Composable
internal fun StorefrontGroupSection(
    group: StorefrontGroup,
    config: ObjectVariantConfig,
    /** The group's own switch: *Show Shops*, *Show Public buildings* (decision 109). */
    groupVisible: Boolean,
    forThemeId: String,
    prefs: WallpaperPrefs,
    scope: CoroutineScope,
    onEditColor: (label: String, color: Int, onChange: (Int) -> Unit) -> Unit,
    /** The group's opening hours, between the line and the colours, as the towers' are on theirs. */
    openingHours: @Composable () -> Unit = {},
    /**
     * Whether the street has a place among the houses ([StandingObjects.themeHasPlaces]): with none, none of the group
     * stands at any setting, the line says so, and it leads nowhere.
     */
    placesOnTheme: Boolean,
) {
    val category = if (group == StorefrontGroup.SHOPS) ObjectCategory.SHOPS else ObjectCategory.PUBLICS
    val title = storefrontGroupTitle(group)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // On a street with no place among the houses nothing it could show: off and locked, the line says so (decision 40).
        SettingSwitchRow(
            title = SettingsUiModel.groupSwitchTitle(group),
            subtitle = SettingsUiModel.groupSwitchLine(group),
            checked = groupVisible && placesOnTheme,
            enabled = placesOnTheme,
            onCheckedChange = { wanted ->
                scope.launch { if (group == StorefrontGroup.SHOPS) prefs.setShopsVisible(wanted, forThemeId) else prefs.setPublicsVisible(wanted, forThemeId) }
            },
        )
        Text(
            SettingsUiModel.storefrontGroupLine(group, placesOnTheme, groupVisible),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        openingHours()
        DayNightColorPair(
            dayLabel = "Day Color 1", nightLabel = "Night Color 1",
            dayColor = config.colorDay1, nightColor = config.colorNight1, mode = config.autoMode1,
            onEditDay = { onEditColor("$title - Day Color 1", config.colorDay1) { c -> scope.launch { prefs.setCategoryColorDay1(category, c, forThemeId) } } },
            onEditNight = { onEditColor("$title - Night Color 1", config.colorNight1) { c -> scope.launch { prefs.setCategoryColorNight1(category, c, forThemeId) } } },
            onModeChange = { scope.launch { prefs.setCategoryAutoMode1(category, it, forThemeId) } },
        )
        DayNightColorPair(
            dayLabel = "Day Color 2", nightLabel = "Night Color 2",
            dayColor = config.colorDay2, nightColor = config.colorNight2, mode = config.autoMode2,
            onEditDay = { onEditColor("$title - Day Color 2", config.colorDay2) { c -> scope.launch { prefs.setCategoryColorDay2(category, c, forThemeId) } } },
            onEditNight = { onEditColor("$title - Night Color 2", config.colorNight2) { c -> scope.launch { prefs.setCategoryColorNight2(category, c, forThemeId) } } },
            onModeChange = { scope.launch { prefs.setCategoryAutoMode2(category, it, forThemeId) } },
        )
        OutlinedButton(
            onClick = { scope.launch { prefs.resetCategory(category, forThemeId) } },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Reset $title to default")
        }
    }
}

/** A group's name, as its row, its page and its reset button say it. */
internal fun storefrontGroupTitle(group: StorefrontGroup): String = when (group) {
    StorefrontGroup.SHOPS -> "Shops"
    StorefrontGroup.PUBLIC -> "Public buildings"
}

/**
 * Visibility, day/night colour and density for one of the two mountain layers. While the winter palette owns the colours
 * ([winter], [SettingsUiModel.winterLandscape]) the pair shows the snow the layer is drawn in, read-only, with the line
 * saying why; the stored colours are not touched.
 */
@Composable
internal fun MountainLayerSection(
    title: String,
    config: MountainLayerConfig,
    front: Boolean,
    forThemeId: String,
    prefs: WallpaperPrefs,
    scope: CoroutineScope,
    onEditColor: (label: String, color: Int, onChange: (Int) -> Unit) -> Unit,
    winter: WinterLandscapeUiState? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // On only while the layer draws a mountain (decision 40): at 0 % it
        // draws none, so the switch reads off, the line says why, and a tap brings the theme's amount back.
        val shown = SettingsUiModel.amountSwitch(config.visible, config.density)
        SettingSwitchRow(
            title = title,
            subtitle = if (shown.noneAtZero) NONE_AT_ZERO_LINE else "Show/hide this layer",
            checked = shown.shownOn,
            onCheckedChange = { wanted ->
                val d = defaultCustomizationFor(forThemeId)
                scope.applyAmountTap(
                    SettingsUiModel.amountTap(wanted, config.density, (if (front) d.mountainsFront else d.mountainsBack).density),
                    setVisible = { prefs.setMountainVisible(front, it, forThemeId) },
                    setAmount = { prefs.setMountainDensity(front, it, forThemeId) },
                )
            },
        )
        if (winter != null) {
            WinterOwnedColorPair(
                dayColor = if (front) winter.mountainsFrontDay else winter.mountainsBackDay,
                nightColor = if (front) winter.mountainsFrontNight else winter.mountainsBackNight,
                line = winter.line,
            )
        } else {
            DayNightColorPair(
                dayLabel = "Day Color", nightLabel = "Night Color",
                dayColor = config.colorDay, nightColor = config.colorNight, mode = config.autoMode,
                onEditDay = { onEditColor("$title - Day Color", config.colorDay) { c -> scope.launch { prefs.setMountainColorDay(front, c, forThemeId) } } },
                onEditNight = { onEditColor("$title - Night Color", config.colorNight) { c -> scope.launch { prefs.setMountainColorNight(front, c, forThemeId) } } },
                onModeChange = { scope.launch { prefs.setMountainAutoMode(front, it, forThemeId) } },
            )
        }
        PreferenceSlider(
            label = { shown -> Text("Density: ${(shown * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium) },
            value = config.density,
            onCommit = { committed -> scope.launch { prefs.setMountainDensity(front, committed, forThemeId) } },
            valueRange = 0f..1f,
            // Locked with the layer hidden: there it would move and draw nothing.
            enabled = SettingsUiModel.amountSliderEnabled(config.visible),
        )
    }
}

/**
 * A day/night pair the winter palette draws in place of the user's ([SettingsUiModel.winterLandscape]): the two colours
 * the scene uses, greyed and inert as a derived half is, no mode toggle (left out, not greyed, as the weather pages leave
 * out what Live Weather owns), and [line] under them.
 */
@Composable
internal fun WinterOwnedColorPair(dayColor: Int, nightColor: Int, line: String) {
    ColorSwatchRow("Day Color", dayColor, enabled = false, onClick = {})
    ColorSwatchRow("Night Color", nightColor, enabled = false, onClick = {})
    Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
