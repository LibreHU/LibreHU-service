@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package org.librehu.service.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.librehu.core.platform.Capability
import kotlin.math.roundToInt

/*
 * The settings primitives every page is written with (Kit.kt): a card is a rounded block (24 dp) under its header.
 * Each control is the material3 component at a size of the m3.material.io specs (buttons and choices M 56 dp, slider
 * L 56 dp with a handle of 68 dp, list items), never a size of our own: the theme grows the touch areas to the car's
 * 76 dp ([CarTouchTargets]). Body text 24 sp, nothing under 20 sp (Google Design for Driving).
 */

/** Material 3 Expressive button size M (56 dp), from the material3 tokens. */
internal val SIZE_M = ButtonDefaults.MediumContainerHeight

private val BlockShape = RoundedCornerShape(24.dp)

/** How far the rows of a [Card] go past its text, on both sides: their state layer and focus ring frame the text. */
private val LocalRowBleed = staticCompositionLocalOf { 0.dp }
private val ROW_BLEED = 12.dp

private fun Modifier.bleed(d: Dp): Modifier =
    if (d == 0.dp) {
        this
    } else {
        layout { measurable, constraints ->
            val extra = d.roundToPx() * 2
            val w = constraints.maxWidth + extra
            val p = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
            layout(p.width - extra, p.height) { p.place(-extra / 2, 0) }
        }
    }

/**
 * A block of a settings page: its header in the primary colour, then its rows on a rounded surface. [needs]: the
 * function of the head unit the block is about; on a unit without it the block says why and is greyed out ([NeedsUnit]).
 */
@Composable
fun Card(
    title: String? = null,
    modifier: Modifier = Modifier,
    needs: Capability? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        if (title != null) GroupHeader(title)
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(BlockShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .focusRing(MaterialTheme.colorScheme.primary, BlockShape)
                    .then(modifier)
                    .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CompositionLocalProvider(LocalRowBleed provides ROW_BLEED) {
                if (needs == null) content() else NeedsUnit(needs) { content() }
            }
        }
    }
}

/** Secondary explanation (20 sp, never smaller in the car); a long one opens on demand ([LongText]). */
@Composable
fun Hint(text: String) = LongText(text, MaterialTheme.typography.bodySmall, MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun BodyText(
    text: String,
    mono: Boolean = false,
) = Text(
    text,
    style = if (mono) MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace) else MaterialTheme.typography.bodyLarge,
    color = textColor(),
)

/** Colours of the rows: the card's surface shows through, the switch tells on and off (not the colour of its line). */
@Composable
private fun rowColors() =
    MaterialTheme.colorScheme.run {
        ListItemDefaults.segmentedColors(
            containerColor = Color.Transparent,
            contentColor = onSurface,
            supportingContentColor = onSurfaceVariant,
            trailingContentColor = onSurfaceVariant,
            disabledContainerColor = Color.Transparent,
            selectedContainerColor = Color.Transparent,
            selectedContentColor = onSurface,
            selectedSupportingContentColor = onSurfaceVariant,
            selectedTrailingContentColor = onSurfaceVariant,
        )
    }

@Composable
private fun RowTitle(text: String) = Text(text, style = MaterialTheme.typography.bodyLargeEmphasized, maxLines = 3, overflow = TextOverflow.Ellipsis)

@Composable
private fun RowSubtitle(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium)

/**
 * A setting that switches on and off: the M3E list item that toggles (its corners morph on press); the switch shows
 * the state, a screen reader hears a switch. A long subtitle opens on demand.
 */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    subtitle: String? = null,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    val on = enabled && LocalControlsEnabled.current
    val (head, more) = remember(subtitle) { subtitle?.takeIf { it.isNotEmpty() }?.let(::splitLong) ?: (null to false) }
    var open by rememberSaveable(subtitle) { mutableStateOf(false) }
    val bleed = LocalRowBleed.current
    Column {
        ListItem(
            checked = checked,
            onCheckedChange = onChange,
            enabled = on,
            modifier = Modifier.bleed(bleed).fillMaxWidth().focusRing(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.large).semantics { role = Role.Switch },
            trailingContent = {
                Switch(
                    checked = checked,
                    onCheckedChange = null,
                    enabled = on,
                    thumbContent = if (checked) ({ Icon(Icons.Filled.Check, null, Modifier.size(SwitchDefaults.IconSize)) }) else null,
                )
            },
            supportingContent = head?.let { { RowSubtitle(if (open) subtitle.orEmpty() else it) } },
            verticalAlignment = Alignment.CenterVertically,
            shapes = ListItemDefaults.segmentedShapes(0, 1),
            colors = rowColors(),
            contentPadding = PaddingValues(horizontal = bleed, vertical = 10.dp),
        ) { RowTitle(title) }
        if (more) MoreButton(open) { open = !open }
    }
}

/** Slider sending its value when the finger is lifted (each step is an I2C write or a Settings write). */
@Composable
fun SliderRow(
    title: String,
    value: Int,
    range: IntRange,
    format: (Int) -> String = { it.toString() },
    enabled: Boolean = true,
    onChange: (Int) -> Unit,
) {
    val on = enabled && LocalControlsEnabled.current
    var dragging by remember { mutableFloatStateOf(Float.NaN) }
    val shown = if (dragging.isNaN()) value else dragging.roundToInt()
    Column {
        Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Texts(title, enabled = on)
            Text(
                format(shown),
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                color = if (on) MaterialTheme.colorScheme.primary else disabledColor(),
            )
        }
        CarSlider(
            value = shown.toFloat(),
            onValueChange = { dragging = it },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            // Stop marks only for a few values: 40 dots in a row read as noise (the value is rounded anyway).
            steps = (range.last - range.first - 1).let { if (it in 0..19) it else 0 },
            enabled = on,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = title },
            onValueChangeFinished = {
                if (!dragging.isNaN()) onChange(dragging.roundToInt())
                dragging = Float.NaN
            },
        )
    }
}

/**
 * Material 3 Expressive slider, size L (m3.material.io Sliders > Specs: track 56 dp with 16 dp corners, handle
 * 68 x 4 dp). Compose's own default is the size XS (track 16 dp).
 */
@Composable
internal fun CarSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = SliderDefaults.colors()
    val state = remember(valueRange, steps) { SliderState(value, steps, valueRange) }
    // The value comes from the caller (the one kept, or the one being dragged).
    SideEffect { if (state.value != value) state.value = value }
    Slider(
        state = state,
        onValueChange = {
            state.value = it
            onValueChange(it)
        },
        modifier = modifier,
        enabled = enabled,
        onValueChangeFinished = onValueChangeFinished,
        colors = colors,
        interactionSource = interaction,
        thumb = { SliderDefaults.Thumb(interaction, colors = colors, enabled = enabled, thumbSize = DpSize(4.dp, 68.dp)) },
        track = { SliderDefaults.Track(it, trackCornerSize = 16.dp, colors = colors, enabled = enabled, modifier = Modifier.height(56.dp)) },
    )
}

/**
 * One choice among several: a M3E connected button group, size M, the chosen one ticked; more than 4 choices, or more
 * than fit on one line: a drop-down list ([label]: its name, when nothing above it says it). [absent]: the choices this head
 * unit does not have, greyed out (say why under them).
 */
@Composable
fun <T> Choices(
    options: List<Pair<T, String>>,
    selected: T,
    label: String? = null,
    absent: Set<T> = emptySet(),
    onSelect: (T) -> Unit,
) {
    val on = LocalControlsEnabled.current
    val dropdown = @Composable { CarDropdown(label, options, selected, Modifier.fillMaxWidth(), absent, onSelect = onSelect) }
    if (options.size > 4) return dropdown()
    FitGroup(options.size, Modifier.fillMaxWidth().selectableGroup(), fallback = dropdown) { i, _ ->
        // The group is drawn again on its own while the list changes: never past its end.
        val (value, text) = options.getOrNull(i) ?: return@FitGroup
        val chosen = value == selected
        ToggleButton(
            checked = chosen,
            onCheckedChange = { onSelect(value) },
            enabled = on && value !in absent,
            modifier = Modifier.heightIn(min = SIZE_M).semantics { role = Role.RadioButton },
            shapes = connectedShapes(i, options.size),
            colors = choiceColors(),
            contentPadding = ButtonDefaults.contentPaddingFor(SIZE_M),
        ) {
            if (chosen) {
                Icon(Icons.Filled.Check, null, Modifier.size(ButtonDefaults.iconSizeFor(SIZE_M)))
                Spacer(Modifier.width(6.dp))
            }
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Shapes of button [i] of a connected group of [count]: Material's own, but a checked button keeps its corners
 * (Material turns a checked button into a pill, which in the middle of the group reads as a break in the row).
 */
@Composable
internal fun connectedShapes(
    i: Int,
    count: Int,
): ToggleButtonShapes {
    if (count <= 1) return ToggleButtonShapes(CircleShape, CircleShape, CircleShape)
    val s =
        when (i) {
            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
            count - 1 -> ButtonGroupDefaults.connectedTrailingButtonShapes()
            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
        }
    return ToggleButtonShapes(s.shape, s.pressedShape, s.shape)
}

/** An action, or a choice when [selected]: a M3E button of size M, filled when selected, tonal otherwise. */
@Composable
fun Pill(
    label: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    val on = enabled && LocalControlsEnabled.current
    val body: @Composable () -> Unit = {
        if (icon != null) {
            Icon(icon, null, Modifier.size(ButtonDefaults.iconSizeFor(SIZE_M)))
            Spacer(Modifier.width(10.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    val shapes = ButtonDefaults.shapesFor(SIZE_M)
    val padding = ButtonDefaults.contentPaddingFor(SIZE_M)
    val m = modifier.heightIn(min = SIZE_M).focusRing(MaterialTheme.colorScheme.primary, CircleShape)
    if (selected) {
        Button(onClick = onClick, shapes = shapes, enabled = on, contentPadding = padding, modifier = m) { body() }
    } else {
        FilledTonalButton(onClick = onClick, shapes = shapes, enabled = on, contentPadding = padding, modifier = m) { body() }
    }
}

/** An icon alone: a M3E tonal icon button of size M (56 dp, icon 24 dp), its shape morphing on press; [description] says it. */
@Composable
fun IconKey(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
) = FilledTonalIconButton(
    onClick = onClick,
    shapes = IconButtonDefaults.shapes(),
    enabled = LocalControlsEnabled.current,
    modifier =
        Modifier
            .minimumInteractiveComponentSize()
            .size(IconButtonDefaults.mediumContainerSize())
            .focusRing(MaterialTheme.colorScheme.primary, CircleShape),
) { Icon(icon, description, Modifier.size(IconButtonDefaults.mediumIconSize)) }

/** A piece of information in a line of several (a satellite and its level): no button, nothing to press. */
@Composable
fun Tag(
    text: String,
    strong: Boolean = false,
) {
    val c = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.small, color = if (strong) c.primaryContainer else c.surfaceContainerHighest, contentColor = if (strong) c.onPrimaryContainer else c.onSurface) {
        Text(text, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium)
    }
}

/** Row of action buttons (their touch areas leave 20 dp between two lines). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Actions(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { content() }
}

/** Big value with its label (dashboard tiles). */
@Composable
fun Tile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    alert: Boolean = false,
) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier =
            modifier
                .widthIn(min = 150.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(c.surfaceContainerHighest)
                .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Text(
            value,
            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
            color = if (alert) c.error else c.onSurface,
            maxLines = 1,
        )
        Text(label, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** State dot and text; the dot is never the only sign (the text says the state). */
@Composable
fun StatusLine(
    text: String,
    ok: Boolean?,
) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(14.dp)
                .clip(CircleShape)
                .background(
                    when (ok) {
                        true -> c.primary
                        false -> c.error
                        null -> c.outline
                    },
                ),
        )
        Spacer(Modifier.width(12.dp))
        // Whole, whatever its length: an error's way out is often in its last words (phone, large font).
        Text(text, style = MaterialTheme.typography.bodyLarge, color = textColor())
    }
}

/** A line: title, subtitle and trailing content; with [onClick], the M3E list item that is pressed. */
@Composable
fun ListRow(
    title: String,
    subtitle: String? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val on = enabled && LocalControlsEnabled.current
    val bleed = LocalRowBleed.current
    val m = Modifier.bleed(bleed).fillMaxWidth()
    val padding = PaddingValues(horizontal = bleed, vertical = 10.dp)
    val end: (@Composable () -> Unit)? = trailing?.let { t -> { Row(verticalAlignment = Alignment.CenterVertically) { t() } } }
    val support: (@Composable () -> Unit)? = subtitle?.takeIf { it.isNotEmpty() }?.let { { RowSubtitle(it) } }
    if (onClick == null) {
        ListItem(
            modifier = m,
            enabled = on,
            trailingContent = end,
            supportingContent = support,
            verticalAlignment = Alignment.CenterVertically,
            shapes = ListItemDefaults.segmentedShapes(0, 1),
            colors = rowColors(),
            contentPadding = padding,
        ) { RowTitle(title) }
    } else {
        ListItem(
            onClick = onClick,
            modifier = m.focusRing(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.large),
            enabled = on,
            trailingContent = end,
            supportingContent = support,
            verticalAlignment = Alignment.CenterVertically,
            shapes = ListItemDefaults.segmentedShapes(0, 1),
            colors = rowColors(),
            contentPadding = padding,
        ) { RowTitle(title) }
    }
}

@Composable
fun PageTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.headlineLarge,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(bottom = 4.dp),
    )
}

@Composable
fun Gap() = Spacer(Modifier.height(8.dp))

/** Warning colour readable in both themes (#FFB74D on dark, #B45309 on light). */
val warnColor: Color
    @Composable get() = if (CarThemeState.dark) Color(0xFFFFB74D) else Color(0xFFB45309)

/** Text size kept for the few screens drawing raw text (diagnostics). */
val MonoSize = 20.sp
