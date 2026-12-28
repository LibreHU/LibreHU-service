package org.librehu.service.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.librehu.core.can.WheelKeySpec
import org.librehu.core.platform.Capability
import org.librehu.core.touch.TouchAction
import org.librehu.core.touch.ZoneAction
import org.librehu.service.R
import org.librehu.service.can.CanBoxTalk
import org.librehu.service.can.CanMonitor
import org.librehu.service.can.CanVehicleStore
import org.librehu.service.can.CanWheelKeys
import org.librehu.service.platform.McuPortAccess
import org.librehu.service.platform.PlatformStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * CAN box messages: car profile (decoding), decoded values, one line per command (changed bytes highlighted, decoded
 * when the profile knows it), then the stream.
 */
@Composable
fun CanScreen(actions: AppActions) {
    val context = LocalContext.current
    val store = CanVehicleStore.get(context)
    val vehicles by store.vehicles.collectAsStateWithLifecycle()
    val selected by store.selected.collectAsStateWithLifecycle()
    val missing by store.missing.collectAsStateWithLifecycle()
    val fetch by store.fetch.collectAsStateWithLifecycle()
    val packs by store.packs.collectAsStateWithLifecycle()
    val values by CanMonitor.values.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf<String?>(null) }
    val byCmd by CanMonitor.byCmd.collectAsStateWithLifecycle()
    val lines by CanMonitor.lines.collectAsStateWithLifecycle()
    val raw by CanMonitor.rawBytes.collectAsStateWithLifecycle()
    var paused by remember { mutableStateOf(CanMonitor.paused) }
    var message by remember { mutableStateOf("") }
    val time = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.US) }
    Page(stringResource(R.string.tab_can)) {
        Card {
            Hint(stringResource(R.string.can_hint))
            BodyText(stringResource(R.string.can_counts, raw, byCmd.values.sumOf { it.count }, CanMonitor.skipped))
            Actions {
                Pill(stringResource(if (paused) R.string.diag_resume else R.string.diag_pause), selected = paused) {
                    paused = !paused
                    CanMonitor.paused = paused
                }
                Pill(stringResource(R.string.diag_clear)) { CanMonitor.clear() }
                Pill(stringResource(R.string.can_export)) {
                    val f = CanMonitor.export(context)
                    message =
                        if (f != null) context.getString(R.string.can_exported, f.path) else context.getString(R.string.can_export_failed)
                }
            }
            if (message.isNotEmpty()) Hint(message)
        }
        Card(stringResource(R.string.can_vehicle)) {
            Hint(stringResource(R.string.can_vehicle_hint))
            missing?.let { id ->
                Hint(stringResource(R.string.can_missing, id))
                when (val f = fetch) {
                    is CanVehicleStore.Fetch.Running -> BodyText(stringResource(R.string.can_missing_running))
                    is CanVehicleStore.Fetch.Failed -> Hint(stringResource(R.string.can_missing_failed, f.why))
                    null -> {}
                }
                Actions {
                    Pill(stringResource(R.string.can_missing_retry), selected = true, enabled = fetch !is CanVehicleStore.Fetch.Running) { store.fetchMissing() }
                }
            }
            for (v in vehicles) {
                val builtIn = store.isBuiltIn(v.id)
                val pack = packs.values.firstOrNull { p -> p.profiles.any { it.id == v.id } }
                ListRow(
                    v.name,
                    listOfNotNull(
                        v.id,
                        v.family.name + (v.baud?.let { " · $it bit/s" } ?: ""),
                        stringResource(R.string.can_vehicle_messages, v.messages.values.count { it.signals.isNotEmpty() }),
                        when {
                            v.boxType != null -> stringResource(R.string.can_generic)
                            pack != null -> stringResource(R.string.can_from_pack, pack.name)
                            else -> null
                        },
                        v.description.ifEmpty { null },
                    ).joinToString("  ·  "),
                    onClick = { store.select(v.id) },
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(
                            stringResource(if (v.id == selected) R.string.mcu_selected else R.string.mcu_select),
                            selected = v.id == selected,
                        ) { store.select(v.id) }
                        IconKey(Icons.Default.FileUpload, stringResource(R.string.can_export)) { actions.exportCanVehicle(v.id) }
                        if (!builtIn) Pill(stringResource(R.string.mcu_delete)) { confirmDelete = v.id }
                    }
                }
            }
            Actions { Pill(stringResource(R.string.mcu_import), icon = Icons.Default.FileDownload, onClick = actions.importCanVehicle) }
            CanVariantRow(store)
        }
        CanPacksCard()
        CanBoxPortCard()
        CarSourcesCard()
        CanBoxTalkCard()
        CanWheelKeysCard()
        CanTwrpCard()
        Card(stringResource(R.string.can_values)) {
            if (values.isEmpty()) Hint(stringResource(R.string.can_values_none))
            for ((message, list) in values.values.groupBy { it.message }) {
                Text(message, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                val flags = list.filter { it.flag != null }
                if (flags.isNotEmpty()) {
                    BodyText(flags.joinToString("   ") { (if (it.flag == true) "● " else "○ ") + it.label })
                }
                for (v in list.filter { it.flag == null }) {
                    Row {
                        Text(v.label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text(v.display(), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        Card(stringResource(R.string.can_by_command)) {
            if (byCmd.isEmpty()) Hint(stringResource(R.string.can_none))
            for (e in byCmd.values.sortedBy { it.cmd }) {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) { append("%02X".format(e.cmd)) }
                        append("  ×${e.count}  ")
                        e.data.forEachIndexed { i, b ->
                            if (i > 0) append(' ')
                            val hex = "%02X".format(b.toInt() and 0xFF)
                            if (i in e.changed) withStyle(SpanStyle(color = Color(0xFFFFB74D))) { append(hex) } else append(hex)
                        }
                        if (!e.checksumOk) withStyle(SpanStyle(color = Color(0xFFF44336))) { append("  CS!") }
                    },
                    color = MaterialTheme.colorScheme.onSurface,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                )
                e.text?.let { Row { Hint("   $it") } }
            }
        }
        Card(stringResource(R.string.can_stream)) {
            BodyText(
                lines.take(60).joinToString("\n") { "${time.format(Date(it.at))}  ${it.frame}" }.ifEmpty { "—" },
                mono = true,
            )
        }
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

/** Imports a car profile file; returns the message to show. */
fun importCanVehicle(
    context: Context,
    uri: android.net.Uri,
): String =
    try {
        val v = CanVehicleStore.get(context).import(uri)
        context.getString(R.string.mcu_imported, v.name)
    } catch (e: Exception) {
        context.getString(R.string.mcu_import_error, e.message ?: e.javaClass.simpleName)
    }

fun exportCanVehicle(
    context: Context,
    id: String,
    uri: android.net.Uri,
): String =
    try {
        CanVehicleStore.get(context).export(id, uri)
        context.getString(R.string.mcu_exported)
    } catch (e: Exception) {
        context.getString(R.string.mcu_import_error, e.message ?: e.javaClass.simpleName)
    }

/** Steering wheel keys of the CAN box → actions (same list as the touch keys). */
/** The car of the selected profile, when it covers several (the car type its box needs): shown and changed. */
@Composable
internal fun CanVariantRow(store: CanVehicleStore) {
    val selected by store.selected.collectAsStateWithLifecycle()
    val variant by store.variant.collectAsStateWithLifecycle()
    val profile = remember(selected) { store.profile() }
    if (profile.variants.isEmpty()) return
    var choosing by remember { mutableStateOf(false) }
    // A profile with no car type of its own sends none until a car is chosen.
    val defaultLabel = stringResource(if (profile.link.send.any { it.data.isEmpty() }) R.string.can_variant_none else R.string.can_variant_default)
    ListRow(
        stringResource(R.string.can_variant, variant ?: defaultLabel),
        stringResource(R.string.can_variant_hint, profile.variants.size),
        onClick = { choosing = true },
    ) { Pill(stringResource(R.string.can_keys_change)) { choosing = true } }
    if (choosing) {
        CanVariantDialog(profile.variants.map { it.name }, variant, defaultLabel, onDismiss = { choosing = false }) {
            store.selectVariant(it)
            choosing = false
        }
    }
}

/** The profile's cars, searchable; the default (none chosen) first. */
@Composable
internal fun CanVariantDialog(
    names: List<String>,
    chosen: String?,
    defaultLabel: String,
    onDismiss: () -> Unit,
    onChoose: (String?) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val shown = remember(query) { names.filter { query.isBlank() || SettingsIndex.normalise(it).contains(SettingsIndex.normalise(query.trim())) } }
    CarAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.can_variant_title)) },
        text = {
            androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SearchField(query, { query = it }, hint = stringResource(R.string.can_variant_search))
                val check: @Composable (Boolean) -> Unit = { on ->
                    if (on) androidx.compose.material3.Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                }
                androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    if (query.isBlank()) {
                        item { ListRow(defaultLabel, onClick = { onChoose(null) }) { check(chosen == null) } }
                    }
                    items(shown.size) { i -> ListRow(shown[i], onClick = { onChoose(shown[i]) }) { check(shown[i] == chosen) } }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

/** The service's answers to the box: on / off, acknowledgements sent, the profile's messages, the box's acknowledgements. */
/** How the box is reached: the MCU (this head unit), or USB, Bluetooth, a serial port (other head units, other MCUs). */
@Composable
internal fun CanBoxPortCard() {
    val context = LocalContext.current
    val s by org.librehu.service.can.CanBoxPorts.settings.collectAsStateWithLifecycle()
    val st by org.librehu.service.can.CanBoxPorts.status.collectAsStateWithLifecycle()
    val kinds = org.librehu.service.can.CanBoxPorts.Kind.entries
    val labels = listOf(R.string.can_port_mcu, R.string.can_port_usb, R.string.can_port_bt, R.string.can_port_serial).map { stringResource(it) }
    Card(stringResource(R.string.can_port)) {
        Hint(stringResource(R.string.can_port_hint))
        Choices(kinds.zip(labels), s.kind) { org.librehu.service.can.CanBoxPorts.set(s.copy(kind = it)) }
        if (s.kind == org.librehu.service.can.CanBoxPorts.Kind.MCU) unitLacks(Capability.MCU_LINK)?.let { AbsentLine(it) }
        when (s.kind) {
            org.librehu.service.can.CanBoxPorts.Kind.USB -> {
                val list = remember { runCatching { org.librehu.service.can.CanBoxPorts.usbAdapters(context) }.getOrDefault(emptyMap()) }
                if (list.isEmpty()) Hint(stringResource(R.string.can_port_none_usb))
                Choices(list.entries.map { it.key to it.value }, s.usbDevice) { org.librehu.service.can.CanBoxPorts.set(s.copy(usbDevice = it)) }
            }
            org.librehu.service.can.CanBoxPorts.Kind.BLUETOOTH -> {
                val list = remember { org.librehu.service.can.CanBoxPorts.pairedDevices() }
                if (list.isEmpty()) Hint(stringResource(R.string.can_port_none_bt))
                Choices(list.entries.map { it.key to it.value }, s.btAddress) { org.librehu.service.can.CanBoxPorts.set(s.copy(btAddress = it)) }
            }
            org.librehu.service.can.CanBoxPorts.Kind.SERIAL -> {
                val list by produceState(emptyList<String>()) { value = withContext(Dispatchers.IO) { McuPortAccess.list().sorted() } }
                Choices((list + s.serialPath).filter { it.isNotEmpty() }.distinct().map { it to it.removePrefix("/dev/") }, s.serialPath) {
                    org.librehu.service.can.CanBoxPorts.set(s.copy(serialPath = it))
                }
            }
            else -> {}
        }
        st.open?.let { Hint(stringResource(R.string.can_port_open, it)) }
        st.problem?.let { Hint("⚠ $it") }
    }
}

@Composable
internal fun CanBoxTalkCard() {
    val enabled by CanBoxTalk.enabled.collectAsStateWithLifecycle()
    val st by CanBoxTalk.status.collectAsStateWithLifecycle()
    val time = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    Card(stringResource(R.string.can_talk)) {
        Hint(stringResource(R.string.can_talk_hint))
        SwitchRow(stringResource(R.string.can_talk_enable), enabled) { CanBoxTalk.setEnabled(it) }
        if (enabled && !st.running) Hint(stringResource(R.string.can_talk_idle))
        if (enabled && st.running) {
            Hint(stringResource(R.string.can_talk_acks, st.acks))
            for ((name, v) in st.sent) Hint(stringResource(R.string.can_talk_sent, name, v.first, time.format(Date(v.second))))
            if (st.acked.isNotEmpty()) {
                Hint(stringResource(R.string.can_talk_acked, st.acked.sorted().joinToString { "0x%02X".format(it) }))
            } else if (st.requests == 0) {
                Hint(stringResource(R.string.can_talk_no_ack))
            }
            // Some boxes never acknowledge (Hiworld LNP002): an answer to a request shows that the box hears us.
            if (st.requests > 0) {
                Hint(
                    if (st.answers > 0) {
                        stringResource(R.string.can_talk_answers, st.answers, st.requests)
                    } else {
                        stringResource(R.string.can_talk_no_answer, st.requests)
                    },
                )
            }
        }
    }
}

@Composable
fun CanWheelKeysCard() {
    val context = LocalContext.current
    val keys = CanWheelKeys.get(context)
    val enabled by keys.enabled.collectAsStateWithLifecycle()
    val mapping by keys.mapping.collectAsStateWithLifecycle()
    val last by keys.lastKey.collectAsStateWithLifecycle()
    val seen by keys.seen.collectAsStateWithLifecycle()
    val claims by keys.claims.collectAsStateWithLifecycle()
    val longs by keys.longMapping.collectAsStateWithLifecycle()
    val raw by keys.lastRaw.collectAsStateWithLifecycle()
    val timeline by keys.lastTimeline.collectAsStateWithLifecycle()
    var ignoreS by remember { mutableStateOf(keys.ignoreAfterOnS()) }
    var longMs by remember { mutableStateOf(keys.longMs()) }
    var editing by remember { mutableStateOf<Int?>(null) }
    var learn by remember { mutableStateOf(false) }
    Card(stringResource(R.string.can_keys)) {
        Hint(stringResource(R.string.can_keys_hint))
        SwitchRow(stringResource(R.string.can_keys_enable), enabled) { keys.setEnabled(it) }
        Actions { Pill(stringResource(R.string.can_keys_learn), selected = learn) { learn = true } }
        val claimed = claims.values.flatten().count { it.startsWith("can:") }
        if (claimed > 0) Hint(stringResource(R.string.can_keys_claimed, claimed))
        Hint(last?.let { stringResource(R.string.can_keys_last, it, keyName(it)) } ?: stringResource(R.string.can_keys_none))
        raw?.let { Hint(stringResource(R.string.can_keys_raw, it)) }
        SliderRow(stringResource(R.string.can_keys_ignore), ignoreS, 0..15, { if (it == 0) "—" else "$it s" }) {
            ignoreS = it
            keys.setIgnoreAfterOnS(it)
        }
        Hint(stringResource(R.string.can_keys_ignore_hint))
        SliderRow(
            stringResource(R.string.can_keys_long_ms),
            longMs / 100,
            CanWheelKeys.MIN_LONG_MS / 100..CanWheelKeys.MAX_LONG_MS / 100,
            { "${it * 100} ms" },
        ) {
            longMs = it * 100
            keys.setLongMs(it * 100)
        }
        Hint(stringResource(R.string.can_keys_long_ms_hint))
        timeline?.let { Hint(stringResource(R.string.can_keys_timeline, it)) }
        for (code in (mapping.keys + seen).sorted()) {
            val a = mapping[code] ?: ZoneAction()
            val byOther = claims.values.any { "can:$code" in it }
            val long = longs[code]
            ListRow(
                stringResource(R.string.can_keys_code, code, keyName(code)),
                if (byOther) {
                    stringResource(R.string.can_keys_by_btnremap)
                } else {
                    actionLabel(a) + (long?.let { " · " + stringResource(R.string.can_keys_long_short, actionLabel(it)) } ?: "")
                },
                onClick = { editing = code },
            ) { Pill(stringResource(R.string.can_keys_change), selected = code == last) { editing = code } }
        }
        Actions { Pill(stringResource(R.string.can_keys_defaults)) { keys.resetDefaults() } }
    }
    if (learn) {
        LearnKeyDialog(keys, onDismiss = { learn = false }) { code ->
            learn = false
            editing = code
        }
    }
    editing?.let { code ->
        WheelKeyDialog(code, mapping[code] ?: ZoneAction(), longs[code] ?: ZoneAction(), onDismiss = { editing = null }) { click, long ->
            keys.set(code, click)
            keys.setLong(code, long)
            editing = null
        }
    }
}

/** Waits for a press of a steering wheel button (its action paused meanwhile), then hands its code to [onKey]. */
@Composable
private fun LearnKeyDialog(
    keys: CanWheelKeys,
    onDismiss: () -> Unit,
    onKey: (Int) -> Unit,
) {
    val learned by keys.learned.collectAsStateWithLifecycle()
    // A press before the dialog opened is not the one asked for.
    val before = remember { keys.learned.value }
    DisposableEffect(Unit) {
        keys.learning = true
        onDispose { keys.learning = false }
    }
    LaunchedEffect(learned) {
        val l = learned
        if (l != null && l != before) onKey(l.first)
    }
    CarAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.can_keys_learn)) },
        text = { Text(stringResource(R.string.can_keys_learn_press)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
private fun keyName(code: Int): String = (CanMonitor.vehicle.keys ?: WheelKeySpec.HIWORLD_LNP002).name(code) ?: "?"

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun WheelKeyDialog(
    code: Int,
    initial: ZoneAction,
    initialLong: ZoneAction,
    onDismiss: () -> Unit,
    onSave: (ZoneAction, ZoneAction) -> Unit,
) {
    var a by remember(code) { mutableStateOf(initial) }
    var l by remember(code) { mutableStateOf(initialLong) }
    CarAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.can_keys_code, code, keyName(code))) },
        text = {
            androidx.compose.foundation.layout.Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.can_keys_click))
                ActionChoice(a) { a = it }
                Text(stringResource(R.string.can_keys_long))
                Hint(stringResource(R.string.can_keys_long_hint))
                ActionChoice(l) { l = it }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(a, l) }) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

/** One of the actions, and its argument (package, key code) when it takes one. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ActionChoice(
    a: ZoneAction,
    onChange: (ZoneAction) -> Unit,
) {
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (t in TouchAction.entries) Pill(actionName(t), selected = a.action == t) { onChange(a.copy(action = t)) }
    }
    if (a.action == TouchAction.LAUNCH_APP || a.action == TouchAction.KEYCODE) {
        OutlinedTextField(
            value = a.arg,
            onValueChange = { onChange(a.copy(arg = it.trim())) },
            singleLine = true,
            label = {
                Text(stringResource(if (a.action == TouchAction.KEYCODE) R.string.touch_keycode else R.string.touch_package))
            },
        )
    }
}

/** What LibreHU's TWRP reads: the chosen profile's box, dialogue and keys, written for it automatically. */
@Composable
private fun CanTwrpCard() {
    val store = CanVehicleStore.get(LocalContext.current)
    val sync by store.twrp.collectAsStateWithLifecycle()
    Card(stringResource(R.string.can_twrp), needs = Capability.TWRP_CAN) {
        val match by PlatformStore.get(LocalContext.current).match.collectAsStateWithLifecycle()
        Hint(stringResource(R.string.can_twrp_hint, match.profile.hardware.twrpCan ?: "…"))
        val s = sync
        if (s == null) {
            if (unitHas(Capability.TWRP_CAN)) BodyText(stringResource(R.string.can_twrp_pending))
        } else {
            BodyText(stringResource(R.string.can_twrp_state, s.profile, s.box, s.keys))
            if (!s.readable) Hint(stringResource(R.string.can_twrp_unreadable))
            if (!s.written) Hint(stringResource(R.string.can_twrp_not_written))
        }
        Actions { Pill(stringResource(R.string.can_twrp_write)) { store.writeTwrpNow() } }
    }
}
