package org.librehu.service.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/*
 * The settings primitives every page is written with, drawn in the Material 3 Expressive style (Kit.kt): a card is a
 * rounded block (24 dp) under its header, rows are 76 dp at least (Google Design for Driving: targets of 76 × 76 dp,
 * body text 24 sp, nothing under 20 sp).
 */

private val BlockShape = RoundedCornerShape(24.dp)

/** A block of a settings page: its header in the primary colour, then its rows on a rounded surface. */
@Composable
fun Card(
    title: String? = null,
    modifier: Modifier = Modifier,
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
            content = content,
        )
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
    color = MaterialTheme.colorScheme.onSurface,
)

/** A switch line: the whole row toggles (TalkBack reads a switch with its state). */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    subtitle: String? = null,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    // A long subtitle: its first sentence in the row, the rest under it on demand (the row itself toggles).
    val (head, rest) = remember(subtitle) { subtitle?.let(::splitLong) ?: (null to null) }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 76.dp)
                .clip(shape)
                .focusRing(c.primary, shape)
                .toggleable(checked, enabled = enabled, role = Role.Switch) { onChange(it) }
                .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Texts(title, head, enabled)
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            modifier = Modifier.scale(1.25f).padding(horizontal = 8.dp),
            thumbContent = { if (checked) Icon(Icons.Filled.Check, null, Modifier.size(SwitchDefaults.IconSize)) },
        )
    }
    if (rest != null) MoreText(rest)
}

/** Slider sending its value when the finger is lifted (each step is an I2C write or a Settings write). */
@Composable
fun SliderRow(
    title: String,
    value: Int,
    range: IntRange,
    format: (Int) -> String = { it.toString() },
    onChange: (Int) -> Unit,
) {
    var dragging by remember { mutableFloatStateOf(Float.NaN) }
    val shown = if (dragging.isNaN()) value else dragging.roundToInt()
    Column {
        Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Texts(title)
            Text(format(shown), style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = shown.toFloat(),
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                if (!dragging.isNaN()) onChange(dragging.roundToInt())
                dragging = Float.NaN
            },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            // Stop marks only for a few values: 40 dots in a row read as noise (the value is rounded anyway).
            steps = (range.last - range.first - 1).let { if (it in 0..19) it else 0 },
            modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp),
        )
    }
}

/** One choice among a few: a connected button group (Material 3 Expressive), separate buttons when it does not fit. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <T> Choices(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    FitGroup(options.size, Modifier.selectableGroup()) { i, connected ->
        val (value, label) = options[i]
        run {
            val on = value == selected
            ToggleButton(
                checked = on,
                onCheckedChange = { onSelect(value) },
                modifier = Modifier.heightIn(min = 76.dp),
                shapes = if (connected) connectedShapes(i, options.size) else connectedShapes(0, 1),
                colors = choiceColors(),
            ) {
                if (on) {
                    Icon(Icons.Filled.Check, null, Modifier.size(22.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Shapes of button [i] of a connected group of [count]: Material's own, but a checked button keeps its corners
 * (Material turns a checked button into a pill, which in the middle of the group reads as a break in the row).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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

/** An action, or a choice when [selected]: filled when selected, tonal otherwise; 76 dp high. */
@Composable
fun Pill(
    label: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    val body: @Composable () -> Unit = {
        if (icon != null) {
            Icon(icon, null, Modifier.size(26.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    if (selected) {
        Button(onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = 76.dp)) { body() }
    } else {
        FilledTonalButton(onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = 76.dp)) { body() }
    }
}

/** Row of action buttons. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Actions(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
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
        Text(text, style = MaterialTheme.typography.bodyLarge, color = c.onSurface)
    }
}

/** Clickable list line: title, subtitle and trailing content. */
@Composable
fun ListRow(
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 76.dp)
                .clip(shape)
                .then(if (onClick != null) Modifier.focusRing(MaterialTheme.colorScheme.primary, shape).clickable(role = Role.Button, onClick = onClick) else Modifier)
                .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Texts(title, subtitle)
        trailing()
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
