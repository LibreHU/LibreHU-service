package org.librehu.service.power

import org.librehu.core.platform.Capability
import org.librehu.service.platform.PlatformStore
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.librehu.service.root.RootShell

/** What happens once the ignition has been off for a while (ivi-services' "ACC long off" and "Smart ACC off"). */
enum class StandbyMode {
    /** Nothing more than the screen, sound and amplifier cut (the MCU cuts the SoC by itself). */
    OFF,

    /** Android asleep, the MCU keeps the SoC suspended up to [StandbySettings.maxHours], then cuts it. */
    SLEEP,

    /** Storage written, the MCU cuts the SoC (next start is a cold boot). */
    SHUTDOWN,
}

data class StandbySettings(
    /** Ignition off ignored for this long (engine start), 0..10 s. */
    val accOffDelaySec: Int = 3,
    val mode: StandbyMode = StandbyMode.OFF,
    /** SLEEP: the MCU cuts the SoC after this many hours (in its steps of 7 h). */
    val maxHours: Int = 56,
    /** SLEEP: airplane mode and GPS off while asleep, back on wake up (root). */
    val radiosOff: Boolean = true,
    /** Media paused at standby and resumed on wake up if it was playing. */
    val resumeMedia: Boolean = true,
) {
    /** Value of the MCU's sleep timer (`F1 n`, n × 420 min). */
    val mcuUnits: Int
        get() = if (mode == StandbyMode.SLEEP) ((maxHours * 60 + MCU_UNIT_MIN - 1) / MCU_UNIT_MIN).coerceIn(1, 255) else 0

    companion object {
        /** Minutes per unit of `F1` on firmware 2024.08.09 (Android's code assumed 6 h). */
        const val MCU_UNIT_MIN = 420
        const val MAX_ACC_OFF_DELAY_SEC = 8
        val HOURS_CHOICES = listOf(7, 14, 28, 56, 112, 168, 336)
    }
}

/**
 * Standby after the ignition is cut, like ivi-services' `onAccLongOff` (docs/ivi-services/04-power-acc.md):
 * once the ACC is reported off (after the engine-start delay of HeadUnit), and [PREPARE_DELAY_MS] later if it is still
 * off: media paused, home screen, airplane mode and GPS off, storage written, MCU sleep timer (`F1`), screen off.
 * Everything must happen before the MCU cuts the SoC, 15 s after the ignition.
 *
 * On wake up (ACC back, or the SoC resumed by the MCU): screen on, PC_READY again, radios and media back.
 */
class Standby private constructor(
    context: Context,
) {
    private val app = context.applicationContext
    private val prefs = app.createDeviceProtectedStorageContext().getSharedPreferences("standby", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<StandbySettings> = _settings.asStateFlow()

    private val _asleep = MutableStateFlow(false)

    /** Standby done, waiting for the ignition. */
    val asleep: StateFlow<Boolean> = _asleep.asStateFlow()

    private val _testing = MutableStateFlow(false)

    /** A suspend test runs ([testSuspend]). */
    val testing: StateFlow<Boolean> = _testing.asStateFlow()

    /** Every step written down, kept across a cut of the SoC (see [StandbyJournal]). */
    val journal = StandbyJournal.get(app)

    /** MCU sleep timer, PC_READY again: given by the service once the link runs. */
    var sleepTimer: (Int) -> Unit = {}
    var handshake: () -> Unit = {}

    /** Music starts after a standby: its volume climbs from low (given by the service). */
    var musicStarts: () -> Unit = {}

    private var acc: Boolean? = null
    private var wasPlaying = false

    /** The ACC wire as the MCU reports it (before the engine-start delay), and when it went off. */
    private var accWire: Boolean? = null
    private var accWireOffAt = 0L

    /** Standby entered at (elapsedRealtime), and how long the SoC has been suspended since. */
    private var standbyAt = 0L
    private var standbyUp = 0L
    private var suspendedMs = 0L
    private var nextBeatAt = 0L
    private var lockSnapshotDone = false

    private val prepare = Runnable { enter() }

    /**
     * Partial wake lock held while the ignition is on and the head unit is not in standby ([keepAwake]). With the
     * ignition on nothing wakes a suspended SoC: the touch controller is not a wake up source, the power key goes
     * through the MCU (UART) and the MCU is not told (no `F1`), and the SPM's wake up timer is off
     * (CONFIG_ATC_AOSP_ENHANCEMENT, mtk_spm_suspend.c). A screen off by the power key or the lock gesture (double tap
     * on the status bar) then suspended the SoC for good, black backlit screen, until the SPM watchdog reset it
     * (21/11, LineageOS 17.1: `PM: suspend entry (deep)` 3 s after the screen off, no wake lock left, expdb
     * `wdt_status 0x2` = SPM reset; the same lock with `/sys/power/wake_lock` held: the screen comes back). The
     * standby releases it once it is prepared ([suspendAllowed]): there the MCU is told and the ignition coming back
     * wakes the SoC. Not before: with the screen already off, a release at the ignition off let the SoC suspend
     * within a second, before `F1` (sent [PREPARE_DELAY_MS] later), and the same crash followed (21/11).
     */
    private val ignitionLock: PowerManager.WakeLock? =
        runCatching {
            app
                .getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LibreHU:ignition-on")
                ?.apply { setReferenceCounted(false) }
        }.getOrNull()

    /** Standby entered because the MCU stayed silent after the start ([onMcuSilent]): no `F1`, no shutdown deadline. */
    @Volatile
    private var withoutMcu = false

    /** Standby prepared (`F1` sent, storage written): the SoC may suspend, [ignitionLock] is released. */
    @Volatile
    private var suspendAllowed = false

    init {
        // A crash of the service process written down before Android kills it.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { journal.add("CRASH in thread ${t.name}: ${e.stackTraceToString().lines().take(CRASH_LINES).joinToString("\n    ")}") }
            // On the storage before Android ends the process (the journal and the service log write on threads of their own).
            runCatching {
                journal.flush(2_000)
                org.librehu.service.diag.ServiceLog
                    .flush(1_000)
            }
            previous?.uncaughtException(t, e)
        }
        val bootAt = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        prefs.getLong(KEY_ASLEEP_SINCE, 0L).takeIf { it > 0L }?.let { since ->
            // The kernel's boot id: the wall clock is wrong after a cold boot until the network sets it (29/10:
            // "entered -24251864 s ago"). The clock only for a standby written before the boot id was kept.
            val sameBoot = prefs.getString(KEY_ASLEEP_BOOT, null)?.let { it == bootId() } ?: (since > bootAt)
            if (sameBoot) {
                // Same boot: the process was restarted during the standby. Still asleep: the ignition coming back
                // wakes the head unit up (screen, PC_READY, radios) as if nothing had happened.
                note("Service restarted during the standby (entered ${(System.currentTimeMillis() - since) / 1000} s ago): still in standby")
                standbyAt = SystemClock.elapsedRealtime()
                standbyUp = SystemClock.uptimeMillis()
                _asleep.value = true
                suspendAllowed = true
                main.post { watchResume() }
                if (acc == true) main.post { exit("ignition already on") }
                return@let
            }
            note(
                "Previous standby (entered ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date(since))}) " +
                    "never woke up: the SoC was cut or rebooted, this is a cold boot",
            )
            prefs.edit().remove(KEY_ASLEEP_SINCE).remove(KEY_ASLEEP_BOOT).apply()
        }
        if (!_asleep.value && QuickBootGuard.active(app)) QuickBootGuard.stop(app)
        Thread({
            // A test cut short (process restarted, reboot): the screen first, then what Android and the kernel say.
            if (prefs.getLong(KEY_TEST_UNTIL, 0L) > 0L) {
                note("TEST interrupted: the service process restarted or the head unit rebooted during the test: screen back on")
                prefs.edit().remove(KEY_TEST_UNTIL).apply()
                screen(true)
                restoreRadios("test interrupted")
            }
            journal.boot()
        }, "standby-journal").start()
        // Radios cut by a standby the head unit did not wake up from (the MCU cut the SoC, a reboot, the service
        // restarted): airplane mode stayed on and GPS off. Put back once the service runs again.
        if (prefs.getBoolean(KEY_AIRPLANE_SET, false) || prefs.getBoolean(KEY_GPS_SET, false)) {
            Thread({
                Thread.sleep(START_RESTORE_DELAY_MS)
                if (acc != false && !_asleep.value) restoreRadios("service start")
            }, "standby-restore").start()
        }
    }

    fun update(change: (StandbySettings) -> StandbySettings) {
        val s =
            change(
                _settings.value,
            ).let { it.copy(accOffDelaySec = it.accOffDelaySec.coerceIn(0, StandbySettings.MAX_ACC_OFF_DELAY_SEC)) }
        prefs
            .edit()
            .putInt(KEY_DELAY, s.accOffDelaySec)
            .putString(KEY_MODE, s.mode.name)
            .putInt(KEY_HOURS, s.maxHours)
            .putBoolean(KEY_RADIOS, s.radiosOff)
            .putBoolean(KEY_MEDIA, s.resumeMedia)
            .apply()
        _settings.value = s
    }

    /** Engine-start delay for HeadUnit (ms). */
    fun accOffDelayMs(): Long = _settings.value.accOffDelaySec * 1000L

    /** ACC as reported by HeadUnit (already past the engine-start delay). */
    fun onAcc(on: Boolean) {
        val old = acc
        acc = on
        if (old == on) return
        if (old != null) {
            note(if (on) "Powered on" else "Powered off after the engine-start delay (${since()}), mode ${_settings.value.mode}")
        }
        main.removeCallbacks(prepare)
        if (on) {
            // Also without a standby to end: exit() then checks the screen (see there).
            exit("ignition on")
            // Also when this run of the service did not put the head unit to sleep itself (see init)
            if (!_asleep.value && hasCutRadios()) Thread({ restoreRadios("ignition on") }, "standby-restore").start()
        } else if (old == true && _settings.value.mode != StandbyMode.OFF) {
            main.postDelayed(prepare, PREPARE_DELAY_MS)
        } else if (old == null && _settings.value.mode != StandbyMode.OFF) {
            // The MCU's first report says "off" (Android started with the ignition off): standby, unless the ACC frame
            // that often follows the first frames within a second says "on" meanwhile.
            main.postDelayed(prepare, START_OFF_PREPARE_MS)
        }
        keepAwake()
    }

    /**
     * [ignitionLock] held while the ignition is on (past the engine-start delay), and after it goes off until the
     * standby is prepared ([suspendAllowed]): with the "nothing" mode (OFF) it stays held until the MCU cuts the SoC,
     * so that an ignition back before the cut finds the SoC awake. Not held before the MCU first reports the ACC.
     */
    @Synchronized
    private fun keepAwake() {
        val lock = ignitionLock ?: return
        val want =
            when (acc) {
                null -> false
                true -> true
                false -> !(suspendAllowed && _asleep.value)
            }
        if (want == lock.isHeld) return
        runCatching { if (want) lock.acquire() else lock.release() }
            .onSuccess { note(if (want) "Ignition on: wake lock held, the SoC stays awake with the screen off" else "Wake lock released: the SoC may suspend") }
            .onFailure { note("Wake lock ${if (want) "acquire" else "release"} FAILED: $it") }
    }

    /**
     * Nothing from the MCU since the service started: Android was started with the ignition off (30/11: a failed standby
     * ended in a shutdown, the power came back at once, the MCU asleep; the head unit then stayed awake 8 h 50, screen
     * on, and the MCU's power pulse at the ignition turned that screen off: black screen). Standby without the MCU:
     * screen off, the SoC may suspend; the MCU's power pulse at the next ignition wakes it, and its first ACC frame ends
     * the standby ([onAcc]). No `F1` and no shutdown deadline: the MCU is not listening and cuts nothing.
     */
    fun onMcuSilent() {
        main.post {
            if (acc != null || _asleep.value) return@post
            note("No answer from the MCU since the start: the ignition is off (Android started on its own), standby without the MCU")
            withoutMcu = true
            acc = false
            enter()
        }
    }

    /** The ACC wire as the MCU reports it, at once (written down only: [onAcc] acts after the engine-start delay). */
    fun onAccWire(on: Boolean) {
        val old = accWire
        accWire = on
        if (old == on) return
        // The first value after the service starts is not a change (often "off" until the MCU tells).
        if (old == null) return
        if (!on) accWireOffAt = SystemClock.elapsedRealtime()
        note(if (on) "Ignition on (MCU)" else "Ignition off (MCU): the MCU cuts the SoC 15 s later unless F1 is set")
    }

    /** Time since the ignition went off, "t+4.6 s" (the MCU cuts the SoC at t+15 s). */
    private fun since(): String =
        if (accWireOffAt == 0L) "t=?" else "t+%.1f s".format(java.util.Locale.ROOT, (SystemClock.elapsedRealtime() - accWireOffAt) / 1000f)

    private fun note(line: String) {
        Log.i(TAG, line)
        journal.add(line)
    }

    private fun enter() {
        if (acc != false || _asleep.value) return
        val s = _settings.value
        note("Standby: ${s.mode}${if (s.mode == StandbyMode.SLEEP) ", MCU timer ${s.mcuUnits} × 7 h" else ""} (${since()})")
        prefs.edit().putLong(KEY_ASLEEP_SINCE, System.currentTimeMillis()).putString(KEY_ASLEEP_BOOT, bootId()).commit()
        standbyAt = SystemClock.elapsedRealtime()
        standbyUp = SystemClock.uptimeMillis()
        suspendedMs = 0L
        lockSnapshotDone = false
        nextBeatAt = standbyAt + FIRST_BEAT_MS
        suspendAllowed = false
        _asleep.value = true
        // From now on: the SoC may suspend as soon as the screen is off and its wake locks are gone (29/10: under a
        // second). A watch started after that would take its first reading after the resume and never see it.
        if (s.mode == StandbyMode.SLEEP) watchResume()
        val audio = app.getSystemService(AudioManager::class.java)
        wasPlaying = s.resumeMedia && audio?.isMusicActive == true
        mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
        runCatching {
            app.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        note("Media paused${if (wasPlaying) " (was playing)" else ""}, home screen (${since()})")
        Thread({
            // The ignition may come back during any step (exit() then ends the standby on the main thread): the steps
            // left are dropped, and what a step did meanwhile is undone (LibreHU-service#3: the screen off ran after the
            // wake up, ignition on, black screen until the next ignition cycle).
            fun ignitionBack(): Boolean = !(_asleep.value && acc == false)

            fun dropped(step: String): Boolean {
                if (!ignitionBack()) return false
                note("Ignition back during the standby preparation: \"$step\" and the next steps dropped (${since()})")
                return true
            }
            if (s.mode == StandbyMode.SLEEP && s.radiosOff) {
                if (dropped("radios off")) return@Thread
                radiosOff()
                note("Radios off (${since()})")
                if (ignitionBack()) {
                    restoreRadios("ignition back during the standby preparation")
                    return@Thread
                }
            }
            runCatching { ProcessBuilder("sync").start().waitFor() }
            if (dropped("MCU sleep timer")) return@Thread
            if (withoutMcu) {
                note("Storage written, no MCU sleep timer: the MCU is not answering (${since()})")
            } else {
                sleepTimer(s.mcuUnits)
                note("MCU sleep timer F1 ${s.mcuUnits} sent, storage written (${since()})")
            }
            runCatching { ProcessBuilder("sync").start().waitFor() }
            // QuickBoot stops every app at the screen off: the guard starts this service again (see QuickBootGuard).
            if (s.mode == StandbyMode.SLEEP && !PlatformStore.get(app).has(Capability.QUICK_BOOT)) {
                note("No QuickBoot on this head unit: no guard (${since()})")
            } else if (s.mode == StandbyMode.SLEEP) {
                if (dropped("QuickBoot guard")) return@Thread
                note(if (QuickBootGuard.start(app)) "QuickBoot guard on (${since()})" else "QuickBoot guard FAILED (no root): no PC_READY after the wake up")
                if (ignitionBack()) {
                    QuickBootGuard.stop(app)
                    note("Ignition back during the standby preparation: QuickBoot guard off again")
                    return@Thread
                }
            }
            // Screen off FIRST, then the wake lock: released before it, the SoC could suspend in between (screen already
            // off) and the screen off ran after the resume, with the ignition back (LibreHU-service#3).
            if (dropped("screen off")) return@Thread
            journal.flush()
            screen(false)
            note("Screen off (${since()})${if (accWireOffAt > 0L && SystemClock.elapsedRealtime() - accWireOffAt > MCU_CUT_MS) ", LATE: after the MCU's 15 s" else ""}")
            if (ignitionBack()) {
                note("Ignition back during the screen off: screen on again")
                screen(true)
                return@Thread
            }
            // Prepared (MCU told, storage written, screen off): the wake lock goes, the SoC may suspend at once. What is
            // written so far goes to the storage first.
            journal.flush()
            suspendAllowed = true
            keepAwake()
            note("Preparation done (${since()})")
            journal.flush()
            if (s.mode == StandbyMode.SLEEP) {
                Thread.sleep(WAKELOCK_CHECK_MS)
                stopWakelockHolders()
                // The MCU is asleep: it cuts nothing, and a shutdown would only start Android again (30/11).
                if (withoutMcu) return@Thread
                // Counted from the ignition off: the MCU cuts the SoC 40 s after it when it has not suspended.
                val left = if (accWireOffAt > 0L) accWireOffAt + SUSPEND_DEADLINE_MS - SystemClock.elapsedRealtime() else NO_ACC_TIME_DEADLINE_MS
                main.postDelayed(suspendDeadline, left.coerceAtLeast(0L))
            }
        }, "standby").start()
    }

    /**
     * MCU firmware (JCST_AC8257_8T7, 0x8005E80): once `F1` is set it waits for the SoC's sleep line for 40 s at most
     * after the ignition, then cuts a rail of the SoC whether it suspended or not, and a SoC still running dies there
     * (29/10: cold boot, fsck repairs on /data). A standby whose SoC has not suspended [SUSPEND_DEADLINE_MS] after the
     * ignition is turned into a clean shutdown (`F1 0`, then Android's power off) instead. Otherwise the display off
     * with the SoC running also ends in a reboot by MediaTek's hang_detect about 5 min later (28/10).
     */
    private val suspendDeadline =
        Runnable {
            if (!_asleep.value || acc != false) return@Runnable
            // The Handler counts awake time only: the time really suspended is read here, not from the resume watch.
            val suspended = (SystemClock.elapsedRealtime() - standbyAt) - (SystemClock.uptimeMillis() - standbyUp)
            if (suspendedMs >= SUSPENDED_ENOUGH_MS || suspended >= SUSPENDED_ENOUGH_MS) return@Runnable
            note("SoC still running (${since()}, suspended ${suspended / 1000} s): clean shutdown before the MCU cuts it at t+40 s")
            Thread({
                journal.wakelocks("Not suspending")
                journal.kernelPm("Not suspending")
                sleepTimer(0)
                runCatching { ProcessBuilder("sync").start().waitFor() }
                prefs.edit().remove(KEY_ASLEEP_SINCE).remove(KEY_ASLEEP_BOOT).commit()
                note("Shutdown")
                journal.flush()
                // init's power off (sync, remount read-only): quicker than the framework's, which QuickBoot may also take over.
                RootShell.run("reboot -p || svc power shutdown", timeoutS = 30)
            }, "standby-shutdown").start()
        }

    private fun exit(why: String) {
        main.removeCallbacks(resumeWatch)
        main.removeCallbacks(suspendDeadline)
        main.removeCallbacks(prepare)
        if (!_asleep.value) {
            // Ignition on without a standby to end (30/11: Android had started with the ignition off): the MCU's power
            // pulse, meant to wake a suspended SoC, turned the awake screen off and nothing turned it on again. Once
            // that pulse has gone through, the screen on if it is off; wakeUp() sends no key to an awake Android.
            if (why == "ignition on") {
                Thread({
                    Thread.sleep(IGNITION_SCREEN_CHECK_MS)
                    if (acc == true && awake() == false) {
                        note("Ignition on with the screen off and no standby to end: screen on")
                        screen(true)
                    }
                }, "ignition-screen").start()
            }
            return
        }
        withoutMcu = false
        _asleep.value = false
        suspendAllowed = false
        keepAwake()
        prefs.edit().remove(KEY_ASLEEP_SINCE).remove(KEY_ASLEEP_BOOT).apply()
        val total = (SystemClock.elapsedRealtime() - standbyAt) / 1000
        note("Wake up ($why) after $total s of standby, SoC suspended ${suspendedMs / 1000} s of it")
        val guarded = QuickBootGuard.active(app)
        QuickBootGuard.stop(app)
        handshake()
        val play = wasPlaying
        Thread({
            screen(true)
            // What QuickBoot stopped at the screen off: home screen, LibreHU apps, ViPER4Android.
            if (guarded) note("Apps started again after QuickBoot: ${QuickBootGuard.restartApps(app).joinToString()}")
            restoreRadios(why)
            if (play) {
                // The Bluetooth phone reconnects first (airplane mode off).
                Thread.sleep(RESUME_MEDIA_DELAY_MS)
                if (acc == true) {
                    // Before the first sound, not once it is heard.
                    if (!musicActive()) musicStarts()
                    mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
                }
            }
        }, "wake-up").start()
        watchMusic()
    }

    /**
     * Music that comes by itself after the wake up (the phone reconnects and plays, Android Auto starts), when the
     * volume has climbed back already. Once per wake up: music playing since the wake up climbed with it. A Bluetooth
     * phone's music is a native track, that Android's own playback callback does not see: asked a few times a second.
     */
    private fun watchMusic() =
        Thread({
            val end = SystemClock.elapsedRealtime() + MUSIC_WATCH_MS
            if (musicActive()) return@Thread
            while (!_asleep.value && SystemClock.elapsedRealtime() < end) {
                Thread.sleep(MUSIC_WATCH_STEP_MS)
                if (musicActive()) {
                    musicStarts()
                    return@Thread
                }
            }
        }, "music-watch").start()

    private fun musicActive() = app.getSystemService(AudioManager::class.java)?.isMusicActive == true

    // The MCU wakes the SoC (power pulse) when the ignition comes back and cuts it 10 s later without PC_READY. The
    // screen may stay off and the ACC frame only comes after PC_READY: a jump of the wall clock against the uptime
    // (which stops while suspended) shows the resume.
    private var lastElapsed = 0L
    private var lastUptime = 0L

    private val resumeWatch =
        object : Runnable {
            override fun run() {
                val e = SystemClock.elapsedRealtime()
                val u = SystemClock.uptimeMillis()
                val suspended = (e - lastElapsed) - (u - lastUptime)
                lastElapsed = e
                lastUptime = u
                if (suspended > 0) suspendedMs += suspended
                if (suspended > RESUME_JUMP_MS && _asleep.value) {
                    note("SoC resumed after ${suspended / 1000} s suspended: PC_READY")
                    handshake()
                    Thread({ journal.kernelPm("Resume") }, "standby-journal").start()
                }
                // Not suspended: Android stays awake, something holds it (written down at the first beat).
                if (_asleep.value && e >= nextBeatAt) {
                    val awake = (e - standbyAt) / 1000
                    note("Still running $awake s after standby, SoC suspended ${suspendedMs / 1000} s in total")
                    if (!lockSnapshotDone && suspendedMs < (e - standbyAt) / 2) {
                        lockSnapshotDone = true
                        Thread({ journal.wakelocks("Not suspending") }, "standby-journal").start()
                    }
                    nextBeatAt = e + if (e - standbyAt < SLOW_BEATS_AFTER_MS) FAST_BEAT_MS else SLOW_BEAT_MS
                }
                if (_asleep.value) main.postDelayed(this, RESUME_WATCH_MS)
            }
        }

    private fun watchResume() {
        lastElapsed = SystemClock.elapsedRealtime()
        lastUptime = SystemClock.uptimeMillis()
        main.removeCallbacks(resumeWatch)
        main.postDelayed(resumeWatch, RESUME_WATCH_MS)
    }

    /**
     * Suspend test with the ignition on: screen off as in a standby, airplane mode and GPS off when the standby does so
     * (the GPS driver holds a wakelock), the MCU is not told (no `F1`). An alarm (a PendingIntent: it survives the
     * process being restarted) wakes the SoC [seconds] later; then the journal says how long it was really suspended,
     * with the kernel's lines, or which wakelocks held it. False when one runs or in standby.
     */
    fun testSuspend(seconds: Int): Boolean {
        // Off since 28/10: the screen off is a QuickBoot power off on this ROM (every app stopped, alarms gone), and
        // with the ignition on nothing wakes the SoC again. See QuickBootGuard; the standby is tried with the ignition.
        if (!TEST_ALLOWED) return false
        if (_asleep.value || _testing.value) return false
        _testing.value = true
        val e0 = SystemClock.elapsedRealtime()
        val u0 = SystemClock.uptimeMillis()
        prefs
            .edit()
            .putLong(KEY_TEST_UNTIL, e0 + seconds * 1000L)
            .putLong(KEY_TEST_E0, e0)
            .putLong(KEY_TEST_U0, u0)
            .commit()
        val radios = _settings.value.radiosOff
        note("TEST: suspend for $seconds s, ignition on (the MCU is not told)${if (radios) ", radios off as in a standby" else ""}")
        Thread({
            if (radios) {
                radiosOff()
                note("TEST: radios off")
            }
            journal.wakelocks("TEST before")
            // Safety net first (before anything that could kill the process), outside this app: a root shell that turns
            // the screen on a bit after the alarm even if the service and its alarm are gone (its sleep stops while the
            // SoC is suspended, the alarm wakes it).
            RootShell.run(
                // Out of this app's process group first (/acct/cgroup.procs): a force stop kills the whole group.
                "nohup sh -c 'echo \$\$ > /acct/cgroup.procs 2>/dev/null; sleep ${seconds + SAFETY_EXTRA_S}; input keyevent ${KeyEvent.KEYCODE_WAKEUP}' >/dev/null 2>&1 &",
                timeoutS = 3,
            )
            val alarms = app.getSystemService(AlarmManager::class.java)
            if (alarms == null) {
                note("TEST: no AlarmManager")
                finishTest()
                return@Thread
            }
            // First try on the head unit: the service died 9 ms after the alarm call of then (system_app_crash in the
            // dropbox at that very moment). Each way of setting it is tried and its failure written down; the root
            // wake up above works without it.
            val at = e0 + seconds * 1000L
            val set =
                listOf<Pair<String, () -> Unit>>(
                    "setExact" to { alarms.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, testIntent()) },
                    "setExactAndAllowWhileIdle" to { alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, testIntent()) },
                    "set" to { alarms.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, testIntent()) },
                ).firstOrNull { (name, call) ->
                    try {
                        call()
                        true
                    } catch (t: Throwable) {
                        note("TEST: AlarmManager.$name failed: $t")
                        false
                    }
                }
            if (set == null) note("TEST: no alarm could be set: only the root wake up will turn the screen on")
            screen(false)
            note("TEST: screen off, alarm ${set?.first ?: "none"} (and a root wake up ${seconds + SAFETY_EXTRA_S} s later as a safety net)")
        }, "standby-test").start()
        return true
    }

    private fun testIntent(): android.app.PendingIntent =
        android.app.PendingIntent.getBroadcast(
            app,
            0,
            Intent(app, StandbyTestReceiver::class.java),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** The test's alarm (see [StandbyTestReceiver]): verdict, screen and radios back, the kernel's lines. */
    fun finishTest() {
        val e0 = prefs.getLong(KEY_TEST_E0, 0L)
        val u0 = prefs.getLong(KEY_TEST_U0, 0L)
        if (prefs.getLong(KEY_TEST_UNTIL, 0L) == 0L) {
            _testing.value = false
            return
        }
        prefs.edit().remove(KEY_TEST_UNTIL).commit()
        // Same process since the start of the test only (the uptime of another one says nothing).
        val e = SystemClock.elapsedRealtime() - e0
        val suspended = e - (SystemClock.uptimeMillis() - u0)
        val verdict =
            when {
                !_testing.value -> "the service process restarted during the test: suspended time unknown"
                suspended >= e / 2 -> "the SoC suspended and woke up"
                suspended > RESUME_JUMP_MS -> "the SoC suspended only part of the time"
                else -> "the SoC did NOT suspend (see the wakelocks)"
            }
        note("TEST: alarm after ${e / 1000} s, suspended ${suspended / 1000} s: $verdict")
        Thread({
            screen(true)
            restoreRadios("test done")
            if (suspended < e / 2) journal.wakelocks("TEST after")
            journal.kernelPm("TEST")
            _testing.value = false
        }, "standby-test").start()
    }

    /**
     * Airplane mode on and GPS off for the night, only when the user had them otherwise, and written down
     * ([KEY_AIRPLANE_SET], [KEY_GPS_SET], committed before anything else: the SoC may be cut any time) so that
     * [restoreRadios] puts them back even after a reboot.
     */
    private fun radiosOff() {
        val airplaneOn = Settings.Global.getInt(app.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
        @Suppress("DEPRECATION")
        val providers = Settings.Secure.getString(app.contentResolver, Settings.Secure.LOCATION_PROVIDERS_ALLOWED).orEmpty()
        val gpsOn = "gps" in providers
        prefs.edit().putBoolean(KEY_AIRPLANE_SET, !airplaneOn).putBoolean(KEY_GPS_SET, gpsOn).commit()
        val airplaneDone = airplaneOn || setAirplane(true)
        val gpsDone = !gpsOn || RootShell.run("settings put secure location_providers_allowed -gps") != null
        if (!airplaneDone || !gpsDone) {
            prefs.edit().putBoolean(KEY_AIRPLANE_SET, !airplaneOn && airplaneDone).putBoolean(KEY_GPS_SET, gpsOn && gpsDone).commit()
        }
    }

    private fun hasCutRadios() = prefs.getBoolean(KEY_AIRPLANE_SET, false) || prefs.getBoolean(KEY_GPS_SET, false)

    /** Airplane mode off and GPS on again if a standby changed them; the marks are cleared once done. */
    private fun restoreRadios(why: String) {
        val airplane = prefs.getBoolean(KEY_AIRPLANE_SET, false)
        val gps = prefs.getBoolean(KEY_GPS_SET, false)
        if (!airplane && !gps) return
        note("Radios back ($why):${if (airplane) " airplane mode off" else ""}${if (gps) " GPS on" else ""}")
        val airplaneDone = !airplane || setAirplane(false)
        val gpsDone = !gps || RootShell.run("settings put secure location_providers_allowed +gps") != null
        prefs.edit().putBoolean(KEY_AIRPLANE_SET, !airplaneDone).putBoolean(KEY_GPS_SET, !gpsDone).apply()
    }

    /** Android 9: the setting plus the broadcast the system sends itself (both need root here). */
    private fun setAirplane(on: Boolean): Boolean =
        RootShell.run(
            "settings put global airplane_mode_on ${if (on) 1 else 0}; " +
                "am broadcast -a android.intent.action.AIRPLANE_MODE --ez state $on",
        ) != null

    /** Screen off / on: hidden PowerManager.goToSleep / wakeUp (privileged app), else a key from root. */
    private fun screen(on: Boolean) {
        val pm = app.getSystemService(PowerManager::class.java)
        val done =
            try {
                PowerManager::class.java
                    .getMethod(
                        if (on) "wakeUp" else "goToSleep",
                        Long::class.javaPrimitiveType,
                    ).invoke(pm, SystemClock.uptimeMillis())
                true
            } catch (_: Throwable) {
                false
            }
        if (done) note("Screen ${if (on) "on" else "off"} (PowerManager)")
        if (!done && !on) {
            val root = RootShell.run("input keyevent ${KeyEvent.KEYCODE_SLEEP}") != null
            note("Screen off by a key (root)${if (root) "" else " FAILED: no PowerManager access nor root"}")
        }
        if (on) wakeUp(done)
    }

    /**
     * After a QuickBoot power off the Autochips PowerManagerService turns down ordinary wake ups (logcat of 28/10:
     * "implicit intent to wakeup, reject!" right after KEYCODE_WAKEUP injected from root, and the screen stayed off).
     * Tried in turn, off the main thread, until Android is awake: KEYCODE_WAKEUP, the power key (another wake reason),
     * then the power key written to the keypad's input device (mtk-kpd) as the hardware key would send it.
     */
    private fun wakeUp(pmDone: Boolean) {
        if (awake() == true) return
        if (pmDone) note("Still asleep after PowerManager.wakeUp")
        val kpd = "for e in /sys/class/input/event*; do [ \"\$(cat \$e/device/name 2>/dev/null)\" = mtk-kpd ] && echo /dev/input/\${e##*/}; done"
        val tries =
            listOf(
                "KEYCODE_WAKEUP" to "input keyevent ${KeyEvent.KEYCODE_WAKEUP}",
                "KEYCODE_POWER" to "input keyevent ${KeyEvent.KEYCODE_POWER}",
                "mtk-kpd KEY_POWER" to
                    "d=\$($kpd); [ -n \"\$d\" ] && sendevent \$d 1 116 1 && sendevent \$d 0 0 0 && sleep 0.1 && sendevent \$d 1 116 0 && sendevent \$d 0 0 0",
            )
        for ((name, cmd) in tries) {
            if (RootShell.run(cmd) == null) {
                note("Screen on: $name FAILED (no root, or no such input device)")
                continue
            }
            Thread.sleep(WAKE_CHECK_MS)
            val a = awake()
            note("Screen on: $name -> ${when (a) { true -> "awake"; false -> "still asleep"; null -> "state unknown" }}")
            // Unknown (no root for dumpsys): no further key, a power key would turn an awake screen off.
            if (a != false) return
        }
        journal.block("Screen still off: power state", RootShell.run("dumpsys power | grep -iE 'mWakefulness|quick|qb'"))
    }

    /**
     * Apps still holding a partial wake lock once the screen is off keep the SoC from suspending, and the MCU cuts the
     * power about 40 s after the ignition (journal of 29/10: Open Headunit's `HeadunitRevived::BootAutoStart`, a
     * 10 min wake lock taken at each start, then a cold boot). They are stopped as QuickBoot would (root), and started
     * again on wake up with the other apps ([QuickBootGuard.restartApps]).
     */
    private fun stopWakelockHolders() {
        // grep finds nothing (exit 1) once every wake lock is gone: still a success.
        val dump = RootShell.run("dumpsys power | grep -E \"PARTIAL_WAKE_LOCK.*uid=\" || true")
        if (dump == null) {
            note("Wake lock check failed (root) (${since()})")
            return
        }
        val holders =
            Regex("PARTIAL_WAKE_LOCK\\s+'([^']*)'.*uid=(\\d+)")
                .findAll(dump)
                .map { it.groupValues[1] to it.groupValues[2].toInt() }
                .filter { (_, uid) -> uid >= android.os.Process.FIRST_APPLICATION_UID && uid != android.os.Process.myUid() }
                .toList()
        if (holders.isEmpty()) {
            note("No app wake lock after the screen off (${since()})")
            return
        }
        for ((uid, tags) in holders.groupBy({ it.second }, { it.first })) {
            val pkgs = app.packageManager.getPackagesForUid(uid).orEmpty().filter { it != app.packageName }
            for (pkg in pkgs) RootShell.run("am force-stop $pkg")
            note("Wake lock ${tags.joinToString { "'$it'" }} of ${pkgs.joinToString().ifEmpty { "uid $uid" }}: app stopped so that the SoC suspends (${since()})")
        }
    }

    /** Changes at each boot of the kernel; null if unreadable. */
    private fun bootId(): String? = runCatching { java.io.File("/proc/sys/kernel/random/boot_id").readText().trim() }.getOrNull()

    /** Android's wakefulness from `dumpsys power` (root): true awake, false asleep or dozing, null unknown. */
    private fun awake(): Boolean? =
        RootShell
            .run("dumpsys power | grep -m1 'mWakefulness='")
            ?.substringAfter("mWakefulness=")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.startsWith("Awake")

    private fun mediaKey(code: Int) {
        val audio = app.getSystemService(AudioManager::class.java) ?: return
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    private fun load(): StandbySettings {
        val d = StandbySettings()
        return StandbySettings(
            accOffDelaySec = prefs.getInt(KEY_DELAY, d.accOffDelaySec).coerceIn(0, StandbySettings.MAX_ACC_OFF_DELAY_SEC),
            mode = runCatching { StandbyMode.valueOf(prefs.getString(KEY_MODE, null)!!) }.getOrDefault(d.mode),
            maxHours = prefs.getInt(KEY_HOURS, d.maxHours),
            radiosOff = prefs.getBoolean(KEY_RADIOS, d.radiosOff),
            resumeMedia = prefs.getBoolean(KEY_MEDIA, d.resumeMedia),
        )
    }

    companion object {
        private const val KEY_DELAY = "acc_off_delay"
        private const val KEY_MODE = "mode"
        private const val KEY_HOURS = "max_hours"
        private const val KEY_RADIOS = "radios_off"
        private const val KEY_MEDIA = "resume_media"
        private const val KEY_AIRPLANE_SET = "airplane_set_by_standby"
        private const val KEY_GPS_SET = "gps_cut_by_standby"
        private const val START_RESTORE_DELAY_MS = 4000L
        private const val KEY_ASLEEP_SINCE = "journal_asleep_since"
        private const val KEY_ASLEEP_BOOT = "journal_asleep_boot"
        private const val KEY_TEST_UNTIL = "test_until"
        private const val KEY_TEST_E0 = "test_e0"
        private const val KEY_TEST_U0 = "test_u0"
        private const val CRASH_LINES = 25
        private const val SAFETY_EXTRA_S = 15
        private const val WAKE_CHECK_MS = 1_500L

        /** Ignition on without a standby: the MCU's power pulse goes through first (30/11: 1.4 s before the ACC frame). */
        private const val IGNITION_SCREEN_CHECK_MS = 2_000L

        /** First MCU report "off" at the start: the ACC frame may still follow (14:25 on 30/11: 0.2 s later). */
        private const val START_OFF_PREPARE_MS = 10_000L
        private const val WAKELOCK_CHECK_MS = 3_000L
        private const val TEST_ALLOWED = false

        /** Time after the ignition off for the SoC to suspend: the MCU cuts it at 40 s, the power off takes some. */
        private const val SUSPEND_DEADLINE_MS = 25_000L

        /** Same, counted from the screen off when the ignition time is unknown. */
        private const val NO_ACC_TIME_DEADLINE_MS = 15_000L
        private const val SUSPENDED_ENOUGH_MS = 5_000L
        private const val TAG = "LibreHU-Standby"

        /** The MCU cuts the SoC this long after the ignition when no sleep timer is set. */
        private const val MCU_CUT_MS = 15_000L
        private const val FIRST_BEAT_MS = 30_000L
        private const val FAST_BEAT_MS = 60_000L
        private const val SLOW_BEAT_MS = 600_000L
        private const val SLOW_BEATS_AFTER_MS = 600_000L

        /** After the ACC is reported off: the MCU cuts the SoC 15 s after the ignition (engine delay included). */
        const val PREPARE_DELAY_MS = 1500L
        private const val RESUME_WATCH_MS = 1000L
        private const val RESUME_JUMP_MS = 3000L
        private const val RESUME_MEDIA_DELAY_MS = 4000L
        private const val MUSIC_WATCH_MS = 60_000L
        private const val MUSIC_WATCH_STEP_MS = 150L

        @Volatile
        private var instance: Standby? = null

        fun get(context: Context): Standby = instance ?: synchronized(this) { instance ?: Standby(context).also { instance = it } }
    }
}
