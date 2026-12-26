package com.paperscrape.livewallpaper.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.paperscrape.livewallpaper.engine.AutoColorMode
import com.paperscrape.livewallpaper.engine.opaqueAsThePickerWrites
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------------------------
// Structure
//
// One vocabulary for every settings screen: a section header, a rounded group that holds rows,
// and rows that are navigation, a switch, a slider, or read-only status; the container colour
// separates groups, not dividers. Material 3 is the settings UI's only, never the scene's.
// ---------------------------------------------------------------------------------------------

/** A Material 3 section label. Sits above a [SettingsGroup], never inside one. */
@Composable
internal fun SettingsSectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 32.dp, end = 32.dp, top = 20.dp, bottom = 8.dp),
    )
}

/**
 * The rounded container a run of related rows sits in: it says "these belong together", so rows need
 * no divider. Not meant to be nested.
 */
@Composable
internal fun SettingsGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        content = { Column(content = content) },
    )
}

/**
 * One row of a [SettingsGroup]: optional leading icon, title, optional supporting line, optional
 * trailing control. [supportingIsAccent] paints the supporting line in the primary colour: how a row
 * says something is on ("Live Weather on", "Driven by Live Weather") without a badge.
 *
 * A supporting line longer than [SupportingLine.COLLAPSED_LINES] lines shows that many with an ellipsis
 * and a "More" link that shows it whole ([CollapsibleSupporting]); an accent line, which says what is on
 * or what is missing (decision 40), is always shown whole ([SupportingLine.collapses]).
 */
@Composable
internal fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    supportingIsAccent: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val titleColor = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline
    val supportingColor = when {
        !enabled -> MaterialTheme.colorScheme.outline
        supportingIsAccent -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null && enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(24.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = titleColor)
            if (!supporting.isNullOrBlank()) {
                if (SupportingLine.collapses(isAccent = supportingIsAccent)) {
                    CollapsibleSupporting(supporting, supportingColor)
                } else {
                    Text(
                        supporting,
                        style = MaterialTheme.typography.bodyMedium,
                        color = supportingColor,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        trailing?.invoke()
    }
}

/** The rules of a [SettingsRow]'s supporting line: when it is collapsed, and when its "More"/"Less" link shows. */
internal object SupportingLine {
    /** The lines a collapsed supporting line shows, the last ending in an ellipsis. */
    const val COLLAPSED_LINES = 3

    /**
     * Whether a row's supporting line can be collapsed: every line but an accent one ([SettingsRow]'s
     * `supportingIsAccent`), which says what is on or what is missing (decision 40), so it is read whole (decision 113).
     */
    fun collapses(isAccent: Boolean): Boolean = !isAccent

    /** The lines the text is laid out with: [COLLAPSED_LINES] until the user asks for the whole text. */
    fun maxLines(expanded: Boolean): Int = if (expanded) Int.MAX_VALUE else COLLAPSED_LINES

    /**
     * Whether the text is longer than [COLLAPSED_LINES] lines, read off its layout: collapsed, from whether it
     * exceeded its lines ([exceededMaxLines]); expanded, from the lines it takes ([lineCount]). Only then does
     * the link show, both ways, so a line that becomes short while it is open does not keep a "Less".
     */
    fun longerThanCollapsed(expanded: Boolean, lineCount: Int, exceededMaxLines: Boolean): Boolean =
        if (expanded) lineCount > COLLAPSED_LINES else exceededMaxLines

    /** The link's words. */
    fun linkLabel(expanded: Boolean): String = if (expanded) "Less" else "More"
}

/**
 * A supporting line collapsed to [SupportingLine.COLLAPSED_LINES] lines, with "More" under it when it is
 * longer; tapped, the whole text and "Less". The words are the same either way. The link is a tap target of
 * its own, so a tap on it does not reach the row (a switch row's switch does not toggle).
 */
@Composable
private fun CollapsibleSupporting(text: String, color: Color) {
    var expanded by remember { mutableStateOf(false) }
    var longer by remember { mutableStateOf(false) }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = color,
        maxLines = SupportingLine.maxLines(expanded),
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { layout ->
            longer = SupportingLine.longerThanCollapsed(expanded, layout.lineCount, layout.didOverflowHeight)
        },
        modifier = Modifier.padding(top = 2.dp),
    )
    if (longer) {
        Text(
            SupportingLine.linkLabel(expanded),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(top = 2.dp)
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(vertical = 4.dp),
        )
    }
}

/** A row that drills down into another screen. */
@Composable
internal fun SettingsNavigationRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    icon: ImageVector? = null,
    supportingIsAccent: Boolean = false,
) {
    SettingsRow(
        title = title,
        modifier = modifier,
        supporting = supporting,
        icon = icon,
        supportingIsAccent = supportingIsAccent,
        onClick = onClick,
        trailing = {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    )
}

/** A row whose whole surface toggles a switch. */
@Composable
internal fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    SettingsRow(
        title = title,
        modifier = modifier,
        supporting = supporting,
        icon = icon,
        enabled = enabled,
        onClick = { onCheckedChange(!checked) },
        trailing = { Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled) },
    )
}

/** Explanatory text under a group. Never inside one -- a caption is not a row. */
@Composable
internal fun SettingsCaption(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 32.dp, end = 32.dp, top = 8.dp),
    )
}

/**
 * A filled note that states a rule the user is currently subject to ("these edits belong to this
 * theme"): a heavier [SettingsCaption], for text whose ignoring would surprise the user.
 */
@Composable
internal fun SettingsBanner(text: String, modifier: Modifier = Modifier, isError: Boolean = false) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(12.dp),
        color = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (isError) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(14.dp),
        )
    }
}

/**
 * A single-choice segmented button row, wherever a few mutually exclusive options are one choice
 * (`grep -rn 'SettingsSegmentedChoice(' ui/` lists them). It writes nothing itself: each caller maps
 * the index to its own preference in `onSelect`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsSegmentedChoice(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
        options.forEachIndexed { index, label ->
            SegmentedButton(
                selected = index == selectedIndex,
                onClick = { onSelect(index) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                // **No check mark**: the chosen segment is the filled one. Material measures the
                // label with the button's whole content width and then shifts it right by the check
                // mark (`SegmentedButtonContentMeasurePolicy`), so at 360 dp a long chosen name would not
                // fit beside it at any readable size.
                icon = {},
            ) {
                // One line: a segmented button gives its label a fixed share of the width and does
                // not clip it, so a label too long for its share wraps over its neighbours' borders.
                // **Every label shrinks to fit**, because ellipsised alone they cannot be read at
                // 360 dp: one that fits keeps labelLarge, one that does not steps down half a point at
                // a time to labelSmall, Material's smallest, and is cut only if even that is too wide.
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = MaterialTheme.typography.labelSmall.fontSize,
                        maxFontSize = MaterialTheme.typography.labelLarge.fontSize,
                        stepSize = 0.5.sp,
                    ),
                )
            }
        }
    }
}

/**
 * Trailing space under the last row of a scrolling screen: one spacer for every settings screen, so
 * none carries a padding of its own, a fixed [SettingsInsets.BOTTOM_BREATHING_ROOM] (the measured
 * inset is spent on the dialog's height, [SettingsInsets]).
 */
@Composable
internal fun SettingsBottomSpacer() {
    // Only the gap between the last row and the bottom edge: the system bars are accounted for
    // outside the scroll container (a dialog's content height and its Scaffold's insets, the home
    // screen's Scaffold).
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(SettingsInsets.BOTTOM_BREATHING_ROOM),
    )
}

// ---------------------------------------------------------------------------------------------
// Screen shells
// ---------------------------------------------------------------------------------------------

/**
 * The shell every settings destination uses: a full-screen dialog with a back arrow (they are all
 * drill-downs from the home screen) and a scrolling body. A `Dialog`, not a navigation graph: it
 * handles the system back gesture through `onDismissRequest`.
 *
 * The body has **no padding**: [SettingsGroup] carries its own margins, so a screen made of
 * groups lines up on its own. Screens made of form controls use [SettingsFormSubScreen].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsSubScreen(
    title: String,
    onBack: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // **The page enters** from a quarter of its width to the right while it fades in
        // ([PAGE_ENTER_MILLIS]); it leaves at once, the dialog taken out of the composition (decision 113).
        // The state starts hidden and targets shown, so the entrance runs once, when the page opens: a
        // page opened over this one, and closed, leaves this one where it is. The transition only offsets
        // and fades the page: its size, the insets it reads and the keyboard's padding below are the same.
        val entrance = remember { MutableTransitionState(false).apply { targetState = true } }
        AnimatedVisibility(
            visibleState = entrance,
            enter = slideInHorizontally(tween(PAGE_ENTER_MILLIS)) { fullWidth -> fullWidth / 4 } +
                fadeIn(tween(PAGE_ENTER_MILLIS)),
        ) {
            Surface(
                // **Not fillMaxSize**: the dialog's content is measured against the display, its window
                // only between the system bars, and the difference would be clipped. See SettingsInsets.
                modifier = Modifier.fillMaxWidth().height(settingsDialogHeight()),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Scaffold(
                    // The dialog window's own insets: zero when the window already fits the system bars
                    // (what the height above is sized for), real values on a full-bleed dialog window.
                    contentWindowInsets = WindowInsets.safeDrawing,
                    topBar = {
                        TopAppBar(
                            title = { Text(title) },
                            navigationIcon = {
                                IconButton(onClick = onBack) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                                }
                            },
                        )
                    },
                ) { padding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            // Before the scroll modifier, so the scrollable area shrinks when the keyboard
                            // opens and the city search field stays visible with its results.
                            .imePadding()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        content()
                        SettingsBottomSpacer()
                    }
                }
            }
        }
    }
}

/** How long a settings page takes to enter ([SettingsSubScreen]). */
internal const val PAGE_ENTER_MILLIS = 220

/**
 * The same shell for the leaf screens that are a form rather than a list -- every World & scene
 * category, every decoration's options, the weather API key screens: 16 dp padding, 12 dp between
 * controls.
 */
@Composable
internal fun SettingsFormSubScreen(
    title: String,
    onBack: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    SettingsSubScreen(title = title, onBack = onBack) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/** A bold label inside a form screen, above a run of related controls. */
@Composable
internal fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

/**
 * The switch row used inside the World & scene form screens, where controls are laid out
 * directly rather than in a [SettingsGroup].
 */
@Composable
internal fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
            )
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

// ---------------------------------------------------------------------------------------------
// Colour editing -- shared here so every screen can reach it
// ---------------------------------------------------------------------------------------------

internal data class ColorEditTarget(val label: String, val color: Int, val onChange: (Int) -> Unit)

@Composable
internal fun ColorSwatchRow(label: String, color: Int, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            // A derived half is shown greyed and inert, not hidden: the user still sees the colour the
            // scene will use, and that it is worked out for them.
            color = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(color))
                // `outline`, not the fainter `outlineVariant`: a pale swatch on the light surface would
                // otherwise hardly show its edge (decision 113).
                .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)),
        )
    }
}

/**
 * One day/night colour pair, with the toggle that decides who owns which half: every pair of the
 * settings goes through it, so the three modes behave the same everywhere. It only shows the colours
 * it is handed; what a derived colour is, is decided by
 * [com.paperscrape.livewallpaper.engine.CustomThemeRegistry.resolveActiveCustomization].
 */
@Composable
internal fun DayNightColorPair(
    dayLabel: String,
    nightLabel: String,
    dayColor: Int,
    nightColor: Int,
    mode: AutoColorMode,
    onEditDay: () -> Unit,
    onEditNight: () -> Unit,
    onModeChange: (AutoColorMode) -> Unit,
    /** False shows the pair and its modes without letting either change (the distant houses' own, decision 135). */
    enabled: Boolean = true,
) {
    ColorSwatchRow(dayLabel, dayColor, enabled = enabled && mode != AutoColorMode.FROM_NIGHT, onClick = onEditDay)
    ColorSwatchRow(nightLabel, nightColor, enabled = enabled && mode != AutoColorMode.FROM_DAY, onClick = onEditNight)
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        val options = listOf(
            AutoColorMode.MANUAL to "Both",
            AutoColorMode.FROM_DAY to "Day sets night",
            AutoColorMode.FROM_NIGHT to "Night sets day",
        )
        options.forEachIndexed { index, (value, label) ->
            SegmentedButton(
                selected = mode == value,
                onClick = { onModeChange(value) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                // No check mark, as on every segmented row (see [SettingsSegmentedChoice]).
                icon = {},
            ) { Text(label, style = MaterialTheme.typography.labelMedium) }
        }
    }
}

internal fun colorToHex(color: Int): String = String.format("#%06X", color and 0x00FFFFFF)

/** The opaque colour of six hexadecimal digits, with or without a `#`; anything else (a sign, a seventh digit) is none. */
internal fun parseHexColor(text: String): Int? {
    val cleaned = text.trim().removePrefix("#")
    if (cleaned.length != 6 || !cleaned.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
    return opaqueAsThePickerWrites(cleaned.toInt(16))
}

/**
 * Touch-and-drag HSV colour editor: a saturation/brightness square, a hue strip below it, and a hex
 * field kept in sync both ways.
 */
@Composable
internal fun ColorPickerDialog(
    title: String,
    initialColor: Int,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val initialHsv = remember(initialColor) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(initialColor, hsv)
        hsv
    }
    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initialHsv[1]) }
    var brightness by remember { mutableFloatStateOf(initialHsv[2]) }
    var hexInput by remember { mutableStateOf(colorToHex(initialColor)) }

    fun updateFromHsv(h: Float, s: Float, v: Float) {
        hue = h
        saturation = s
        brightness = v
        hexInput = colorToHex(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)))
    }

    val currentColor = android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, brightness))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(currentColor))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)),
                )
                SaturationBrightnessSquare(
                    hue = hue,
                    saturation = saturation,
                    brightness = brightness,
                    onChange = { s, v -> updateFromHsv(hue, s, v) },
                    modifier = Modifier.fillMaxWidth(),
                )
                HueStrip(
                    hue = hue,
                    onChange = { h -> updateFromHsv(h, saturation, brightness) },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = hexInput,
                    onValueChange = { text ->
                        hexInput = text
                        parseHexColor(text)?.let { parsed ->
                            val hsv = FloatArray(3)
                            android.graphics.Color.colorToHSV(parsed, hsv)
                            hue = hsv[0]; saturation = hsv[1]; brightness = hsv[2]
                        }
                    },
                    label = { Text("Hex") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(currentColor) }) { Text("Apply") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

/**
 * The palette square: saturation across (white to the full hue), brightness down (bright at the top,
 * black at the bottom). A tap jumps to that colour; a drag follows the finger.
 */
@Composable
private fun SaturationBrightnessSquare(
    hue: Float,
    saturation: Float,
    brightness: Float,
    onChange: (saturation: Float, brightness: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hueColor = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(1.4f)
            .clip(RoundedCornerShape(12.dp)),
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }

        // A touch is read against the size the square has when it is touched (the input scope's own `size`), and the
        // latest [onChange] the same way: the Activity keeps this dialog across a rotation and the handler goes on
        // running, so a size kept from when it started would pick another colour than the one touched.
        val currentOnChange by rememberUpdatedState(onChange)
        fun report(offset: Offset, size: IntSize) =
            currentOnChange(saturationAt(offset.x, size.width.toFloat()), brightnessAt(offset.y, size.height.toFloat()))

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { offset -> report(offset, size) },
                        onDrag = { change, _ -> change.consume(); report(change.position, size) },
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures { offset -> report(offset, size) }
                },
        ) {
            drawRect(brush = Brush.horizontalGradient(listOf(Color.White, hueColor)))
            drawRect(brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        }

        val indicatorSize = 22.dp
        val indicatorX = with(density) { (saturation * widthPx).toDp() } - indicatorSize / 2
        val indicatorY = with(density) { ((1f - brightness) * heightPx).toDp() } - indicatorSize / 2
        Box(
            modifier = Modifier
                .offset(x = indicatorX, y = indicatorY)
                .size(indicatorSize)
                .clip(CircleShape)
                .border(3.dp, Color.White, CircleShape)
                .border(1.dp, Color.Black.copy(alpha = 0.25f), CircleShape),
        )
    }
}

/** The saturation a touch at [x] picks across a square [width] wide: 0 at the left, 1 at the right. */
internal fun saturationAt(x: Float, width: Float): Float = if (width > 0f) (x / width).coerceIn(0f, 1f) else 0f

/** The brightness a touch at [y] picks down a square [height] tall: 1 at the top, 0 at the bottom. */
internal fun brightnessAt(y: Float, height: Float): Float = if (height > 0f) 1f - (y / height).coerceIn(0f, 1f) else 1f

/** The hue, in degrees, a touch at [x] picks along a strip [width] wide. */
internal fun hueAt(x: Float, width: Float): Float = (if (width > 0f) (x / width).coerceIn(0f, 1f) else 0f) * 360f

/** A draggable rainbow strip for picking the hue (0-360 degrees). */
@Composable
private fun HueStrip(hue: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val hueColors = remember {
        (0..360 step 30).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it.toFloat(), 1f, 1f))) }
    }
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .height(28.dp)
            .clip(RoundedCornerShape(14.dp)),
    ) {
        val widthPx = with(density) { maxWidth.toPx() }

        // Read against the strip's width when it is touched, as the square's touches are ([SaturationBrightnessSquare]).
        val currentOnChange by rememberUpdatedState(onChange)
        fun report(x: Float, size: IntSize) = currentOnChange(hueAt(x, size.width.toFloat()))

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { offset -> report(offset.x, size) },
                        onDrag = { change, _ -> change.consume(); report(change.position.x, size) },
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures { offset -> report(offset.x, size) }
                },
        ) {
            drawRect(brush = Brush.horizontalGradient(hueColors))
        }

        val thumbWidth = 4.dp
        val thumbX = with(density) { (hue / 360f * widthPx).toDp() } - thumbWidth / 2
        Box(
            modifier = Modifier
                .offset(x = thumbX)
                .width(thumbWidth)
                .fillMaxHeight()
                .background(Color.White)
                .border(1.dp, Color.Black.copy(alpha = 0.3f)),
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Sliders
// ---------------------------------------------------------------------------------------------

/**
 * A [Slider] that persists its value **once, when the drag ends**: written on every position, one drag
 * would be dozens of DataStore writes, preference emissions and recompositions, and a disk round trip
 * inside the thumb's own feedback loop that makes it stick instead of following the finger.
 *
 * The in-flight value lives in local state during the drag, and the committed one only until the
 * preference catches up with it -- a caller that transforms the value before writing it says how, in
 * [storedAs], so the slider waits for what will come back. [label] receives the value displayed, so a
 * caption like "Density: 42%" follows the drag. [SliderDragState] holds the handover rules.
 */
@Composable
internal fun PreferenceSlider(
    value: Float,
    onCommit: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    label: (@Composable (Float) -> Unit)? = null,
    /**
     * What a committed value comes back as through the preference: identity, or the caller's own
     * transform (the business hours' quarter hour, the fixed hour's whole hour, Sun/Cloud Height's
     * fraction to height and back). The slider shows its local copy until exactly that value arrives.
     */
    storedAs: (Float) -> Float = { it },
) {
    var inFlight by remember { mutableStateOf<Float?>(null) }
    var awaitingCommit by remember { mutableStateOf<Float?>(null) }

    LaunchedEffect(value, awaitingCommit) {
        if (SliderDragState.shouldReleaseLocalValue(value, awaitingCommit)) {
            awaitingCommit = null
        }
    }

    val displayed = SliderDragState.displayValue(value, inFlight, awaitingCommit)
    label?.invoke(displayed)
    // The value-and-callbacks overload Compose 1.13 marks deprecated: the slider stays as it is drawn and behaves
    // (decision 134).
    @Suppress("DEPRECATION")
    Slider(
        value = displayed,
        onValueChange = { inFlight = it },
        onValueChangeFinished = {
            val settled = inFlight
            val expected = settled?.let(storedAs)
            if (SliderDragState.shouldCommit(value, expected) && settled != null) {
                awaitingCommit = expected
                onCommit(settled)
            }
            inFlight = null
        },
        valueRange = valueRange,
        steps = steps,
        enabled = enabled,
        modifier = modifier,
    )
}

/** An amount from 0 to 1 as the per cent the settings write, rounded: 0.59 is held just below it, and says 59. */
internal fun percentOf(amount: Float): Int = (amount * 100).roundToInt()

/**
 * A [PreferenceSlider] wrapped in the label/description layout the settings screens use, inside a
 * [SettingsGroup]. Keeps the slider's own commit-on-release behaviour untouched.
 */
@Composable
internal fun SettingsSliderRow(
    title: String,
    valueLabel: (Float) -> String,
    value: Float,
    onCommit: (Float) -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    /** What a committed value comes back as through the preference: [PreferenceSlider]'s `storedAs`. */
    storedAs: (Float) -> Float = { it },
) {
    Column(modifier = modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) {
        PreferenceSlider(
            value = value,
            onCommit = onCommit,
            valueRange = valueRange,
            steps = steps,
            enabled = enabled,
            storedAs = storedAs,
            label = { shown ->
                // The title takes what the value leaves, and the value keeps one line ("2 (Good Friday)"
                // whole): a long title wraps, the value never breaks in the middle (decision 113).
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        valueLabel(shown),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
                if (!supporting.isNullOrBlank()) {
                    Text(
                        supporting,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )
    }
}

/**
 * The question a theme pick asks while the calendar is choosing: a gallery card, or *Shuffle a random
 * theme*, chosen while *Automatic theme by date* is on and the calendar shows another theme today, would
 * be saved and **not shown**. "Show it" turns the automatic theme off and shows the pick, in one write
 * (`WallpaperPrefs.setThemeTurningAutoThemeOff`); "Cancel" changes nothing. Whether to ask is
 * [SettingsUiModel.pickNeedsCalendarQuestion].
 */
@Composable
internal fun CalendarPickQuestion(
    calendarThemeName: String,
    onShowIt: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("The calendar is showing $calendarThemeName today") },
        text = { Text("Show it anyway? This turns the automatic theme off.") },
        confirmButton = { TextButton(onClick = onShowIt) { Text("Show it") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}
