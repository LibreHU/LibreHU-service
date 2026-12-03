package org.librehu.core.can

/**
 * What the head unit can change in the car through the CAN box: the climate for now. A control is named after the
 * role it changes ([CanRoles]: `hvac.ac`, `hvac.temp_left`…) and works only when the car profile has a command for it
 * in `link.commands`, under one of these names:
 *
 * - `<role>` : the value itself (`{value}` in its data: 1 / 0 for a switch, °C for a temperature, the box's step for
 *   the fan);
 * - `<role>.toggle` : a press of the climate panel's button (a switch whose state the car keeps);
 * - `<role>.up` / `<role>.down` : one step (temperature, fan, seat heating), as the panel's arrows.
 *
 * LibreHU never makes a command up: a profile gets one only from a capture of the box maker's app or from its
 * documentation (LibreHU-car-profiles, PORTING.md). Without one, the control is simply not offered.
 */
data class CarControl(
    val id: String,
    val kind: Kind,
    /** Allowed values of a [Kind.LEVEL] control sent directly (°C, steps); steps through up / down are not bounded here. */
    val min: Double = 0.0,
    val max: Double = 1.0,
    val step: Double = 1.0,
) {
    enum class Kind { SWITCH, LEVEL }
}

/** One message to send: the profile's command [name], with [value] for `{value}` (null for toggle / up / down). */
data class CarCommand(
    val name: String,
    val value: Double? = null,
)

object CarControls {
    val ALL: List<CarControl> =
        listOf(
            CarControl("hvac.power", CarControl.Kind.SWITCH),
            CarControl("hvac.ac", CarControl.Kind.SWITCH),
            CarControl("hvac.auto", CarControl.Kind.SWITCH),
            CarControl("hvac.recirculation", CarControl.Kind.SWITCH),
            CarControl("hvac.dual", CarControl.Kind.SWITCH),
            CarControl("hvac.defrost_front", CarControl.Kind.SWITCH),
            CarControl("hvac.defrost_rear", CarControl.Kind.SWITCH),
            CarControl("hvac.temp_left", CarControl.Kind.LEVEL, min = 16.0, max = 30.0, step = 0.5),
            CarControl("hvac.temp_right", CarControl.Kind.LEVEL, min = 16.0, max = 30.0, step = 0.5),
            CarControl("hvac.fan", CarControl.Kind.LEVEL, min = 0.0, max = 8.0, step = 1.0),
            CarControl("hvac.seat_heat_left", CarControl.Kind.LEVEL, min = 0.0, max = 3.0, step = 1.0),
            CarControl("hvac.seat_heat_right", CarControl.Kind.LEVEL, min = 0.0, max = 3.0, step = 1.0),
        )

    private val BY_ID = ALL.associateBy { it.id }

    fun byId(id: String): CarControl? = BY_ID[id]

    /** Most messages for one change: a temperature from 16 to 30 °C by half degrees. */
    const val MAX_STEPS = 28

    /** The controls a profile's [commands] (names of `link.commands`) make possible. */
    fun available(commands: Set<String>): List<CarControl> =
        ALL.filter { c ->
            when (c.kind) {
                CarControl.Kind.SWITCH -> c.id in commands || "${c.id}.toggle" in commands
                CarControl.Kind.LEVEL -> c.id in commands || ("${c.id}.up" in commands && "${c.id}.down" in commands)
            }
        }

    /**
     * The messages that take control [id] from [current] (the role's value the box last gave, null when unknown) to
     * [target]. Empty when nothing is needed, or when it cannot be done safely: a toggle or a step needs the current
     * value (pressing a button blindly could do the opposite), a value outside the control's range is refused.
     */
    fun plan(
        id: String,
        commands: Set<String>,
        current: CanValue?,
        target: Double,
    ): List<CarCommand> {
        val c = BY_ID[id] ?: return emptyList()
        return when (c.kind) {
            CarControl.Kind.SWITCH -> {
                val on = target != 0.0
                when {
                    c.id in commands -> listOf(CarCommand(c.id, if (on) 1.0 else 0.0))
                    "${c.id}.toggle" in commands -> {
                        val now = current?.flag ?: current?.number?.let { it != 0.0 } ?: return emptyList()
                        if (now == on) emptyList() else listOf(CarCommand("${c.id}.toggle"))
                    }
                    else -> emptyList()
                }
            }
            CarControl.Kind.LEVEL -> {
                if (c.id in commands) {
                    if (target < c.min || target > c.max) return emptyList()
                    return listOf(CarCommand(c.id, target))
                }
                if ("${c.id}.up" !in commands || "${c.id}.down" !in commands) return emptyList()
                val now = current?.number ?: return emptyList()
                val steps = Math.round((target - now) / c.step).toInt()
                if (steps == 0 || kotlin.math.abs(steps) > MAX_STEPS) return emptyList()
                List(kotlin.math.abs(steps)) { CarCommand(if (steps > 0) "${c.id}.up" else "${c.id}.down") }
            }
        }
    }
}

/**
 * Doors (and trunk, hood) the box reports, to tell the driver when one opens, and to warn when the car moves with one
 * open. Pure: [update] gets the latest roles and says what to show.
 */
class DoorWatch(
    /** Speed above which an open door is a warning (km/h). */
    private val movingKmh: Double = 5.0,
) {
    data class Event(
        /** Doors that just opened (role ids, `door.front_left`…). */
        val opened: List<String>,
        /** Every door open now. */
        val open: List<String>,
        /** The car moves with a door open (shown once, again after every door closed). */
        val movingWarning: Boolean,
    )

    private var lastOpen: Set<String> = emptySet()
    private var warned = false

    /** What changed since the last call; null when nothing worth showing (no door data, nothing opened). */
    fun update(roles: Map<String, CanValue>): Event? {
        val known = DOORS.filter { roles[it]?.flag != null }
        if (known.isEmpty()) return null
        val open = known.filter { roles[it]?.flag == true }
        val opened = open.filter { it !in lastOpen }
        lastOpen = open.toSet()
        if (open.isEmpty()) warned = false
        val speed = roles["vehicle.speed"]?.number ?: 0.0
        val warning = open.isNotEmpty() && speed > movingKmh && !warned
        if (warning) warned = true
        return if (opened.isEmpty() && !warning) null else Event(opened, open, warning)
    }

    companion object {
        val DOORS = listOf("door.front_left", "door.front_right", "door.rear_left", "door.rear_right", "door.trunk", "door.hood")
    }
}
