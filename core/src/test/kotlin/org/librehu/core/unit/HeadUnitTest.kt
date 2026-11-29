package org.librehu.core.unit

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.librehu.core.audio.Bd37534
import org.librehu.core.mcu.Mcu
import org.librehu.core.mcu.McuFrame
import org.librehu.core.mcu.McuProfiles
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class HeadUnitTest {
    private val outputs = ConcurrentHashMap<Int, Boolean>()
    private val writes = CopyOnWriteArrayList<Pair<Int, Boolean>>()
    private val inputs = ConcurrentHashMap<Int, Int>()
    private val gpio =
        object : Gpio {
            override fun set(
                gpio: Int,
                high: Boolean,
            ): Boolean {
                outputs[gpio] = high
                writes += gpio to high
                return true
            }

            override fun read(gpio: Int): Int = inputs[gpio] ?: 1
        }
    private val regs = ConcurrentHashMap<Int, Int>()
    private val chip =
        Bd37534({ r, v ->
            regs[r] = v
            true
        }, sleep = {})
    private var saved = HeadUnitSettings(externalAmp = true)
    private val store =
        object : SettingsStore {
            override fun load() = saved

            override fun save(settings: HeadUnitSettings) {
                saved = settings
            }
        }
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private val sent = CopyOnWriteArrayList<McuFrame>()
    private val unit = HeadUnit(gpio, chip, store, executor, object : HeadUnit.Listener {})

    private fun settle(ms: Long = 50) {
        Thread.sleep(ms)
        executor.submit {}.get(1, TimeUnit.SECONDS)
    }

    @Test
    fun startupHandshakeAndAcc() {
        unit.start { sent += it }
        settle()
        assertEquals(Mcu.pcReady(), sent.first())
        assertEquals(true, outputs[BoardGpio.AMP_MUTE])
        assertEquals(0x80, regs[Bd37534.INPUT_GAIN]!! and 0x80) // muted until ACC

        unit.onFrame(McuFrame.of(Mcu.CMD_ACC, 1))
        settle(HeadUnit.BACKLIGHT_DELAY_MS + 200)
        assertTrue(unit.state.acc && unit.state.mcuOnline)
        assertEquals(false, outputs[BoardGpio.AMP_MUTE])
        assertEquals(true, outputs[BoardGpio.BACKLIGHT])
        assertEquals(0, regs[Bd37534.INPUT_GAIN]!! and 0x80)
        assertTrue(Mcu.externalAmp(true) in sent && Mcu.mute(false) in sent)

        unit.onFrame(McuFrame.of(Mcu.CMD_ACC, 0))
        settle()
        assertEquals(false, outputs[BoardGpio.BACKLIGHT])
        assertEquals(true, outputs[BoardGpio.AMP_MUTE])
        assertEquals(Mcu.externalAmp(false), sent.last { it.cmd == Mcu.CMD_EXT_AMP })
        executor.shutdownNow()
    }

    @Test
    fun usbHubResetAtPowerOffAndOnRequest() {
        unit.start { sent += it }
        settle()
        // Started with the ignition off: no reset.
        assertTrue(writes.none { it.first == BoardGpio.USB_HUB_RESET })

        unit.onFrame(McuFrame.of(Mcu.CMD_ACC, 1))
        settle()
        unit.onFrame(McuFrame.of(Mcu.CMD_ACC, 0))
        settle(HeadUnit.USB_HUB_RESET_PULSE_MS + 100)
        assertEquals(
            listOf(BoardGpio.USB_HUB_RESET to false, BoardGpio.USB_HUB_RESET to true),
            writes.filter { it.first == BoardGpio.USB_HUB_RESET },
        )

        writes.clear()
        assertTrue(unit.resetUsbHub())
        settle(HeadUnit.USB_HUB_RESET_PULSE_MS + 100)
        assertEquals(
            listOf(BoardGpio.USB_HUB_RESET to false, BoardGpio.USB_HUB_RESET to true),
            writes.filter { it.first == BoardGpio.USB_HUB_RESET },
        )
        executor.shutdownNow()
    }

    @Test
    fun invertedInputs() {
        val inv =
            HeadUnit(
                gpio,
                chip,
                store,
                executor,
                object : HeadUnit.Listener {},
                inverted = { setOf(VehicleInput.HANDBRAKE, VehicleInput.REVERSE) },
            )
        inv.start { sent += it }
        inputs[BoardGpio.REVERSE] = 1 // high = not engaged, inverted: engaged
        inv.onFrame(McuFrame.of(Mcu.CMD_HANDBRAKE, 0))
        settle(700)
        assertTrue(inv.state.handbrake)
        assertTrue(inv.state.reverse)
        executor.shutdownNow()
    }

    @Test
    fun simulatedFrameIsDecodedButNotSent() {
        unit.start { sent += it }
        settle()
        val before = sent.size
        unit.simulate(McuFrame.of(Mcu.CMD_HANDBRAKE, 1))
        settle()
        assertTrue(unit.state.handbrake)
        assertEquals(before, sent.size)
        executor.shutdownNow()
    }

    @Test
    fun reverseFromGpioAndSettingsPersisted() {
        unit.start { sent += it }
        inputs[BoardGpio.REVERSE] = 0
        settle(700)
        assertTrue(unit.state.reverse)

        unit.changeSettings { it.copy(volume = 99, bassDb = 8) }
        settle()
        assertEquals(Bd37534.MAX_VOLUME, saved.volume)
        assertEquals(Bd37534.tone(14), regs[Bd37534.BASS_GAIN])
        executor.shutdownNow()
    }

    @Test
    fun radioAntennaFollowsAcc() {
        unit.start { sent += it }
        unit.setRadioAntenna(true)
        settle()
        // ACC still off: request kept, antenna not powered.
        assertEquals(false, outputs[BoardGpio.RADIO_ANTENNA])
        unit.onFrame(McuFrame.of(Mcu.CMD_ACC, 1))
        settle()
        assertEquals(true, outputs[BoardGpio.RADIO_ANTENNA])
        assertEquals(Mcu.antenna(true), sent.last { it.cmd == Mcu.CMD_ANTENNA })
        unit.onFrame(McuFrame.of(Mcu.CMD_ACC, 0))
        settle()
        assertEquals(false, outputs[BoardGpio.RADIO_ANTENNA])
        executor.shutdownNow()
    }

    @Test
    fun shortAccDropDuringEngineStartIsIgnored() {
        val delayed = HeadUnit(gpio, chip, store, executor, object : HeadUnit.Listener {}, accOffDelayMs = { 300L })
        delayed.start { sent += it }
        delayed.onFrame(McuFrame.of(Mcu.CMD_ACC, 1))
        settle(HeadUnit.BACKLIGHT_DELAY_MS + 200)
        assertEquals(true, outputs[BoardGpio.BACKLIGHT])

        // Cranking: ACC off for less than the delay.
        delayed.onFrame(McuFrame.of(Mcu.CMD_ACC, 0))
        settle(100)
        delayed.onFrame(McuFrame.of(Mcu.CMD_ACC, 1))
        settle(400)
        assertTrue(delayed.state.acc && delayed.state.powered)
        assertEquals(true, outputs[BoardGpio.BACKLIGHT])
        assertEquals(Mcu.externalAmp(true), sent.last { it.cmd == Mcu.CMD_EXT_AMP })

        // Really off: cut once the delay is over.
        delayed.onFrame(McuFrame.of(Mcu.CMD_ACC, 0))
        settle(100)
        // The ignition is reported off at once, the power stays until the delay is over.
        assertEquals(false, delayed.state.acc)
        assertTrue(delayed.state.powered)
        assertEquals(true, outputs[BoardGpio.BACKLIGHT])
        settle(400)
        assertEquals(false, delayed.state.powered)
        assertEquals(false, outputs[BoardGpio.BACKLIGHT])
        executor.shutdownNow()
    }

    @Test
    fun sleepTimerFrame() {
        unit.start { sent += it }
        unit.setSleepTimer(8)
        settle()
        assertEquals(McuFrame.of(Mcu.CMD_SLEEP_TIMER, 8), sent.last())
        executor.shutdownNow()
    }

    /** KSW: version request, heartbeat every second, car frames copied to the CAN engine, date and time in one frame. */
    @Test
    fun kswHeartbeatCanCopyAndClock() {
        val ksw = McuProfiles.protocolFor(McuProfiles.KSW_PX6)
        val can = CopyOnWriteArrayList<ByteArray>()
        val ex = Executors.newSingleThreadScheduledExecutor()
        val u =
            HeadUnit(
                gpio,
                null,
                store,
                ex,
                object : HeadUnit.Listener {
                    override fun onCanData(bytes: ByteArray) {
                        can += bytes
                    }
                },
                clock = { LocalDateTime.of(2026, 11, 8, 13, 45, 30) },
                protocol = ksw,
                board = McuProfiles.KSW_PX6.board,
            )
        val out = CopyOnWriteArrayList<McuFrame>()
        u.start { out += it }
        Thread.sleep(1300)
        ex.submit {}.get(1, TimeUnit.SECONDS)
        assertEquals(McuFrame.of(0x61, 0x00), out.first())
        assertTrue(McuFrame.of(0x68, 0x08, 0x00) in out)
        val brake = McuFrame.of(0xA1, 0x10, 0x08, 0x00)
        u.onFrame(brake)
        ex.submit {}.get(1, TimeUnit.SECONDS)
        assertTrue(u.state.handbrake)
        assertEquals(1, can.size)
        assertArrayEquals(ksw.encode(brake), can[0])
        u.pushClockToMcu()
        assertTrue(McuFrame.of(0x64, 26, 11, 8, 13, 45, 30, 0) in out)
        ex.shutdownNow()
    }

    @Test
    fun failedGpioWriteIsLoggedOnceThenRecovery() {
        val logs = CopyOnWriteArrayList<String>()
        var writable = false
        val reachable =
            object : Gpio {
                override fun set(
                    gpio: Int,
                    high: Boolean,
                ): Boolean = writable

                override fun read(gpio: Int): Int = 1
            }
        val ex = Executors.newSingleThreadScheduledExecutor()
        val u =
            HeadUnit(
                reachable,
                chip,
                store,
                ex,
                object : HeadUnit.Listener {
                    override fun onLog(message: String) {
                        logs += message
                    }
                },
            )
        val settleU = { ms: Long ->
            Thread.sleep(ms)
            ex.submit {}.get(1, TimeUnit.SECONDS)
        }
        u.start { }
        settleU(50)
        u.onFrame(McuFrame.of(Mcu.CMD_ACC, 1))
        settleU(HeadUnit.BACKLIGHT_DELAY_MS + 200)
        u.onFrame(McuFrame.of(Mcu.CMD_ACC, 0))
        settleU(50)
        val amp = "GPIO ${BoardGpio.AMP_MUTE}:"
        assertEquals(1, logs.count { it.startsWith("$amp write failed") })
        assertTrue(logs.first { it.startsWith("$amp write failed") }.contains("amplifier mute"))

        writable = true
        u.onFrame(McuFrame.of(Mcu.CMD_ACC, 1))
        settleU(HeadUnit.BACKLIGHT_DELAY_MS + 200)
        assertEquals(1, logs.count { it == "$amp written again" })
        ex.shutdownNow()
    }
}
