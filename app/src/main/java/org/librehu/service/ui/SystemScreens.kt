package org.librehu.service.ui

import androidx.compose.material3.MaterialTheme
import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.librehu.core.mcu.JacDebug
import org.librehu.core.mcu.Mcu
import org.librehu.core.mcu.McuFrame
import org.librehu.core.mcu.McuProfiles
import org.librehu.core.mcu.ProfileException
import org.librehu.core.platform.Capability
import org.librehu.service.LibreHuService
import org.librehu.service.R
import org.librehu.service.ServiceState
import org.librehu.service.config.ServiceConfig
import org.librehu.service.mcu.VendorTakeover
import org.librehu.service.display.DarkMode
import org.librehu.service.display.DisplayController
import org.librehu.service.display.DisplayRotation
import org.librehu.service.display.PanelPicture
import org.librehu.service.mcu.ProfileStore
import org.librehu.service.overlay.OverlayKind
import org.librehu.service.platform.PlatformStore

// --- Display -----------------------------------------------------------------------------------------------------

@Composable
fun DisplayScreen(actions: AppActions) {
    val context = LocalContext.current
    val display = DisplayController.get(context)
    val s by display.settings.collectAsStateWithLifecycle()
    val lights by display.headlights.collectAsStateWithLifecycle()
    val darkAllowed by display.darkModeAllowed.collectAsStateWithLifecycle()
    val brightnessAllowed by display.brightnessAllowed.collectAsStateWithLifecycle()
    Page(stringResource(R.string.tab_display)) {
        Card {
            StatusLine(
                stringResource(
                    when (lights) {
                        true -> R.string.display_lights_on
                        false -> R.string.display_lights_off
                        null -> R.string.display_lights_unknown
                    },
                ),
                lights?.let { !it },
            )
        }
        Card(stringResource(R.string.display_dark)) {
            Choices(
                listOf(
                    DarkMode.UNCHANGED to stringResource(R.string.display_dark_unchanged),
                    DarkMode.LIGHT to stringResource(R.string.display_dark_light),
                    DarkMode.DARK to stringResource(R.string.display_dark_dark),
                    DarkMode.HEADLIGHTS to stringResource(R.string.display_dark_lights),
                ),
                s.darkMode,
            ) { m -> display.update { it.copy(darkMode = m) } }
            Hint(stringResource(R.string.display_dark_hint))
            if (!darkAllowed) Hint(stringResource(R.string.display_dark_denied))
        }
        Card(stringResource(R.string.display_brightness)) {
            SwitchRow(stringResource(R.string.display_dim), s.dimWithHeadlights, stringResource(R.string.display_dim_hint)) { on ->
                display.update { it.copy(dimWithHeadlights = on) }
            }
            SliderRow(stringResource(R.string.display_day), s.dayBrightness, 10..255, {
                "${it * 100 / 255} %"
            }) { v -> display.update { it.copy(dayBrightness = v) } }
            SliderRow(stringResource(R.string.display_night), s.nightBrightness, 10..255, {
                "${it * 100 / 255} %"
            }) { v -> display.update { it.copy(nightBrightness = v) } }
            if (!brightnessAllowed || !display.canWriteSettings()) {
                Hint(stringResource(R.string.display_write_denied))
                Actions { Pill(stringResource(R.string.display_grant), onClick = actions.openWriteSettings) }
            }
        }
        DisplayRotationCard()
        PanelPictureCard()
        LockPanelsCard()
        StatusOsdCard()
        LevelOverlayCard(OverlayKind.BRIGHTNESS) { o ->
            o.show(Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128), 255, force = true)
        }
    }
}

/** Rotation of the picture and of the touch, on the ROMs that read it ([DisplayRotation]); nothing elsewhere. */
@Composable
private fun DisplayRotationCard() {
    val scope = rememberCoroutineScope()
    var rom by remember { mutableStateOf<Int?>(null) }
    var angle by remember { mutableStateOf<Int?>(null) }
    var changed by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            rom = DisplayRotation.romDefault()
            angle = DisplayRotation.next()
        }
    }
    val romAngle = rom ?: return
    Card(stringResource(R.string.display_rotation)) {
        Choices(
            DisplayRotation.ANGLES.map { a -> a to if (a == romAngle) stringResource(R.string.display_rotation_rom, a) else "$a°" },
            angle ?: romAngle,
        ) { a ->
            scope.launch {
                val ok = withContext(Dispatchers.IO) { DisplayRotation.set(a) }
                failed = !ok
                if (ok) {
                    changed = changed || a != angle
                    angle = a
                }
            }
        }
        Hint(stringResource(R.string.display_rotation_hint))
        if (failed) Hint(stringResource(R.string.display_rotation_failed))
        if (changed) {
            Hint(stringResource(R.string.display_rotation_restart_hint))
            Actions {
                Pill(stringResource(R.string.display_rotation_restart)) {
                    scope.launch(Dispatchers.IO) { org.librehu.service.bridge.BridgeTools.reboot("normal") }
                }
            }
        }
    }
}

/** Settings of [PanelPicture], in the order shown. */
private val PANEL_PICTURE =
    listOf(
        "brightness" to R.string.pq_brightness,
        "contrast" to R.string.pq_contrast,
        "hue" to R.string.pq_hue,
        "saturation" to R.string.pq_saturation,
        "sharpness" to R.string.pq_sharpness,
        "skin_h" to R.string.pq_skin_h,
        "skin_s" to R.string.pq_skin_s,
        "grass_h" to R.string.pq_grass_h,
        "grass_s" to R.string.pq_grass_s,
        "sky_h" to R.string.pq_sky_h,
        "sky_s" to R.string.pq_sky_s,
    )

/** Picture of the panel (MediaTek's picture quality engine), what Jancar's com.jancar.tftdisplay set. */
@Composable
private fun PanelPictureCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<PanelPicture.State?>(null) }
    var miraVision by remember { mutableStateOf(false) }
    val has = unitHas(Capability.PICTURE)
    LaunchedEffect(has) {
        if (!has) return@LaunchedEffect
        miraVision = withContext(Dispatchers.IO) { PanelPicture.miraVisionInstalled(context) }
        state = withContext(Dispatchers.IO) { PanelPicture.read(context) }
    }
    Card(stringResource(R.string.pq_title), needs = Capability.PICTURE) {
        when (val s = state) {
            null -> if (has) Hint(stringResource(R.string.pq_reading))
            PanelPicture.State.NoRoot -> Hint(stringResource(R.string.pq_no_root))
            is PanelPicture.State.Error -> Hint(stringResource(R.string.pq_error, s.message))
            is PanelPicture.State.Ready -> {
                for ((key, label) in PANEL_PICTURE) {
                    val v = s.settings[key]?.takeIf { it.range >= 2 } ?: continue
                    SliderRow(stringResource(label), v.index, 0..maxOf(v.range - 1, v.index)) { index ->
                        scope.launch { state = withContext(Dispatchers.IO) { PanelPicture.set(context, key, index) } }
                    }
                }
            }
        }
        Hint(stringResource(R.string.pq_hint))
        Actions {
            if (state is PanelPicture.State.Ready) {
                Pill(stringResource(R.string.pq_original)) {
                    scope.launch { state = withContext(Dispatchers.IO) { PanelPicture.restoreOriginal(context) } }
                }
            }
            if (miraVision) {
                Pill(stringResource(R.string.pq_miravision)) { scope.launch(Dispatchers.IO) { PanelPicture.openMiraVision(context) } }
            }
        }
    }
}

// --- MCU ---------------------------------------------------------------------------------------------------------

@Composable
fun McuScreen(actions: AppActions) {
    val context = LocalContext.current
    val store = ProfileStore.get(context)
    val profiles by store.profiles.collectAsStateWithLifecycle()
    val selected by store.selected.collectAsStateWithLifecycle()
    val link by ServiceState.link.collectAsStateWithLifecycle()
    var forced by remember { mutableStateOf(LibreHuService.prefs(context).getBoolean(LibreHuService.PREF_FORCE, false)) }
    var confirmDelete by remember { mutableStateOf<String?>(null) }
    // Other head units: replacing the maker's service that holds the MCU (QF, FYT, KSW), with its way back.
    val scope = rememberCoroutineScope()
    val current = profiles.firstOrNull { it.id == selected }
    val vendor = current?.vendorPackages.orEmpty()
    var takenOver by remember { mutableStateOf(VendorTakeover.guard(context).packages) }
    var takeoverNote by remember { mutableStateOf<String?>(null) }
    var confirmTakeover by remember { mutableStateOf(false) }
    var takeoverBusy by remember { mutableStateOf(false) }
    val platform = PlatformStore.get(context)
    val port by ServiceState.mcuPort.collectAsStateWithLifecycle()
    val silent = port.silent(link.state)
    Page(stringResource(R.string.tab_mcu)) {
        Card {
            StatusLine(
                if (silent) linkLabel(LibreHuService.Link.NO_MCU) else linkLabel(link.state) + if (link.detail.isNotEmpty()) " — ${link.detail}" else "",
                link.state == LibreHuService.Link.RUNNING && !silent,
            )
            if (link.protocol.isNotEmpty()) Hint(stringResource(R.string.home_protocol, link.protocol))
            SwitchRow(stringResource(R.string.force_start), forced, stringResource(R.string.mcu_force_hint)) { on ->
                forced = on
                LibreHuService
                    .prefs(context)
                    .edit()
                    .putBoolean(LibreHuService.PREF_FORCE, on)
                    .apply()
                actions.restartLink()
            }
            Actions { Pill(stringResource(R.string.restart), onClick = actions.restartLink) }
        }
        McuPortCard(actions.restartLink)
        if (vendor.isNotEmpty() || takenOver.isNotEmpty()) {
            Card(stringResource(R.string.vendor_takeover_title)) {
                if (takenOver.isNotEmpty()) {
                    Hint(stringResource(R.string.vendor_takeover_active, takenOver.joinToString()))
                    Actions {
                        Pill(stringResource(R.string.vendor_restore)) {
                            if (takeoverBusy) return@Pill
                            takeoverBusy = true
                            scope.launch {
                                val back = withContext(Dispatchers.IO) { VendorTakeover.rollBack(context, "user") }
                                takenOver = emptyList()
                                takeoverNote = context.getString(R.string.vendor_restore_done, back.joinToString())
                                takeoverBusy = false
                            }
                        }
                    }
                } else {
                    Hint(stringResource(R.string.vendor_takeover_hint, vendor.joinToString()))
                    Actions { Pill(stringResource(R.string.vendor_takeover)) { confirmTakeover = true } }
                }
                takeoverNote?.let { Hint(it) }
            }
        }
        Card(stringResource(R.string.mcu_profiles)) {
            Hint(stringResource(R.string.mcu_profiles_hint))
            for (p in profiles) {
                val builtIn = store.isBuiltIn(p.id)
                ListRow(
                    p.name,
                    listOfNotNull(
                        p.id,
                        "${p.serial.port} @ ${p.serial.baud}",
                        if (builtIn) stringResource(R.string.mcu_builtin) else null,
                        p.description.ifEmpty { null },
                    ).joinToString("  ·  "),
                    onClick = { store.select(p.id) },
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(
                            stringResource(
                                if (p.id ==
                                    selected
                                ) {
                                    R.string.mcu_selected
                                } else {
                                    R.string.mcu_select
                                },
                            ),
                            selected = p.id == selected,
                        ) { store.select(p.id) }
                        IconKey(Icons.Default.FileUpload, stringResource(R.string.can_export)) { actions.exportProfile(p.id) }
                        if (!builtIn) Pill(stringResource(R.string.mcu_delete)) { confirmDelete = p.id }
                    }
                }
            }
            Actions {
                Pill(stringResource(R.string.mcu_import), icon = Icons.Default.FileDownload, onClick = actions.importProfile)
                if (selected != link.protocolId(profiles)) Pill(stringResource(R.string.mcu_apply), onClick = actions.restartLink)
            }
        }
    }
    if (confirmTakeover && current != null) {
        CarAlertDialog(
            onDismissRequest = { confirmTakeover = false },
            title = { Text(stringResource(R.string.vendor_takeover)) },
            text = { DialogText(stringResource(R.string.vendor_takeover_confirm, vendor.joinToString())) },
            confirmButton = {
                TextButton(onClick = {
                    confirmTakeover = false
                    if (takeoverBusy) return@TextButton
                    takeoverBusy = true
                    scope.launch {
                        val held =
                            platform.mcuPort.value ?: McuProfiles.protocolFor(current).serialFor(VendorTakeover::systemProperty).port
                        val error = withContext(Dispatchers.IO) { VendorTakeover.takeOver(context, vendor, held) }
                        takeoverBusy = false
                        if (error == null) {
                            takenOver = vendor
                            takeoverNote = null
                            actions.restartLink()
                        } else {
                            takeoverNote = context.getString(R.string.vendor_proof_failed, error)
                        }
                    }
                }) { Text(stringResource(R.string.vendor_takeover)) }
            },
            dismissButton = { TextButton(onClick = { confirmTakeover = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
    confirmDelete?.let { id ->
        CarAlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.mcu_delete)) },
            text = { Text(id) },
            confirmButton = {
                TextButton(onClick = {
                    store.delete(id)
                    confirmDelete = null
                }) { Text(stringResource(R.string.mcu_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

/** Id of the profile the running link uses (matched by name), to offer "apply" after another choice. */
private fun ServiceState.Link.protocolId(profiles: List<org.librehu.core.mcu.McuProfile>): String? =
    profiles
        .firstOrNull {
            it.name ==
                protocol
        }?.id

/** Imports a profile file; returns the message to show. */
fun importProfile(
    context: Context,
    uri: android.net.Uri,
): String =
    try {
        val p = ProfileStore.get(context).import(uri)
        context.getString(R.string.mcu_imported, p.name)
    } catch (e: ProfileException) {
        context.getString(R.string.mcu_import_error, e.message)
    } catch (e: Exception) {
        context.getString(R.string.mcu_import_error, e.message ?: e.javaClass.simpleName)
    }

fun exportProfile(
    context: Context,
    id: String,
    uri: android.net.Uri,
): String =
    try {
        ProfileStore.get(context).export(id, uri)
        context.getString(R.string.mcu_exported)
    } catch (e: Exception) {
        context.getString(R.string.mcu_import_error, e.message ?: e.javaClass.simpleName)
    }

fun profileFileName(id: String) = "$id.${McuProfiles.FILE_EXTENSION}"

// --- Diagnostics -------------------------------------------------------------------------------------------------

@Composable
fun DiagScreen(
    client: ServiceClient,
    actions: AppActions,
) {
    val link by ServiceState.link.collectAsStateWithLifecycle()
    val v by ServiceState.vehicle.collectAsStateWithLifecycle()
    val traffic by ServiceState.traffic.collectAsStateWithLifecycle()
    val log by ServiceState.log.collectAsStateWithLifecycle()
    var paused by remember { mutableStateOf(ServiceState.trafficPaused) }
    var raw by remember { mutableStateOf("") }
    var rawError by remember { mutableStateOf(false) }
    var hideAcks by remember { mutableStateOf(ServiceState.hideAcks) }
    val jancar by rememberUpdatedState(link.jancar)
    val sender = rememberMcuSender(client) { jancar }
    val running = link.state == LibreHuService.Link.RUNNING
    val boardId =
        remember {
            runCatching {
                java.io
                    .File(JacDebug.BOARD_ID_NODE)
                    .readText()
                    .trim()
            }.getOrNull()
        }
    // The running service's own reading of the board: the AC8227L boards do not follow the AC8257 table.
    val board = remember(client.api, link.state) { runCatching { client.api?.boardInfo }.getOrNull() }
    Page(stringResource(R.string.tab_diag)) {
        AccessCard()
        Card(stringResource(R.string.diag_state)) {
            BodyText(
                listOf(
                    "link=${link.state} ${link.detail}",
                    "protocol=${link.protocol}",
                    "api=${client.api != null} bt=${client.bt != null}",
                    "board=${boardId ?: "? (adc ${org.librehu.core.unit.BoardProfiles.readBoardAdc() ?: "-"})"} " +
                        "audio=${board?.getString("chip")?.ifEmpty { null } ?: "?"} platform=${board?.getString("platform")?.ifEmpty { null } ?: "?"}",
                    "vehicle=$v",
                ).joinToString("\n"),
                mono = true,
            )
            Actions { Pill(stringResource(R.string.restart), onClick = actions.restartLink) }
        }
        Card(stringResource(R.string.diag_send)) {
            Hint(stringResource(R.string.diag_send_hint))
            OutlinedTextField(value = raw, onValueChange = {
                raw = it
                rawError = false
            }, singleLine = true, isError = rawError, label = { Text("F0 0A 00") })
            val parsed = remember(raw) { runCatching { McuProfiles.template(raw, emptyMap(), ByteArray(0)) }.getOrNull() }
            if (parsed != null) {
                val tag =
                    when (sender.risk(parsed)) {
                        JacDebug.Risk.BLOCKED -> "  —  " + stringResource(R.string.diag_blocked_tag)
                        JacDebug.Risk.CONFIRM -> "  —  " + stringResource(R.string.diag_confirm_tag)
                        JacDebug.Risk.NONE -> ""
                    }
                val meaning = if (link.jancar) "   " + JacDebug.describe(parsed, false) else ""
                BodyText(stringResource(R.string.diag_preview, sender.wire(parsed) + meaning + tag), mono = true)
            }
            Actions {
                Pill(stringResource(R.string.diag_send_button), enabled = running) {
                    if (parsed == null) rawError = true else sender.send(parsed)
                }
            }
            if (link.jancar) {
                Hint(stringResource(R.string.diag_queries))
                Actions {
                    for (q in JacDebug.QUERIES) {
                        Pill(JacDebug.nameFromMcu(q) + " ?", enabled = running) { sender.send(Mcu.query(q)) }
                    }
                    Pill("OPTION ?", enabled = running) { sender.send(McuFrame.of(Mcu.CMD_QUERY, Mcu.CMD_CONFIG, JacDebug.CFG_OPTION)) }
                }
            }
        }
        Card(stringResource(R.string.section_traffic)) {
            Actions {
                Pill(stringResource(if (paused) R.string.diag_resume else R.string.diag_pause), selected = paused) {
                    paused = !paused
                    ServiceState.trafficPaused = paused
                }
                Pill(stringResource(R.string.diag_clear)) { ServiceState.clearTraffic() }
                Pill(stringResource(R.string.diag_export), icon = Icons.Default.FileUpload, onClick = actions.exportLog)
            }
            if (link.jancar) {
                SwitchRow(stringResource(R.string.diag_hide_ack), hideAcks) { on ->
                    hideAcks = on
                    ServiceState.hideAcks = on
                }
            }
            BodyText(traffic.take(80).joinToString("\n").ifEmpty { "—" }, mono = true)
        }
        Card(stringResource(R.string.diag_log)) {
            BodyText(log.take(80).joinToString("\n").ifEmpty { "—" }, mono = true)
        }
    }
    McuSenderDialogs(sender)
}

/** MCU watchdog: disarm frame after each PC_READY, toast at start; the config file can impose both. */
@Composable
internal fun WatchdogCard() {
    val context = LocalContext.current
    var w by remember { mutableStateOf(ServiceConfig.watchdog(context)) }
    var confirmReset by remember { mutableStateOf(false) }
    val link by ServiceState.link.collectAsStateWithLifecycle()
    Card(stringResource(R.string.watchdog_title)) {
        Hint(stringResource(R.string.watchdog_hint))
        val hub = unitHas(Capability.USB_HUB_RESET)
        NeedsUnit(Capability.MCU_WATCHDOG) {
            val lockedDisarm = ServiceConfig.KEY_DISARM in w.fromFile
            SwitchRow(
                stringResource(R.string.watchdog_disarm),
                w.disarm,
                if (lockedDisarm) {
                    stringResource(
                        R.string.watchdog_from_file,
                        w.file.orEmpty(),
                    )
                } else {
                    stringResource(R.string.watchdog_disarm_hint)
                },
                enabled = !lockedDisarm,
            ) { on ->
                ServiceConfig.setDisarm(context, on)
                w = ServiceConfig.watchdog(context)
            }
            val lockedToast = ServiceConfig.KEY_TOAST in w.fromFile
            SwitchRow(
                stringResource(R.string.watchdog_toast),
                w.toast,
                if (lockedToast) stringResource(R.string.watchdog_from_file, w.file.orEmpty()) else null,
                enabled = !lockedToast,
            ) { on ->
                ServiceConfig.setToast(context, on)
                w = ServiceConfig.watchdog(context)
            }
            if (w.frame != null) Hint(stringResource(R.string.watchdog_custom_frame, w.frame.toString()))
            Hint(stringResource(R.string.watchdog_file_hint))
            Actions {
                Pill(stringResource(R.string.watchdog_reload)) { w = ServiceConfig.watchdog(context) }
                Pill(stringResource(R.string.mcu_reset_soc), enabled = link.state == LibreHuService.Link.RUNNING) { confirmReset = true }
            }
        }
        Actions {
            Pill(stringResource(R.string.usb_hub_reset), enabled = hub && link.state == LibreHuService.Link.RUNNING) {
                LibreHuService.resetUsbHub(context)
            }
            Pill(stringResource(R.string.safe_shutdown)) {
                context.startForegroundService(
                    android.content.Intent(context, LibreHuService::class.java).setAction(LibreHuService.ACTION_SAFE_SHUTDOWN),
                )
            }
        }
    }
    if (confirmReset) {
        CarAlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.mcu_reset_soc)) },
            text = { DialogText(stringResource(R.string.mcu_reset_soc_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    LibreHuService.resetSoc(context)
                }) { Text(stringResource(R.string.mcu_reset_soc)) }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

/** The service kept running whatever stops it ([org.librehu.service.power.Keepalive]): switch and what protects it now. */
@Composable
internal fun KeepaliveCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<org.librehu.service.power.Keepalive.Status?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        status = withContext(Dispatchers.IO) { org.librehu.service.power.Keepalive.status(context) }
    }
    Card(stringResource(R.string.keepalive_title)) {
        Hint(stringResource(R.string.keepalive_hint))
        val on = status?.enabled ?: org.librehu.service.power.Keepalive.enabled(context)
        SwitchRow(stringResource(R.string.keepalive_switch), on, enabled = !busy) { v ->
            busy = true
            scope.launch {
                status =
                    withContext(Dispatchers.IO) {
                        org.librehu.service.power.Keepalive.setEnabled(context, v)
                        org.librehu.service.power.Keepalive.status(context)
                    }
                busy = false
            }
        }
        status?.let { st ->
            fun yes(b: Boolean) = context.getString(if (b) R.string.keepalive_yes else R.string.keepalive_no)
            BodyText(stringResource(R.string.keepalive_state, yes(st.guard), yes(st.bootScript), yes(st.persistent)))
            if (!st.root) Hint(stringResource(R.string.keepalive_no_root))
        }
    }
}

/** Apps using the service's API: LibreHU ones allowed automatically, others allowed or denied here. */
@Composable
internal fun AccessCard() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val access =
        org.librehu.service.ServiceAccess
            .get(context)
    val entries by access.entries.collectAsStateWithLifecycle()
    Card(stringResource(R.string.access_title)) {
        Hint(stringResource(R.string.access_hint))
        if (entries.isEmpty()) Hint(stringResource(R.string.access_none))
        for (e in entries) {
            val auto =
                org.librehu.service.ServiceAccess
                    .isLibreHu(e.pkg)
            ListRow(
                e.label,
                e.pkg + "  ·  " +
                    stringResource(
                        when {
                            auto -> R.string.access_auto
                            e.decision == org.librehu.service.ServiceAccess.Decision.ALLOWED -> R.string.access_allowed
                            e.decision == org.librehu.service.ServiceAccess.Decision.DENIED -> R.string.access_denied
                            else -> R.string.access_pending
                        },
                    ),
            ) {
                if (!auto) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(
                            stringResource(R.string.access_allow),
                            selected = e.decision == org.librehu.service.ServiceAccess.Decision.ALLOWED,
                        ) { access.set(e.pkg, org.librehu.service.ServiceAccess.Decision.ALLOWED) }
                        Pill(
                            stringResource(R.string.access_deny),
                            selected = e.decision == org.librehu.service.ServiceAccess.Decision.DENIED,
                        ) { access.set(e.pkg, org.librehu.service.ServiceAccess.Decision.DENIED) }
                    }
                }
            }
        }
    }
}

/** Engine-start delay and what happens once the ignition is off (standby, power off). */
@Composable
internal fun StandbyCard() {
    val standby =
        org.librehu.service.power.Standby
            .get(LocalContext.current)
    val s by standby.settings.collectAsStateWithLifecycle()
    Card(stringResource(R.string.standby_title), needs = Capability.MCU_LINK) {
        SliderRow(
            stringResource(R.string.standby_acc_delay),
            s.accOffDelaySec,
            0..org.librehu.service.power.StandbySettings.MAX_ACC_OFF_DELAY_SEC,
            { if (it == 0) "0" else "$it s" },
        ) { v -> standby.update { it.copy(accOffDelaySec = v) } }
        Hint(stringResource(R.string.standby_acc_delay_hint))
        Gap()
        // The shutdown is the MCU's timer at 0: nothing is sent to a MCU without it.
        val timer = unitLacks(Capability.STANDBY_TIMER)
        Choices(
            listOf(
                org.librehu.service.power.StandbyMode.OFF to stringResource(R.string.standby_mode_off),
                org.librehu.service.power.StandbyMode.SLEEP to stringResource(R.string.standby_mode_sleep),
                org.librehu.service.power.StandbyMode.SHUTDOWN to stringResource(R.string.standby_mode_shutdown),
            ),
            s.mode,
            absent = if (timer == null) emptySet() else setOf(org.librehu.service.power.StandbyMode.SHUTDOWN),
        ) { m -> standby.update { it.copy(mode = m) } }
        if (timer != null) AbsentLine(stringResource(R.string.standby_mode_shutdown) + " — " + timer)
        Hint(
            stringResource(
                when (s.mode) {
                    org.librehu.service.power.StandbyMode.OFF -> R.string.standby_mode_off_hint
                    org.librehu.service.power.StandbyMode.SLEEP -> R.string.standby_mode_sleep_hint
                    org.librehu.service.power.StandbyMode.SHUTDOWN -> R.string.standby_mode_shutdown_hint
                },
            ),
        )
        if (s.mode == org.librehu.service.power.StandbyMode.SLEEP) {
            Gap()
            NeedsUnit(Capability.STANDBY_TIMER) {
                BodyText(stringResource(R.string.standby_max))
                Choices(
                    org.librehu.service.power.StandbySettings.HOURS_CHOICES.map { h ->
                        h to if (h % 24 == 0) stringResource(R.string.standby_days, h / 24) else "$h h"
                    },
                    s.maxHours,
                ) { h -> standby.update { it.copy(maxHours = h) } }
                Hint(stringResource(R.string.standby_max_hint, s.mcuUnits))
            }
            SwitchRow(stringResource(R.string.standby_radios), s.radiosOff, stringResource(R.string.standby_radios_hint)) { on ->
                standby.update { it.copy(radiosOff = on) }
            }
        }
        if (s.mode != org.librehu.service.power.StandbyMode.OFF) {
            SwitchRow(stringResource(R.string.standby_media), s.resumeMedia) { on -> standby.update { it.copy(resumeMedia = on) } }
        }
    }
}

/**
 * Standby journal ([org.librehu.service.power.StandbyJournal]): its last lines, a suspend test with the ignition on,
 * export and clear. The journal survives the MCU cutting the SoC.
 */
@Composable
internal fun StandbyJournalCard() {
    val context = LocalContext.current
    val standby =
        org.librehu.service.power.Standby
            .get(context)
    var lines by remember { mutableStateOf(standby.journal.tail(JOURNAL_LINES)) }
    // Kept up to date while shown (a test writes as it goes).
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            lines = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { standby.journal.tail(JOURNAL_LINES) }
            kotlinx.coroutines.delay(2000)
        }
    }
    val export =
        androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts
                .CreateDocument("text/plain"),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            val ok =
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(standby.journal.read().toByteArray()) } != null
                }.getOrDefault(false)
            android.widget.Toast
                .makeText(context, if (ok) R.string.diag_exported else R.string.standby_journal_export_failed, android.widget.Toast.LENGTH_SHORT)
                .show()
        }
    Card(stringResource(R.string.standby_journal)) {
        Hint(stringResource(R.string.standby_journal_hint))
        Actions {
            Pill(stringResource(R.string.diag_export), icon = Icons.Default.FileUpload) {
                val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(java.util.Date())
                export.launch("librehu-standby-$stamp.log")
            }
            Pill(stringResource(R.string.standby_journal_clear), icon = Icons.Default.Delete) {
                standby.journal.clear()
                lines = emptyList()
            }
        }
        Hint(stringResource(R.string.standby_test_off))
        if (lines.isEmpty()) {
            Hint(stringResource(R.string.standby_journal_empty))
        } else {
            Text(
                lines.joinToString("\n"),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            )
        }
    }
}

private const val JOURNAL_LINES = 14

/** LibreHU apps started at boot (their boot receivers), each can be turned off (root). */
@Composable
internal fun BootAppsCard() {
    val context = LocalContext.current
    var apps by remember {
        mutableStateOf(
            org.librehu.service.power.BootApps
                .list(context),
        )
    }
    var message by remember { mutableStateOf("") }
    Card(stringResource(R.string.boot_apps)) {
        Hint(stringResource(R.string.boot_apps_hint))
        if (apps.isEmpty()) Hint(stringResource(R.string.boot_apps_none))
        for (a in apps) {
            SwitchRow(a.label, a.enabled, a.pkg) { on ->
                Thread {
                    val ok =
                        org.librehu.service.power.BootApps
                            .set(a, on)
                    message = if (ok) "" else context.getString(R.string.boot_apps_failed)
                    apps =
                        org.librehu.service.power.BootApps
                            .list(context)
                }.start()
            }
        }
        var early by remember {
            mutableStateOf(
                org.librehu.service.power.EarlyStart
                    .enabled(context),
            )
        }
        SwitchRow(
            stringResource(
                R.string.boot_early,
                org.librehu.service.power.EarlyStart.APPS
                    .joinToString { it.second },
            ),
            early,
            stringResource(R.string.boot_early_hint),
        ) { on ->
            org.librehu.service.power.EarlyStart
                .setEnabled(context, on)
            early = on
        }
        if (message.isNotEmpty()) Hint(message)
    }
}

/** Data directories left to an old uid (an app crashing at each start): checked and given back (root). */
@Composable
internal fun AppDataCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val noRoot = stringResource(R.string.atc_no_root)
    Card(stringResource(R.string.app_data_title)) {
        Hint(stringResource(R.string.app_data_hint))
        Actions {
            Pill(stringResource(R.string.app_data_check), enabled = !busy) {
                busy = true
                scope.launch {
                    message =
                        withContext(Dispatchers.IO) {
                            val repair = org.librehu.service.power.AppDataRepair
                            val issues = repair.scan(context)
                            when {
                                issues == null -> noRoot
                                issues.isEmpty() -> context.getString(R.string.app_data_ok)
                                else -> context.getString(R.string.app_data_fixed, repair.repair(context, issues).joinToString())
                            }
                        }
                    busy = false
                }
            }
        }
        if (message.isNotEmpty()) Hint(message)
    }
}
