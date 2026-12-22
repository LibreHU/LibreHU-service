@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package org.librehu.service.overlay

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeMute
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.RingVolume
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalSlider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.librehu.service.R
import kotlin.math.roundToInt

/*
 * The panels shown over the apps, in Material 3 Expressive: volume or brightness (one slider), and the advanced sound
 * menu (a list of sliders). Sizes of m3.material.io, Sliders > Specs > Measurements.
 */

/** The five Material sizes of a slider, for the five sizes of the settings; [length] is ours. */
internal enum class PanelSize(
    val track: Dp,
    val handle: Dp,
    val corner: Dp,
    val length: Dp,
) {
    XS(16.dp, 44.dp, 8.dp, 160.dp),
    S(24.dp, 44.dp, 8.dp, 190.dp),
    M(40.dp, 52.dp, 12.dp, 220.dp),
    L(56.dp, 68.dp, 16.dp, 260.dp),
    XL(96.dp, 108.dp, 28.dp, 300.dp),
    ;

    companion object {
        fun of(setting: Int) = entries[setting.coerceIn(0, entries.lastIndex)]
    }
}

/** A level shown by a panel. */
internal data class Level(
    val value: Int = 0,
    val max: Int = 1,
    val muted: Boolean = false,
) {
    /** What the slider shows: nothing while muted. */
    val shown: Int get() = if (muted) 0 else value
}

private val HANDLE_WIDTH = 4.dp

/**
 * A slider of size [size] that follows [level] and gives each whole level the finger passes to [onLevel] (Material:
 * "changes made with sliders must take effect immediately").
 */
@Composable
private fun LevelSlider(
    level: Level,
    size: PanelSize,
    vertical: Boolean,
    label: String,
    modifier: Modifier = Modifier,
    inactiveTrack: Color = Color.Unspecified,
    onLevel: (Int) -> Unit,
) {
    var held by remember { mutableStateOf<Float?>(null) }
    val range = remember(level.max) { 0f..level.max.coerceAtLeast(1).toFloat() }
    val value = held ?: level.shown.toFloat()
    val state = remember(range) { SliderState(value, 0, range) }
    SideEffect { if (state.value != value) state.value = value }
    val onValue: (Float) -> Unit = {
        val before = (held ?: level.shown.toFloat()).roundToInt()
        held = it
        if (it.roundToInt() != before || level.muted) onLevel(it.roundToInt())
    }
    val interaction = remember { MutableInteractionSource() }
    val colors = if (inactiveTrack == Color.Unspecified) SliderDefaults.colors() else SliderDefaults.colors(inactiveTrackColor = inactiveTrack)
    val m = modifier.semantics { contentDescription = label }
    if (vertical) {
        VerticalSlider(
            state = state,
            onValueChange = onValue,
            modifier = m.height(size.length),
            onValueChangeFinished = { held = null },
            // The loudest at the top.
            topToBottom = false,
            colors = colors,
            interactionSource = interaction,
            thumb = { SliderDefaults.Thumb(interaction, isVertical = true, colors = colors, thumbSize = DpSize(size.handle, HANDLE_WIDTH)) },
            track = { SliderDefaults.Track(it, trackCornerSize = size.corner, modifier = Modifier.width(size.track), colors = colors) },
        )
    } else {
        Slider(
            state = state,
            onValueChange = onValue,
            modifier = m,
            onValueChangeFinished = { held = null },
            colors = colors,
            interactionSource = interaction,
            thumb = { SliderDefaults.Thumb(interaction, isVertical = false, colors = colors, thumbSize = DpSize(HANDLE_WIDTH, size.handle)) },
            track = { SliderDefaults.Track(it, trackCornerSize = size.corner, modifier = Modifier.height(size.track), colors = colors) },
        )
    }
}

/** Volume or brightness: the number, the slider and the speaker key that mutes ([onIcon] null: the icon alone). */
@Composable
internal fun LevelPanel(
    kind: OverlayKind,
    settings: LevelOverlaySettings,
    level: Level,
    onLevel: (Int) -> Unit,
    onIcon: (() -> Unit)?,
) {
    val c = MaterialTheme.colorScheme
    val size = PanelSize.of(settings.size)
    val vertical = settings.style == OverlayStyle.VERTICAL
    val label = stringResource(if (kind == OverlayKind.VOLUME) R.string.volume else R.string.display_brightness)
    val number: @Composable () -> Unit = { if (settings.showNumber) LevelNumber(kind, level, size) }
    val key: @Composable () -> Unit = { LevelKey(kind, level, size, onIcon) }
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = c.surfaceContainer.copy(alpha = settings.opacity.coerceIn(20, 100) / 100f),
        contentColor = c.onSurface,
        border = BorderStroke(1.dp, c.outlineVariant),
    ) {
        if (vertical) {
            Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                number()
                LevelSlider(level, size, true, label, Modifier.padding(vertical = 8.dp), onLevel = onLevel)
                key()
            }
        } else {
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                key()
                // Wide screens have room for a longer, finer bar.
                LevelSlider(level, size, false, label, Modifier.padding(horizontal = 8.dp).width(size.length + 80.dp), onLevel = onLevel)
                number()
            }
        }
    }
}

@Composable
private fun LevelNumber(
    kind: OverlayKind,
    level: Level,
    size: PanelSize,
) {
    val t = MaterialTheme.typography
    val style =
        when (size) {
            PanelSize.XS, PanelSize.S -> t.labelLarge
            PanelSize.M -> t.titleMedium
            else -> t.titleLarge
        }
    val text =
        when {
            level.muted -> "–"
            kind == OverlayKind.BRIGHTNESS -> "${(level.value * 100f / level.max.coerceAtLeast(1)).roundToInt()} %"
            else -> level.value.toString()
        }
    // Digits of one width: the panel does not move at each step.
    Text(
        text,
        style = style.copy(fontFeatureSettings = "tnum"),
        textAlign = TextAlign.Center,
        maxLines = 1,
        modifier = Modifier.widthIn(min = LocalMinimumInteractiveComponentSize.current).padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
private fun LevelKey(
    kind: OverlayKind,
    level: Level,
    size: PanelSize,
    onIcon: (() -> Unit)?,
) {
    val small = size == PanelSize.XS || size == PanelSize.S
    val box = if (small) IconButtonDefaults.smallContainerSize() else IconButtonDefaults.mediumContainerSize()
    val iconSize = if (small) IconButtonDefaults.smallIconSize else IconButtonDefaults.mediumIconSize
    val image = levelIcon(kind, level)
    if (onIcon == null) {
        Box(Modifier.minimumInteractiveComponentSize(), contentAlignment = Alignment.Center) { Icon(image, null, Modifier.size(iconSize)) }
        return
    }
    FilledTonalIconToggleButton(
        checked = level.muted,
        onCheckedChange = { onIcon() },
        shapes = IconButtonDefaults.toggleableShapes(),
        modifier = Modifier.size(box),
    ) { Icon(image, stringResource(if (level.muted) R.string.tools_restore else R.string.mute), Modifier.size(iconSize)) }
}

private fun levelIcon(
    kind: OverlayKind,
    level: Level,
): ImageVector {
    val part = level.value.toFloat() / level.max.coerceAtLeast(1)
    return if (kind == OverlayKind.BRIGHTNESS) {
        when {
            part < 0.34f -> Icons.Filled.BrightnessLow
            part < 0.67f -> Icons.Filled.BrightnessMedium
            else -> Icons.Filled.BrightnessHigh
        }
    } else {
        when {
            level.muted -> Icons.AutoMirrored.Filled.VolumeOff
            level.value == 0 -> Icons.AutoMirrored.Filled.VolumeMute
            part < 0.5f -> Icons.AutoMirrored.Filled.VolumeDown
            else -> Icons.AutoMirrored.Filled.VolumeUp
        }
    }
}

/** A volume of the sound menu. */
internal data class SoundRow(
    val channel: SoundChannel,
    val level: Level,
)

/**
 * The advanced sound menu: one line per volume (Material segmented list), its slider in the line. A touch on a line
 * chooses the volume the keys change, a drag sets its level. Scrolls on a low screen, the chosen line in sight.
 */
@Composable
internal fun SoundMenu(
    rows: List<SoundRow>,
    selected: SoundChannel,
    onChoose: (SoundChannel) -> Unit,
    onLevel: (SoundChannel, Int) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val screen = LocalConfiguration.current
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = c.surfaceContainer,
        contentColor = c.onSurface,
        border = BorderStroke(1.dp, c.outlineVariant),
        modifier = Modifier.width(minOf(MENU_WIDTH, screen.screenWidthDp.dp - 32.dp)).heightIn(max = screen.screenHeightDp.dp - 32.dp),
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(12.dp).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            rows.forEachIndexed { i, row ->
                val on = row.channel == selected
                val sight = remember { BringIntoViewRequester() }
                LaunchedEffect(on) {
                    if (!on) return@LaunchedEffect
                    // Placed first: a menu that just opened has no position to scroll to yet.
                    withFrameNanos {}
                    sight.bringIntoView()
                }
                val label = stringResource(row.channel.label)
                SegmentedListItem(
                    selected = on,
                    onClick = { onChoose(row.channel) },
                    shapes = ListItemDefaults.segmentedShapes(i, rows.size),
                    modifier = Modifier.fillMaxWidth().bringIntoViewRequester(sight),
                    verticalAlignment = Alignment.CenterVertically,
                    // The slider's own touch area (76 dp) is the height of the line.
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    leadingContent = { Icon(channelIcon(row.channel), null) },
                    trailingContent = {
                        Text(
                            if (row.level.muted) "–" else row.level.value.toString(),
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            textAlign = TextAlign.End,
                            modifier = Modifier.widthIn(min = 32.dp),
                        )
                    },
                ) {
                    val slider: @Composable (Modifier) -> Unit = { m ->
                        // The chosen line has the colour of Material's inactive track: the surface shows there.
                        LevelSlider(row.level, PanelSize.S, false, label, m, if (on) c.surface else Color.Unspecified) { onLevel(row.channel, it) }
                    }
                    if (screen.screenWidthDp < 480) {
                        // Phone: no room for a name beside its slider, words would be cut.
                        Column {
                            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp))
                            slider(Modifier.fillMaxWidth())
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(0.44f))
                            slider(Modifier.weight(0.56f))
                        }
                    }
                }
            }
        }
    }
}

private val MENU_WIDTH = 520.dp

private fun channelIcon(c: SoundChannel): ImageVector =
    when (c) {
        SoundChannel.UNIT -> Icons.Filled.Speaker
        SoundChannel.MEDIA -> Icons.Filled.MusicNote
        SoundChannel.CALL -> Icons.Filled.Call
        SoundChannel.RING -> Icons.Filled.RingVolume
        SoundChannel.NOTIFICATION -> Icons.Filled.Notifications
        SoundChannel.ALARM -> Icons.Filled.Alarm
        SoundChannel.SYSTEM -> Icons.Filled.PhoneAndroid
    }
