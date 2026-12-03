package org.librehu.service.car

import android.util.Log
import org.librehu.core.can.CarControl as Control
import org.librehu.core.can.CarControls
import org.librehu.service.ServiceState
import org.librehu.service.can.CanBoxTalk
import java.util.concurrent.Executors

/**
 * Changes what the car lets the head unit change through the CAN box (the climate): only the controls the selected car
 * profile has commands for ([CarControls.available]); nothing is offered otherwise. The messages of one change go out
 * one after the other, [GAP_MS] apart, as presses on the climate panel would (a box drops messages sent too close).
 */
object CarControl {
    private const val TAG = "LibreHU-CarControl"
    private const val GAP_MS = 150L

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "car-control").apply { isDaemon = true } }

    /** The controls possible with the current car profile. */
    fun available(): List<Control> = CarControls.available(CanBoxTalk.commandNames())

    /**
     * Takes control [id] to [value] (1 / 0 for a switch, °C, steps). False when the profile has no command for it, or
     * when it cannot be done without knowing the current state (a toggle, a step).
     */
    fun set(
        id: String,
        value: Double,
    ): Boolean {
        val commands = CanBoxTalk.commandNames()
        val current = CarDataHub.values.value[id]?.value
        val plan = CarControls.plan(id, commands, current, value)
        if (plan.isEmpty()) {
            Log.i(TAG, "$id -> $value: nothing to send (commands ${commands.filter { it.startsWith(id) }}, current ${current?.display()})")
            return false
        }
        worker.execute {
            for ((i, c) in plan.withIndex()) {
                if (i > 0) Thread.sleep(GAP_MS)
                if (!CanBoxTalk.command(c.name, c.value)) {
                    ServiceState.addLog("Car control $id: command ${c.name} not sent (box link down or data not built)")
                    return@execute
                }
            }
            Log.i(TAG, "$id -> $value: ${plan.size} message(s)")
        }
        return true
    }
}
