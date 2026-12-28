package org.librehu.core.unit

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.librehu.core.audio.Bd37534
import org.librehu.core.mcu.JAC
import org.librehu.core.mcu.JAC_BOARD
import org.librehu.core.mcu.Mcu
import org.librehu.core.mcu.McuFrame
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Starting the car with the headlights on. The MCU is the Jancar JCST one (MCU-tools-app mcu_firmware.md 6.3 / 6.5):
 * its headlights frame is "ILL and the SoC running", sent when that changes (so "0" at each ignition off) and
 * answered to F0 0B 00.
 */
class HeadlightStartTest {
    private val gpio =
        object : Gpio {
            override fun set(
                gpio: Int,
                high: Boolean,
            ) = true

            override fun read(gpio: Int): Int = 1
        }
    private val chip = Bd37534({ _, _ -> true }, sleep = {})
    private var saved = HeadUnitSettings()
    private val store =
        object : SettingsStore {
            override fun load() = saved

            override fun save(settings: HeadUnitSettings) {
                saved = settings
            }
        }
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private val sent = CopyOnWriteArrayList<McuFrame>()
    private val unit = HeadUnit(gpio, chip, store, executor, object : HeadUnit.Listener {}, JAC, JAC_BOARD)
    private val ask = Mcu.query(Mcu.CMD_HEADLIGHT)

    @After fun stop() {
        executor.shutdownNow()
    }

    private fun settle(ms: Long = 50) {
        Thread.sleep(ms)
        executor.submit {}.get(1, TimeUnit.SECONDS)
    }

    private fun mcu(
        cmd: Int,
        v: Int,
    ) {
        unit.onFrame(McuFrame.of(cmd, v))
        settle()
    }

    private fun asks() = sent.count { it == ask }

    /** Started, PC_READY answered (ignition, version), headlights on as the answer to the query. */
    private fun runningWithLightsOn() {
        unit.start { sent += it }
        settle()
        mcu(Mcu.CMD_ACC, 1)
        unit.onFrame(McuFrame(Mcu.CMD_VERSION, "JCST".toByteArray()))
        settle()
        mcu(Mcu.CMD_HEADLIGHT, 1)
        assertTrue(unit.state.headlightKnown && unit.state.headlight)
    }

    @Test
    fun askedOnceWhenAnswered() {
        runningWithLightsOn()
        settle(HeadUnit.INPUTS_ANSWER_MS + 300)
        assertEquals(1, asks())
    }

    @Test
    fun askedAgainWhileUnansweredThenGivesUp() {
        unit.start { sent += it }
        settle()
        unit.onFrame(McuFrame(Mcu.CMD_VERSION, "JCST".toByteArray()))
        settle(HeadUnit.INPUTS_ANSWER_MS * HeadUnit.INPUTS_TRIES + 500)
        assertEquals(HeadUnit.INPUTS_TRIES, asks())
        assertEquals(false, unit.state.headlightKnown)
    }

    @Test
    fun offOfTheIgnitionOffIsNotLightsOff() {
        runningWithLightsOn()
        mcu(Mcu.CMD_ACC, 0)
        mcu(Mcu.CMD_HEADLIGHT, 0)
        settle(HeadUnit.HEADLIGHT_OFF_DELAY_MS + 300)
        assertEquals(true, unit.state.headlight)
    }

    @Test
    fun offJustBeforeTheIgnitionOffIsDropped() {
        runningWithLightsOn()
        mcu(Mcu.CMD_HEADLIGHT, 0)
        mcu(Mcu.CMD_ACC, 0)
        settle(HeadUnit.HEADLIGHT_OFF_DELAY_MS + 300)
        assertEquals(true, unit.state.headlight)
    }

    /** Engine start or short stop: ignition back without a handshake, the MCU's own frame lost. */
    @Test
    fun askedAgainAtIgnitionOn() {
        runningWithLightsOn()
        mcu(Mcu.CMD_ACC, 0)
        mcu(Mcu.CMD_HEADLIGHT, 0)
        mcu(Mcu.CMD_ACC, 1)
        assertEquals(1, asks())
        settle(HeadUnit.INPUTS_AFTER_ACC_MS + 200)
        assertEquals(2, asks())
        mcu(Mcu.CMD_HEADLIGHT, 1)
        assertEquals(true, unit.state.headlight)
    }

    /** Headlights switched off while the car was parked: the answer at the ignition on is taken (after the delay). */
    @Test
    fun lightsSwitchedOffWhileParked() {
        runningWithLightsOn()
        mcu(Mcu.CMD_ACC, 0)
        mcu(Mcu.CMD_HEADLIGHT, 0)
        mcu(Mcu.CMD_ACC, 1)
        settle(HeadUnit.INPUTS_AFTER_ACC_MS + 200)
        mcu(Mcu.CMD_HEADLIGHT, 0)
        settle(HeadUnit.HEADLIGHT_OFF_DELAY_MS + 300)
        assertEquals(false, unit.state.headlight)
    }

    /** Standby and wake (screen on): PC_READY again, version, asked again. */
    @Test
    fun askedAgainAfterAWake() {
        runningWithLightsOn()
        mcu(Mcu.CMD_ACC, 0)
        mcu(Mcu.CMD_HEADLIGHT, 0)
        unit.wake()
        settle()
        mcu(Mcu.CMD_ACC, 1)
        unit.onFrame(McuFrame(Mcu.CMD_VERSION, "JCST".toByteArray()))
        settle()
        assertEquals(true, unit.state.headlight)
        assertTrue(asks() >= 2)
    }
}
