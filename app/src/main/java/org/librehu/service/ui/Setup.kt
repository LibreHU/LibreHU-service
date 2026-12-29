package org.librehu.service.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.librehu.service.LibreHuService
import org.librehu.service.R
import org.librehu.service.ServiceState
import org.librehu.service.car.CarDataHub
import org.librehu.service.obd.ObdConnection
import org.librehu.service.obd.ObdManager
import org.librehu.service.platform.PlatformStore

// --- Home: the head unit in an expressive shape, then the state of each part -----------------------------------------

/**
 * One line for the whole head unit, the same on the home page and under "Home" in the categories: the link's state
 * when it does not run, else the permissions still missing, else "Everything works". Never a fixed text.
 * Second value: true = all good.
 */
@Composable
fun homeStatus(client: ServiceClient): Pair<String, Boolean> {
    val link by ServiceState.link.collectAsStateWithLifecycle()
    val port by ServiceState.mcuPort.collectAsStateWithLifecycle()
    val missing = missingPermissions()
    val ok = link.state == LibreHuService.Link.RUNNING || link.state == LibreHuService.Link.NO_PLATFORM
    return when {
        !ok -> linkLabel(link.state) to false
        // The port is open but nothing comes from the MCU.
        port.silent(link.state) -> linkLabel(LibreHuService.Link.NO_MCU) to false
        missing.isNotEmpty() -> stringResource(R.string.ui_h_perms_missing, missing.size) to false
        else -> stringResource(R.string.ui_h_all_ok) to true
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeScreen(
    client: ServiceClient,
    actions: AppActions,
    onTab: (Tab) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val store = PlatformStore.get(context)
    val match by store.match.collectAsStateWithLifecycle()
    val link by ServiceState.link.collectAsStateWithLifecycle()
    val obd = ObdManager.get(context)
    val obdState by obd.state.collectAsStateWithLifecycle()
    val obdSettings by obd.settings.collectAsStateWithLifecycle()
    val car by CarDataHub.values.collectAsStateWithLifecycle()
    val vehicle by ServiceState.vehicle.collectAsStateWithLifecycle()
    val ok = link.state == LibreHuService.Link.RUNNING || link.state == LibreHuService.Link.NO_PLATFORM
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(168.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(c.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.DirectionsCar, null, tint = c.onPrimaryContainer, modifier = Modifier.size(80.dp))
            }
            Spacer(Modifier.width(32.dp))
            Column(Modifier.weight(1f)) {
                Text(platformKind(match), style = MaterialTheme.typography.titleLarge, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    match.profile.name,
                    style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight(500), lineHeight = 1.15.em),
                    color = c.onSurface,
                    maxLines = 2,
                    // The whole name, smaller on a narrow screen (1024 × 600).
                    autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = MaterialTheme.typography.displaySmall.fontSize),
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                val (statusText, allGood) = homeStatus(client)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (allGood) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber, null, tint = if (allGood) c.primary else warnColor, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        statusText,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (allGood) c.primary else warnColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(28.dp))
        // What LibreHU still lacks first: without it some functions wait (nothing shown on the LibreHU ROM).
        PermissionsCard(actions)
        val bt = client.btStatus
        val doorsOpen = org.librehu.core.can.DoorWatch.DOORS.count { car[it]?.value?.flag == true }
        Group(
            listOf(
                { s -> NavRow(stringResource(R.string.home_link), linkLabel(link.state) + link.detail.let { if (it.isEmpty()) "" else " — $it" }, s, Icons.Filled.DeveloperBoard) { onTab(Tab.PLATFORM) } },
                { s -> NavRow(stringResource(R.string.tab_bluetooth), bt.deviceName.ifEmpty { stringResource(R.string.bt_no_phone) }, s, Section.BLUETOOTH.icon) { onTab(Tab.BLUETOOTH) } },
                { s ->
                    NavRow(
                        stringResource(R.string.tab_car),
                        when {
                            car.isEmpty() -> stringResource(R.string.car_no_data)
                            doorsOpen > 0 -> stringResource(R.string.osd_doors_open, doorsOpen)
                            else -> stringResource(R.string.car_all_closed)
                        },
                        s,
                        Icons.Filled.DirectionsCar,
                    ) { onTab(Tab.CAR) }
                },
                { s -> NavRow(stringResource(R.string.tab_obd), obdLabel(obdState.connection, obdSettings.enabled), s, Tab.OBD.icon) { onTab(Tab.OBD) } },
                { s -> NavRow(stringResource(R.string.tab_audio), stringResource(if (client.audio.toneByViper) R.string.ui_viper_open else R.string.audio_tone), s, Icons.Filled.Equalizer) { onTab(Tab.AUDIO) } },
            ),
        )
        // What the MCU reports, as on the home page before the redesign: the link's protocol and the car's signals.
        if (link.state == LibreHuService.Link.RUNNING) {
            Spacer(Modifier.height(16.dp))
            Card(stringResource(R.string.home_link)) {
                if (link.protocol.isNotEmpty()) Hint(stringResource(R.string.home_protocol, link.protocol))
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tile(stringResource(R.string.flag_acc), onOff(vehicle.acc))
                    Tile(stringResource(R.string.flag_powered), onOff(vehicle.powered))
                    Tile(stringResource(R.string.flag_handbrake), onOff(vehicle.handbrake))
                    Tile(stringResource(R.string.flag_headlight), onOff(vehicle.headlight))
                    Tile(stringResource(R.string.flag_reverse), onOff(vehicle.reverse))
                    Tile(stringResource(R.string.home_mcu_version), vehicle.mcuVersion.ifEmpty { "—" })
                }
            }
        }
        // The phone connected over Bluetooth: battery, signal, operator, what it plays.
        if (bt.deviceAddress.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Card(stringResource(R.string.tab_bluetooth)) {
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tile(stringResource(R.string.bt_battery), if (bt.battery < 0) "—" else "${bt.battery * 20} %")
                    Tile(stringResource(R.string.bt_signal), if (bt.signal < 0) "—" else "${bt.signal}/5")
                    Tile(stringResource(R.string.bt_operator), bt.operator.ifEmpty { "—" })
                }
                val m = client.media
                if (m.connected && m.title.isNotEmpty()) {
                    Hint((if (m.playing) "▶ " else "⏸ ") + listOf(m.title, m.artist).filter { it.isNotEmpty() }.joinToString(" — "))
                }
            }
        }
        if (obdState.connection == ObdConnection.CONNECTED && obdSettings.widget.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Card(stringResource(R.string.tab_obd)) {
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (k in obdSettings.widget) {
                        Tile(org.librehu.service.obd.ObdLabels.label(context, k), obdState.values[k]?.let { ObdManager.format(k, it) } ?: "—")
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Pill(stringResource(R.string.ui_i_rerun_setup), icon = Icons.Filled.Tune) { UiPrefs.setSetupDone(context, false) }
    }
}

/** How the platform was chosen, in words. */
@Composable
fun platformKind(m: org.librehu.core.platform.PlatformMatch): String =
    stringResource(
        when (m) {
            is org.librehu.core.platform.PlatformMatch.Detected -> R.string.platform_kind_detected
            is org.librehu.core.platform.PlatformMatch.Declared -> R.string.platform_kind_rom
            is org.librehu.core.platform.PlatformMatch.Manual -> R.string.platform_kind_manual
            is org.librehu.core.platform.PlatformMatch.Fallback -> R.string.platform_kind_generic
        },
    )

// --- Quick setup: the setup wizard ---------------------------------------------------------------------------------

private enum class Step { WELCOME, PERMS, UNIT, SOUND, MODE, DONE }

/**
 * Steps of this run of the wizard: the permissions step only when something was missing when it opened (it stays
 * for the whole run, so the step count does not change while the user grants them).
 */
private fun steps(withPerms: Boolean): List<Step> = Step.entries.filter { it != Step.PERMS || withPerms }

/** One expressive shape and one icon per step, so each screen of the wizard is recognised at a glance. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun stepMark(s: Step): Pair<Shape, ImageVector> =
    when (s) {
        Step.WELCOME -> MaterialShapes.SoftBurst.toShape() to Icons.Filled.DirectionsCar
        Step.PERMS -> MaterialShapes.Sunny.toShape() to Icons.Filled.Security
        Step.UNIT -> MaterialShapes.Cookie9Sided.toShape() to Icons.Filled.DeveloperBoard
        Step.SOUND -> MaterialShapes.Clover4Leaf.toShape() to Icons.Filled.Equalizer
        Step.MODE -> MaterialShapes.Gem.toShape() to Icons.Filled.Tune
        Step.DONE -> MaterialShapes.Cookie12Sided.toShape() to Icons.Filled.Check
    }

@Composable
private fun stepTitle(s: Step): String =
    stringResource(
        when (s) {
            Step.WELCOME -> R.string.ui_qs_welcome
            Step.PERMS -> R.string.perm_title
            Step.UNIT -> R.string.tab_platform
            Step.SOUND -> R.string.tab_audio
            Step.MODE -> R.string.ui_qs_step_mode
            Step.DONE -> R.string.ui_qs_done
        },
    )

@Composable
private fun stepSubtitle(s: Step): String =
    stringResource(
        when (s) {
            Step.WELCOME -> R.string.ui_qs_welcome_sub
            Step.PERMS -> R.string.ui_qs_perm_sub
            Step.UNIT -> R.string.ui_qs_unit_sub
            Step.SOUND -> R.string.ui_viper_hint
            Step.MODE -> R.string.ui_qs_mode_sub
            Step.DONE -> R.string.ui_qs_done_sub
        },
    )

/**
 * First opening (and "Run the quick setup again"): the head unit LibreHU recognised, the sound (ViPER4Android first),
 * simple or advanced. Each step applies at once; Skip keeps everything as it is.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SetupWizard(
    client: ServiceClient,
    actions: AppActions,
    onDone: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val withPerms = rememberSaveable { org.librehu.service.perm.Permissions.refresh(context).isNotEmpty() }
    val all = steps(withPerms)
    val numbered = all.filter { it != Step.WELCOME && it != Step.DONE }
    var step by rememberSaveable { mutableStateOf(Step.WELCOME) }
    val index = numbered.indexOf(step)
    val progress by animateFloatAsState(
        when (step) {
            Step.WELCOME -> 0f
            Step.DONE -> 1f
            else -> (index + 1f) / (numbered.size + 1f)
        },
        MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "progress",
    )
    Column(Modifier.fillMaxSize().background(c.surface).safeDrawingPadding()) {
        LinearWavyProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 20.dp))
        val motion = MaterialTheme.motionScheme
        AnimatedContent(
            step,
            Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                (slideInHorizontally(motion.defaultSpatialSpec()) { it / 8 * dir } + fadeIn(motion.defaultEffectsSpec())) togetherWith
                    (slideOutHorizontally(motion.fastSpatialSpec()) { -it / 8 * dir } + fadeOut(motion.fastEffectsSpec()))
            },
            label = "wizard",
        ) { s ->
            Row(Modifier.fillMaxSize().padding(horizontal = 56.dp)) {
                Column(Modifier.width(420.dp).padding(end = 40.dp, top = 8.dp)) {
                    val (shape, icon) = stepMark(s)
                    Badge(icon, c.primaryContainer, c.onPrimaryContainer, 88, shape)
                    Spacer(Modifier.height(24.dp))
                    Text(stepTitle(s), style = MaterialTheme.typography.displaySmall, color = c.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(14.dp))
                    Text(stepSubtitle(s), style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant, maxLines = 5, overflow = TextOverflow.Ellipsis)
                    if (s in numbered) {
                        Spacer(Modifier.height(14.dp))
                        Text(stringResource(R.string.ui_qs_step_count, numbered.indexOf(s) + 1, numbered.size), style = MaterialTheme.typography.labelLarge, color = c.primary)
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight()) { WizardBody(s, numbered, client, actions) }
            }
        }
        // Footer of the setup wizard: secondary action as text, primary as a filled button, both on the right.
        Row(Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            when (step) {
                Step.WELCOME -> QuietButton(stringResource(R.string.ui_qs_skip), onDone)
                Step.DONE -> Unit
                else -> QuietButton(stringResource(R.string.ui_qs_back)) { step = all[all.indexOf(step) - 1] }
            }
            Spacer(Modifier.width(16.dp))
            Pill(
                stringResource(
                    when (step) {
                        Step.WELCOME -> R.string.ui_qs_start
                        Step.DONE -> R.string.ui_qs_finish
                        else -> R.string.ui_qs_next
                    },
                ),
                // First focus of each step for the wheel and front keys: the main button.
                Modifier.initialFocus(step).widthIn(min = 200.dp),
                selected = true,
            ) { if (step == Step.DONE) onDone() else step = all[all.indexOf(step) + 1] }
        }
    }
}

/** The secondary action of a step: a text button of the same size (M) as the main one. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun QuietButton(
    label: String,
    onClick: () -> Unit,
) = TextButton(
    onClick = onClick,
    shapes = ButtonDefaults.shapesFor(SIZE_M),
    contentPadding = ButtonDefaults.contentPaddingFor(SIZE_M),
    modifier = Modifier.heightIn(min = SIZE_M).focusRing(MaterialTheme.colorScheme.primary, CircleShape),
) { Text(label, style = MaterialTheme.typography.labelLarge) }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WizardBody(
    s: Step,
    numbered: List<Step>,
    client: ServiceClient,
    actions: AppActions,
) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val store = PlatformStore.get(context)
    val match by store.match.collectAsStateWithLifecycle()
    when (s) {
        // The steps to come, each in its own shape: the expressive moment of the wizard.
        Step.WELCOME ->
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                numbered.forEachIndexed { i, st ->
                    val (shape, icon) = stepMark(st)
                    val (bg, fg) =
                        when (i % 3) {
                            0 -> c.primaryContainer to c.onPrimaryContainer
                            1 -> c.tertiaryContainer to c.onTertiaryContainer
                            else -> c.secondaryContainer to c.onSecondaryContainer
                        }
                    Row(Modifier.fillMaxWidth().height(88.dp).graphicsLayer { translationX = (i % 2) * 48f }, verticalAlignment = Alignment.CenterVertically) {
                        Badge(icon, bg, fg, 64, shape)
                        Spacer(Modifier.width(20.dp))
                        Text(stepTitle(st), style = MaterialTheme.typography.titleLarge, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        Step.PERMS ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                val missing = missingPermissions()
                if (missing.isEmpty()) {
                    Group(listOf { shape: Shape -> InfoRow(stringResource(R.string.perm_title), stringResource(R.string.ui_h_all_ok), shape) })
                } else {
                    PermissionRows(missing, actions)
                }
            }
        Step.UNIT ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                PlatformSummary(match, store)
                Spacer(Modifier.height(16.dp))
                PlatformChooser(store) { actions.restartLink() }
            }
        Step.SOUND ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                ViperCard(client.audio.toneByViper) { on -> client.adv("toneByViper", on) }
            }
        Step.MODE ->
            Column(Modifier.fillMaxSize().selectableGroup(), verticalArrangement = Arrangement.Center) {
                Group(
                    listOf(
                        Triple(false, R.string.ui_mode_simple, R.string.ui_mode_simple_desc),
                        Triple(true, R.string.ui_mode_advanced, R.string.ui_mode_advanced_desc),
                    ).map { (m, title, desc) ->
                        { shape: Shape ->
                            RadioRow(stringResource(title), stringResource(desc), UiPrefs.advanced == m, shape) { UiPrefs.setAdvanced(context, m) }
                        }
                    },
                )
            }
        Step.DONE ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Group(
                    listOf(
                        stringResource(R.string.tab_platform) to match.profile.name,
                        stringResource(R.string.tone_by_viper) to onOff(client.audio.toneByViper),
                        stringResource(R.string.ui_qs_step_mode) to stringResource(if (UiPrefs.advanced) R.string.ui_mode_advanced else R.string.ui_mode_simple),
                    ).map { (k, v) -> { shape: Shape -> InfoRow(k, v, shape) } },
                )
            }
    }
}
