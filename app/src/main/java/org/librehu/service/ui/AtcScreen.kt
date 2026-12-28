package org.librehu.service.ui

import android.content.ComponentName
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.librehu.core.platform.Capability
import org.librehu.core.unit.Mtz
import org.librehu.service.R
import org.librehu.service.atc.AtcTools
import org.librehu.service.atc.CameraFormat
import org.librehu.service.atc.MtpMode

/** Autochips features of the stock ROM: hidden tools, USB mode, boot counter, ARM2 fast reverse, boot logo. */
@Composable
fun AtcScreen(actions: AppActions) {
    Page(stringResource(R.string.tab_atc)) {
        AtcToolsCard()
        UsbModeCard()
        BootCounterCard()
        FastReverseCard()
        LogoCard(actions)
    }
}

@Composable
private fun AtcToolsCard() {
    val context = LocalContext.current
    val tools =
        listOf(
            AtcTools.ENGINEER_MODE to R.string.atc_engineer,
            AtcTools.ATC_SETTINGS to R.string.atc_settings,
            AtcTools.ATC_LOGGER to R.string.atc_logger,
            AtcTools.YGPS to R.string.atc_ygps,
        )
    var present by remember { mutableStateOf<Set<ComponentName>>(emptySet()) }
    LaunchedEffect(Unit) { present = tools.map { it.first }.filter { AtcTools.installed(context, it) }.toSet() }
    val scope = rememberCoroutineScope()
    Card(stringResource(R.string.atc_tools_title)) {
        Hint(stringResource(R.string.atc_tools_hint))
        // Only the tools this ROM has; the others named once, instead of grey buttons without a reason.
        Actions {
            for ((c, label) in tools) {
                if (c in present) {
                    Pill(stringResource(label)) { scope.launch(Dispatchers.IO) { AtcTools.launch(context, c) } }
                }
            }
        }
        val absent = tools.filter { it.first !in present }.map { stringResource(it.second) }
        if (absent.isNotEmpty()) Hint(stringResource(R.string.atc_tools_absent, absent.joinToString(", ")))
    }
}

@Composable
private fun UsbModeCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf<Int?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val noRoot = stringResource(R.string.atc_no_root)
    val has = unitHas(Capability.USB_ROLE)
    LaunchedEffect(has) {
        if (!has) return@LaunchedEffect
        // The port's actual role first, else the value saved for the start-up.
        when (withContext(Dispatchers.IO) { AtcTools.usbRole(context) }) {
            "host" -> mode = 2
            "device" -> mode = 1
            else ->
                when (val r = withContext(Dispatchers.IO) { AtcTools.read(context, listOf(Mtz.USB_MODE)) }) {
                    is AtcTools.Result.Values -> mode = r.values[Mtz.USB_MODE]?.and(15)
                    is AtcTools.Result.Error -> status = r.message
                    AtcTools.Result.NoRoot -> status = noRoot
                }
        }
    }
    val done = stringResource(R.string.atc_usb_done)
    val notSwitched = stringResource(R.string.atc_usb_not_switched)
    Card(stringResource(R.string.atc_usb_title), needs = Capability.USB_ROLE) {
        if (has) StatusLine(
            when (mode) {
                2 -> stringResource(R.string.atc_usb_host)
                1 -> stringResource(R.string.atc_usb_device)
                null -> stringResource(R.string.atc_reading)
                else -> stringResource(R.string.atc_usb_unknown, mode ?: 0)
            },
            mode?.let { it == 1 || it == 2 },
        )
        Choices(
            listOf(2 to stringResource(R.string.atc_usb_host_short), 1 to stringResource(R.string.atc_usb_device_short)),
            mode ?: -1,
        ) { m ->
            if (busy) return@Choices
            busy = true
            scope.launch {
                val err = withContext(Dispatchers.IO) { AtcTools.setUsbMode(context, m == 2) }
                if (err == null) mode = m
                status =
                    if (err == null) {
                        done
                    } else if (err == "root") {
                        noRoot
                    } else if (err == "data_role") {
                        notSwitched
                    } else {
                        err
                    }
                busy = false
            }
        }
        status?.let { Hint(it) }
        Hint(stringResource(R.string.atc_usb_hint))
        // The unit's own capability: said by its line, without the reason of the block a second time.
        val hasMtp = unitHas(Capability.MTP)
        var mtp by remember { mutableStateOf(MtpMode.enabled(context)) }
        SwitchRow(stringResource(R.string.atc_mtp_title), mtp && hasMtp, stringResource(R.string.atc_mtp_hint), enabled = hasMtp) { on ->
            mtp = on
            scope.launch(Dispatchers.IO) { MtpMode.setEnabled(context, on) }
        }
    }
}

/** Metazone settings of the ARM2 fast reverse (before Android), then sent to the ARM2. */
@Composable
private fun FastReverseCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var values by remember { mutableStateOf<Map<Int, Int>?>(null) }
    var edited by remember { mutableStateOf<Map<Int, Int>>(emptyMap()) }
    var status by remember { mutableStateOf<String?>(null) }
    var confirmArm2 by remember { mutableStateOf(false) }
    var confirmRear by remember { mutableStateOf(false) }
    var raw by remember { mutableStateOf(false) }
    var formatChanged by remember { mutableStateOf(false) }
    var savedFormat by remember { mutableStateOf(false) }
    val noRoot = stringResource(R.string.atc_no_root)
    val saved = stringResource(R.string.atc_saved)
    val applied = stringResource(R.string.atc_arm2_done)

    fun load() =
        scope.launch {
            when (val r = withContext(Dispatchers.IO) { AtcTools.read(context, Mtz.FAST_REVERSE) }) {
                is AtcTools.Result.Values -> {
                    values = r.values
                    edited = emptyMap()
                    status = null
                }

                is AtcTools.Result.Error -> {
                    status = r.message
                }

                AtcTools.Result.NoRoot -> {
                    status = noRoot
                }
            }
        }
    val has = unitHas(Capability.FAST_REVERSE)
    LaunchedEffect(has) { if (has) load() }

    fun v(a: Int) = edited[a] ?: values?.get(a) ?: 0

    fun set(
        a: Int,
        x: Int,
    ) {
        edited = edited + (a to x)
    }

    Card(stringResource(R.string.atc_fr_title), needs = Capability.FAST_REVERSE) {
        Hint(stringResource(R.string.atc_fr_hint))
        status?.let { StatusLine(it, null) }
        if (has && values != null) {
            BodyText(stringResource(R.string.atc_fr_format))
            val format = CameraFormat.current(values!! + edited)
            Choices(
                listOf(
                    0 to "CVBS",
                    1 to "AHD 720p 25 i/s",
                    2 to "AHD 720p 30 i/s",
                    3 to "AHD 1080p 25 i/s",
                    4 to "AHD 1080p 30 i/s",
                ),
                format ?: -1,
            ) { i ->
                edited = edited + CameraFormat.values(i)
                formatChanged = true
            }
            if (format == null) Hint(stringResource(R.string.atc_fr_format_other))
            Hint(stringResource(R.string.atc_fr_format_hint))
            SwitchRow(stringResource(R.string.atc_fr_raw), raw) { raw = it }
            if (raw) {
                BodyText(stringResource(R.string.atc_fr_source))
                Choices(
                    listOf(
                        1 to "CVBS",
                        2 to stringResource(R.string.atc_fr_source_mipi),
                        3 to stringResource(R.string.atc_fr_source_avm),
                        0 to stringResource(R.string.atc_fr_source_debug),
                    ),
                    v(Mtz.SOURCE),
                ) { set(Mtz.SOURCE, it) }
                val modes = listOf("Auto", "NTSC", "PAL", "720p25", "720p30", "1080p25", "1080p30").mapIndexed { i, l -> i to l }
                BodyText(stringResource(R.string.atc_fr_ahd))
                Choices(modes, v(Mtz.AHD_MODE)) { set(Mtz.AHD_MODE, it) }
                BodyText(stringResource(R.string.atc_fr_avm))
                Choices(modes, v(Mtz.AVM_MODE)) { set(Mtz.AVM_MODE, it) }
            }
            // AHD (sources 2 and 3) uses the MIPI mirror and crop, as Jancar writes them.
            val mipi = v(Mtz.SOURCE) == 2 || v(Mtz.SOURCE) == 3
            val mirrorAddr = if (mipi) Mtz.MIPI_MIRROR else Mtz.CVBS_MIRROR
            val mirror = v(mirrorAddr)
            SwitchRow(stringResource(R.string.rv_mirror), mirror and 1 != 0) { on ->
                set(mirrorAddr, (mirror and 2) or (if (on) 1 else 0))
            }
            SwitchRow(stringResource(R.string.rv_flip), mirror and 2 != 0) { on ->
                set(mirrorAddr, (mirror and 1) or (if (on) 2 else 0))
            }
            BodyText(stringResource(R.string.atc_fr_crop))
            val crop = if (mipi) Mtz.MIPI_CROP else Mtz.CVBS_CROP
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                for ((i, label) in listOf("x", "y", "w", "h").withIndex()) {
                    NumberField(label, v(crop + i), Modifier.weight(1f)) { set(crop + i, it) }
                }
            }
            SwitchRow(stringResource(R.string.atc_fr_sharpness), v(Mtz.SHARPNESS) == 1) { set(Mtz.SHARPNESS, if (it) 1 else 0) }
            SwitchRow(stringResource(R.string.atc_fr_dither), v(Mtz.DITHER) == 1) { set(Mtz.DITHER, if (it) 1 else 0) }
            SwitchRow(stringResource(R.string.atc_fr_fast_avm), v(Mtz.FAST_AVM) == 1) { set(Mtz.FAST_AVM, if (it) 1 else 0) }
            SwitchRow(stringResource(R.string.atc_fr_cvbs_avm), v(Mtz.CVBS_AVM) == 1) { set(Mtz.CVBS_AVM, if (it) 1 else 0) }
            // A second LVDS panel, not VIDEO OUT: on without one, stripes on the screen from the boot logo (29/10).
            SwitchRow(stringResource(R.string.atc_fr_rear_display), v(Mtz.REAR_DISPLAY) == 1) {
                if (it) confirmRear = true else set(Mtz.REAR_DISPLAY, 0)
            }
            Hint(stringResource(R.string.atc_fr_rear_display_hint))
        }
        Actions {
            Pill(stringResource(R.string.atc_reload)) { load() }
            Pill(stringResource(R.string.atc_save), enabled = edited.isNotEmpty()) {
                val changes = edited.filter { (a, x) -> values?.get(a) != x }
                scope.launch {
                    val err = withContext(Dispatchers.IO) { AtcTools.write(context, changes) }
                    if (err == null) {
                        values = values.orEmpty() + changes
                        edited = emptyMap()
                        if (formatChanged) savedFormat = true
                        formatChanged = false
                    }
                    status =
                        if (err == null) {
                            saved
                        } else if (err == "root") {
                            noRoot
                        } else {
                            err
                        }
                }
            }
            Pill(stringResource(R.string.atc_arm2), enabled = values != null && edited.isEmpty()) { confirmArm2 = true }
            if (savedFormat) {
                Pill(stringResource(R.string.atc_reboot)) { scope.launch(Dispatchers.IO) { AtcTools.reboot() } }
            }
        }
        if (savedFormat) Hint(stringResource(R.string.atc_reboot_needed))
    }
    if (confirmRear) {
        CarAlertDialog(
            onDismissRequest = { confirmRear = false },
            title = { Text(stringResource(R.string.atc_fr_rear_display)) },
            text = { DialogText(stringResource(R.string.atc_fr_rear_display_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRear = false
                    set(Mtz.REAR_DISPLAY, 1)
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { confirmRear = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
    if (confirmArm2) {
        CarAlertDialog(
            onDismissRequest = { confirmArm2 = false },
            title = { Text(stringResource(R.string.atc_arm2)) },
            text = { Text(stringResource(R.string.atc_arm2_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmArm2 = false
                    scope.launch {
                        val err = withContext(Dispatchers.IO) { AtcTools.applyArm2(context) }
                        status =
                            if (err == null) {
                                applied
                            } else if (err == "root") {
                                noRoot
                            } else {
                                err
                            }
                    }
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { confirmArm2 = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

@Composable
private fun NumberField(
    label: String,
    value: Int,
    modifier: Modifier,
    onChange: (Int) -> Unit,
) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            text = t.filter { it.isDigit() }.take(5)
            text.toIntOrNull()?.let(onChange)
        },
        singleLine = true,
        label = { Text(label) },
        enabled = LocalControlsEnabled.current,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

@Composable
private fun LogoCard(actions: AppActions) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by AtcLogoState.status
    val info by AtcLogoState.info
    var extra by AtcLogoState.extraRotation
    var confirm by remember { mutableStateOf(false) }
    val has = unitHas(Capability.BOOT_LOGO)
    LaunchedEffect(has) {
        if (has && AtcLogoState.info.value == null) {
            AtcLogoState.info.value = withContext(Dispatchers.IO) { AtcTools.screenInfo(context.applicationContext) }
        }
    }
    val plan = info?.plan(extra)
    Card(stringResource(R.string.atc_logo_title), needs = Capability.BOOT_LOGO) {
        Hint(stringResource(R.string.atc_logo_hint))
        info?.takeIf { has }?.let { i ->
            val panel =
                if (i.mzWidth != null && i.mzHeight != null) "${i.mzWidth}x${i.mzHeight}" else "?"
            val kind =
                when (i.isMipi) {
                    true -> stringResource(R.string.atc_screen_mipi, i.mipiLanes ?: 0, i.mipiClock ?: 0, i.mipiCommands ?: 0)
                    false -> stringResource(R.string.atc_screen_lvds)
                    null -> "?"
                }
            Hint(stringResource(R.string.atc_screen_panel, panel, kind, i.bits ?: 0, i.mzLcmType ?: -1))
            Hint(
                stringResource(
                    R.string.atc_screen_driven,
                    i.kernelMode ?: "?",
                    i.androidSize,
                    i.mzRotation ?: -1,
                    i.propRotation?.toString() ?: "-",
                    i.lcmName ?: "-",
                ),
            )
            Hint(
                i.logo?.let { l ->
                    stringResource(
                        R.string.atc_screen_logo_header,
                        l.mrfVersion.orEmpty(),
                        "${l.logoWidth}x${l.logoHeight}",
                        l.logoBpp,
                        "${l.panelWidth}x${l.panelHeight}",
                        if (l.hasLvdsTable) "LVDS" else "-",
                    )
                } ?: stringResource(R.string.atc_screen_logo_unknown),
            )
            plan?.refused?.let { StatusLine(stringResource(R.string.atc_logo_refused, it), false) }
        }
        status?.let { StatusLine(it.first, it.second) }
        Actions {
            Pill(stringResource(R.string.atc_logo_backup)) {
                AtcLogoState.status.value = context.getString(R.string.atc_working) to null
                scope.launch {
                    val path = withContext(Dispatchers.IO) { AtcTools.backupLogo() }
                    AtcLogoState.status.value =
                        if (path != null) {
                            context.getString(R.string.atc_logo_backup_done, path) to true
                        } else {
                            context.getString(R.string.atc_logo_backup_failed) to false
                        }
                }
            }
            Pill(stringResource(R.string.atc_logo_pick), enabled = info != null && plan?.refused == null) { confirm = true }
        }
        Hint(stringResource(R.string.atc_logo_turn_hint))
        val none = stringResource(R.string.atc_logo_turn_none)
        Choices(listOf(0, 90, 180, 270).map { it to if (it == 0) none else "+$it°" }, extra) { extra = it }
    }
    if (confirm) {
        CarAlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.atc_logo_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.atc_logo_confirm,
                        "${plan?.width ?: 0}x${plan?.height ?: 0}",
                        plan?.rotation ?: 0,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    actions.pickLogo()
                }) { Text(stringResource(R.string.atc_logo_pick)) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

/** Result of the last logo operation, shown by [LogoCard] (the picture is chosen in the activity). */
object AtcLogoState {
    val status = mutableStateOf<Pair<String, Boolean?>?>(null)

    /** Screen and logo partition, read once (root). */
    val info = mutableStateOf<AtcTools.ScreenInfo?>(null)

    /** Extra clockwise turn chosen by the user, added to the MetaZone rotation. */
    val extraRotation = mutableStateOf(0)
}
