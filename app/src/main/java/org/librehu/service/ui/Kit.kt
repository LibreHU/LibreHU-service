package org.librehu.service.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/*
 * Building blocks of the Material 3 Expressive pages: settings grouped in rounded blocks
 * (24 dp outer corners, 4 dp inside, 2 dp between rows) as the grouped lists of Android 16 Settings, rows of 88 dp,
 * a visible focus ring for the steering wheel and front keys (BtnRemap sends them as Android keys).
 */

/** Ring drawn while the element has the focus (keys of the wheel or the front panel). */
fun Modifier.focusRing(
    color: Color,
    shape: Shape,
): Modifier =
    composed {
        var focused by remember { androidx.compose.runtime.mutableStateOf(false) }
        this
            .onFocusChanged { focused = it.isFocused }
            .then(if (focused) Modifier.border(3.dp, color, shape) else Modifier)
    }

/** [focusRing] of a frame around a text field: the field inside has the focus. */
internal fun Modifier.fieldFocusRing(
    color: Color,
    shape: Shape,
): Modifier =
    composed {
        var focused by remember { androidx.compose.runtime.mutableStateOf(false) }
        this
            .onFocusChanged { focused = it.hasFocus }
            .then(if (focused) Modifier.border(3.dp, color, shape) else Modifier)
    }

/** Shape of row [i] of [count] in a [Group]: rounded outside, nearly square between rows. */
fun groupShape(
    i: Int,
    count: Int,
): Shape {
    val top = if (i == 0) 24.dp else 4.dp
    val bottom = if (i == count - 1) 24.dp else 4.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** A block of rows, each drawn by its lambda with the shape of its place in the block. */
@Composable
fun Group(rows: List<@Composable (Shape) -> Unit>) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        rows.forEachIndexed { i, row -> row(groupShape(i, rows.size)) }
    }
}

/** Header of a block of a page (primary colour, as Settings' "Advanced"). */
@Composable
fun GroupHeader(text: String) {
    Text(
        text,
        Modifier.padding(start = 24.dp, top = 20.dp, bottom = 8.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun RowBox(
    shape: Shape,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 88.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** Title (body 24 sp, medium, two lines at most) and supporting text (22 sp, whole). */
@Composable
fun RowScope.Texts(
    title: String,
    supporting: String? = null,
    enabled: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.weight(1f).padding(end = 16.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight(500)),
            color = if (enabled) c.onSurface else disabledColor(),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!supporting.isNullOrEmpty()) {
            // Never cut with "…": a long text is shortened by its caller (splitLong), not lost here.
            Text(supporting, style = MaterialTheme.typography.bodyMedium, color = if (enabled) c.onSurfaceVariant else disabledColor())
        }
    }
}

/** Colours of a line of a [Group], the same for every state: its switch or its dot tells the choice. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun groupColors() =
    MaterialTheme.colorScheme.run {
        ListItemDefaults.segmentedColors(
            containerColor = surfaceContainerHigh,
            contentColor = onSurface,
            supportingContentColor = onSurfaceVariant,
            trailingContentColor = onSurfaceVariant,
            disabledContainerColor = surfaceContainerHigh,
            selectedContainerColor = surfaceContainerHigh,
            selectedContentColor = onSurface,
            selectedSupportingContentColor = onSurfaceVariant,
        )
    }

private val GroupPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)

/** A row that opens something: the M3E list item that is pressed, texts, then an arrow. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NavRow(
    title: String,
    supporting: String?,
    shape: Shape,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    SegmentedListItem(
        onClick = onClick,
        shapes = ListItemDefaults.shapes(shape = shape),
        modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp).focusRing(c.primary, shape),
        leadingContent = icon?.let { { Badge(it, c.secondaryContainer, c.onSecondaryContainer, 52) } },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(32.dp)) },
        supportingContent = supporting?.takeIf { it.isNotEmpty() }?.let { { Text(it, style = MaterialTheme.typography.bodyMedium) } },
        verticalAlignment = Alignment.CenterVertically,
        colors = groupColors(),
        contentPadding = GroupPadding,
    ) { Text(title, style = MaterialTheme.typography.bodyLargeEmphasized, maxLines = 2, overflow = TextOverflow.Ellipsis) }
}

/** One of several choices, a line each: the M3E list item that is selected, with its radio button. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RadioRow(
    title: String,
    supporting: String?,
    selected: Boolean,
    shape: Shape,
    onSelect: () -> Unit,
) {
    SegmentedListItem(
        selected = selected,
        onClick = onSelect,
        shapes = ListItemDefaults.shapes(shape = shape),
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 88.dp)
                .focusRing(MaterialTheme.colorScheme.primary, shape)
                .semantics { role = Role.RadioButton },
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        supportingContent = supporting?.takeIf { it.isNotEmpty() }?.let { { Text(it, style = MaterialTheme.typography.bodyMedium) } },
        verticalAlignment = Alignment.CenterVertically,
        colors = groupColors(),
        contentPadding = GroupPadding,
    ) { Text(title, style = MaterialTheme.typography.bodyLargeEmphasized, maxLines = 3, overflow = TextOverflow.Ellipsis) }
}

/** A value only: title and value. */
@Composable
fun InfoRow(
    title: String,
    value: String,
    shape: Shape,
) = RowBox(shape) { Texts(title, value) }

/** Icon in a coloured circle (categories of Settings). */
@Composable
fun Badge(
    icon: ImageVector,
    background: Color,
    foreground: Color,
    sizeDp: Int = 52,
    shape: Shape = CircleShape,
) {
    Box(Modifier.size(sizeDp.dp).clip(shape).background(background), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = foreground, modifier = Modifier.size((sizeDp * 0.54f).dp))
    }
}

/** Focus state of a clickable, for elements drawing their own ring. */
@Composable
fun rememberFocus(): Pair<MutableInteractionSource, Boolean> {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    return source to focused
}
