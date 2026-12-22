package org.librehu.service.overlay

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import org.librehu.core.unit.VehicleState
import org.librehu.service.LibreHuService
import org.librehu.service.R
import kotlin.math.roundToInt

data class StatusOsdSettings(
    /** Off by default. */
    val enabled: Boolean = false,
    val headlights: Boolean = true,
    val reverse: Boolean = true,
    val handbrake: Boolean = true,
    val turnSignals: Boolean = true,
    /** Doors, trunk and hood from the CAN box: one opening, or the car moving with one open. */
    val doors: Boolean = true,
    /** At the top of the screen, else at the bottom. */
    val top: Boolean = true,
    val durationMs: Int = 2_000,
)

/**
 * Small indicator over every app when a vehicle input changes: headlights on / off, reverse gear, parking brake, and
 * the turn signals (shown as long as they blink). Display over other apps, in Material 3 Expressive ([StatusPills]).
 * Nothing in it is touchable: a touch anywhere closes it, and still reaches the app below.
 */
class StatusOsd private constructor(
    context: Context,
) {
    private val app = context.applicationContext
    private val prefs = LibreHuService.prefs(app)
    private val main = Handler(Looper.getMainLooper())
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<StatusOsdSettings> = _settings.asStateFlow()

    private var last: VehicleState? = null
    private var message: Item? = null
    private var turn: Item? = null

    /** The turn signal shown was closed by a touch: back with the next one. */
    private var turnClosed = false
    private var shown by mutableStateOf<List<Item>>(emptyList())
    private val window = OverlayWindow(app, "status panel", onOutside = ::close, onHeld = {}) { StatusPills(shown) }
    private val hideMessage =
        Runnable {
            message = null
            refresh()
        }

    fun update(transform: (StatusOsdSettings) -> StatusOsdSettings) {
        val s = transform(_settings.value)
        _settings.value = s
        prefs
            .edit()
            .putString(
                PREF,
                JSONObject()
                    .put("enabled", s.enabled)
                    .put("headlights", s.headlights)
                    .put("reverse", s.reverse)
                    .put("handbrake", s.handbrake)
                    .put("turn", s.turnSignals)
                    .put("doors", s.doors)
                    .put("top", s.top)
                    .put("duration", s.durationMs)
                    .toString(),
            ).apply()
        main.post { remove() }
    }

    /** Every vehicle state (any thread). The first one only sets the reference. */
    fun onState(state: VehicleState) =
        main.post {
            val old = last
            last = state
            val s = _settings.value
            if (old == null || !s.enabled || !state.powered || !Settings.canDrawOverlays(app)) {
                if (!s.enabled) {
                    message = null
                    turn = null
                    remove()
                }
                return@post
            }
            if (s.headlights && old.headlight != state.headlight) {
                show(
                    Item(
                        Icon.HEADLIGHT,
                        app.getString(if (state.headlight) R.string.osd_lights_on else R.string.osd_lights_off),
                        state.headlight,
                    ),
                )
            }
            if (s.reverse && old.reverse != state.reverse) {
                show(
                    Item(
                        Icon.REVERSE,
                        app.getString(if (state.reverse) R.string.osd_reverse_on else R.string.osd_reverse_off),
                        state.reverse,
                    ),
                )
            }
            if (s.handbrake && old.handbrake != state.handbrake) {
                show(
                    Item(
                        Icon.HANDBRAKE,
                        app.getString(if (state.handbrake) R.string.osd_brake_on else R.string.osd_brake_off),
                        state.handbrake,
                    ),
                )
            }
            if (s.turnSignals) {
                val t =
                    when {
                        state.turnLeft && state.turnRight -> Item(Icon.HAZARD, app.getString(R.string.osd_hazard), true)
                        state.turnLeft -> Item(Icon.LEFT, app.getString(R.string.osd_left), true)
                        state.turnRight -> Item(Icon.RIGHT, app.getString(R.string.osd_right), true)
                        else -> null
                    }
                if (t?.icon != turn?.icon) {
                    turn = t
                    turnClosed = false
                    refresh()
                }
            }
        }

    private val doorWatch = org.librehu.core.can.DoorWatch()

    /** The car's values by role from the CAN box (any thread): a door that opens, or the car moving with one open. */
    fun onCarRoles(roles: Map<String, org.librehu.core.can.CanValue>) =
        main.post {
            val e = doorWatch.update(roles) ?: return@post
            val s = _settings.value
            if (!s.enabled || !s.doors || !Settings.canDrawOverlays(app)) return@post
            val text =
                when {
                    e.movingWarning -> app.getString(R.string.osd_door_moving)
                    e.opened.size == 1 -> app.getString(doorName(e.opened.first()))
                    else -> app.getString(R.string.osd_doors_open, e.open.size)
                }
            show(Item(Icon.DOOR, text, e.movingWarning, urgent = e.movingWarning))
        }

    private fun doorName(role: String): Int =
        when (role) {
            "door.front_left" -> R.string.osd_door_front_left
            "door.front_right" -> R.string.osd_door_front_right
            "door.rear_left" -> R.string.osd_door_rear_left
            "door.rear_right" -> R.string.osd_door_rear_right
            "door.trunk" -> R.string.osd_door_trunk
            else -> R.string.osd_door_hood
        }

    /** Shows a sample (settings). */
    fun test() =
        main.post {
            show(Item(Icon.HEADLIGHT, app.getString(R.string.osd_lights_on), true))
        }

    private fun show(item: Item) {
        message = item
        main.removeCallbacks(hideMessage)
        main.postDelayed(hideMessage, _settings.value.durationMs.toLong())
        refresh()
    }

    private fun refresh() {
        val items = listOfNotNull(turn.takeIf { !turnClosed }, message)
        if (items.isEmpty()) {
            remove()
            return
        }
        shown = items
        val s = _settings.value
        window.show(touchable = false) {
            gravity = (if (s.top) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL
            y = (24 * app.resources.displayMetrics.density).roundToInt()
        }
    }

    /** A touch on the screen. The car moving with a door open keeps its time on screen: it is a safety warning. */
    private fun close() {
        if (message?.urgent != true) {
            main.removeCallbacks(hideMessage)
            message = null
        }
        turnClosed = true
        refresh()
    }

    /** Composes the panel ahead of its first use (the slow part on the head unit), when it is on. */
    fun prepare() {
        main.post { if (_settings.value.enabled) window.prepare() }
    }

    private fun remove() = window.hide()

    private fun load(): StatusOsdSettings {
        val d = StatusOsdSettings()
        val o = prefs.getString(PREF, null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return d
        return StatusOsdSettings(
            enabled = o.optBoolean("enabled", d.enabled),
            headlights = o.optBoolean("headlights", d.headlights),
            reverse = o.optBoolean("reverse", d.reverse),
            handbrake = o.optBoolean("handbrake", d.handbrake),
            turnSignals = o.optBoolean("turn", d.turnSignals),
            doors = o.optBoolean("doors", d.doors),
            top = o.optBoolean("top", d.top),
            durationMs = o.optInt("duration", d.durationMs),
        )
    }

    enum class Icon { HEADLIGHT, REVERSE, HANDBRAKE, LEFT, RIGHT, HAZARD, DOOR }

    data class Item(
        val icon: Icon,
        val text: String,
        val on: Boolean,
        /** Stays when the screen is touched. */
        val urgent: Boolean = false,
    )

    companion object {
        private const val PREF = "status_osd"

        @Volatile
        private var instance: StatusOsd? = null

        fun get(context: Context): StatusOsd =
            instance ?: synchronized(this) {
                instance ?: StatusOsd(context.applicationContext).also { instance = it }
            }
    }
}
