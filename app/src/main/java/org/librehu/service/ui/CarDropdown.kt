package org.librehu.service.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** A menu with more choices than this is a lazy list. */
private const val LAZY_MENU = 12

/**
 * A choice among many (more than 4, or more than fit on one line): a Material 3 Expressive drop-down menu, as in
 * LibreHU FM. The field shows the value in use, the menu lists the choices with the Expressive item shapes
 * (MenuDefaults.itemShape) and ticks the chosen one; the field and the items take the car's touch height (76 dp).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun <T> CarDropdown(
    label: String?,
    options: List<Pair<T, String>>,
    selected: T,
    modifier: Modifier = Modifier,
    absent: Set<T> = emptySet(),
    onSelect: (T) -> Unit,
) {
    val enabled = LocalControlsEnabled.current
    var open by remember { mutableStateOf(false) }
    var width by remember { mutableIntStateOf(0) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it && enabled }, modifier = modifier.onSizeChanged { width = it.width }) {
        TextField(
            value = options.firstOrNull { it.first == selected }?.second ?: "—",
            onValueChange = {},
            enabled = enabled,
            readOnly = true,
            // Several lines rather than a value cut without a sign (phone, large font).
            maxLines = 3,
            label = label?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
            colors = ExposedDropdownMenuDefaults.textFieldColors(),
            textStyle = MaterialTheme.typography.bodyLarge,
            modifier =
                Modifier
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled)
                    .fillMaxWidth()
                    // The field's own height is the touch area (material3 adds none around a text field): two lines of
                    // the car's type make 74 dp, this rounds it up to the car's 76.
                    .heightIn(min = CAR_TOUCH)
                    .focusRing(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.extraSmall),
        )
        ExposedDropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = MenuDefaults.standaloneGroupShape,
            containerColor = MenuDefaults.groupStandardContainerColor,
        ) {
            val item: @Composable (Int) -> Unit = { i ->
                val (v, text) = options[i]
                SelectableDropdownMenuItem(
                    selected = v == selected,
                    enabled = v !in absent,
                    onClick = {
                        open = false
                        if (v != selected) onSelect(v)
                    },
                    text = { Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    shapes = MenuDefaults.itemShape(i, options.size),
                    selectedLeadingIcon = { Icon(Icons.Filled.Check, contentDescription = null) },
                    modifier = Modifier.heightIn(min = CAR_TOUCH),
                )
            }
            if (options.size <= LAZY_MENU) {
                options.indices.forEach { item(it) }
            } else {
                // Only the lines on the screen are made, the chosen one in sight. The menu measures its content's width,
                // which a lazy list cannot give: its size is set.
                val list = rememberLazyListState((options.indexOfFirst { it.first == selected } - 1).coerceAtLeast(0))
                val height = LocalWindowInfo.current.containerDpSize.height * 0.6f
                LazyColumn(Modifier.size(with(LocalDensity.current) { width.toDp() }, height), list) {
                    items(options.size) { item(it) }
                }
            }
        }
    }
}
