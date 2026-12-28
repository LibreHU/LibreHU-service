package org.librehu.service.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.librehu.core.platform.BootCounterSpec
import org.librehu.core.platform.Capability
import org.librehu.core.unit.BootCounter
import org.librehu.service.R
import org.librehu.service.atc.BootCounterReset
import org.librehu.service.platform.PlatformStore

/**
 * Boot loader's counter ([BootCounter]): its value, the reset after each start and a reset by hand. On a head unit
 * without it the lines are greyed out with the reason, and the MetaZone is not even read.
 */
@Composable
fun BootCounterCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val match by PlatformStore.get(context).match.collectAsStateWithLifecycle()
    val reading by BootCounterReset.reading.collectAsStateWithLifecycle()
    val found by BootCounterReset.found.collectAsStateWithLifecycle()
    var auto by remember(match) { mutableStateOf(BootCounterReset.enabled(context)) }
    var busy by remember { mutableStateOf(false) }
    val spec = BootCounter.of(match.profile)

    fun access(reset: Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            withContext(Dispatchers.IO) { BootCounterReset.check(context, reset) }
            busy = false
        }
    }
    LaunchedEffect(spec) { if (spec != null) access(reset = false) }
    BootCounterRows(
        spec = spec,
        absent = unitLacks(Capability.BOOT_COUNTER).orEmpty(),
        reading = reading,
        found = found,
        auto = auto,
        busy = busy,
        onAuto = {
            auto = it
            BootCounterReset.setEnabled(context, it)
        },
        onReset = { access(reset = true) },
        onReload = { access(reset = false) },
    )
}

/** The card for a state: [spec] null = not supported here, for the reason [absent]; [reading] null = not read yet. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BootCounterRows(
    spec: BootCounterSpec?,
    absent: String,
    reading: BootCounter.Reading?,
    found: Int?,
    auto: Boolean,
    busy: Boolean,
    onAuto: (Boolean) -> Unit,
    onReset: () -> Unit,
    onReload: () -> Unit,
) {
    val supported = spec != null
    val value = (reading as? BootCounter.Reading.Value).takeIf { supported }
    val rows = if (supported) 2 else 3
    Column(Modifier.fillMaxWidth()) {
        GroupHeader(stringResource(R.string.atc_bc_title))
        Column {
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                if (!supported) {
                    SegmentedListItem(
                        shapes = ListItemDefaults.segmentedShapes(0, rows),
                        modifier = Modifier.fillMaxWidth().heightIn(min = RowHeight),
                        leadingContent = { Icon(Icons.Default.Info, null) },
                        verticalAlignment = Alignment.CenterVertically,
                        colors = rowColors(),
                        contentPadding = RowPadding,
                    ) { Text(absent, style = MaterialTheme.typography.bodyMedium) }
                }
                SegmentedListItem(
                    shapes = ListItemDefaults.segmentedShapes(rows - 2, rows),
                    modifier = Modifier.fillMaxWidth().heightIn(min = RowHeight).semantics { liveRegion = LiveRegionMode.Polite },
                    enabled = supported,
                    supportingContent = if (supported) valueText(reading, found)?.let { { Text(it) } } else null,
                    trailingContent = {
                        Text(
                            value?.now?.toString() ?: "–",
                            color = if (supported) MaterialTheme.colorScheme.onSurface else Color.Unspecified,
                            style = MaterialTheme.typography.headlineSmallEmphasized.copy(fontFeatureSettings = "tnum"),
                        )
                    },
                    verticalAlignment = Alignment.CenterVertically,
                    colors = rowColors(),
                    contentPadding = RowPadding,
                ) { Text(stringResource(R.string.atc_bc_value)) }
                val on = supported && auto
                SegmentedListItem(
                    checked = on,
                    onCheckedChange = onAuto,
                    shapes = ListItemDefaults.segmentedShapes(rows - 1, rows),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = RowHeight)
                            .focusRing(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.large)
                            .semantics { role = Role.Switch },
                    enabled = supported,
                    supportingContent = spec?.let { { Text(why(it)) } },
                    trailingContent = { Switch(checked = on, onCheckedChange = null, enabled = supported) },
                    verticalAlignment = Alignment.CenterVertically,
                    colors = rowColors(),
                    contentPadding = RowPadding,
                ) { Text(stringResource(R.string.atc_bc_auto)) }
            }
            // One action at a time: set back what can be, else read again; none at 0 nor on another head unit.
            if (spec != null && reading != null) {
                if (value == null) {
                    ActionButton(stringResource(R.string.atc_reload), !busy, onReload)
                } else if (BootCounter.needsReset(value.now, spec.max)) {
                    ActionButton(stringResource(R.string.atc_bc_reset), !busy, onReset)
                }
            }
        }
    }
}

/** As the rows of the kit ([RowBox]). */
private val RowHeight = 88.dp
private val RowPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)

/** Tonal button, Material 3 Expressive size M (56 dp): its corners morph on press. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActionButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val height = ButtonDefaults.MediumContainerHeight
    FilledTonalButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapesFor(height),
        modifier =
            Modifier
                .padding(top = 8.dp)
                .heightIn(height)
                .focusRing(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.extraLarge),
        enabled = enabled,
        contentPadding = ButtonDefaults.contentPaddingFor(height),
    ) { Text(label, style = MaterialTheme.typography.labelLarge) }
}

/** The page's surface for every state: the switch tells on and off, not the colour of its line. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun rowColors() =
    MaterialTheme.colorScheme.run {
        ListItemDefaults.segmentedColors(
            containerColor = surfaceContainerHigh,
            disabledContainerColor = surfaceContainerHigh,
            selectedContainerColor = surfaceContainerHigh,
            selectedContentColor = onSurface,
            selectedSupportingContentColor = onSurfaceVariant,
        )
    }

@Composable
private fun why(spec: BootCounterSpec): String =
    stringResource(
        when (spec.overflow) {
            BootCounterSpec.Overflow.UPDATE -> R.string.atc_bc_why_update
            BootCounterSpec.Overflow.RECOVERY -> R.string.atc_bc_why_recovery
        },
        spec.max + 1,
    )

/** Line under « current value »: what this start found, or why there is no value. */
@Composable
private fun valueText(
    reading: BootCounter.Reading?,
    found: Int?,
): String? =
    when (reading) {
        null -> stringResource(R.string.atc_reading)
        is BootCounter.Reading.Value -> found?.let { stringResource(R.string.atc_bc_found, it) }
        is BootCounter.Reading.Unexpected -> stringResource(R.string.atc_bc_unexpected, reading.value)
        is BootCounter.Reading.Failed -> stringResource(R.string.atc_bc_failed, reading.reason)
        BootCounter.Reading.NoRoot -> stringResource(R.string.atc_no_root)
    }
