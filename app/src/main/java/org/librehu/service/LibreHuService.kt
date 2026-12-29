package org.librehu.service

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.RemoteCallbackList
import android.os.RemoteException
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import org.librehu.core.audio.Bd37534
import org.librehu.core.mcu.JacDebug
import org.librehu.core.mcu.JacFrame
import org.librehu.core.mcu.JacProtocol
import org.librehu.core.mcu.McuEvent
import org.librehu.core.mcu.McuFrame
import org.librehu.core.mcu.McuProfiles
import org.librehu.core.mcu.McuProtocol
import org.librehu.core.mcu.McuTransport
import org.librehu.core.platform.Capability
import org.librehu.core.touch.TouchAction
import org.librehu.core.touch.ZoneAction
import org.librehu.core.unit.HeadUnit
import org.librehu.core.unit.HeadUnitSettings
import org.librehu.core.unit.VehicleInput
import org.librehu.core.unit.VehicleState
import org.librehu.service.bt.BluetoothModule
import org.librehu.service.bt.ILibreHuBluetooth
import org.librehu.service.can.CanBoxPorts
import org.librehu.service.can.CanBoxTalk
import org.librehu.service.can.CanMonitor
import org.librehu.service.can.CanVehicleStore
import org.librehu.service.can.CanWheelKeys
import org.librehu.service.config.ServiceConfig
import org.librehu.service.display.DisplayController
import org.librehu.service.hw.I2cBlockDevice
import org.librehu.service.hw.I2cDevice
import org.librehu.service.hw.SocGpio
import org.librehu.service.hw.TtySerialChannel
import org.librehu.service.mcu.ProfileStore
import org.librehu.service.obd.ObdManager
import org.librehu.service.overlay.LevelOverlay
import org.librehu.service.root.RootShell
import org.librehu.service.time.TimeController
import org.librehu.service.touch.TouchKeys
import org.librehu.service.touch.TouchPanel
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.ScheduledExecutorService

/**
 * LibreHU-service: owns the MCU link, the SoC GPIOs and the audio chip, and exposes them through [ILibreHuService].
 *
 * It refuses to touch the hardware while the maker's service that holds the MCU is enabled: two programs on the same
 * serial port would steal each other's bytes. Disable it first (`adb shell pm disable-user --user 0 <package>`) or
 * force the start from the app (for tests).
 */
class LibreHuService : Service() {
    /** New states only at the end (their names go to the API and the bridge). */
    enum class Link { STOPPED, BLOCKED_BY_IVI, NO_MCU, RUNNING, BLOCKED_BY_VENDOR, NO_PLATFORM, LISTEN_ONLY }

    private val callbacks = RemoteCallbackList<ILibreHuCallback>()
    private var executor: ScheduledExecutorService? = null
    private var transport: McuTransport? = null
    private var unit: HeadUnit? = null

    /** Bluetooth runs whatever the MCU link does: it only needs Android's Bluetooth stack. */
    private lateinit var bluetoothModule: BluetoothModule

    @Volatile
    private var link = Link.STOPPED

    @Volatile
    private var linkDetail = ""

    private var protocolName = ""

    /** Sound board, from the MCU profile and the board id the kernel shows; read again at each hardware start. */
    private var boardProfile = org.librehu.core.unit.BoardProfile.NONE

    /** Sound processor driven by this service, null when none (unknown chip, BU32107 driver off, I2C error). */
    @Volatile
    private var soundProcessor: org.librehu.core.audio.SoundProcessor? = null
    private var jancar = false
    private var leds = false
    private var protocol: McuProtocol? = null

    /** The head unit's platform (detected, declared by the ROM or chosen): what may start here. */
    private val platform by lazy { org.librehu.service.platform.PlatformStore.get(this) }

    private val volumeSafety by lazy { VolumeSafety.get(this) }

    /** Android dark mode and screen brightness following the headlights. */
    private lateinit var display: DisplayController

    /** ELM327 OBD-II adapter. */
    private lateinit var obd: ObdManager

    /** GPS test and clock sources (MCU, Android, GPS). */
    private lateinit var time: TimeController

    /** Front panel touch "buttons". */
    private lateinit var touchKeys: TouchKeys

    override fun onCreate() {
        super.onCreate()
        // The service's log in a file as well (diag/ServiceLog), from its first line: read by LibreHU Helper.
        org.librehu.service.diag.ServiceLog
            .init(this)
        log("Service start: pid ${android.os.Process.myPid()}, version ${versionName()}")
        // For the root guards (power/Keepalive, QuickBootGuard): they check this pid instead of scanning /proc
        org.librehu.service.power.Keepalive
            .recordPid(this)
        startForegroundCompat()
        // Permissions the ROM did not grant: root grants them, else a notification opens the app that asks (perm/).
        org.librehu.service.perm.Permissions
            .checkAtStart(this)
        // Panels over the lock screen too (option, on by default): with root, nothing to allow by hand.
        org.librehu.service.overlay.PanelLayer
            .enableAtStart(this)
        // MCU link first: the MCU cuts the SoC when PC_READY comes late (10 s after a warm start). The rest
        // (Bluetooth, OBD, touch keys, root calls) starts after it.
        display = DisplayController.get(this)
        // Head unit starting with the ignition: wheel keys ignored for a few seconds (Clio 3 phantom SRC press)
        org.librehu.service.can.CanWheelKeys.get(this).guard()
        startHardware()
        display.start()
        bluetoothModule = BluetoothModule(this).also { it.start() }
        api = binder
        btApi = bluetoothModule.binder
        Microphone.applyAtStart(this) // microphone gain of the factory settings, forgotten by the audio HAL at each start
        org.librehu.service.power.AppDataRepair
            .runAtStart(this) // data directories left to an old uid (ViPER crashing at boot): given back, boot resent
        org.librehu.service.power.EarlyStart
            .start(this) // ViPER started when the storage unlocks, not after the slow BOOT_COMPLETED queue
        // Never stopped for long: root guard outside this app (force stops, RAM cleaners), boot script (power/Keepalive)
        Thread({
            Thread.sleep(10_000)
            RootShell.waitAvailable() // first boot of the LibreHU ROM: root only comes at boot completed
            runCatching {
                org.librehu.service.power.Keepalive
                    .start(this)
            }
        }, "keepalive").start()
        org.librehu.service.projection.AndroidAuto
            .start(this) // Open Headunit: session state, day / night from the headlights
        org.librehu.service.projection.CarPlay
            .start(this) // CarPlay (xcertplay LibreHU): session state, day / night from the headlights
        org.librehu.service.phone.PhoneInfo
            .start(this) // iPhone details from the CarPlay app, Bluetooth on and pairing when an iPhone is plugged in
        org.librehu.service.car.ProjectionNotifications
            .start(this) // notifications and calls from Android Auto / CarPlay: front LED blink
        org.librehu.service.ril.MtkIncomingCalls
            .start(this) // boards with a MediaTek 4G modem: lets incoming calls ring (MediaTek RIL waits for approval)
        org.librehu.service.tweaks.Tweaks
            .get(this)
            .applyAtStart() // kernel tweaks kept by the user (skipped after a start that died right after them)
        org.librehu.service.tweaks.TouchBoost
            .get(this)
            .start() // CPU at its maximum while a finger is on the screen (off by default)
        org.librehu.service.atc.AtcTools
            .checkSecondPanelAtStart(this) // second LVDS panel left on without one: stripes from the boot logo
        obd = ObdManager.get(this).also { it.start() }
        // The car's values by role from the CAN box and the OBD adapter together (box first).
        org.librehu.service.car.CarDataHub.start(this, obd)
        // The CAN box through the MCU (default) or another port (USB, Bluetooth, serial port of other head units).
        CanBoxPorts.init(this)
        // Engine sound made up from the OBD values (off by default).
        org.librehu.service.car.EngineSound.get(this).start()
        // Phone app (LibreHU bridge): Wi-Fi / Bluetooth server, paired phones only.
        org.librehu.service.bridge.BridgeServer.get(this).start()
        // The phone's Internet over the USB cable with wired Android Auto, through USB debugging (off by default).
        org.librehu.service.net.cable.CableInternet.start(this)
        // Native (AOT) compilation of the LibreHU apps: Android 9 leaves them interpreted on a head unit.
        org.librehu.service.perf.AppCompiler.get(this).start()
        CanVehicleStore.get(this) // applies the selected car profile to the CAN decoding
        time =
            TimeController.get(this).also {
                it.mcu =
                    object : TimeController.McuClock {
                        override fun pushToMcu() {
                            unit?.pushClockToMcu()
                        }

                        override fun pullFromMcu() {
                            unit?.pullClockFromMcu()
                        }
                    }
                it.start()
            }
        // Volume climbing back after a standby, and the question before a loud one.
        volumeSafety.apply {
            change = { transform -> unit?.changeSettings(transform) }
            onHeld = { held ->
                // Nothing changed for the audio chip: what a finger moved on a slider comes back to the real volume.
                LevelOverlay.volume(this@LibreHuService).show(held, Bd37534.MAX_VOLUME)
                org.librehu.service.overlay.SoundOsd.get(this@LibreHuService).sync()
                step("apps") { each { it.onAudioChanged() } }
            }
        }
        LevelOverlay.volume(this).apply {
            onSetLevel = { v -> unit?.changeSettings { volumeSafety.raise(it, v, key = false) } }
            onIcon = { unit?.changeSettings { it.copy(muted = !it.muted) } }
        }
        LevelOverlay.brightness(this).onSetLevel = { v -> display.setUserBrightness(v) }
        // Brightness panel on every change of Android's brightness (touch keys, launcher, apps).
        lastBrightness = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, -1)
        contentResolver.registerContentObserver(
            Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS),
            false,
            brightnessObserver,
        )
        touchKeys =
            TouchKeys.get(this).also {
                it.volumeHook = { step -> changeVolume(step) }
                it.start()
            }
        // Advanced sound menu (option): the audio chip's volume through it too
        org.librehu.service.overlay.SoundOsd.get(this).apply {
            unitStep = { step -> changeVolume(step) }
            unitLevel = {
                val s = unit?.settings ?: PrefsSettingsStore(this@LibreHuService).load()
                Triple(s.volume, Bd37534.MAX_VOLUME, s.muted)
            }
            unitSet = { v -> unit?.changeSettings { volumeSafety.raise(it, v, key = false) } }
        }
        // Composed once the start of the head unit is over: the first volume key then shows the panel at once.
        Handler(Looper.getMainLooper()).postDelayed({
            org.librehu.service.overlay.SoundOsd.get(this).let { if (it.settings.value.enabled) it.prepare() else LevelOverlay.volume(this).prepare() }
            org.librehu.service.overlay.StatusOsd.get(this).prepare()
        }, PANEL_PREPARE_MS)
        // Steering wheel keys of the CAN box (Hiworld 0x11) → the same actions as the touch keys.
        val wheelKeys = CanWheelKeys.get(this)
        // The box's messages: acknowledged and answered (car type) while the service holds the MCU, then the keys.
        CanBoxTalk.init(this)
        CanMonitor.frameListener = { f ->
            CanBoxTalk.onFrame(f)
            wheelKeys.onFrame(f)
        }
        // The touch driver forgets its calibration at each boot: put back the one saved here (root, off the main thread;
        // first boot of the LibreHU ROM: root only comes at boot completed, RootShell.waitAvailable).
        Thread({
            RootShell.waitAvailable()
            TouchPanel.get(this).applySaved()
            // Root known for real now: the capabilities that need it (boot logo, quick boot…) say so in the report.
            platform.refreshRights()
        }, "touch-calibration").start()
        // Host name of the car (not kept by Android across reboots), as root.
        Thread({
            org.librehu.service.car.CarName
                .applySaved(this)
        }, "car-name").start()
        registerReceiver(wakeReceiver, IntentFilter(Intent.ACTION_SCREEN_ON))
        registerReceiver(usbReceiver, IntentFilter(android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED))
        // Adapters plugged in for good: their saved IP settings once Android's Ethernet service has taken them.
        Thread({
            Thread.sleep(IP_PROFILE_START_DELAY_MS)
            applyIpProfiles(this)
        }, "ip-profiles").start()
        // Functions of a given head unit start only where its platform has them (a generic unit keeps Android's own).
        // MTP with a computer: off by default (taken out of the USB functions), else its server started at each connection
        if (platform.available(Capability.MTP)) org.librehu.service.atc.MtpMode.start(this)
        // The ARM2 fast reverse hands the display over to Android (what hd2cam does): else hardware video is green.
        if (platform.available(Capability.FAST_REVERSE)) {
            org.librehu.service.atc.Arm2Handover
                .check(this, { lastState.reverse }, ::log)
        }
        // Picture of the panel chosen in Display (MediaTek's picture engine), as Jancar's TFT display app kept it.
        if (platform.available(Capability.PICTURE)) {
            org.librehu.service.display.PanelPicture
                .restoreLater(this, ::log)
        }
        // Boot loader's counter back to 0 once Android has started, as the maker's Android does.
        if (platform.has(Capability.BOOT_COUNTER)) org.librehu.service.atc.BootCounterReset.start(this)
        org.librehu.service.power.Standby.get(this).apply {
            sleepTimer = { units -> unit?.setSleepTimer(units) }
            handshake = { unit?.wake() }
            musicStarts = { unit?.softStart() }
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        // Restart and SoC reset only from this app (the service is exported for binding, so anyone can start it).
        val internal = intent?.getStringExtra(EXTRA_TOKEN) == TOKEN
        when (intent?.action) {
            ACTION_RESTART -> {
                if (!internal) return START_STICKY
                stopHardware()
                startHardware()
            }

            ACTION_RESET_SOC -> {
                if (!internal) return START_STICKY
                reboot()
            }

            ACTION_RESET_USB_HUB -> {
                if (!internal) return START_STICKY
                if (unit?.resetUsbHub() != true) log("USB hub reset: no hub reset pin on this board (MCU profile)")
            }

            ACTION_SAFE_SHUTDOWN -> {
                safeShutdown()
            }

            org.librehu.service.power.SafeShutdownActivity.ACTION_RESUME -> {
                log("Safe shutdown cancelled: sound back")
                unit?.setForcedMute(false)
            }

            ACTION_SHORTCUT -> {
                if (!internal) return START_STICKY
                shortcut(intent.getStringExtra(EXTRA_SHORTCUT))
            }

            ACTION_SOURCE_SWITCHER -> {
                TouchKeys.get(this).switcherVisible(intent.getBooleanExtra("visible", false))
            }

            ACTION_AUDIO_SOURCE -> {
                val u = unit
                if (u != null) {
                    val source =
                        when (intent.getStringExtra(EXTRA_SOURCE)) {
                            "aux" -> HeadUnit.SOURCE_AUX
                            "android" -> HeadUnit.SOURCE_ANDROID
                            else -> if (u.source == HeadUnit.SOURCE_AUX) HeadUnit.SOURCE_ANDROID else HeadUnit.SOURCE_AUX
                        }
                    u.setSource(source)
                }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = binder

    /** One-tap actions of the app shortcuts (res/xml/shortcuts.xml, LibreHU-service#2), [id] = the intent's action. */
    private fun shortcut(id: String?) {
        log("Shortcut: ${id?.substringAfterLast('.')}")
        when (id) {
            SHORTCUT_BT_VISIBLE -> {
                bluetoothModule.binder.setDiscoverable(BT_VISIBLE_SECONDS)
                toast(getString(R.string.shortcut_toast_bt_visible))
            }

            SHORTCUT_PHONE -> {
                bluetoothModule.toggleLastPhone { what, name ->
                    val who = name ?: getString(R.string.shortcut_phone_short)
                    toast(
                        when (what) {
                            BluetoothModule.PhoneToggle.DISCONNECTED -> getString(R.string.shortcut_toast_phone_disconnected, who)
                            BluetoothModule.PhoneToggle.CONNECTING -> getString(R.string.shortcut_toast_phone_connecting, who)
                            BluetoothModule.PhoneToggle.NO_PHONE -> getString(R.string.shortcut_toast_no_phone)
                        },
                    )
                }
            }

            SHORTCUT_SOURCE -> {
                unit?.let { u -> u.setSource(if (u.source == HeadUnit.SOURCE_AUX) HeadUnit.SOURCE_ANDROID else HeadUnit.SOURCE_AUX) }
            }

            SHORTCUT_NIGHT -> {
                display.toggleNight()
            }

            SHORTCUT_SCREEN_OFF -> {
                Thread({ RootShell.run("input keyevent ${android.view.KeyEvent.KEYCODE_SLEEP}") }, "shortcut-screen-off").start()
            }
        }
    }

    private fun toast(text: String) = main.post { Toast.makeText(this, text, Toast.LENGTH_SHORT).show() }

    override fun onDestroy() {
        api = null
        btApi = null
        runCatching { unregisterReceiver(wakeReceiver) }
        runCatching { unregisterReceiver(usbReceiver) }
        runCatching { contentResolver.unregisterContentObserver(brightnessObserver) }
        org.librehu.service.net.cable.CableInternet.stop()
        stopHardware()
        org.librehu.service.ril.MtkIncomingCalls
            .stop()
        bluetoothModule.stop()
        display.stop()
        obd.stop()
        time.stop()
        touchKeys.stop()
        org.librehu.service.projection.AndroidAuto
            .stop(this)
        org.librehu.service.projection.CarPlay
            .stop(this)
        org.librehu.service.car.ProjectionNotifications
            .stop(this)
        callbacks.kill()
        super.onDestroy()
    }

    // --- Hardware ------------------------------------------------------------------------------------------------

    /**
     * Volume of the audio chip from the front panel touch keys: +1 / -1 step, 0 = mute toggle. False on a board whose
     * sound processor is absent or not driven: the key then changes Android's volume.
     */
    private fun changeVolume(step: Int): Boolean {
        val u = unit ?: return false
        if (soundProcessor == null && !boardProfile.driven && protocol?.audioOnMcu != true) return false
        u.changeSettings { s -> if (step == 0) s.copy(muted = !s.muted) else volumeSafety.raise(s, s.volume + step, key = true) }
        return true
    }

    private fun startHardware() {
        val mcuCap = org.librehu.core.platform.Capability.MCU_LINK
        val forced = prefs(this).getBoolean(PREF_FORCE, false)
        // Until the chip is asked on the bus, below: the board as if it answered.
        boardProfile = soundBoard { _, _ -> true }
        val holder = org.librehu.service.platform.MakerServices.mcuHolder(this)?.service
        if (holder != null && !forced) {
            platform.setRuntime(mcuCap, org.librehu.core.platform.CapabilityStatus(org.librehu.core.platform.Support.BLOCKED_BY_VENDOR, "$holder is enabled"))
            setLink(Link.BLOCKED_BY_IVI, "$holder is enabled")
            return
        }
        platform.setRuntime(mcuCap, null)
        val match = platform.match.value
        // The MCU profile: the user's pick on the MCU page, else the platform's (or the ROM's). An unknown head unit
        // has none and never gets a frame; an experimental one waits for the user's confirmation (Platform page).
        val picked = ProfileStore.get(this).selected.value != null
        val profile = platform.mcuProfile()
        val caps = platform.capabilities.value
        val support = caps[mcuCap]?.support ?: org.librehu.core.platform.Support.ABSENT
        val allowed =
            profile != null &&
                (
                    org.librehu.service.platform.Gates.canStart(mcuCap, caps, platform.mcuConfirmed() || picked) ||
                        (picked && support == org.librehu.core.platform.Support.ABSENT)
                )
        if (profile == null || !allowed) {
            val why =
                when {
                    match.profile.mcuMode == org.librehu.core.platform.McuMode.LISTEN -> "${match.profile.id}: MCU listen only"
                    profile == null -> "${match.profile.id}: no MCU profile"
                    else -> "${match.profile.id}: MCU link ${support.name.lowercase()} ${caps[mcuCap]?.reason.orEmpty()}".trim()
                }
            setLink(if (match.profile.mcuMode == org.librehu.core.platform.McuMode.LISTEN) Link.LISTEN_ONLY else Link.NO_PLATFORM, why)
            return
        }
        protocolName = profile.name
        // Other head units: the maker's service (com.qf.framework, com.syu.ms…) holds the port until the user asks
        // LibreHU to replace it (MCU tab); a takeover whose MCU never answers is given back (TakeoverGuard).
        val takeover = org.librehu.service.mcu.VendorTakeover
        val guard = takeover.guard(this)
        if (guard.onStart(takeover.bootId()) == org.librehu.core.mcu.TakeoverGuard.Decision.ROLL_BACK) {
            val back = takeover.rollBack(this, "no MCU answer on ${guard.failedStarts} starts in a row")
            setLink(Link.BLOCKED_BY_VENDOR, "MCU given back to ${back.joinToString()}: restart the head unit")
            return
        }
        val vendorOn = org.librehu.service.mcu.VendorTakeover.enabledPackages(this, profile.vendorPackages)
        if (vendorOn.isNotEmpty() && !forced) {
            platform.setRuntime(mcuCap, org.librehu.core.platform.CapabilityStatus(org.librehu.core.platform.Support.BLOCKED_BY_VENDOR, vendorOn.joinToString()))
            setLink(Link.BLOCKED_BY_VENDOR, vendorOn.joinToString())
            return
        }
        val protocol = McuProfiles.protocolFor(profile)
        jancar = protocol is JacProtocol
        leds = org.librehu.core.platform.Capability.FRONT_LED in org.librehu.core.platform.Capability.ofMcu(profile)
        this.protocol = protocol
        // Port and speed: the platform's candidates (first port that exists), else the MCU profile's, by the unit's
        // properties when it has variants (QF, FYT). The port chosen by hand on the MCU page wins over all of them.
        // Several possible speeds (FYT without ro.fyt.mcu_type): listened to one after the other, nothing written, before
        // the link starts.
        val auto =
            org.librehu.core.platform.McuPorts.choose(match.profile, protocol, org.librehu.service.mcu.VendorTakeover::systemProperty) { java.io.File(it).exists() }
        val manual = platform.mcuPort.value
        val choice = org.librehu.core.platform.McuPorts.withManual(auto, manual)
        if (manual != null) org.librehu.service.platform.McuPortAccess.ensure(choice.port, ::log)
        val serial = if (choice.needsProbe) org.librehu.service.platform.BaudProbe.probe(choice, protocol, ::log) else choice.config()
        if (manual != null) {
            log("MCU port chosen by hand: ${serial.port} @ ${serial.baud} (automatic: ${auto.port})")
        } else if (serial != profile.serial) {
            log("MCU port for this platform: ${serial.port} @ ${serial.baud}")
        }
        val channel =
            try {
                TtySerialChannel.open(serial.port, serial.baud)
            } catch (e: IOException) {
                val refused = (e as? org.librehu.service.hw.PortException)?.errno in REFUSED_ERRNOS
                ServiceState.updateMcuPort {
                    ServiceState.McuPort(auto.port, serial.port, if (refused) ServiceState.PortState.REFUSED else ServiceState.PortState.DEAD)
                }
                setLink(Link.NO_MCU, e.message ?: "")
                return
            }
        ServiceState.updateMcuPort { ServiceState.McuPort(auto.port, serial.port, ServiceState.PortState.WAITING) }
        // The sound processor of some boards has to be looked for on the bus.
        boardProfile = soundBoard(::chipAnswers)
        val bp = boardProfile
        log(
            "Board ${bp.boardId ?: "unknown (${org.librehu.core.unit.BoardIds.readRaw() ?: "no board id node"})"}: " +
                "${bp.chip?.label ?: "no audio platform"} (${bp.platform})",
        )
        // Each chip gets its own driver: commands of one chip sent to another would set wrong registers. The BU32107
        // driver is new and untested on a real board: it runs only once the user turned it on (Audio page).
        val buOn = prefs(this).getBoolean(PREF_BU32107, false)
        val akOn = prefs(this).getBoolean(PREF_AK7604, false)
        val dsp: org.librehu.core.audio.SoundProcessor? =
            if (!profile.board.hasAudio) {
                null
            } else if (bp.chip == null) {
                log("No sound processor on this board: volume and tone stay with Android")
                null
            } else if (!bp.driven) {
                log("${bp.chip?.label} of board ${bp.boardId}: known, not driven by LibreHU on this board yet")
                null
            } else {
                try {
                    when (bp.chip) {
                        org.librehu.core.unit.AudioChip.BD37534 -> {
                            // The maker's subwoofer base for this board (-10 or -5 dB); old levels moved once.
                            val subBase = bp.subBaseDb ?: Bd37534.SUB_BASE_DB
                            migrateSubwooferBase(this, subBase)
                            Bd37534(I2cDevice.open(bp.i2cBus, bp.address), subBaseDb = subBase, auxInput = bp.auxInput)
                        }
                        org.librehu.core.unit.AudioChip.BU32107 ->
                            if (buOn) {
                                I2cBlockDevice.open(bp.i2cBus, bp.address).let { dev ->
                                    org.librehu.core.audio.Bu32107(dev, auxInput = bp.auxInput, auxGainDb = bp.auxGainDb, reader = dev)
                                }
                            } else {
                                log("BU32107 of board ${bp.boardId}: experimental driver off (Audio page), chip left off")
                                null
                            }
                        org.librehu.core.unit.AudioChip.AK7604 -> {
                            val program = org.librehu.service.hw.Ak7604Assets.load(this)
                            when {
                                !akOn -> {
                                    log("AK7604 of board ${bp.boardId}: experimental driver off (Audio page), chip left off")
                                    null
                                }
                                program == null -> {
                                    log("AK7604: DSP program missing or different from the analysed one, chip left off")
                                    null
                                }
                                else ->
                                    org.librehu.core.audio.Ak7604(
                                        org.librehu.service.hw.I2cRawDevice.open(bp.i2cBus, bp.address),
                                        program,
                                        { high -> SocGpio.set(bp.resetGpio, high) },
                                        auxInput = bp.auxInput,
                                        auxGainDb = bp.auxGainDb,
                                    )
                            }
                        }
                        org.librehu.core.unit.AudioChip.TM2313 -> {
                            // One command byte per transfer, no register address (Jancar's AudioTM2313::write).
                            val dev = org.librehu.service.hw.I2cRawDevice.open(bp.i2cBus, bp.address)
                            org.librehu.core.audio.Tm2313(
                                { v -> dev.write(byteArrayOf(v.toByte())) },
                                androidInput = bp.androidInput,
                                auxInput = bp.auxInput,
                                auxGainDb = bp.auxGainDb,
                            )
                        }
                        else -> {
                            log("Audio chip ${bp.chip?.label ?: "unknown"} of board ${bp.boardId}: not driven by LibreHU yet")
                            null
                        }
                    }
                } catch (e: IOException) {
                    log("Audio chip unavailable: ${e.message}")
                    null
                }
            }
        soundProcessor = dsp
        // One thread, as before; an error of one of its tasks (an MCU frame, a setting) is logged instead of lost.
        val exec = org.librehu.core.unit.LoggedExecutor("headunit") { m -> log("Head unit thread: $m") }
        val headUnit =
            HeadUnit(
                SocGpio,
                dsp,
                PrefsSettingsStore(this),
                exec,
                unitListener,
                protocol = protocol,
                board = profile.board,
                clockFromMcu = {
                    TimeController
                        .get(this)
                        .settings.value.fromMcu
                },
                clockToMcu = {
                    TimeController
                        .get(this)
                        .settings.value.toMcu
                },
                turnSignals = { prefs(this).getBoolean(PREF_TURN_GPIO, true) },
                inverted = { invertedInputs(this) },
                watchdogFrame = {
                    val w = ServiceConfig.watchdog(this)
                    if (w.disarm) w.frame ?: protocol.watchdogOff() else null
                },
                accOffDelayMs = {
                    org.librehu.service.power.Standby
                        .get(this)
                        .accOffDelayMs()
                },
                softStartMs = { volumeSafety.settings.value.softStartMs },
            )
        startToastShown = false
        shownVolume = headUnit.settings.volume to headUnit.settings.muted
        val t = McuTransport(channel, headUnit, protocol)
        executor = exec
        unit = headUnit
        AuxMix.get(this).value.let { headUnit.setAuxMix(it.enabled, it.offsetDb) }
        AuxMix.onChange = { headUnit.setAuxMix(it.enabled, it.offsetDb) }
        transport = t
        t.start()
        ServiceState.resetMcu()
        ServiceState.simulator = { f ->
            ServiceState.addTraffic("~ SIM " + describe(f, true))
            ServiceState.updateMcu { it.onReceived(f, protocol.decode(f), jancar, simulated = true) }
            headUnit.simulate(f)
        }
        headUnit.start(t::send)
        // Talking back to the CAN box: only through an MCU known to copy the bytes to it (canRelay of its profile), and
        // unless the box is reached another way (CanBoxPorts: USB, Bluetooth, serial port).
        val bauds = protocol.canBauds
        if (bauds != null && CanBoxPorts.viaMcu) {
            CanBoxTalk.start(
                send = { bytes -> protocol.canData(bytes)?.let(headUnit::sendToMcu) },
                bauds = bauds,
                setSpeed = { b -> protocol.canSpeed(b)?.also(headUnit::sendToMcu) },
            )
        }
        org.librehu.service.car.FrontLed
            .get(this)
            .also { it.output = if (leds) org.librehu.service.car.FrontLed.Output(protocol, headUnit::sendToMcu) else null }
            .also { it.onHeadlights(DisplayController.get(this).headlights.value) }
        ServiceState.dsp = dsp as? Bd37534
        // The head unit's thread or the MCU threads stuck: the service ends and Android starts it again.
        org.librehu.service.power.LinkWatchdog
            .arm(this, exec, t)
        setLink(Link.RUNNING, if (dsp == null) "MCU ok, no audio chip" else "MCU + ${dsp.chip}")
    }

    /** Hardware stopped and started again on the main thread (as ACTION_RESTART), from a binder call. */
    private fun restartHardwareAsync() {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            stopHardware()
            startHardware()
        }
    }

    private fun stopHardware() {
        // First: the threads that end now are not stuck.
        org.librehu.service.power.LinkWatchdog
            .disarm()
        if (CanBoxPorts.viaMcu) CanBoxTalk.stop()
        org.librehu.service.car.FrontLed
            .get(this)
            .output = null
        ServiceState.simulator = null
        ServiceState.dsp = null
        soundProcessor = null
        transport?.close()
        executor?.shutdownNow()
        transport = null
        executor = null
        unit = null
        AuxMix.onChange = null
        ServiceState.updateMcuPort { it.copy(state = ServiceState.PortState.CLOSED) }
        setLink(Link.STOPPED, "")
    }

    private fun setLink(
        l: Link,
        detail: String,
    ) {
        link = l
        linkDetail = detail
        ServiceState.setLink(ServiceState.Link(l, detail, protocolName, jancar, leds))
        log("Link: $l $detail")
    }

    /** A frame came from the port in use: the MCU is there (and the port chosen by hand is a good one). */
    private fun portAnswers() {
        var first = false
        ServiceState.updateMcuPort {
            first = it.state == ServiceState.PortState.WAITING || it.state == ServiceState.PortState.SILENT
            if (first) it.copy(state = ServiceState.PortState.ANSWERS) else it
        }
        if (first) org.librehu.service.platform.PlatformStore.get(this).setMcuPortAnswered()
    }

    private val unitListener =
        object : HeadUnit.Listener {
            // Each consumer in its own step: one that throws is logged and the others still get the news (an error in
            // the middle used to skip the rest without a word: the reverse camera, the apps, the broadcast).
            override fun onStateChanged(state: VehicleState) {
                step("state") { ServiceState.setVehicle(state) }
                step("standby") {
                    org.librehu.service.power.Standby
                        .get(this@LibreHuService)
                        .apply {
                            // Not before the MCU speaks: the default "off" is no ignition report (30/11: a start with
                            // the MCU asleep held the wake lock 8 h 50, screen on, ignition off).
                            if (state.mcuOnline) {
                                onAccWire(state.acc)
                                onAcc(state.powered)
                            }
                        }
                }
                if (!state.powered) step("volume") { volumeSafety.reset() }
                // Not before the MCU told them: the default "off" turned the night mode off at each start of the link.
                step("headlights") { if (state.headlightKnown) display.onHeadlights(state.headlight) }
                step("status panel") {
                    org.librehu.service.overlay.StatusOsd
                        .get(this@LibreHuService)
                        .onState(state)
                }
                main.post {
                    step("reverse camera") {
                        org.librehu.service.car.ReverseCamera
                            .get(this@LibreHuService)
                            .onReverse(state.reverse)
                    }
                }
                val flags = LibreHu.flagsOf(state)
                step("state broadcast") { broadcastState(state, flags) }
                step("apps") { each { it.onVehicleFlags(flags) } }
            }

            override fun onSettingsChanged(settings: HeadUnitSettings) {
                val old = shownVolume
                shownVolume = settings.volume to settings.muted
                // Volume panel (replaces ivi-services' volume bar): only for volume / mute changes.
                if (old != null &&
                    old != shownVolume
                ) {
                    step("volume panel") { LevelOverlay.volume(this@LibreHuService).show(settings.volume, Bd37534.MAX_VOLUME, settings.muted) }
                }
                step("apps") { each { it.onAudioChanged() } }
            }

            override fun onMcuFrame(
                frame: McuFrame,
                fromMcu: Boolean,
            ) {
                if (fromMcu && ServiceState.mcuPort.value.state != ServiceState.PortState.ANSWERS) step("MCU port") { portAnswers() }
                step("MCU traffic") {
                    val ack = fromMcu && jancar && frame.cmd == JacFrame.CMD_ACK
                    if (!(ack && ServiceState.hideAcks)) ServiceState.addTraffic((if (fromMcu) "> " else "< ") + describe(frame, fromMcu))
                    val p = protocol
                    ServiceState.updateMcu { if (fromMcu && p != null) it.onReceived(frame, p.decode(frame), jancar) else it.onSent() }
                }
                step("apps") { each { it.onMcuFrame(frame.cmd, frame.data, fromMcu) } }
            }

            override fun onKey(key: McuEvent.Key) = step("apps") { each { it.onKey(key.channel, key.values, key.released, key.learning) } }

            override fun onCanData(bytes: ByteArray) {
                // An error of the box link or of the wheel keys (logged by CanMonitor) does not keep the bytes from the apps.
                if (CanBoxPorts.viaMcu) runCatching { CanMonitor.feed(bytes) }
                step("apps") { each { it.onCanData(bytes) } }
            }

            override fun onMcuSilent() {
                step("takeover") {
                    // A replaced maker's service gets the MCU back at once: the unit keeps its power management.
                    val g = org.librehu.service.mcu.VendorTakeover.guard(this@LibreHuService)
                    if (g.onMcuSilent() == org.librehu.core.mcu.TakeoverGuard.Decision.ROLL_BACK) {
                        val back = org.librehu.service.mcu.VendorTakeover.rollBack(this@LibreHuService, "MCU silent")
                        log("MCU silent: given back to ${back.joinToString()}, restart the head unit")
                    }
                }
                ServiceState.updateMcuPort { if (it.state == ServiceState.PortState.WAITING) it.copy(state = ServiceState.PortState.SILENT) else it }
                val platform = org.librehu.service.platform.PlatformStore.get(this@LibreHuService)
                val manual = platform.mcuPort.value
                if (org.librehu.core.platform.McuPorts.silenceIsIgnitionOff(manual, platform.mcuPortAnswered())) {
                    step("standby") {
                        org.librehu.service.power.Standby
                            .get(this@LibreHuService)
                            .onMcuSilent()
                    }
                } else {
                    log("No MCU ever answered on $manual, the port chosen by hand: no standby, another port can be chosen on the MCU page")
                }
            }

            override fun onHandshake(watchdogDisarmed: Boolean) {
                log(if (watchdogDisarmed) "MCU handshake, watchdog disarmed" else "MCU handshake")
                step("takeover") {
                    org.librehu.service.mcu.VendorTakeover
                        .guard(this@LibreHuService)
                        .onHandshake()
                }
                step("front LEDs") {
                    org.librehu.service.car.FrontLed
                        .get(this@LibreHuService)
                        .apply()
                }
                if (startToastShown || !ServiceConfig.watchdog(this@LibreHuService).toast) return
                startToastShown = true
                main.post {
                    Toast
                        .makeText(
                            this@LibreHuService,
                            getString(if (watchdogDisarmed) R.string.toast_started_watchdog else R.string.toast_started),
                            Toast.LENGTH_LONG,
                        ).show()
                }
            }

            override fun onMcuClock(time: LocalDateTime) = setSystemClock(time)

            override fun onLog(message: String) = log(message)
        }

    private var lastState = VehicleState()

    /** Volume / mute last seen, to show the panel on changes only. */
    @Volatile
    private var shownVolume: Pair<Int, Boolean>? = null

    private val main = Handler(Looper.getMainLooper())

    /** One toast per start of the link. */
    @Volatile
    private var startToastShown = false

    /** Back from standby: the MCU waits for PC_READY again and cuts the SoC without it. */

    /**
     * A USB device plugged in: an iPhone gets its USB tethering configuration (ipheth), see [UsbNet]; then the saved IP
     * settings of the wired interfaces go to the new interface (an adapter, a phone's tethering), see [EthernetIp].
     */
    private val usbReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                @Suppress("DEPRECATION")
                val device =
                    intent.getParcelableExtra<android.hardware.usb.UsbDevice>(android.hardware.usb.UsbManager.EXTRA_DEVICE) ?: return
                val net = org.librehu.service.net.UsbNet
                val iphone = device.vendorId == net.APPLE_VID && net.iphoneAuto(context)
                Thread({
                    if (iphone) {
                        Thread.sleep(1500) // its interfaces and the ipheth binding settle first
                        for (d in net.iphonesToSwitch(net.scan(context))) {
                            net.iphoneTethering(d).onSuccess { log("iPhone ${d.path}: USB tethering configuration $it") }
                        }
                    }
                    Thread.sleep(IP_PROFILE_DELAY_MS) // the driver names the interface, Android's Ethernet service takes it
                    applyIpProfiles(context)
                }, "usb-plugged").start()
            }
        }

    /** Saved IP settings ([org.librehu.service.net.EthernetIp]) to the wired interfaces present; blocking (root). */
    private fun applyIpProfiles(context: Context) {
        val changed = org.librehu.service.net.EthernetIp.applyProfiles(context)
        if (changed.isNotEmpty()) log("Wired IP settings applied: ${changed.joinToString()}")
    }

    // Time the SoC spent suspended since boot: elapsedRealtime() goes on during a suspend, uptimeMillis() stops.
    private var suspendedSince = android.os.SystemClock.elapsedRealtime() - android.os.SystemClock.uptimeMillis()

    private val wakeReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                log("Screen on: PC_READY again")
                unit?.wake()
                // Touch panel missing since a start with the ignition off: the kernel tries it again at the screen on.
                Thread({ TouchPanel.get(context).recoverIfMissing("screen on") }, "touch-recover").start()
                // Suspended since the last screen on (a real standby, whatever started it): the sound processor lost its
                // supply with the SoC, so it gets its start-up sequence and the settings again. A screen off alone keeps it.
                val suspended = android.os.SystemClock.elapsedRealtime() - android.os.SystemClock.uptimeMillis()
                if (suspended - suspendedSince > SUSPENDED_REINIT_MS) {
                    log("Screen on after ${(suspended - suspendedSince) / 1000} s suspended: sound processor set up again")
                    unit?.reinitAudio()
                    // The ARM2 may run again for a fast reverse at waking: hand it over again if so.
                    if (platform.available(Capability.FAST_REVERSE)) {
                        org.librehu.service.atc.Arm2Handover
                            .check(context, { lastState.reverse }, ::log)
                    }
                    if (platform.available(Capability.PICTURE)) {
                        org.librehu.service.display.PanelPicture
                            .restoreLater(context, ::log)
                    }
                }
                suspendedSince = suspended
                // Ignition back on: the Clio 3 remote's phantom press at that moment is ignored
                org.librehu.service.can.CanWheelKeys.get(context).guard()
            }
        }

    private fun broadcastState(
        s: VehicleState,
        flags: Int,
    ) {
        val old = lastState
        lastState = s
        LibreHu.vehicleBroadcast(
            this,
            Intent(LibreHu.ACTION_VEHICLE_STATE)
                .putExtra(LibreHu.EXTRA_FLAGS, flags)
                .putExtra(LibreHu.EXTRA_ACC, s.acc)
                .putExtra(LibreHu.EXTRA_REVERSE, s.reverse)
                .putExtra(LibreHu.EXTRA_HANDBRAKE, s.handbrake)
                .putExtra(LibreHu.EXTRA_HEADLIGHT, s.headlight)
                .putExtra(LibreHu.EXTRA_POWERED, s.powered),
        )
        if (old.acc != s.acc) LibreHu.vehicleBroadcast(this, Intent(LibreHu.ACTION_ACC).putExtra(LibreHu.EXTRA_ACC, s.acc))
        if (old.reverse != s.reverse) {
            LibreHu.vehicleBroadcast(this, Intent(LibreHu.ACTION_REVERSE).putExtra(LibreHu.EXTRA_REVERSE, s.reverse))
        }
    }

    /** The MCU RTC keeps time while the SoC is off: set Android's clock from it once per start (needs SET_TIME). */
    private fun setSystemClock(time: LocalDateTime) {
        val millis = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val offset = millis - System.currentTimeMillis()
        if (Math.abs(offset) < CLOCK_TOLERANCE_MS) {
            // The MCU's clock drifts while it sleeps (30/11: 43 s late after 9 h): a small gap is its error, not
            // Android's, which the network or the GPS keeps right; taking it moved a right clock back, then the network
            // set it again 10 min later (two jumps, logs out of order).
            if (Math.abs(offset) >= CLOCK_SMALL_GAP_MS) log("MCU clock ${offset / 1000} s off Android's: Android's kept (under ${CLOCK_TOLERANCE_MS / 60_000} min)")
            return
        }
        try {
            getSystemService(AlarmManager::class.java).setTime(millis)
            log("Clock set from MCU: $time")
        } catch (e: SecurityException) {
            log("Cannot set clock from MCU ($time): ${e.message}")
        }
    }

    private inline fun each(action: (ILibreHuCallback) -> Unit) {
        synchronized(callbacks) {
            val n = callbacks.beginBroadcast()
            try {
                for (i in 0 until n) {
                    try {
                        action(callbacks.getBroadcastItem(i))
                    } catch (_: RemoteException) {
                    }
                }
            } finally {
                callbacks.finishBroadcast()
            }
        }
    }

    // --- API -----------------------------------------------------------------------------------------------------

    private val binder =
        object : ILibreHuService.Stub() {
            /** Every call of the API goes through [ServiceAccess] (SecurityException for apps not allowed). */
            override fun onTransact(
                code: Int,
                data: android.os.Parcel,
                reply: android.os.Parcel?,
                flags: Int,
            ): Boolean {
                if (code != INTERFACE_TRANSACTION) ServiceAccess.get(this@LibreHuService).enforceCaller()
                return super.onTransact(code, data, reply, flags)
            }

            private fun settings() = unit?.settings ?: PrefsSettingsStore(this@LibreHuService).load()

            private fun change(transform: (HeadUnitSettings) -> HeadUnitSettings) {
                val u = unit
                if (u != null) {
                    u.changeSettings(transform)
                } else {
                    // Hardware not running: keep the choice for the next start.
                    val store = PrefsSettingsStore(this@LibreHuService)
                    store.save(transform(store.load()))
                    each { it.onAudioChanged() }
                }
            }

            override fun getApiVersion() = LibreHu.API_VERSION

            override fun getStatus() = "$link${if (linkDetail.isEmpty()) "" else " ($linkDetail)"}"

            override fun getMcuVersion() = unit?.state?.mcuVersion ?: ""

            override fun getVehicleFlags() = unit?.state?.let(LibreHu::flagsOf) ?: 0

            override fun getVolume() = settings().volume

            override fun getMaxVolume() = Bd37534.MAX_VOLUME

            override fun setVolume(step: Int) = change { if (unit == null) it.copy(volume = step) else volumeSafety.raise(it, step, key = false, muted = it.muted) }

            override fun isMuted() = settings().muted

            override fun setMuted(muted: Boolean) = change { it.copy(muted = muted) }

            // API 1-9: steps 0..20 of 2 dB (10 = flat); the settings keep 1 dB gains (getAudioAdvanced).
            override fun getTone() =
                settings().let {
                    intArrayOf(toneStep(it.bassDb), toneStep(it.middleDb), toneStep(it.trebleDb))
                }

            override fun setTone(
                bass: Int,
                middle: Int,
                treble: Int,
            ) = change { it.copy(bassDb = 2 * bass - 20, middleDb = 2 * middle - 20, trebleDb = 2 * treble - 20) }

            override fun getBalanceFade() = settings().let { intArrayOf(it.balance, it.fade) }

            override fun setBalanceFade(
                balance: Int,
                fade: Int,
            ) = change { it.copy(balance = balance, fade = fade) }

            override fun getLoudness() = settings().loudness

            override fun setLoudness(level: Int) = change { it.copy(loudness = level) }

            override fun isSubwooferOn() = settings().subwoofer

            override fun getSubwooferLevel() = settings().subLevel

            override fun setSubwoofer(
                on: Boolean,
                level: Int,
            ) = change { it.copy(subwoofer = on, subLevel = level) }

            override fun isExternalAmpEnabled() = settings().externalAmp

            override fun setExternalAmpEnabled(enabled: Boolean) = change { it.copy(externalAmp = enabled) }

            override fun getAndroidInputGain() = settings().androidInputGain

            override fun setAndroidInputGain(db: Int) = change { it.copy(androidInputGain = db) }

            override fun getAudioAdvanced(): Bundle {
                val s = settings()
                return Bundle().apply {
                    putInt("bassDb", s.bassDb)
                    putInt("middleDb", s.middleDb)
                    putInt("trebleDb", s.trebleDb)
                    putInt("bassFreq", s.tone.bassFreq)
                    putInt("bassQ", s.tone.bassQ)
                    putInt("middleFreq", s.tone.middleFreq)
                    putInt("middleQ", s.tone.middleQ)
                    putInt("trebleFreq", s.tone.trebleFreq)
                    putInt("trebleQ", s.tone.trebleQ)
                    putInt("loudness", s.loudness)
                    putInt("loudnessFreq", s.loudnessFreq)
                    putInt("loudnessHicut", s.loudnessHicut)
                    putInt("subCutoff", s.sub.cutoffHz)
                    putBoolean("subPhase180", s.sub.phase180)
                    putInt("subOutput", s.sub.output)
                    putIntArray("trims", s.trims.toIntArray())
                    putInt("maxVolume", s.maxVolume)
                    putBoolean("toneByViper", s.toneByViper)
                    putBoolean("supported", soundProcessor != null)
                    putString("chip", boardProfile.chip?.name ?: "")
                    putString("driver", soundProcessor?.chip ?: "")
                    putInt("subBaseDb", (soundProcessor as? Bd37534)?.subBaseDb ?: Bd37534.SUB_BASE_DB)
                    putInt("subMaxLevel", Bd37534.SUB_MAX_LEVEL)
                    putBoolean("bu32107Driver", prefs(this@LibreHuService).getBoolean(PREF_BU32107, false))
                    putString("bu32107", s.bu.encode())
                    putBoolean("ak7604Driver", prefs(this@LibreHuService).getBoolean(PREF_AK7604, false))
                    putString("ak7604", s.ak.encode())
                    putInt("testNoise", (soundProcessor as? org.librehu.core.audio.Bu32107)?.testNoise ?: 0)
                    // Spectrum analyser of a BU32107 (one 32-byte read, Jancar's BU32107_GetSpectrum).
                    (soundProcessor as? org.librehu.core.audio.Bu32107)?.readSpectrum()?.let { putIntArray("spectrum", it) }
                }
            }

            override fun setAudioAdvanced(values: Bundle?) {
                val b = values ?: return
                if (b.containsKey("bu32107Driver")) {
                    prefs(this@LibreHuService).edit().putBoolean(PREF_BU32107, b.getBoolean("bu32107Driver")).apply()
                    // The driver is chosen at start: start the hardware again with it (or without it).
                    if (b.size() == 1) {
                        restartHardwareAsync()
                        return
                    }
                }
                if (b.containsKey("ak7604Driver")) {
                    prefs(this@LibreHuService).edit().putBoolean(PREF_AK7604, b.getBoolean("ak7604Driver")).apply()
                    if (b.size() == 1) {
                        restartHardwareAsync()
                        return
                    }
                }
                if (b.containsKey("testNoise")) {
                    val chip = soundProcessor as? org.librehu.core.audio.Bu32107
                    val mode = b.getInt("testNoise")
                    unit?.let { u -> u.runOnUnit { chip?.setTestNoise(mode) } }
                    if (b.size() == 1) return
                }
                fun int(key: String) = if (b.containsKey(key)) b.getInt(key) else null
                fun bool(key: String) = if (b.containsKey(key)) b.getBoolean(key) else null
                change { s ->
                    s.copy(
                        bassDb = int("bassDb") ?: s.bassDb,
                        middleDb = int("middleDb") ?: s.middleDb,
                        trebleDb = int("trebleDb") ?: s.trebleDb,
                        tone =
                            s.tone.copy(
                                bassFreq = int("bassFreq") ?: s.tone.bassFreq,
                                bassQ = int("bassQ") ?: s.tone.bassQ,
                                middleFreq = int("middleFreq") ?: s.tone.middleFreq,
                                middleQ = int("middleQ") ?: s.tone.middleQ,
                                trebleFreq = int("trebleFreq") ?: s.tone.trebleFreq,
                                trebleQ = int("trebleQ") ?: s.tone.trebleQ,
                            ),
                        loudness = int("loudness") ?: s.loudness,
                        loudnessFreq = int("loudnessFreq") ?: s.loudnessFreq,
                        loudnessHicut = int("loudnessHicut") ?: s.loudnessHicut,
                        sub =
                            s.sub.copy(
                                cutoffHz = int("subCutoff") ?: s.sub.cutoffHz,
                                phase180 = bool("subPhase180") ?: s.sub.phase180,
                                output = int("subOutput") ?: s.sub.output,
                            ),
                        trims = b.getIntArray("trims")?.toList() ?: s.trims,
                        maxVolume = int("maxVolume") ?: s.maxVolume,
                        toneByViper = bool("toneByViper") ?: s.toneByViper,
                        bu = if (b.containsKey("bu32107")) org.librehu.core.audio.Bu32107Settings.decode(b.getString("bu32107")) else s.bu,
                        ak = if (b.containsKey("ak7604")) org.librehu.core.audio.Ak7604Settings.decode(b.getString("ak7604")) else s.ak,
                    )
                }
            }

            override fun getPlatformInfo(): Bundle {
                return Bundle().apply {
                    for ((k, v) in org.librehu.core.platform.PlatformInfo.platformInfo(platform.match.value, platform.fingerprint)) {
                        when (v) {
                            is String -> putString(k, v)
                            is Array<*> -> putStringArray(k, v.map { it.toString() }.toTypedArray())
                            else -> putString(k, v.toString())
                        }
                    }
                }
            }

            override fun getCapabilities(): Bundle {
                return Bundle().apply {
                    org.librehu.core.platform.PlatformInfo.capabilityMap(platform.capabilities.value).forEach { (k, v) -> putString(k, v) }
                }
            }

            override fun getCarControls(): Bundle =
                Bundle().apply {
                    for (c in org.librehu.service.car.CarControl.available()) {
                        putString(c.id, if (c.kind == org.librehu.core.can.CarControl.Kind.SWITCH) "SWITCH" else "LEVEL:${c.min}:${c.max}:${c.step}")
                    }
                }

            override fun setCarControl(
                id: String?,
                value: Double,
            ): Boolean = id != null && org.librehu.service.car.CarControl.set(id, value)

            override fun getBoardInfo(): Bundle {
                val bp = boardProfile
                return Bundle().apply {
                    putString("boardId", bp.boardId.orEmpty())
                    putBoolean("known", bp.known)
                    putString("platform", bp.platform)
                    putString("chip", bp.chip?.label.orEmpty())
                    // A driver exists (the BU32107 one is experimental and off until turned on).
                    putBoolean("supported", bp.driven && platform.has(org.librehu.core.platform.Capability.SOUND_PROCESSOR))
                    putInt("jancarAndroidGain", bp.androidGainDb)
                    putString("iviConfigSection", bp.iviConfigSection.orEmpty())
                    putString("tuner", bp.tuner.orEmpty())
                }
            }

            override fun sendMcuFrame(
                cmd: Int,
                data: ByteArray?,
            ) {
                unit?.sendToMcu(McuFrame(cmd and 0xFF, data ?: ByteArray(0)))
            }

            override fun sendCanData(data: ByteArray?) {
                if (data != null) protocol?.canData(data)?.let { unit?.sendToMcu(it) }
            }

            override fun registerCallback(callback: ILibreHuCallback?) {
                if (callback != null) callbacks.register(callback)
            }

            override fun unregisterCallback(callback: ILibreHuCallback?) {
                if (callback != null) callbacks.unregister(callback)
            }

            override fun setRadioAntenna(on: Boolean) {
                unit?.setRadioAntenna(on)
            }

            override fun isRadioAntennaOn() = unit?.radioAntennaRequested ?: false

            override fun getBluetooth(): ILibreHuBluetooth = bluetoothModule.binder

            override fun getObdValues(): Bundle = obd.valuesBundle()

            override fun getObdState(): Int = obd.state.value.connection.ordinal

            override fun getMcuProtocol(): String = protocolName

            override fun resetSoc() = reboot()

            override fun setAudioSource(source: Int) {
                unit?.setSource(source)
            }

            override fun getAudioSource(): Int = unit?.source ?: HeadUnit.SOURCE_ANDROID

            override fun getObdBattery(): Bundle = org.librehu.service.obd.BatteryWatch.get(this@LibreHuService).bundle()

            override fun getObdCarValues(): Bundle = obd.carBundle()

            override fun runKeyAction(action: String?) {
                val a = TouchAction.entries.firstOrNull { it.name == action } ?: return
                android.os.Handler(mainLooper).post { TouchKeys.get(this@LibreHuService).run(null, ZoneAction(a)) }
            }
        }

    // --- Foreground ----------------------------------------------------------------------------------------------

    private fun startForegroundCompat() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_MIN),
        )
        val notification =
            Notification
                .Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_headunit)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.notif_text))
                .setOngoing(true)
                .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    /**
     * Safe shutdown (not a power off): sound cut, media paused, everything written to the storage, then a screen
     * saying the ignition can be cut or the unit unplugged. The SoC keeps running; "Resume" on that screen undoes it.
     */
    private fun safeShutdown() {
        log("Safe shutdown")
        org.librehu.service.power.SafeShutdownActivity
            .show(this, ready = false)
        unit?.setForcedMute(true)
        val audio = getSystemService(android.media.AudioManager::class.java)
        audio?.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE))
        audio?.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE))
        Thread({
            // sync(2) needs no privilege: every file system writes its dirty pages now.
            runCatching { ProcessBuilder("sync").start().waitFor() }
            Thread.sleep(SAFE_SHUTDOWN_SETTLE_MS)
            runCatching { ProcessBuilder("sync").start().waitFor() }
            log("Safe shutdown: storage written, ready to cut")
            org.librehu.service.power.SafeShutdownActivity
                .show(this, ready = true)
        }, "safe-shutdown").start()
    }

    /**
     * Restart of the head unit, as ivi-services' PowerUtil.reboot() does it: audio muted (chip, amplifier, MCU), then
     * Android's reboot (the MCU keeps the power on and gets PC_READY again at boot). ivi-services never sends the
     * MCU's SoC reset (`0E`); it is only the fallback when Android cannot reboot (no permission, no root).
     */
    private fun reboot() {
        log("Reboot requested")
        val u = unit
        u?.prepareReboot()
        Thread({
            Thread.sleep(REBOOT_DELAY_MS)
            val viaAndroid =
                try {
                    getSystemService(PowerManager::class.java).reboot(null)
                    true
                } catch (_: SecurityException) {
                    false
                }
            // `reboot` does not return when it works: a result (or a timeout) means it failed.
            if (!viaAndroid && RootShell.run("svc power reboot || reboot", timeoutS = 30) == null && RootShell.isAvailable()) {
                log("Root reboot did not happen")
            }
            Thread.sleep(REBOOT_DELAY_MS)
            log("Android reboot failed: SoC reset through the MCU")
            u?.resetSoc()
        }, "reboot").start()
    }

    private var lastBrightness = -1

    private val brightnessObserver =
        object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                val v = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, -1)
                if (v < 0 || v == lastBrightness) return
                lastBrightness = v
                display.onBrightnessChanged(v)
                LevelOverlay.brightness(this@LibreHuService).show(v, 255)
            }
        }

    /** Traffic line: the frame, and what it means on Jancar MCUs. */
    private fun describe(
        f: McuFrame,
        fromMcu: Boolean,
    ): String = if (jancar) "$f   ${JacDebug.describe(f, fromMcu)}" else f.toString()

    /** The sound board of the MCU profile in force, [BoardProfile.NONE][org.librehu.core.unit.BoardProfile.NONE] without one. */
    private fun soundBoard(answers: (org.librehu.core.unit.AudioChip, Int) -> Boolean): org.librehu.core.unit.BoardProfile {
        val spec = platform.mcuProfile()?.board ?: return org.librehu.core.unit.BoardProfile.NONE
        return org.librehu.core.unit.AudioTables.resolve(spec, org.librehu.core.unit.BoardIds.read(), answers)
    }

    /**
     * True when [chip] acknowledges a write on `/dev/i2c-<bus>`: the way ivi-services tells the boards that have a TM2313
     * from those without any sound processor. The byte sent is the first one of that chip's own start-up; no other chip
     * is asked this way, a byte could change its settings.
     */
    private fun chipAnswers(
        chip: org.librehu.core.unit.AudioChip,
        bus: Int,
    ): Boolean {
        if (chip != org.librehu.core.unit.AudioChip.TM2313) return false
        val address = chip.address
        val hw = org.librehu.service.hw.NativeHw
        val fd = hw.i2cOpen(bus, address)
        if (fd < 0) {
            log("Sound processor: /dev/i2c-$bus cannot be opened (errno ${-fd})")
            return false
        }
        try {
            repeat(PROBE_TRIES) {
                if (hw.i2cTransfer(fd, address, byteArrayOf(org.librehu.core.audio.Tm2313.PROBE.toByte()), 0) != null) return true
            }
            return false
        } finally {
            hw.close(fd)
        }
    }

    private fun log(message: String) {
        Log.i(TAG, message)
        ServiceState.addLog(message)
    }

    /** Errors of the consumers of the head unit's news, by step: the first ones of each are logged. */
    private val stepErrors = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** One consumer of the head unit's news ([unitListener]): its error is logged, the next consumers still run. */
    private inline fun step(
        what: String,
        block: () -> Unit,
    ) {
        try {
            block()
        } catch (e: Exception) {
            val n = stepErrors.merge(what, 1) { a, b -> a + b } ?: 1
            if (n <= 3 || n % 100 == 0) log("Error in $what (${n}x): $e at ${e.stackTrace.take(2).joinToString(" < ")}")
        }
    }

    private fun versionName(): String =
        try {
            packageManager.getPackageInfo(packageName, 0).let { "${it.versionName} (${it.longVersionCode})" }
        } catch (_: Exception) {
            "?"
        }

    companion object {
        /** After a USB plug-in, and at start: delay before applying the saved IP settings of the wired interfaces. */
        private const val IP_PROFILE_DELAY_MS = 6_000L
        private const val IP_PROFILE_START_DELAY_MS = 30_000L

        /**
         * The API and Bluetooth API of the running service, for this process only (the phone app's bridge reads and
         * changes the same settings as the screens): a direct call does not go through [ServiceAccess].
         */
        @Volatile
        var api: ILibreHuService? = null
            private set

        @Volatile
        var btApi: org.librehu.service.bt.ILibreHuBluetooth? = null
            private set

        private const val TAG = "LibreHU"
        private const val CHANNEL_ID = "service"
        private const val NOTIFICATION_ID = 1
        /** Android's clock is only set from the MCU's when it is this far off (a cold boot without network time). */
        private const val CLOCK_TOLERANCE_MS = 120_000L

        /** Gaps under this are not even written down. */
        private const val CLOCK_SMALL_GAP_MS = 5_000L

        /** Suspended at least this long since the last screen on: the sound processor is set up again. */
        private const val SUSPENDED_REINIT_MS = 1_000L
        const val ACTION_RESTART = "org.librehu.service.RESTART"

        /** Writes tried before a sound processor is taken for absent. */
        private const val PROBE_TRIES = 3

        /** A port that exists but that Android keeps from this app (EPERM, EACCES). */
        private val REFUSED_ERRNOS = setOf(android.system.OsConstants.EPERM, android.system.OsConstants.EACCES)
        const val ACTION_RESET_SOC = "org.librehu.service.RESET_SOC"

        /** Low pulse on the USB hub reset pin (GPIO174), as ivi-services does when the ignition is cut. */
        const val ACTION_RESET_USB_HUB = "org.librehu.service.RESET_USB_HUB"
        private const val EXTRA_TOKEN = "token"

        /** Secret of this process, carried by the start intents of this app only. */
        private val TOKEN =
            java.util.UUID
                .randomUUID()
                .toString()

        /** Safe shutdown screen (power menu of LibreHU Launcher, shortcuts): sound cut, storage written, message. */
        const val ACTION_SAFE_SHUTDOWN = "org.librehu.service.SAFE_SHUTDOWN"
        private const val SAFE_SHUTDOWN_SETTLE_MS = 1500L

        /** Sound processor input: extra "source" = "aux", "android", or nothing to toggle (shortcuts, other apps). */
        const val ACTION_AUDIO_SOURCE = "org.librehu.service.AUDIO_SOURCE"

        /** A one-tap app shortcut (extra [EXTRA_SHORTCUT]), from [org.librehu.service.shortcuts.ShortcutActivity] only. */
        private const val ACTION_SHORTCUT = "org.librehu.service.SHORTCUT"
        private const val EXTRA_SHORTCUT = "shortcut"
        const val SHORTCUT_BT_VISIBLE = "org.librehu.service.shortcut.BT_VISIBLE"
        const val SHORTCUT_PHONE = "org.librehu.service.shortcut.PHONE"
        const val SHORTCUT_SOURCE = "org.librehu.service.shortcut.SOURCE"
        const val SHORTCUT_NIGHT = "org.librehu.service.shortcut.NIGHT"
        const val SHORTCUT_SCREEN_OFF = "org.librehu.service.shortcut.SCREEN_OFF"
        private const val BT_VISIBLE_SECONDS = 120

        /** Hands a shortcut's action to the running service (same process: the token proves it comes from this app). */
        fun runShortcut(
            context: Context,
            id: String?,
        ) {
            if (id == null) return
            context.startService(
                Intent(context, LibreHuService::class.java)
                    .setAction(ACTION_SHORTCUT)
                    .putExtra(EXTRA_SHORTCUT, id)
                    .putExtra(EXTRA_TOKEN, TOKEN),
            )
        }

        /** LibreHU EasySource's source picker shown / hidden (extra "visible"): wheel keys go to it meanwhile. */
        const val ACTION_SOURCE_SWITCHER = "org.librehu.service.SOURCE_SWITCHER"
        const val EXTRA_SOURCE = "source"
        const val PREF_FORCE = "force_with_ivi"
        const val PREF_TURN_GPIO = "turn_gpio"

        /** The experimental ROHM BU32107 driver is on (boards with that chip). */
        const val PREF_BU32107 = "bu32107_driver"

        /** The experimental AKM AK7604 driver (Jancar's DSP program) is on. */
        const val PREF_AK7604 = "ak7604_driver"
        const val PREF_INVERTED = "inverted_inputs"
        private const val REBOOT_DELAY_MS = 500L

        /** After the start: the panels over the apps are composed once, hidden. */
        private const val PANEL_PREPARE_MS = 20_000L

        /** Inputs reported the other way round (settings of the MCU tab). */
        fun invertedInputs(context: Context): Set<VehicleInput> =
            prefs(context)
                .getStringSet(PREF_INVERTED, emptySet())
                .orEmpty()
                .mapNotNull { name -> VehicleInput.entries.firstOrNull { it.name == name } }
                .toSet()

        fun setInverted(
            context: Context,
            input: VehicleInput,
            on: Boolean,
        ) {
            val names = invertedInputs(context).map { it.name }.toMutableSet()
            if (on) names += input.name else names -= input.name
            prefs(context).edit().putStringSet(PREF_INVERTED, names).apply()
        }

        fun start(
            context: Context,
            restart: Boolean = false,
        ) {
            val intent = Intent(context, LibreHuService::class.java)
            if (restart) intent.action = ACTION_RESTART
            context.startForegroundService(intent.putExtra(EXTRA_TOKEN, TOKEN))
        }

        /** Power cycle of the SoC by the MCU (from the app). */
        fun resetSoc(context: Context) {
            context.startForegroundService(
                Intent(context, LibreHuService::class.java).setAction(ACTION_RESET_SOC).putExtra(EXTRA_TOKEN, TOKEN),
            )
        }

        /** Reset of the USB hub (from the app): USB devices are disconnected and found again. */
        fun resetUsbHub(context: Context) {
            context.startForegroundService(
                Intent(context, LibreHuService::class.java).setAction(ACTION_RESET_USB_HUB).putExtra(EXTRA_TOKEN, TOKEN),
            )
        }

        fun prefs(context: Context) = context.createDeviceProtectedStorageContext().getSharedPreferences("service", Context.MODE_PRIVATE)

        /** True when a maker's service that holds the MCU is installed and not disabled. */
        fun isIviServicesEnabled(context: Context): Boolean = org.librehu.service.platform.MakerServices.mcuHolder(context) != null
    }
}

/** 1 dB tone gain (-20..+20) to the 2 dB step of API 1-9 (0..20, 10 = flat), rounded towards flat. */
internal fun toneStep(db: Int): Int = 10 + db.coerceIn(-20, 20) / 2
