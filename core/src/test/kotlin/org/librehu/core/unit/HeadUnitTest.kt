package org.librehu.core.unit

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.librehu.core.audio.Bd37534
import org.librehu.core.mcu.JAC
import org.librehu.core.mcu.JAC_BOARD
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
    private val unit = HeadUnit(gpio, chip, store, executor, object : HeadUnit.Listener {}, JAC, JAC_BOARD)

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
    fun headlightsAskedAfterHandshakeAndOffDebounced() {
        unit.start { sent += it }
        settle()
        assertEquals(false, unit.state.headlightKnown)
        unit.onFrame(McuFrame(Mcu.CMD_VERSION, "V1".toByteArray()))
        settle()
        assertTrue(Mcu.query(Mcu.CMD_HEADLIGHT) in sent && Mcu.query(Mcu.CMD_HANDBRAKE) in sent)

        unit.onFrame(McuFrame.of(Mcu.CMD_HEADLIGHT, 1))
        settle()
        assertTrue(unit.state.headlightKnown && unit.state.headlight)
        // A short drop (dimmed ILL wire, poor contact) does not switch to day.
        unit.onFrame(McuFrame.of(Mcu.CMD_HEADLIGHT, 0))
        settle()
        unit.onFrame(McuFrame.of(Mcu.CMD_HEADLIGHT, 1))
        settle(HeadUnit.HEADLIGHT_OFF_DELAY_MS + 300)
        assertEquals(true, unit.state.headlight)
        // Off that lasts is taken.
        unit.onFrame(McuFrame.of(Mcu.CMD_HEADLIGHT, 0))
        settle()
        assertEquals(true, unit.state.headlight)
        settle(HeadUnit.HEADLIGHT_OFF_DELAY_MS + 300)
        assertEquals(false, unit.state.headlight)
        executor.shutdownNow()
    }

    /** Any sound processor: counts its start-up sequences, without a supply until [supplied]. */
    private class CountingChip(
        override val chip: String,
    ) : org.librehu.core.audio.SoundProcessor {
        val supplied = java.util.concurrent.atomic.AtomicBoolean(false)
        val inits = java.util.concurrent.atomic.AtomicInteger()
        override val isMuted = false

        override fun init(): Boolean {
            inits.incrementAndGet()
            return supplied.get()
        }

        override fun setMute(on: Boolean) = supplied.get()

        override fun selectAndroid(gainDb: Int) = supplied.get()

        override fun selectAux() = supplied.get()

        override fun setInputGain(gainDb: Int) = supplied.get()

        override fun setVolume(
            step: Int,
            offsetDb: Int,
        ) = supplied.get()

        override fun setMixing(
            step: Int?,
            offsetDb: Int,
        ) = supplied.get()

        override fun setToneDb(
            bassDb: Int,
            middleDb: Int,
            trebleDb: Int,
        ) = supplied.get()

        override fun setToneSetup(setup: org.librehu.core.audio.ToneSetup) = supplied.get()

        override fun setBalanceFade(
            balance: Int,
            fade: Int,
            trimsDb: IntArray,
        ) = supplied.get()

        override fun setLoudness(
            gainDb: Int,
            freqHz: Int,
            hicut: Int,
        ) = supplied.get()

        override fun setSubwoofer(
            on: Boolean,
            level: Int,
            config: org.librehu.core.audio.SubConfig,
        ) = supplied.get()
    }

    private fun unitWith(
        chip: org.librehu.core.audio.SoundProcessor,
        logs: MutableList<String>,
    ) = HeadUnit(
        gpio,
        chip,
        store,
        executor,
        object : HeadUnit.Listener {
            override fun onLog(message: String) {
                logs += message
            }
        },
        JAC,
        JAC_BOARD,
    )

    @Test
    fun soundProcessorInitAgainAtPowerOnWhenItFailed() {
        // 30/11: Android started with the ignition off, the MCU had cut the chip's supply: its start-up sequence failed
        // and nothing ran it again when the ignition came back (no sound). Same for every chip.
        for (name in listOf("BD37534", "BU32107", "AK7604")) {
            val chip = CountingChip(name)
            val logs = CopyOnWriteArrayList<String>()
            val u = unitWith(chip, logs)
            u.start { sent += it }
            settle()
            assertTrue(logs.any { it.endsWith("$name init: false") })

            chip.supplied.set(true)
            u.onFrame(McuFrame.of(Mcu.CMD_ACC, 1))
            settle()
            assertTrue(name, logs.contains("$name init at power on: true"))
            assertEquals(name, 2, chip.inits.get())
        }
        executor.shutdownNow()
    }

    @Test
    fun soundProcessorInitAgainAfterEachPowerOff() {
        val chip = CountingChip("AK7604").apply { supplied.set(true) }
        val logs = CopyOnWriteArrayList<String>()
        val u = unitWith(chip, logs)
        u.start { sent += it }
        settle()
        // First power on after a start that worked: no second sequence.
        u.onFrame(McuFrame.of(Mcu.CMD_ACC, 1))
        settle()
        assertEquals(1, chip.inits.get())

        // Ignition off then on: the MCU cut the supply, the sequence runs again.
        u.onFrame(McuFrame.of(Mcu.CMD_ACC, 0))
        settle()
        u.onFrame(McuFrame.of(Mcu.CMD_ACC, 1))
        settle()
        assertEquals(2, chip.inits.get())

        // The screen on of the same wake up does not run it a third time.
        u.reinitAudio()
        settle()
        assertEquals(2, chip.inits.get())
        assertTrue(logs.contains("AK7604 init after a standby: already done at the power on"))
        executor.shutdownNow()
    }

    @Test
    fun soundProcessorRetriedWhileTheSupplyComesUp() {
        val chip = CountingChip("BU32107")
        val logs = CopyOnWriteArrayList<String>()
        val u = unitWith(chip, logs)
        u.start { sent += it }
        settle()
        u.onFrame(McuFrame.of(Mcu.CMD_ACC, 1))
        settle()
        assertTrue(logs.contains("BU32107 init at power on: false"))
        chip.supplied.set(true)
        settle(HeadUnit.DSP_RETRY_MS + 200)
        assertTrue(logs.contains("BU32107 init at power on, try 2: true"))
        assertEquals(3, chip.inits.get())
        executor.shutdownNow()
    }

    @Test
    fun bd37534RegistersWrittenAgainAtPowerOn() {
        val supplied = java.util.concurrent.atomic.AtomicBoolean(false)
        val r = ConcurrentHashMap<Int, Int>()
        val dsp =
            Bd37534({ reg, v ->
                if (supplied.get()) r[reg] = v
                supplied.get()
            }, sleep = {})
        val logs = CopyOnWriteArrayList<String>()
        val u = unitWith(dsp, logs)
        u.start { sent += it }
        settle()
        supplied.set(true)
        u.onFrame(McuFrame.of(Mcu.CMD_ACC, 1))
        settle()
        assertEquals(0xB7, r[Bd37534.SETUP_1])
        assertEquals(0, r[Bd37534.INPUT_GAIN]!! and 0x80) // unmuted once powered
        executor.shutdownNow()
    }

    /** A chip that keeps the volume steps it was given, and whether the sound was cut at that time. */
    private class VolumeChip : org.librehu.core.audio.SoundProcessor by Bd37534({ _, _ -> true }, sleep = {}) {
        val steps = CopyOnWriteArrayList<Int>()

        override fun setVolume(
            step: Int,
            offsetDb: Int,
        ): Boolean {
            steps += step
            return true
        }
    }

    private fun softUnit(
        chip: VolumeChip,
        ms: Long,
    ): HeadUnit {
        saved = HeadUnitSettings(volume = 12)
        val u = HeadUnit(gpio, chip, store, executor, object : HeadUnit.Listener {}, JAC, JAC_BOARD, softStartMs = { ms })
        u.start { sent += it }
        settle()
        return u
    }

    private fun HeadUnit.acc(on: Int) = onFrame(McuFrame.of(Mcu.CMD_ACC, on))

    @Test
    fun volumeClimbsBackAfterAStandby() {
        val chip = VolumeChip()
        val u = softUnit(chip, 180)
        u.acc(1)
        settle(100)
        // The first start is no standby: the volume at once.
        assertEquals(setOf(12), chip.steps.toSet())

        u.acc(0)
        settle()
        chip.steps.clear()
        u.acc(1)
        settle(500)
        assertEquals((3..12).toList(), chip.steps.distinct())
        assertEquals(chip.steps.sorted(), chip.steps.toList())
        assertEquals(12, saved.volume)
        executor.shutdownNow()
    }

    @Test
    fun volumeClimbsAgainWhenTheMusicStarts() {
        val chip = VolumeChip()
        val u = softUnit(chip, 90)
        u.acc(1)
        settle()
        chip.steps.clear()
        u.softStart()
        settle(300)
        assertEquals((3..12).toList(), chip.steps.distinct())
        executor.shutdownNow()
    }

    @Test
    fun volumeChangedWhileItClimbsMovesTheEndWithoutAJump() {
        val chip = VolumeChip()
        val u = softUnit(chip, 450)
        u.acc(1)
        settle()
        chip.steps.clear()
        u.softStart()
        settle(120)
        u.changeSettings { it.copy(volume = 8) }
        settle(600)
        assertEquals((3..8).toList(), chip.steps.distinct())
        assertEquals(8, saved.volume)
        // Lower than the step it had reached: down at once, and it stays there.
        chip.steps.clear()
        u.softStart()
        settle(300)
        u.changeSettings { it.copy(volume = 1) }
        settle(300)
        assertEquals(1, chip.steps.last())
        executor.shutdownNow()
    }

    @Test
    fun volumeAtOnceWithoutTheOption() {
        val chip = VolumeChip()
        val u = softUnit(chip, 0)
        u.acc(1)
        settle()
        u.acc(0)
        settle()
        u.acc(1)
        u.softStart()
        settle(200)
        assertEquals(setOf(12), chip.steps.toSet())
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
                JAC,
                JAC_BOARD,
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
    fun qfHandshakeAckAndResume() {
        val qf =
            HeadUnit(
                gpio,
                null,
                store,
                executor,
                object : HeadUnit.Listener {},
                protocol = McuProfiles.protocolFor(McuProfiles.builtIn("qf-uis7862")),
                board = McuProfiles.builtIn("qf-uis7862").board,
            )
        qf.start { sent += it }
        settle()
        assertEquals(McuFrame.of(0x01, 0x10, 0x00), sent.first())
        // The MCU's ACC message is acknowledged; its ACK of the boot message ends the handshake.
        qf.onFrame(McuFrame.of(0x01, 0x24, 0x00))
        qf.onFrame(McuFrame.of(0x02, 0x10, 0x00))
        settle()
        assertTrue(McuFrame.of(0x02, 0x24) in sent)
        assertTrue(qf.state.acc)
        // The MCU holds QF's audio: it gets the user's volume once it answered.
        assertTrue(sent.any { it.cmd == 0x01 && it.data.isNotEmpty() && (it.data[0].toInt() and 0xFF) == 0x83 })
        // Wake-up from standby: the resume message, not the boot one.
        sent.clear()
        qf.wake()
        settle()
        assertEquals(McuFrame.of(0x01, 0x10, 0x02), sent.first())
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
        val delayed = HeadUnit(gpio, chip, store, executor, object : HeadUnit.Listener {}, JAC, JAC_BOARD, accOffDelayMs = { 300L })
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
    fun mcuClockTakenOnlyWhenItWasSet() {
        val clocks = CopyOnWriteArrayList<LocalDateTime>()
        val logs = CopyOnWriteArrayList<String>()
        val u =
            HeadUnit(
                gpio,
                chip,
                store,
                executor,
                object : HeadUnit.Listener {
                    override fun onMcuClock(time: LocalDateTime) {
                        clocks += time
                    }

                    override fun onLog(message: String) {
                        logs += message
                    }
                },
                JAC,
                JAC_BOARD,
            )
        u.start { sent += it }
        settle()
        // After a power cut the MCU counts from 2000-01-01: Android's clock is kept.
        u.onFrame(McuFrame.of(0x09, 0, 20, 0, 1, 1))
        u.onFrame(McuFrame.of(0x09, 1, 0, 0, 49))
        settle()
        assertTrue(clocks.isEmpty())
        assertTrue(logs.any { "MCU clock not set" in it })
        // A real date is taken, here when it is asked again.
        u.pullClockFromMcu()
        settle()
        u.onFrame(McuFrame.of(0x09, 0, 20, 26, 11, 21))
        u.onFrame(McuFrame.of(0x09, 1, 20, 22, 17))
        settle()
        assertEquals(listOf(LocalDateTime.of(2026, 11, 21, 20, 22, 17)), clocks.toList())
    }

    @Test
    fun kswHeartbeatCanCopyAndClock() {
        val ksw = McuProfiles.protocolFor(McuProfiles.builtIn("ksw-px6"))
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
                board = McuProfiles.builtIn("ksw-px6").board,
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
                JAC,
                JAC_BOARD,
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
