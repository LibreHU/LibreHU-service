package org.librehu.service.ui

import android.hardware.camera2.CameraCharacteristics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.librehu.core.platform.Capability
import org.librehu.core.platform.VideoSwitchSpec
import org.librehu.service.R
import org.librehu.service.car.CameraApps
import org.librehu.service.car.CameraAppsInfo
import org.librehu.service.car.CameraRole
import org.librehu.service.car.CvbsActivity
import org.librehu.service.car.CvbsInput
import org.librehu.service.car.CvbsPosition
import org.librehu.service.car.ReverseView
import org.librehu.service.car.UvcCameras
import org.librehu.service.car.VideoOut
import org.librehu.service.platform.PlatformStore

/** CVBS IN 1 / 2 (video only), the CVBS rear camera's input and the rear video output (VIDEO OUT / AUDIO OUT). */
@Composable
fun VideoScreen() {
    Page(stringResource(R.string.tab_video)) {
        CvbsInputsCard()
        CvbsReverseCard()
        CameraAppsCard()
        VideoOutCard()
        Card(stringResource(R.string.cvbs_audio_out_title), needs = Capability.VIDEO_INPUT) { Hint(stringResource(R.string.cvbs_audio_out_hint)) }
    }
}

/** The analog video switch of the head unit in force (its choice can change while the page is shown). */
@Composable
private fun videoSwitch(): VideoSwitchSpec? {
    val match by PlatformStore.get(LocalContext.current).match.collectAsStateWithLifecycle()
    return match.profile.hardware.videoSwitch
}

@Composable
private fun CvbsInputsCard() {
    val context = LocalContext.current
    val s by CvbsInput.get(context).collectAsStateWithLifecycle()
    val switch = videoSwitch()
    val positions = CvbsInput.positions(context).map { it to it.title(context) }
    Card(stringResource(R.string.cvbs_inputs_title), needs = Capability.VIDEO_INPUT) {
        if (switch != null) {
            Hint(
                stringResource(
                    R.string.cvbs_inputs_hint,
                    switch.camera,
                    switch.gpios.joinToString(" / "),
                    CvbsInput.levels(context, CvbsPosition.AV) ?: "–",
                    CvbsInput.levels(context, CvbsPosition.FRONT) ?: "–",
                    CvbsInput.levels(context, CvbsPosition.REAR) ?: "–",
                ),
            )
        }
        Actions {
            Pill(stringResource(R.string.cvbs_in_n, 1)) { CvbsActivity.open(context, 1) }
            Pill(stringResource(R.string.cvbs_in_n, 2)) { CvbsActivity.open(context, 2) }
            Pill(stringResource(R.string.cvbs_test)) { CvbsActivity.open(context, 1, test = true) }
        }
        BodyText(stringResource(R.string.cvbs_in_position, 1))
        Choices(positions, s.in1) { p -> CvbsInput.update(context) { it.copy(in1 = p) } }
        BodyText(stringResource(R.string.cvbs_in_position, 2))
        Choices(positions, s.in2) { p -> CvbsInput.update(context) { it.copy(in2 = p) } }
        Hint(stringResource(R.string.cvbs_position_hint))
        SwitchRow(stringResource(R.string.cvbs_handbrake), s.handbrakeOnly, stringResource(R.string.cvbs_handbrake_hint)) { on ->
            CvbsInput.update(context) { it.copy(handbrakeOnly = on) }
        }
        BodyText(stringResource(R.string.cvbs_camera))
        Choices((0..15).map { it.toString() to it.toString() }, s.cameraId) { id -> CvbsInput.update(context) { it.copy(cameraId = id) } }
        if (switch != null) Hint(stringResource(R.string.cvbs_camera_hint, switch.camera))
    }
}

@Composable
private fun CvbsReverseCard() {
    val context = LocalContext.current
    val s by CvbsInput.get(context).collectAsStateWithLifecycle()
    Card(stringResource(R.string.cvbs_reverse_title), needs = Capability.VIDEO_INPUT) {
        SwitchRow(stringResource(R.string.cvbs_reverse_switch), s.switchForReverse, stringResource(R.string.cvbs_reverse_hint, s.cameraId.ifEmpty { "–" })) { on ->
            CvbsInput.update(context) { it.copy(switchForReverse = on) }
        }
        if (s.switchForReverse) {
            Choices(CvbsInput.positions(context).map { it to it.title(context) }, s.reverse) { p ->
                CvbsInput.update(context) { it.copy(reverse = p) }
            }
        }
    }
}

/**
 * Cameras of Android's camera apps ([CameraApps]): a role per camera (as the HAL says, hidden, back, front, external),
 * written to the properties of the cameraserver patch of the LibreHU ROMs, cameraserver restarted.
 */
@Composable
private fun CameraAppsCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    var roles by remember(revision) { mutableStateOf(CameraApps.read()) }
    var cameras by remember { mutableStateOf<List<CameraAppsInfo>>(emptyList()) }
    var inUse by remember { mutableStateOf<Set<String>>(emptySet()) }
    var usb by remember { mutableStateOf<List<String>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(revision) {
        cameras = withContext(Dispatchers.IO) { CameraApps.list(context) }
        inUse = withContext(Dispatchers.IO) { CameraApps.inUse(context) }
        usb = withContext(Dispatchers.IO) { UvcCameras.list().map { it.name } }
    }
    val noRoot = stringResource(R.string.atc_no_root)
    val facingLabel =
        mapOf(
            CameraCharacteristics.LENS_FACING_FRONT to stringResource(R.string.rv_facing_front),
            CameraCharacteristics.LENS_FACING_BACK to stringResource(R.string.rv_facing_back),
            CameraCharacteristics.LENS_FACING_EXTERNAL to stringResource(R.string.rv_facing_external),
        )
    val options = CameraRole.entries.map { it to stringResource(it.label) }
    Card(stringResource(R.string.camapps_title)) {
        Hint(stringResource(R.string.camapps_hint))
        // shown now, then the hidden ones (gone from the camera service: no facing nor size to show)
        val shown = cameras.map { it.id }
        val ids = (shown + roles.filterValues { it != CameraRole.AUTO }.keys).distinct().sortedBy { it.toIntOrNull() ?: 99 }
        for (id in ids) {
            val info = cameras.firstOrNull { it.id == id }
            val detail =
                if (info == null) {
                    stringResource(R.string.camapps_not_listed)
                } else {
                    listOfNotNull(info.facing?.let { facingLabel[it] }, info.size.ifEmpty { null }).joinToString(" · ")
                }
            val used = id in inUse
            // what the id is on this head unit; the camera that stands for a USB (UVC) one comes and goes with it
            val roleName = ReverseView.roleLabel(context, id)?.let { stringResource(it) }
            val usbName =
                if (CameraApps.isUsb(context, id) && usb.isNotEmpty()) stringResource(R.string.camapps_usb, usb.joinToString(", ")) else null
            val label = listOfNotNull(stringResource(R.string.camapps_camera, id, detail), roleName, usbName).joinToString(" · ")
            BodyText(label + if (used) " · " + stringResource(R.string.camapps_in_use) else "")
            val role = roles[id] ?: CameraRole.AUTO
            Choices(if (used) options.filter { it.first != CameraRole.HIDDEN } else options, role) { r ->
                roles = roles + (id to r)
            }
        }
        if (ids.isEmpty()) Hint(stringResource(R.string.camapps_none))
        Actions {
            Pill(stringResource(R.string.camapps_apply), primary = true, enabled = !busy) {
                busy = true
                scope.launch {
                    val err = withContext(Dispatchers.IO) { CameraApps.apply(roles) }
                    status = if (err == null) context.getString(R.string.camapps_applied) else if (err == "root") noRoot else err
                    // cameraserver lists the cameras again
                    kotlinx.coroutines.delay(3000)
                    busy = false
                    revision++
                }
            }
            Pill(stringResource(R.string.camapps_find_dead), enabled = !busy) {
                busy = true
                status = context.getString(R.string.camapps_probing)
                scope.launch {
                    val dead = withContext(Dispatchers.IO) { CameraApps.findDead(context, inUse) }
                    roles = roles + dead.associateWith { CameraRole.HIDDEN }
                    status =
                        if (dead.isEmpty()) {
                            context.getString(R.string.camapps_dead_none)
                        } else {
                            context.getString(R.string.camapps_dead_found, dead.joinToString(", "))
                        }
                    busy = false
                }
            }
            Pill(stringResource(R.string.camapps_rear_is_back), enabled = !busy) {
                val rear = CameraApps.rearCamera(context)
                if (rear == null) {
                    status = context.getString(R.string.camapps_rear_unknown)
                } else {
                    // the Camera app takes the first "back" camera: the other back ones as the HAL says become external
                    val others =
                        cameras
                            .filter { it.id != rear && it.facing == CameraCharacteristics.LENS_FACING_BACK && roles[it.id] == CameraRole.AUTO }
                            .associate { it.id to CameraRole.EXTERNAL }
                    roles = roles + others + (rear to CameraRole.BACK)
                    status = context.getString(R.string.camapps_rear_set, rear)
                }
            }
            Pill(stringResource(R.string.camapps_reset), enabled = !busy) { roles = CameraApps.IDS.associateWith { CameraRole.AUTO } }
        }
        Hint(stringResource(R.string.camapps_apply_hint))
        status?.let { StatusLine(it, false) }
    }
}

/**
 * VIDEO OUT: a USB display chip fed by Jancar's `com.jancar.usbdisplay` ([VideoOut]): chip detection, on / off
 * (`key_rear_display`, root) and Jancar's own output settings.
 */
@Composable
private fun VideoOutCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf<String?>(null) }
    val installed = remember(revision) { VideoOut.installed(context) }
    val enabled = remember(revision) { VideoOut.enabled(context) }
    val devices = remember(revision) { VideoOut.usbDevices(context) }
    val sending = remember(revision) { VideoOut.sending() }
    val chip = devices.any { it.second }
    val noRoot = stringResource(R.string.atc_no_root)
    Card(stringResource(R.string.cvbs_out_title), needs = Capability.VIDEO_INPUT) {
        Hint(stringResource(R.string.cvbs_out_hint))
        if (unitHas(Capability.VIDEO_INPUT)) {
            StatusLine(
                stringResource(if (installed) R.string.cvbs_out_app_ok else R.string.cvbs_out_app_missing),
                installed,
            )
            StatusLine(stringResource(if (chip) R.string.cvbs_out_chip_ok else R.string.cvbs_out_chip_missing), chip)
            if (devices.isEmpty()) {
                Hint(stringResource(R.string.cvbs_out_usb_none))
            } else {
                for ((d, isChip) in devices) BodyText((if (isChip) "▶ " else "· ") + d, mono = true)
            }
            sending?.let { Hint(stringResource(if (it) R.string.cvbs_out_sending else R.string.cvbs_out_stopped)) }
        }
        SwitchRow(
            stringResource(R.string.cvbs_out_enable),
            enabled,
            stringResource(R.string.cvbs_out_enable_hint),
            enabled = installed,
        ) { on ->
            scope.launch {
                val err = withContext(Dispatchers.IO) { VideoOut.setEnabled(context, on) }
                status = if (err == "root") noRoot else err
                // CaptureService needs a moment to find the chip and start sending.
                kotlinx.coroutines.delay(2500)
                revision++
            }
        }
        Actions {
            Pill(stringResource(R.string.cvbs_out_settings), enabled = installed) {
                if (!VideoOut.openSettings(context)) status = context.getString(R.string.cvbs_out_app_missing)
            }
            Pill(stringResource(R.string.cvbs_out_search), enabled = installed) {
                VideoOut.refresh(context)
                scope.launch {
                    kotlinx.coroutines.delay(1500)
                    revision++
                }
            }
            Pill(stringResource(R.string.cvbs_out_reload)) { revision++ }
        }
        if (!chip) Hint(stringResource(R.string.cvbs_out_chip_hint))
        status?.let { StatusLine(it, false) }
    }
}
