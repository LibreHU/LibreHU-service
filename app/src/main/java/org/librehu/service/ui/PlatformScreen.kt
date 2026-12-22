package org.librehu.service.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.librehu.core.platform.Capability
import org.librehu.core.platform.PlatformMatch
import org.librehu.core.platform.PlatformProfiles
import org.librehu.core.platform.Support
import org.librehu.core.platform.SupportLevel
import org.librehu.service.R
import org.librehu.service.platform.PlatformStore

/*
 * The head unit LibreHU runs on: how it was recognised (automatically, declared by the ROM, chosen by hand), its
 * processor and MCU, what works here, and the choice of another profile. Nothing on this page writes to the MCU: an
 * experimental MCU link only starts once the user turns it on below.
 */

@Composable
fun PlatformScreen(actions: AppActions) {
    val context = LocalContext.current
    val store = PlatformStore.get(context)
    val match by store.match.collectAsStateWithLifecycle()
    val caps by store.capabilities.collectAsStateWithLifecycle()
    Page(stringResource(R.string.tab_platform)) {
        PlatformSummary(match, store)
        PlatformChooser(store) { actions.restartLink() }
        // What works here: the usable functions first, then what root, the ROM or the maker's service holds back.
        // A function the platform does not have at all is not listed (short pages).
        val shown =
            Capability.entries
                .mapNotNull { c -> caps[c]?.let { c to it.support } }
                .filter { it.second != Support.ABSENT }
                .sortedBy { it.second.ordinal }
        if (shown.isNotEmpty()) {
            GroupHeader(stringResource(R.string.platform_capabilities))
            Group(shown.map { (c, s) -> { shape: Shape -> CapabilityRow(c, s, shape) } })
        }
        GroupHeader(stringResource(R.string.platform_export))
        Card {
            Hint(stringResource(R.string.platform_export_hint))
            Actions {
                Pill(stringResource(R.string.platform_export), icon = Icons.Filled.FileUpload) { actions.exportFingerprint() }
                Pill(stringResource(R.string.platform_import), icon = Icons.Filled.FileDownload) { actions.importPlatform() }
            }
        }
    }
}

/** Profile, how it was chosen, processor and MCU: what the user checks first. */
@Composable
fun PlatformSummary(
    match: PlatformMatch,
    store: PlatformStore,
) {
    val unknown = stringResource(R.string.platform_unknown)
    val soc = store.soc?.let { "${it.vendor} ${it.name}" } ?: unknown
    val mcu = match.mcuProfileId ?: stringResource(R.string.platform_mcu_none)
    val rows =
        buildList<Pair<String, String>> {
            add(platformKind(match) to "${match.profile.name} — ${levelLabel(match.profile.level)}")
            add(stringResource(R.string.platform_soc) to soc)
            add(stringResource(R.string.platform_mcu) to mcu)
            if (match is PlatformMatch.Detected && match.alternatives.isNotEmpty()) {
                add(stringResource(R.string.platform_choose) to stringResource(R.string.platform_alternatives, match.alternatives.joinToString(", ")))
            }
        }
    Group(rows.map { (k, v) -> { shape: Shape -> InfoRow(k, v, shape) } })
}

/**
 * Automatic (ROM declaration, then detection) or one profile by hand; then, for a platform whose MCU link is
 * experimental, the switch that lets LibreHU write to the MCU. [onChanged] restarts the link with the new choice.
 */
@Composable
fun PlatformChooser(
    store: PlatformStore,
    onChanged: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val manual by store.manualId.collectAsStateWithLifecycle()
    val caps by store.capabilities.collectAsStateWithLifecycle()
    val match by store.match.collectAsStateWithLifecycle()
    val user by store.userProfiles.collectAsStateWithLifecycle()
    GroupHeader(stringResource(R.string.platform_choose))
    val choices: List<Pair<String?, String>> =
        listOf(null to stringResource(R.string.platform_auto)) +
            (PlatformProfiles.BUILT_IN + listOfNotNull(store.rom?.profile) + user)
                .distinctBy { it.id }
                .map { it.id to "${it.name} — ${levelLabel(it.level)}" }
    Column(Modifier.selectableGroup()) {
        Group(
            choices.map { (id, label) ->
                { shape: Shape ->
                    val on = manual == id
                    RowBox(
                        shape,
                        Modifier.focusRing(c.primary, shape).selectable(on, role = Role.RadioButton) {
                            if (!on) {
                                store.select(id)
                                onChanged()
                            }
                        },
                    ) {
                        RadioButton(selected = on, onClick = null, modifier = Modifier.scale(1.3f))
                        Spacer(Modifier.width(20.dp))
                        Texts(label, if (id == null) platformKind(match) + " : " + match.profile.name else null)
                    }
                }
            },
        )
    }
    if (caps[Capability.MCU_LINK]?.support == Support.EXPERIMENTAL) {
        var confirmed by remember(match.profile.id) { mutableStateOf(store.mcuConfirmed()) }
        Card {
            SwitchRow(stringResource(R.string.platform_confirm_mcu), confirmed, stringResource(R.string.platform_confirm_mcu_desc)) {
                confirmed = it
                store.setMcuConfirmed(it)
                onChanged()
            }
        }
    }
}

@Composable
private fun CapabilityRow(
    c: Capability,
    s: Support,
    shape: Shape,
) {
    val (icon, tint) = supportMark(s)
    RowBox(shape) {
        Texts(stringResource(capabilityLabel(c)), stringResource(supportLabel(s)))
        Icon(icon, null, tint = tint, modifier = Modifier.size(30.dp))
    }
}

/** Icon and colour of a state; the text beside it always says the state (never the colour alone). */
@Composable
private fun supportMark(s: Support): Pair<ImageVector, Color> {
    val c = MaterialTheme.colorScheme
    return when (s) {
        Support.AVAILABLE -> Icons.Filled.CheckCircle to c.primary
        Support.EXPERIMENTAL -> Icons.Filled.Science to c.tertiary
        Support.NEEDS_ROOT, Support.NEEDS_SYSTEM -> Icons.Filled.Lock to warnColor
        Support.BLOCKED_BY_VENDOR, Support.ABSENT -> Icons.Filled.Block to c.onSurfaceVariant
    }
}

@Composable
fun levelLabel(l: SupportLevel): String =
    stringResource(
        when (l) {
            SupportLevel.OFFICIAL -> R.string.platform_level_official
            SupportLevel.COMMUNITY -> R.string.platform_level_community
            SupportLevel.EXPERIMENTAL -> R.string.platform_level_experimental
            SupportLevel.GENERIC -> R.string.platform_level_generic
        },
    )

fun supportLabel(s: Support): Int =
    when (s) {
        Support.AVAILABLE -> R.string.support_available
        Support.EXPERIMENTAL -> R.string.support_experimental
        Support.NEEDS_ROOT -> R.string.support_needs_root
        Support.NEEDS_SYSTEM -> R.string.support_needs_system
        Support.BLOCKED_BY_VENDOR -> R.string.support_blocked
        Support.ABSENT -> R.string.support_absent
    }

fun capabilityLabel(c: Capability): Int =
    when (c) {
        Capability.MCU_LINK -> R.string.cap_mcu_link
        Capability.VEHICLE_SIGNALS -> R.string.cap_vehicle_signals
        Capability.SOUND_PROCESSOR -> R.string.cap_sound_processor
        Capability.SYSTEM_VOLUME -> R.string.cap_sound_volume
        Capability.BRIGHTNESS -> R.string.cap_display_brightness
        Capability.PICTURE -> R.string.cap_display_picture
        Capability.REVERSE_CAMERA -> R.string.cap_camera_reverse
        Capability.FAST_REVERSE -> R.string.cap_camera_fast_reverse
        Capability.VIDEO_INPUT -> R.string.cap_video_input
        Capability.RADIO_TUNER -> R.string.cap_radio_tuner
        Capability.ANTENNA_POWER -> R.string.cap_radio_antenna
        Capability.AMPLIFIER -> R.string.cap_audio_amplifier
        Capability.STEERING_KEYS -> R.string.cap_keys_steering
        Capability.PANEL_KEYS -> R.string.cap_keys_panel
        Capability.TOUCH_KEYS -> R.string.cap_keys_touch
        Capability.BOOT_LOGO -> R.string.cap_boot_logo
        Capability.QUICK_BOOT -> R.string.cap_power_quickboot
        Capability.STANDBY_TIMER -> R.string.cap_power_standby_timer
        Capability.USB_HUB_RESET -> R.string.cap_usb_hub_reset
        Capability.MTP -> R.string.cap_usb_mtp
        Capability.FRONT_LED -> R.string.cap_car_front_led
        Capability.CAN_BOX -> R.string.cap_can_box
        Capability.CLOCK_SYNC -> R.string.cap_clock_sync
        Capability.BOOT_COUNTER -> R.string.cap_boot_counter
    }
