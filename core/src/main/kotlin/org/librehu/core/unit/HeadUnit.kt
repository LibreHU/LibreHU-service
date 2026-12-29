package org.librehu.core.unit

import org.librehu.core.audio.Bd37534
import org.librehu.core.audio.Bu32107
import org.librehu.core.audio.Bu32107Settings
import org.librehu.core.audio.SoundProcessor
import org.librehu.core.audio.SubConfig
import org.librehu.core.audio.ToneSetup
import org.librehu.core.mcu.BoardSpec
import org.librehu.core.mcu.McuEvent
import org.librehu.core.mcu.McuFrame
import org.librehu.core.mcu.McuProtocol
import org.librehu.core.mcu.McuTransport
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** SoC GPIOs through `/dev/gpios_ioctl`. */
interface Gpio {
    fun set(
        gpio: Int,
        high: Boolean,
    ): Boolean

    /** Level 0/1, or -1 on error. Reading also switches the pin to input (driver behaviour): inputs only. */
    fun read(gpio: Int): Int
}

/** Vehicle inputs whose polarity can be inverted (wiring or car active the other way). */
enum class VehicleInput { REVERSE, HANDBRAKE, HEADLIGHT, TURN_LEFT, TURN_RIGHT }

data class VehicleState(
    val mcuOnline: Boolean = false,
    /** Ignition line as the MCU reports it, at once. */
    val acc: Boolean = false,
    /**
     * Head unit powered as if the ignition were on: follows [acc], but goes off only after the engine-start delay
     * (screen, sound, amplifier and standby follow this one).
     */
    val powered: Boolean = false,
    val handbrake: Boolean = false,
    val headlight: Boolean = false,
    /**
     * False until the MCU told the headlights (by itself or answering the query sent after the handshake): before,
     * [headlight] is only the default, not the car's state.
     */
    val headlightKnown: Boolean = false,
    val reverse: Boolean = false,
    val turnLeft: Boolean = false,
    val turnRight: Boolean = false,
    val mcuVersion: String = "",
)

data class HeadUnitSettings(
    val volume: Int = 12,
    val muted: Boolean = false,
    /** Bass / middle / treble gains, dB (-20..+20, 1 dB steps). */
    val bassDb: Int = 0,
    val middleDb: Int = 0,
    val trebleDb: Int = 0,
    /** Centre frequency and Q of the three bands. */
    val tone: ToneSetup = ToneSetup(),
    val balance: Int = Bd37534.FADER_CENTER,
    val fade: Int = Bd37534.FADER_CENTER,
    /** Loudness gain (0..20 dB), centre frequency (250/400/800 Hz) and high cut (1..4). */
    val loudness: Int = 0,
    val loudnessFreq: Int = 800,
    val loudnessHicut: Int = 1,
    val subwoofer: Boolean = false,
    val subLevel: Int = Bd37534.SUB_DEFAULT_LEVEL,
    /** Subwoofer low-pass (55/85/120/160 Hz), phase and output select. */
    val sub: SubConfig = SubConfig(),
    /** Own level of each speaker on top of balance / fader, dB, in the order FL, FR, RL, RR. */
    val trims: List<Int> = listOf(0, 0, 0, 0),
    /** Highest volume step the controls reach (below the amplifier's clipping point, for instance). */
    val maxVolume: Int = Bd37534.MAX_VOLUME,
    /** Tone and loudness of the chip held flat (the equaliser is in ViPER4Android), the user's values kept. */
    val toneByViper: Boolean = false,
    val externalAmp: Boolean = false,
    /** Gain of the Android input of the BD37534, dB (0..[Bd37534.ANDROID_GAIN_MAX]). */
    val androidInputGain: Int = 0,
    /** Settings only a ROHM BU32107 has (13-band EQ, high-pass, P2Bass, time alignment...), unused elsewhere. */
    val bu: Bu32107Settings = Bu32107Settings(),
    /** Settings of the AKM AK7604 with Jancar's program (speaker high-pass, P2Bass, subwoofer filters). */
    val ak: org.librehu.core.audio.Ak7604Settings = org.librehu.core.audio.Ak7604Settings(),
)

interface SettingsStore {
    fun load(): HeadUnitSettings

    fun save(settings: HeadUnitSettings)
}

/**
 * Core behaviour of the head unit, replacing the parts of ivi-services' `IVICore` and platform layer that matter on
 * the UJC201: MCU handshake, ACC handling (backlight, mute, external amplifier), SoC GPIO inputs, clock sync and the
 * BD37534 settings. Everything runs on [executor] (single thread), so state needs no locking.
 */
class HeadUnit(
    private val gpio: Gpio,
    private val dsp: SoundProcessor?,
    private val store: SettingsStore,
    private val executor: ScheduledExecutorService,
    private val listener: Listener,
    private val protocol: McuProtocol,
    private val board: BoardSpec,
    private val clock: () -> LocalDateTime = { LocalDateTime.now() },
    /** Set Android's clock from the MCU's RTC (once per start, see [Listener.onMcuClock]). */
    private val clockFromMcu: () -> Boolean = { true },
    /** Send Android's clock to the MCU every minute. */
    private val clockToMcu: () -> Boolean = { true },
    /**
     * Frame disarming the MCU's watchdog, sent after each PC_READY; null = do not disarm. Default of the protocol:
     * [McuProtocol.watchdogOff].
     */
    private val watchdogFrame: () -> McuFrame? = { null },
    /** Read the turn signal inputs (GPIO 7 / 6). Off: never reported (inputs not wired). */
    private val turnSignals: () -> Boolean = { true },
    /** Inputs reported the other way round (MCU frames and SoC GPIO alike). */
    private val inverted: () -> Set<VehicleInput> = { emptySet() },
    private val now: () -> Long = { System.currentTimeMillis() },
    /**
     * Ignition off ignored for this long (ms): the ACC line drops while the engine cranks. Screen, sound and amplifier
     * stay on, and nothing is reported, when it comes back within that time.
     */
    private val accOffDelayMs: () -> Long = { 0L },
    /** Time the volume takes to climb back after a standby (ms); 0 = at once. */
    private val softStartMs: () -> Long = { 0L },
) : McuTransport.Listener {
    interface Listener {
        fun onStateChanged(state: VehicleState) {}

        fun onSettingsChanged(settings: HeadUnitSettings) {}

        fun onMcuFrame(
            frame: McuFrame,
            fromMcu: Boolean,
        ) {}

        fun onKey(key: McuEvent.Key) {}

        fun onCanData(bytes: ByteArray) {}

        /**
         * The MCU answered PC_READY (version received). [watchdogDisarmed]: the watchdog frame was sent. Called after
         * each handshake (start, wake up).
         */
        fun onHandshake(watchdogDisarmed: Boolean) {}

        /**
         * Nothing at all from the MCU since the start, PC_READY [HANDSHAKE_TRIES] times unanswered: the SoC was started
         * while the MCU sleeps, i.e. with the ignition off (30/11: a failed standby ended in a shutdown, the power came
         * back at once and Android started again, ignition off).
         */
        fun onMcuSilent() {}

        /** First date/time sent by the MCU since start (its RTC keeps time while the SoC is off). */
        fun onMcuClock(time: LocalDateTime) {}

        fun onLog(message: String) {}
    }

    @Volatile
    var state = VehicleState()
        private set

    @Volatile
    var settings = store.load()
        private set

    private var sender: (McuFrame) -> Unit = {}
    private var backlightTask: ScheduledFuture<*>? = null
    private var headlightOffTask: ScheduledFuture<*>? = null

    /** Ignition as the MCU last told it; null = not told yet (an MCU that never reports it changes nothing below). */
    private var mcuAcc: Boolean? = null

    /** Asking the headlights and the handbrake, again while no headlights frame came ([askInputs]). */
    private var inputsTask: ScheduledFuture<*>? = null
    private var headlightHeard = false
    private var mcuDate: McuEvent.Date? = null

    /** Input of the sound processor: the Android audio or the AUX jack (not saved: Android again at each start). */
    @Volatile
    var source = SOURCE_ANDROID
        private set

    /** Audio cut whatever the settings (safe shutdown screen). */
    @Volatile
    private var forcedMute = false

    /** Safe shutdown: sound cut (chip, amplifier) without touching the user's mute setting; false brings it back. */
    fun setForcedMute(on: Boolean) =
        executor.execute {
            forcedMute = on
            applyMute(settings.muted || !state.powered || on)
        }

    /** Antenna requested by the radio app; powered only while ACC is on. */
    @Volatile
    var radioAntennaRequested = false
        private set
    private var clockReceived = false

    /** Starts with [send] as the way to the MCU (usually [McuTransport.send]). */
    fun start(send: (McuFrame) -> Unit) {
        sender = send
        executor.execute {
            // PC_READY first: after a SoC reset the MCU waits 10 s at most for it. The audio stays muted meanwhile.
            setGpio(board.ampMuteGpio, true)
            handshake()
            val ok = dsp?.init()
            dspReady = ok == true
            if (dspReady) dspInitAtNs = System.nanoTime()
            log("MCU protocol: ${protocol.name}; ${dsp?.chip ?: "sound processor"} init: ${ok ?: "absent"}")
            applyAudio()
        }
        executor.scheduleWithFixedDelay(guarded("GPIO poll", ::pollGpio), 500, GPIO_POLL_MS, TimeUnit.MILLISECONDS)
        executor.scheduleWithFixedDelay(guarded("clock to the MCU", ::syncClockToMcu), 60, 60, TimeUnit.SECONDS)
        // The heartbeat some MCUs want from the head unit (KSW: without it the MCU takes the SoC for dead).
        val beat = protocol.beatMs
        // Junsun TS: no beat before the handshake (beat() null until then), so the period alone decides.
        if (beat > 0) {
            executor.scheduleWithFixedDelay(guarded("MCU heartbeat") { sendIf(protocol.beat()) }, beat, beat, TimeUnit.MILLISECONDS)
        }
    }

    /**
     * A periodic task that outlives its errors: the executor stops a periodic task for good, without a word, the first
     * time it throws (ScheduledExecutorService.scheduleWithFixedDelay), and the reverse gear, the turn signals or the
     * clock would no longer be read. Here the error is logged (not again while it is the same) and the task goes on.
     */
    private fun guarded(
        what: String,
        task: () -> Unit,
    ): Runnable {
        var last: String? = null
        return Runnable {
            try {
                task()
            } catch (e: Exception) {
                val m = "$what: $e"
                if (m != last) log(m)
                last = m
            }
        }
    }

    /**
     * The SoC comes back from standby: the MCU waits for PC_READY again (10 s at most on firmware 2024.08.09, then it
     * cuts the SoC). Call it on screen on / resume.
     */
    fun wake() = executor.execute { handshake(resume = true) }

    /** Runs [task] on the head unit's thread, where every chip access happens. */
    fun runOnUnit(task: () -> Unit) = executor.execute(task)

    /**
     * After a real standby: the MCU cut the sound processor's supply, so its registers are back to their power-on
     * values (setup, input selector) while [Bd37534] still caches the old ones; only volume, tone, faders and mute were
     * written again, and the chip stayed silent on the wrong input. Start-up sequence again, then the input of the
     * current source and all the settings, as [start] does; muted until then.
     */
    fun reinitAudio() =
        executor.execute {
            val dsp = dsp ?: return@execute
            // The power on of the same wake up may have done it a moment ago (see setPower).
            if (dspReady && System.nanoTime() - dspInitAtNs < DSP_REINIT_SKIP_NS) {
                log("${dsp.chip} init after a standby: already done at the power on")
                return@execute
            }
            initDsp("after a standby")
            climbVolume()
            applyAudio()
        }

    // PC_READY until the MCU answers with its version (ivi-services: again after 4 s without version).
    private var handshakeDone = false
    private var handshakeTries = 0
    private var handshakeTask: ScheduledFuture<*>? = null
    private var watchdogSent = false

    private fun handshake(resume: Boolean = false) {
        handshakeDone = false
        handshakeTries = 0
        sendPcReady(resume)
    }

    private fun sendPcReady(resume: Boolean) {
        handshakeTask?.cancel(false)
        handshakeTries++
        protocol.handshakeFrames(resume).forEach { sendToMcu(it) }
        val wd = watchdogFrame()
        watchdogSent = wd != null
        if (wd != null) sendToMcu(wd)
        if (handshakeTries < HANDSHAKE_TRIES) {
            handshakeTask =
                executor.schedule({ if (!handshakeDone) sendPcReady(resume) }, HANDSHAKE_RETRY_MS, TimeUnit.MILLISECONDS)
        } else {
            log("MCU: no answer to PC_READY after $handshakeTries tries")
            // The last try gets its time to be answered too.
            executor.schedule({ if (!handshakeDone && !state.mcuOnline) listener.onMcuSilent() }, HANDSHAKE_RETRY_MS, TimeUnit.MILLISECONDS)
        }
    }

    private fun handshakeEnded() {
        if (handshakeDone) return
        handshakeDone = true
        handshakeTask?.cancel(false)
        // FYT: "SoC ready" (01 AA 56) once the MCU answered.
        sendIf(protocol.handshakeDone())
        // QF: the MCU holds the volume; it gets the user's once it answers.
        if (protocol.audioOnMcu) {
            mcuMuted = null
            sendIf(protocol.volume(volumeNow(), settings.maxVolume))
            applyMute(settings.muted || !state.powered || forcedMute)
        }
        listener.onHandshake(watchdogSent)
        // The MCU reports the headlights and the handbrake only when they change: ask for them, or a
        // link started with the headlights on kept "off" (day mode) until they were switched again.
        askInputs()
    }

    /**
     * Asks the MCU for the headlights and the handbrake after [delayMs], again every [INPUTS_ANSWER_MS] while no
     * headlights frame comes ([INPUTS_TRIES] times in all): one lost answer left them unknown, or wrong, until the
     * lights were switched again.
     */
    private fun askInputs(
        delayMs: Long = 0,
        tries: Int = INPUTS_TRIES,
    ) {
        val frames = protocol.queryInputs()
        if (frames.isEmpty()) return
        inputsTask?.cancel(false)
        inputsTask =
            executor.schedule({
                headlightHeard = false
                log("MCU: headlights and handbrake asked (${INPUTS_TRIES - tries + 1}/$INPUTS_TRIES)")
                frames.forEach { sendIf(it) }
                inputsTask =
                    executor.schedule({
                        when {
                            headlightHeard -> Unit
                            tries > 1 -> askInputs(0, tries - 1)
                            else -> log("MCU: no answer about the headlights")
                        }
                    }, INPUTS_ANSWER_MS, TimeUnit.MILLISECONDS)
            }, delayMs, TimeUnit.MILLISECONDS)
    }

    /** Mute last sent to an MCU that holds the audio ([McuProtocol.audioOnMcu]); null = not sent yet. */
    private var mcuMuted: Boolean? = null

    /**
     * Start-up sequence of the sound processor worked, whatever the chip ([SoundProcessor]: BD37534, BU32107, AK7604).
     * False after a start with the ignition off: the MCU had cut its supply (30/11: "BD37534 init: false", then no
     * sound all along, even with the ignition back).
     */
    @Volatile
    private var dspReady = false

    /** When the last start-up sequence worked ([System.nanoTime]), so that a wake up does not run it twice. */
    @Volatile
    private var dspInitAtNs = 0L

    /** The unit went off at least once in this run: the MCU cuts the sound processor's supply with the ignition. */
    private var poweredOffOnce = false

    /** Start-up sequence of the sound processor, muted, then the input of the current source; true if it worked. */
    private fun initDsp(why: String): Boolean {
        val dsp = dsp ?: return false
        setGpio(board.ampMuteGpio, true)
        val ok = dsp.init()
        dspReady = ok
        if (ok) dspInitAtNs = System.nanoTime()
        if (source == SOURCE_AUX) dsp.selectAux()
        log("${dsp.chip} init $why: $ok")
        return ok
    }

    /**
     * At a power on: the chip's supply came back with the ignition, its registers are at their power-on values (or it
     * never started). Tried again [DSP_RETRY_MS] later while the MCU may still be bringing the supply up; the settings
     * follow each success ([setPower] writes them after the first try).
     */
    private fun initDspAtPowerOn(left: Int) {
        if (dsp == null || !state.powered) return
        val first = left == DSP_TRIES
        val ok = initDsp(if (first) "at power on" else "at power on, try ${DSP_TRIES - left + 1}")
        if (ok && !first) {
            applyAudio()
        } else if (!ok && left > 1) {
            executor.schedule({ initDspAtPowerOn(left - 1) }, DSP_RETRY_MS, TimeUnit.MILLISECONDS)
        }
    }

    /** Power cycle of the SoC by the MCU (mutes first, like ivi-services' PowerUtil.reboot()). */
    fun resetSoc() =
        executor.execute {
            applyMute(true)
            sendIf(protocol.mute(true))
            sendIf(protocol.resetSoc())
        }

    /**
     * Reset of the USB hub: [BoardSpec.usbHubResetGpio] low for [USB_HUB_RESET_PULSE_MS], then high again, as
     * ivi-services' `Platform_AutoChips_8257_Base.resetUsbHub()` does (GPIO174, 20 ms) when the ignition is cut
     * (`setAccReadyState(false)`). Done here at power off and on request (app). False: no such pin on this board.
     */
    fun resetUsbHub(): Boolean {
        val n = board.usbHubResetGpio ?: return false
        executor.execute {
            log("USB hub reset (GPIO $n low $USB_HUB_RESET_PULSE_MS ms)")
            setGpio(n, false)
            executor.schedule({ setGpio(n, true) }, USB_HUB_RESET_PULSE_MS, TimeUnit.MILLISECONDS)
        }
        return true
    }

    /** Before an Android reboot: audio muted (chip, amplifier GPIO and MCU), like ivi-services' PowerUtil.reboot(). */
    fun prepareReboot() =
        executor.execute {
            applyMute(true)
            sendIf(protocol.mute(true))
            setGpio(board.backlightGpio, false)
        }

    fun sendToMcu(frame: McuFrame) {
        sender(frame)
        listener.onMcuFrame(frame, false)
    }

    /** Frames the protocol does not support are null: nothing to send. */
    private fun sendIf(frame: McuFrame?) {
        if (frame != null) sendToMcu(frame)
    }

    /**
     * Pins whose last write failed, logged once until a write works again. Without this, a pin out of reach
     * (`/dev/gpios_ioctl` 0600 root under LineageOS before the ueventd rule) failed in silence: amplifier still muted,
     * no sound, while the screens showed mute off.
     */
    private val failedGpios: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    private fun setGpio(
        n: Int?,
        high: Boolean,
    ) {
        if (n == null) return
        if (gpio.set(n, high)) {
            if (failedGpios.remove(n)) log("GPIO $n: written again")
        } else if (failedGpios.add(n)) {
            val what = if (n == board.ampMuteGpio) " (amplifier mute: left as it was)" else ""
            log("GPIO $n: write failed, /dev/gpios_ioctl not accessible?$what")
        }
    }

    // --- MCU ---------------------------------------------------------------------------------------------------

    override fun onFrame(frame: McuFrame) {
        listener.onMcuFrame(frame, true)
        executor.execute {
            // QF: every message of the MCU is acknowledged, and its ACK of the start-up message ends the handshake.
            protocol.reply(frame)?.let { sendToMcu(it) }
            if (protocol.endsHandshake(frame)) handshakeEnded()
            received(frame)
        }
    }

    /** Debug: handles [frame] as if the MCU had sent it. Nothing is written to the port. */
    fun simulate(frame: McuFrame) = executor.execute { received(frame) }

    private fun received(frame: McuFrame) {
        handle(protocol.decode(frame))
        // KSW: the MCU's own frames are the car data, read by the car profile as well.
        protocol.canCopy(frame)?.let { listener.onCanData(it) }
    }

    override fun onAckTimeout(frame: McuFrame) = log("MCU: no ACK for $frame")

    override fun onError(e: Exception) = log("MCU link error: ${e.message}")

    private fun handle(event: McuEvent) {
        if (!state.mcuOnline) update { it.copy(mcuOnline = true) }
        when (event) {
            is McuEvent.Acc -> {
                val before = mcuAcc
                mcuAcc = event.on
                if (protocol.headlightNeedsIgnition) {
                    if (!event.on) {
                        // The "off" the MCU sends with the ignition off (just before or after this) means "SoC
                        // stopped", not "headlights off": a pending one is dropped.
                        if (headlightOffTask?.cancel(false) == true) log("Headlights: off at the ignition off ignored")
                        headlightOffTask = null
                    } else if (before == false && handshakeDone) {
                        // Ignition back without a new handshake (engine start, short stop): the MCU's own frame can be
                        // lost, so the headlights are asked again once its inputs settled.
                        askInputs(INPUTS_AFTER_ACC_MS)
                    }
                }
                onAccInput(event.on)
            }

            is McuEvent.Handbrake -> {
                update { it.copy(handbrake = event.on xor (VehicleInput.HANDBRAKE in inverted())) }
            }

            is McuEvent.Headlight -> {
                headlightHeard = true
                if (!event.on && mcuAcc == false && protocol.headlightNeedsIgnition) {
                    // ILL and "SoC running" for this MCU: 0 with the ignition off says nothing about the headlights.
                    log("Headlights: 0 from the MCU with the ignition off, ignored")
                    return
                }
                val on = event.on xor (VehicleInput.HEADLIGHT in inverted())
                if (!state.headlightKnown || on != state.headlight) log("Headlights from the MCU: ${if (on) "on" else "off"}")
                headlightOffTask?.cancel(false)
                headlightOffTask = null
                if (on || !state.headlightKnown || !state.headlight) {
                    update { it.copy(headlight = on, headlightKnown = true) }
                } else {
                    // Off only once it lasts: an ILL wire on a dimmed (PWM) line or a poor contact flickers,
                    // and each flicker switched the screen and Android Auto to day. On is taken at once.
                    headlightOffTask =
                        executor.schedule(
                            { update { it.copy(headlight = false, headlightKnown = true) } },
                            HEADLIGHT_OFF_DELAY_MS,
                            TimeUnit.MILLISECONDS,
                        )
                }
            }

            is McuEvent.Reverse -> {
                if (board.reverseGpio == null) update { it.copy(reverse = event.on xor (VehicleInput.REVERSE in inverted())) }
            }

            is McuEvent.Version -> {
                update { it.copy(mcuVersion = event.text) }
                handshakeEnded()
            }

            is McuEvent.Date -> {
                mcuDate = event
            }

            is McuEvent.Time -> {
                onMcuTime(event)
            }

            is McuEvent.Key -> {
                listener.onKey(event)
            }

            is McuEvent.Can -> {
                listener.onCanData(event.bytes)
            }

            else -> {}
        }
    }

    private fun onMcuTime(t: McuEvent.Time) {
        val d = mcuDate ?: return
        if (clockReceived) return
        clockReceived = true
        val forced = forcePull
        forcePull = false
        if (!clockFromMcu() && !forced) return
        if (d.year < MCU_CLOCK_MIN_YEAR) {
            // Power cut: the MCU counts again from 2000-01-01. Android's clock (ROM build date, network, GPS) is never
            // worse, and the GPS refuses its orbit data while the date is 2000. The MCU gets Android's clock next.
            log("MCU clock not set ($d): Android's kept")
            return
        }
        try {
            listener.onMcuClock(LocalDateTime.of(d.year, d.month, d.day, t.hour, t.minute, t.second))
        } catch (e: java.time.DateTimeException) {
            log("MCU clock invalid: $d $t")
        }
    }

    /** Android time to the MCU RTC every minute, once the MCU clock has been read (as ivi-services does). */
    private fun syncClockToMcu() {
        // Wait for the MCU clock first (it may be the better one at boot), unless it is not used or cannot be read (KSW).
        if (!clockToMcu() || (!clockReceived && clockFromMcu() && protocol.readsClock)) return
        pushClockToMcu()
    }

    /** Android's clock to the MCU now (after a GPS time fix, or from the settings). */
    fun pushClockToMcu() {
        val now = clock()
        sendIf(protocol.date(now.year, now.monthValue, now.dayOfMonth))
        sendIf(protocol.time(now.hour, now.minute, now.second))
    }

    /** Reads the MCU clock again and hands it to [Listener.onMcuClock] (even when [clockFromMcu] is off). */
    fun pullClockFromMcu() {
        executor.execute {
            clockReceived = false
            forcePull = true
            sendIf(protocol.queryClock())
        }
    }

    private var forcePull = false

    // --- Radio antenna -----------------------------------------------------------------------------------------

    /**
     * Selects the input of the sound processor, as ivi-services' `platformSwitchAudioTo`: short anti-pop mute, input
     * (AUX = 0 at +5 dB, Android = 11 at 0 dB), then the previous mute state. While on AUX, Android's audio is mixed
     * in through the chip's mixing input when [setAuxMix] allows it (as ivi-services does).
     */
    fun setSource(value: Int) =
        executor.execute {
            val aux = value == SOURCE_AUX
            source = if (aux) SOURCE_AUX else SOURCE_ANDROID
            val dsp = dsp ?: return@execute
            val wasMuted = dsp.isMuted
            if (!wasMuted) dsp.setMute(true)
            if (aux) dsp.selectAux() else dsp.selectAndroid(settings.androidInputGain)
            applyMixing()
            if (!wasMuted) dsp.setMute(false)
            log("Audio source: ${if (aux) "AUX" else "Android"}")
        }

    private var auxMix = true
    private var auxMixOffsetDb = 0

    /** Android's audio heard over AUX (mixing input of the chip), its level relative to the volume (dB). */
    fun setAuxMix(
        on: Boolean,
        offsetDb: Int,
    ) = executor.execute {
        auxMix = on
        auxMixOffsetDb = offsetDb.coerceIn(-30, Bd37534.MIXING_MAX_DB)
        applyMixing()
    }

    private fun applyMixing() {
        dsp?.setMixing(if (source == SOURCE_AUX && auxMix) volumeNow() else null, auxMixOffsetDb)
    }

    // --- Volume climbing back after a standby --------------------------------------------------------------------

    /** Step the sound processor is at while the volume climbs; null = the user's volume. */
    private var climbing: Int? = null
    private var climbTask: ScheduledFuture<*>? = null

    /** The step in force: the user's volume, or less while it climbs back to it. */
    private fun volumeNow(): Int = climbing?.coerceAtMost(settings.volume) ?: settings.volume

    /**
     * The sound comes back little by little after a standby: from a quarter of the user's volume (warning sounds stay
     * audible) to the whole of it in [softStartMs]. Called at the wake up, and again when the music starts
     * ([softStart]). A volume changed meanwhile only moves the end of the climb: no jump. The settings keep the user's
     * volume all along. In the chip or the MCU, so that the radio and the AUX input climb too: Android does not hear
     * them pass.
     */
    private fun climbVolume() {
        val was = climbing
        stopClimb()
        val ms = softStartMs().coerceIn(0, MAX_SOFT_START_MS)
        val target = settings.volume
        val low = target / SOFT_START_SHARE
        if (ms > 0 && !settings.muted && target - low > 1) {
            climbing = low
            val every = (ms / (target - low)).coerceAtLeast(1)
            log("Volume from $low to $target in $ms ms")
            climbTask = executor.scheduleWithFixedDelay(guarded("volume climbing", ::climbStep), every, every, TimeUnit.MILLISECONDS)
        }
        if (climbing != null || was != null) writeVolume()
    }

    private fun climbStep() {
        val next = (climbing ?: return) + 1
        if (next >= settings.volume) stopClimb() else climbing = next
        writeVolume()
    }

    private fun stopClimb() {
        climbTask?.cancel(false)
        climbTask = null
        climbing = null
    }

    private fun writeVolume() {
        dsp?.setVolume(volumeNow())
        applyMixing()
        if (protocol.audioOnMcu && handshakeDone) sendIf(protocol.volume(volumeNow(), settings.maxVolume))
    }

    /** The music starts after a standby: the volume climbs again from the bottom ([climbVolume]). */
    fun softStart() = executor.execute { if (state.powered) climbVolume() }

    fun setRadioAntenna(on: Boolean) {
        executor.execute {
            radioAntennaRequested = on
            applyAntenna()
        }
    }

    private fun applyAntenna() {
        val on = radioAntennaRequested && state.powered
        setGpio(board.antennaGpio, on)
        sendIf(protocol.antenna(on))
    }

    // --- ACC / power ---------------------------------------------------------------------------------------------

    private var accOffTask: ScheduledFuture<*>? = null

    /**
     * ACC from the MCU: reported at once ([VehicleState.acc]); the head unit is powered on at once and off only after
     * [accOffDelayMs] without the ignition coming back (engine start).
     */
    private fun onAccInput(on: Boolean) {
        if (on != state.acc) {
            log("ACC ${if (on) "on" else "off"}")
            update { it.copy(acc = on) }
        }
        val pending = accOffTask
        if (on && pending != null) {
            pending.cancel(false)
            accOffTask = null
            log("ACC back before the off delay: ignored (engine start?)")
        }
        val delay = accOffDelayMs().coerceIn(0, MAX_ACC_OFF_DELAY_MS)
        if (on || !state.powered || delay == 0L) {
            setPower(on)
            return
        }
        if (pending != null && !pending.isDone) return
        log("ACC off: power kept $delay ms")
        accOffTask =
            executor.schedule({
                accOffTask = null
                setPower(false)
            }, delay, TimeUnit.MILLISECONDS)
    }

    /** Standby length of the MCU after the ignition is cut ([McuProtocol.sleepTimer]). */
    fun setSleepTimer(units: Int) = executor.execute { sendIf(protocol.sleepTimer(units)) }

    private fun setPower(on: Boolean) {
        val changed = on != state.powered
        update { it.copy(powered = on) }
        if (!changed && on) return
        log("Power ${if (on) "on" else "off"}")
        backlightTask?.cancel(false)
        if (on) {
            // After a power off (the MCU cut the chip's supply), or when the last start-up sequence failed. Not at the
            // first power on after a start that worked: start() just did it.
            if (dsp != null && (!dspReady || poweredOffOnce)) initDspAtPowerOn(DSP_TRIES)
            // Before the sound is let through, below.
            if (poweredOffOnce) climbVolume()
            sendIf(protocol.mute(false))
            applyAudio()
            sendIf(protocol.externalAmp(settings.externalAmp))
            if (radioAntennaRequested) applyAntenna()
            backlightTask = executor.schedule({ setGpio(board.backlightGpio, true) }, BACKLIGHT_DELAY_MS, TimeUnit.MILLISECONDS)
        } else {
            stopClimb()
            applyMute(true)
            sendIf(protocol.mute(true))
            sendIf(protocol.externalAmp(false))
            if (radioAntennaRequested) applyAntenna()
            setGpio(board.backlightGpio, false)
            // Only when the unit really goes off (not when it starts with the ignition already off).
            if (changed) {
                poweredOffOnce = true
                resetUsbHub()
            }
        }
    }

    // --- GPIO inputs ---------------------------------------------------------------------------------------------

    private val leftFilter = TurnSignalFilter()
    private val rightFilter = TurnSignalFilter()

    /** A turn input stays low without blinking (not wired), for the diagnostics. */
    val turnInputStuck: Boolean get() = leftFilter.stuck || rightFilter.stuck

    private var wasStuck = false

    private fun pollGpio() {
        val inv = inverted()
        val reverse = board.reverseGpio?.let { activeLow(it)?.xor(VehicleInput.REVERSE in inv) } ?: state.reverse
        val t = now()
        val read = turnSignals()
        val left =
            if (read) {
                board.turnLeftGpio?.let {
                    leftFilter.update(
                        activeLow(it)?.xor(VehicleInput.TURN_LEFT in inv),
                        t,
                    )
                } ?: false
            } else {
                false
            }
        val right =
            if (read) {
                board.turnRightGpio?.let {
                    rightFilter.update(
                        activeLow(it)?.xor(VehicleInput.TURN_RIGHT in inv),
                        t,
                    )
                } ?: false
            } else {
                false
            }
        if (turnInputStuck != wasStuck) {
            wasStuck = turnInputStuck
            log(if (wasStuck) "Turn signal input low without blinking (not wired?): ignored" else "Turn signal inputs blinking again")
        }
        if (reverse != state.reverse) log("Reverse ${if (reverse) "on" else "off"}")
        update { it.copy(reverse = reverse, turnLeft = left, turnRight = right) }
    }

    private fun activeLow(n: Int): Boolean? =
        when (gpio.read(n)) {
            0 -> true
            1 -> false
            else -> null
        }

    // --- Audio ---------------------------------------------------------------------------------------------------

    fun changeSettings(transform: (HeadUnitSettings) -> HeadUnitSettings) {
        executor.execute {
            val old = settings
            val new = transform(old).normalized()
            if (new == old) return@execute
            settings = new
            store.save(new)
            applyAudio(old)
            if (new.externalAmp != old.externalAmp && state.powered) sendIf(protocol.externalAmp(new.externalAmp))
            listener.onSettingsChanged(new)
        }
    }

    /** Writes the settings that differ from [old] (all of them when null) to the chip. */
    private fun applyAudio(old: HeadUnitSettings? = null) {
        val s = settings
        val dsp = dsp
        if (dsp != null) {
            // First: the other settings of a BU32107 read its filter choices (subwoofer low-pass...).
            if (dsp is Bu32107 && (old == null || old.bu != s.bu)) dsp.applySettings(s.bu)
            if (dsp is org.librehu.core.audio.Ak7604 && (old == null || old.ak != s.ak)) dsp.applySettings(s.ak)
            if (old == null || old.volume != s.volume) {
                dsp.setVolume(volumeNow())
                applyMixing()
            }
            if (old == null || old.toneGains() != s.toneGains()) {
                val (b, m, t) = s.toneGains()
                dsp.setToneDb(b, m, t)
            }
            if (old == null || old.tone != s.tone) dsp.setToneSetup(s.tone)
            if (old == null || old.balance != s.balance || old.fade != s.fade || old.trims != s.trims) {
                dsp.setBalanceFade(s.balance, s.fade, s.trims.toIntArray())
            }
            if (old == null || old.loudnessGain() != s.loudnessGain() || old.loudnessFreq != s.loudnessFreq ||
                old.loudnessHicut != s.loudnessHicut
            ) {
                dsp.setLoudness(s.loudnessGain(), s.loudnessFreq, s.loudnessHicut)
            }
            if (old == null || old.subwoofer != s.subwoofer || old.subLevel != s.subLevel || old.sub != s.sub) {
                dsp.setSubwoofer(s.subwoofer, s.subLevel, s.sub)
            }
            if ((old == null || old.androidInputGain != s.androidInputGain) && source != SOURCE_AUX) {
                dsp.setInputGain(s.androidInputGain)
            }
        }
        if (protocol.audioOnMcu && handshakeDone && old != null && (old.volume != s.volume || old.maxVolume != s.maxVolume)) {
            sendIf(protocol.volume(volumeNow(), s.maxVolume))
        }
        applyMute(s.muted || !state.powered || forcedMute)
    }

    private fun applyMute(mute: Boolean) {
        if (dsp != null && dsp.isMuted != mute) dsp.setMute(mute)
        if (protocol.audioOnMcu && handshakeDone && mcuMuted != mute) {
            mcuMuted = mute
            sendIf(protocol.mute(mute))
        }
        setGpio(board.ampMuteGpio, mute)
    }

    private fun HeadUnitSettings.normalized(): HeadUnitSettings {
        val max = maxVolume.coerceIn(1, Bd37534.MAX_VOLUME)
        return copy(
            volume = volume.coerceIn(0, max),
            maxVolume = max,
            bassDb = bassDb.coerceIn(-Bd37534.TONE_DB_MAX, Bd37534.TONE_DB_MAX),
            middleDb = middleDb.coerceIn(-Bd37534.TONE_DB_MAX, Bd37534.TONE_DB_MAX),
            trebleDb = trebleDb.coerceIn(-Bd37534.TONE_DB_MAX, Bd37534.TONE_DB_MAX),
            balance = balance.coerceIn(0, Bd37534.FADER_MAX),
            fade = fade.coerceIn(0, Bd37534.FADER_MAX),
            loudness = loudness.coerceIn(0, Bd37534.LOUDNESS_MAX),
            loudnessHicut = loudnessHicut.coerceIn(1, 4),
            subLevel = subLevel.coerceIn(0, Bd37534.SUB_MAX_LEVEL),
            trims = List(4) { trims.getOrElse(it) { 0 }.coerceIn(Bd37534.TRIM_MIN_DB, Bd37534.TRIM_MAX_DB) },
            androidInputGain = androidInputGain.coerceIn(0, Bd37534.ANDROID_GAIN_MAX),
            bu = bu.normalized(),
            ak = ak.normalized(),
        )
    }

    /** Gains written to the chip: flat while the equaliser is ViPER4Android's. */
    private fun HeadUnitSettings.toneGains() = if (toneByViper) Triple(0, 0, 0) else Triple(bassDb, middleDb, trebleDb)

    private fun HeadUnitSettings.loudnessGain() = if (toneByViper) 0 else loudness

    private inline fun update(transform: (VehicleState) -> VehicleState) {
        val new = transform(state)
        if (new != state) {
            state = new
            listener.onStateChanged(new)
        }
    }

    private fun log(message: String) = listener.onLog(message)

    companion object {
        const val GPIO_POLL_MS = 100L
        const val SOURCE_ANDROID = 0
        const val SOURCE_AUX = 1
        const val BACKLIGHT_DELAY_MS = 800L

        /** An MCU date before this year is a clock that lost its power, not a date. */
        const val MCU_CLOCK_MIN_YEAR = 2024

        /** Headlights off taken into account once they stayed off this long (on: at once). */
        const val HEADLIGHT_OFF_DELAY_MS = 3000L

        /** Headlights and handbrake asked this many times at most while unanswered, this long apart. */
        const val INPUTS_TRIES = 3
        const val INPUTS_ANSWER_MS = 1000L

        /**
         * Wait before asking them at the ignition on: the MCU filters its inputs over 200 ms and runs its power state
         * every 100 ms (MCU-tools-app mcu_firmware.md 3 and 5).
         */
        const val INPUTS_AFTER_ACC_MS = 500L

        /** Length of the USB hub reset pulse (ivi-services: 20 ms). */
        const val USB_HUB_RESET_PULSE_MS = 20L

        /** The MCU cuts the SoC 15 s after the ignition: the off delay and the standby preparation fit before. */
        const val MAX_ACC_OFF_DELAY_MS = 10_000L

        /** The volume climbs back from this share of the user's (a quarter), in this time at most. */
        const val SOFT_START_SHARE = 4
        const val MAX_SOFT_START_MS = 20_000L
        const val HANDSHAKE_RETRY_MS = 4000L
        const val HANDSHAKE_TRIES = 5
        const val DSP_TRIES = 3
        const val DSP_RETRY_MS = 1000L

        /** A start-up sequence of the sound processor less than this ago is not run again at a wake up. */
        const val DSP_REINIT_SKIP_NS = 10_000_000_000L
    }
}
