package org.librehu.service.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SettingsInputComponent
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.librehu.core.can.CanValue
import org.librehu.core.can.CarControl.Kind
import org.librehu.core.can.CarControls
import org.librehu.core.can.DoorWatch
import org.librehu.service.R
import org.librehu.service.car.CarControl
import org.librehu.service.car.CarDataHub

/*
 * The car as the CAN box (or the OBD adapter) reports it: doors, climate, tyres. The climate can be changed only
 * where the car profile has the box's commands for it (taken from captures or the box's documentation, never
 * guessed: car-profiles PORTING.md); otherwise the page says the values are read only.
 */

/** Orange of the status panel's door icon (StatusOsd): the same sign on the page and over the apps. */
private val DoorOpen = Color(0xFFFF9F0A)

@Composable
fun CarScreen(onTab: (Tab) -> Unit) {
    val car by CarDataHub.values.collectAsStateWithLifecycle()
    val roles = car.mapValues { it.value.value }
    Page(stringResource(R.string.tab_car)) {
        if (roles.isEmpty()) {
            // Empty state: the action that fixes it, not a path to follow.
            Card {
                Hint(stringResource(R.string.car_no_data))
                Actions { Pill(stringResource(R.string.car_pick), selected = true, icon = Icons.Filled.SettingsInputComponent) { onTab(Tab.CAN) } }
            }
            return@Page
        }
        if (DoorWatch.DOORS.any { it in roles }) DoorsBlock(roles)
        ClimateBlock(roles)
        TyresBlock(roles)
    }
}

@Composable
private fun DoorsBlock(roles: Map<String, CanValue>) {
    val open = DoorWatch.DOORS.filter { roles[it]?.flag == true }
    val names = open.map { stringResource(doorLabel(it)) }
    val summary = if (open.isEmpty()) stringResource(R.string.car_all_closed) else names.joinToString("\n")
    Card(stringResource(R.string.car_doors)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CarTopView(open.toSet(), Modifier.size(width = 120.dp, height = 200.dp).semantics { contentDescription = summary })
            Spacer(Modifier.width(32.dp))
            Text(
                summary,
                style = MaterialTheme.typography.titleMedium,
                color = if (open.isEmpty()) MaterialTheme.colorScheme.onSurface else warnColor,
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The car seen from above, front at the top: each opening drawn in orange while it is open. */
@Composable
private fun CarTopView(
    open: Set<String>,
    modifier: Modifier,
) {
    val outline = MaterialTheme.colorScheme.outline
    val body = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = 4.dp.toPx()
        val bodyLeft = w * 0.18f
        val bodyWidth = w * 0.64f
        val r = CornerRadius(w * 0.2f)
        drawRoundRect(body, Offset(bodyLeft, 0f), Size(bodyWidth, h), r)
        drawRoundRect(outline, Offset(bodyLeft, 0f), Size(bodyWidth, h), r, style = Stroke(stroke))
        fun part(
            role: String,
            topLeft: Offset,
            s: Size,
        ) {
            val on = role in open
            drawRoundRect(if (on) DoorOpen else outline, topLeft, s, CornerRadius(6.dp.toPx()), style = if (on) androidx.compose.ui.graphics.drawscope.Fill else Stroke(stroke / 2))
        }
        val doorW = w * 0.1f
        val doorH = h * 0.2f
        part("door.hood", Offset(bodyLeft + bodyWidth * 0.15f, h * 0.04f), Size(bodyWidth * 0.7f, h * 0.18f))
        part("door.front_left", Offset(bodyLeft - doorW - 2f, h * 0.3f), Size(doorW, doorH))
        part("door.front_right", Offset(bodyLeft + bodyWidth + 2f, h * 0.3f), Size(doorW, doorH))
        part("door.rear_left", Offset(bodyLeft - doorW - 2f, h * 0.53f), Size(doorW, doorH))
        part("door.rear_right", Offset(bodyLeft + bodyWidth + 2f, h * 0.53f), Size(doorW, doorH))
        part("door.trunk", Offset(bodyLeft + bodyWidth * 0.15f, h * 0.8f), Size(bodyWidth * 0.7f, h * 0.16f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClimateBlock(roles: Map<String, CanValue>) {
    val controls = remember(roles.keys) { CarControl.available() }
    val values = listOf("inside.temp", "outside.temp") + CarControls.ALL.map { it.id }
    if (values.none { it in roles } && controls.isEmpty()) return
    var notSent by remember { mutableStateOf(false) }
    Card(stringResource(R.string.car_climate)) {
        // Temperatures first, as tiles: what the driver looks for.
        val tiles = listOf("inside.temp" to R.string.car_inside, "outside.temp" to R.string.car_outside).filter { it.first in roles }
        if (tiles.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((role, label) in tiles) Tile(stringResource(label), roles.getValue(role).display())
            }
        }
        val controlled = controls.associateBy { it.id }
        for (c in CarControls.ALL) {
            val v = roles[c.id]
            val ctl = controlled[c.id]
            if (v == null && ctl == null) continue
            val label = stringResource(controlLabel(c.id))
            when {
                ctl != null && c.kind == Kind.SWITCH ->
                    SwitchRow(label, v?.flag ?: (v?.number?.let { it != 0.0 } ?: false)) { on ->
                        notSent = !CarControl.set(c.id, if (on) 1.0 else 0.0)
                    }
                ctl != null ->
                    LevelRow(c, label, v) { target ->
                        notSent = target == null || !CarControl.set(c.id, target)
                    }
                c.kind == Kind.SWITCH -> ListRow(label, onOff(v?.flag ?: (v?.number?.let { it != 0.0 } ?: false)))
                else -> ListRow(label, v?.display() ?: "—")
            }
        }
        if (controls.isEmpty()) Hint(stringResource(R.string.car_climate_read_only))
        if (notSent) {
            Text(
                stringResource(R.string.ctl_not_sent),
                style = MaterialTheme.typography.bodyMedium,
                color = warnColor,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/**
 * A level the box can set: value between − and + (each press is one step of the control, kept within its range).
 * [onTarget] gets null when the current value is unknown: nothing is sent then (a step needs the starting point).
 */
@Composable
private fun LevelRow(
    control: org.librehu.core.can.CarControl,
    title: String,
    value: CanValue?,
    onTarget: (Double?) -> Unit,
) {
    val now = value?.number
    fun go(delta: Double) = onTarget(now?.let { (it + delta).coerceIn(control.min, control.max) })
    Row(Modifier.fillMaxWidth().heightIn(min = 88.dp), verticalAlignment = Alignment.CenterVertically) {
        Texts(title)
        FilledTonalIconButton(
            onClick = { go(-control.step) },
            modifier = Modifier.size(76.dp),
        ) { Icon(Icons.Filled.Remove, "$title −", Modifier.size(32.dp)) }
        Text(
            value?.display() ?: "—",
            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.widthIn(min = 120.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        FilledTonalIconButton(
            onClick = { go(control.step) },
            modifier = Modifier.size(76.dp),
        ) { Icon(Icons.Filled.Add, "$title +", Modifier.size(32.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TyresBlock(roles: Map<String, CanValue>) {
    val wheels = listOf("front_left", "front_right", "rear_left", "rear_right")
    if (wheels.none { w -> roles.keys.any { it.startsWith("tpms.$w.") } }) return
    Card(stringResource(R.string.car_tyres)) {
        // Two by two, as the wheels are on the car (front at the top).
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (axle in wheels.chunked(2)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (w in axle) {
                        val pressure = roles["tpms.$w.pressure"]
                        val temp = roles["tpms.$w.temperature"]
                        Tile(temp?.display() ?: " ", pressure?.display() ?: "—", Modifier.weight(1f), alert = roles["tpms.$w.warning"]?.flag == true)
                    }
                }
            }
        }
    }
}

private fun doorLabel(role: String): Int =
    when (role) {
        "door.front_left" -> R.string.osd_door_front_left
        "door.front_right" -> R.string.osd_door_front_right
        "door.rear_left" -> R.string.osd_door_rear_left
        "door.rear_right" -> R.string.osd_door_rear_right
        "door.trunk" -> R.string.osd_door_trunk
        else -> R.string.osd_door_hood
    }

private fun controlLabel(id: String): Int =
    when (id) {
        "hvac.power" -> R.string.ctl_power
        "hvac.ac" -> R.string.ctl_ac
        "hvac.auto" -> R.string.ctl_auto
        "hvac.recirculation" -> R.string.ctl_recirculation
        "hvac.dual" -> R.string.ctl_dual
        "hvac.defrost_front" -> R.string.ctl_defrost_front
        "hvac.defrost_rear" -> R.string.ctl_defrost_rear
        "hvac.temp_left" -> R.string.ctl_temp_left
        "hvac.temp_right" -> R.string.ctl_temp_right
        "hvac.fan" -> R.string.ctl_fan
        "hvac.seat_heat_left" -> R.string.ctl_seat_left
        else -> R.string.ctl_seat_right
    }
