package org.librehu.service.touch

import android.content.ActivityNotFoundException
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
import org.librehu.core.platform.Capability
import org.librehu.core.touch.JancarTouchKeys
import org.librehu.core.touch.TouchAction
import org.librehu.core.touch.TouchSample
import org.librehu.core.touch.TouchZone
import org.librehu.core.touch.TouchZoneEngine
import org.librehu.core.touch.ZoneAction
import org.librehu.core.unit.BootCounter
import org.librehu.service.LibreHuService
import org.librehu.service.overlay.PanelLayer
import org.librehu.service.platform.PlatformStore
import org.librehu.service.root.RootShell

/**
 * Front panel "buttons" that are really the touch panel outside the LCD (ivi-services: `/jancar/config/touch_key.xml`):
 * zones learnt in the Touch tab, each with a click action and a long-press (or repeat) action.
 *
 * Volume goes through the service's audio chip when it drives it ([volumeHook]), else Android's media volume.
 */
class TouchKeys private constructor(
    context: Context,
) {
    private val app = context.applicationContext
    private val prefs = app.createDeviceProtectedStorageContext().getSharedPreferences("touch", Context.MODE_PRIVATE)
    private val panel = TouchPanel.get(app)
    private val main = Handler(Looper.getMainLooper())
    private val audio = app.getSystemService(AudioManager::class.java)
    private val power = app.getSystemService(PowerManager::class.java)

    private val unit = PlatformStore.get(app)
    private val _zones = MutableStateFlow(savedZones())
    val zones: StateFlow<List<TouchZone>> = _zones.asStateFlow()

    /**
     * The zones kept, else the factory buttons of the UJC201 on a UJC201, so that its front panel works out of the box
     * (other head units: other places on the panel, to learn on the Touch page).
     */
    private fun savedZones(): List<TouchZone> =
        prefs.getString(KEY_ZONES, null)?.let(TouchZoneEngine::fromJson)
            ?: if (BootCounter.unit(unit.match.value.profile) == BootCounter.JancarUnit.UJC201) JancarTouchKeys.parse(JancarTouchKeys.UJC201) else emptyList()

    /** On by default once ivi-services is disabled (it handles the same zones: two actions per press otherwise). */
    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, !LibreHuService.isIviServicesEnabled(app)))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _lastAction = MutableStateFlow("")
    val lastAction: StateFlow<String> = _lastAction.asStateFlow()

    /** Service volume (+1 / -1 step, 0 = mute toggle); returns false when the service does not drive the chip. */
    @Volatile
    var volumeHook: ((Int) -> Boolean)? = null

    /** Play / pause of the phone's music when it is the source (set by the Bluetooth module); true when handled. */
    @Volatile
    var playPauseHook: (() -> Boolean)? = null

    /** While learning, zones do not fire. */
    @Volatile
    var learning = false

    private val engine =
        TouchZoneEngine(_zones.value) { zone, action ->
            if (!learning) main.post { run(zone, action) }
        }

    private val tick =
        object : Runnable {
            override fun run() {
                synchronized(engine) { engine.onTick(SystemClock.uptimeMillis()) }
                if (engine.pressed) main.postDelayed(this, TICK_MS)
            }
        }

    /** Raw samples carry kernel time; the engine works on uptime so that ticks and samples agree. */
    private val listener: (TouchSample) -> Unit = { s ->
        synchronized(engine) { engine.onSample(s.copy(timeMs = SystemClock.uptimeMillis())) }
        if (engine.pressed) {
            main.removeCallbacks(tick)
            main.postDelayed(tick, TICK_MS)
        }
    }

    private var started = false

    /** At the service start, and again when its link restarts (the head unit may have been chosen meanwhile). */
    fun start() {
        if (prefs.getString(KEY_ZONES, null) == null) {
            _zones.value = savedZones()
            synchronized(engine) { engine.zones = _zones.value }
        }
        if (!unit.has(Capability.TOUCH_KEYS)) return stop()
        if (_enabled.value && !started) {
            started = true
            panel.addListener(listener)
        }
    }

    fun stop() {
        if (started) panel.removeListener(listener)
        started = false
        main.removeCallbacks(tick)
    }

    fun setEnabled(on: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, on).apply()
        _enabled.value = on
        if (on) start() else stop()
    }

    fun save(zones: List<TouchZone>) {
        prefs.edit().putString(KEY_ZONES, TouchZoneEngine.toJson(zones)).apply()
        _zones.value = zones
        engine.zones = zones
    }

    fun upsert(zone: TouchZone) {
        val list = _zones.value.filter { it.id != zone.id } + zone
        save(list.sortedBy { it.id })
    }

    fun delete(id: Int) = save(_zones.value.filter { it.id != id })

    /**
     * Factory mapping: the unit's touch_key.xml (read as root), else the UJC201 one. Replaces the zones; returns
     * them.
     */
    fun loadFactory(): List<TouchZone> {
        val zones =
            RootShell.read(JancarTouchKeys.PATH)?.let(JancarTouchKeys::parse)?.takeIf { it.isNotEmpty() }
                ?: JancarTouchKeys.parse(JancarTouchKeys.UJC201)
        save(zones)
        return zones
    }

    fun nextId(): Int = (_zones.value.maxOfOrNull { it.id } ?: 0) + 1

    /** Until when LibreHU EasySource's source picker shows (elapsedRealtime), see [switcherVisible]. */
    @Volatile
    private var switcherUntil = 0L

    /** EasySource's picker shown / hidden; expires on its own in case "hidden" never comes. */
    fun switcherVisible(visible: Boolean) {
        switcherUntil = if (visible) android.os.SystemClock.elapsedRealtime() + SWITCHER_MAX_MS else 0L
    }

    /**
     * While EasySource's picker shows, ▶▶ / ◀◀ / ▶‖ go to it (they are media keys, which Android gives to the media
     * sessions, not to the picker's window): the wheel scrolls the sources and confirms.
     */
    private fun toSwitcher(a: TouchAction): Boolean {
        if (android.os.SystemClock.elapsedRealtime() > switcherUntil) return false
        val key =
            when (a) {
                TouchAction.NEXT -> "next"
                TouchAction.PREVIOUS -> "previous"
                else -> "ok"
            }
        app.sendBroadcast(Intent(EASYSOURCE_KEY).setPackage(EASYSOURCE).putExtra("key", key))
        return true
    }

    /** Runs [action] now (also used by the "test" button of a zone). */
    fun run(
        zone: TouchZone?,
        action: ZoneAction,
    ) {
        // Screen off (Android not interactive; the LibreHU kernel keeps the touch panel awake then): only a power key
        // wakes the unit, the other zones do nothing (no volume or source change in the dark).
        if (zone != null && power?.isInteractive == false) {
            if (zone.isPowerKey) {
                _lastAction.value = zone.name + " → WAKE"
                inject(KeyEvent.KEYCODE_WAKEUP)
            }
            return
        }
        _lastAction.value = (zone?.name ?: "") + " → " + action.action.name
        if (action.action in SWITCHER_ACTIONS && toSwitcher(action.action)) return
        // Advanced sound menu showing: the wheel chooses the volume, ▶‖ closes it
        val osd = org.librehu.service.overlay.SoundOsd.get(app)
        when (action.action) {
            TouchAction.NEXT -> if (osd.navKey(1)) return
            TouchAction.PREVIOUS -> if (osd.navKey(-1)) return
            TouchAction.PLAY_PAUSE -> if (osd.closeKey()) return
            else -> Unit
        }
        when (action.action) {
            TouchAction.NONE -> {
                Unit
            }

            TouchAction.HOME -> {
                app.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }

            TouchAction.BACK -> {
                inject(KeyEvent.KEYCODE_BACK)
            }

            TouchAction.RECENTS -> {
                inject(KeyEvent.KEYCODE_APP_SWITCH)
            }

            TouchAction.SCREEN_OFF -> {
                inject(KeyEvent.KEYCODE_SLEEP)
            }

            TouchAction.VOLUME_UP -> {
                volume(+1)
            }

            TouchAction.VOLUME_DOWN -> {
                volume(-1)
            }

            TouchAction.MUTE -> {
                volume(0)
            }

            TouchAction.PLAY_PAUSE -> {
                toAndroidAuto(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                    if (playPauseHook?.invoke() != true) media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                }
            }

            TouchAction.NEXT -> {
                toAndroidAuto(KeyEvent.KEYCODE_MEDIA_NEXT) { media(KeyEvent.KEYCODE_MEDIA_NEXT) }
            }

            TouchAction.PREVIOUS -> {
                toAndroidAuto(KeyEvent.KEYCODE_MEDIA_PREVIOUS) { media(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
            }

            TouchAction.VOICE_ASSISTANT -> {
                toAndroidAuto(KeyEvent.KEYCODE_VOICE_ASSIST) { voiceAssistant() }
            }

            TouchAction.LAUNCH_APP -> {
                app.packageManager
                    .getLaunchIntentForPackage(
                        action.arg,
                    )?.let { app.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }

            TouchAction.KEYCODE -> {
                action.arg.toIntOrNull()?.let { code -> toAndroidAuto(code) { inject(code) } }
            }

            TouchAction.BRIGHTNESS_UP -> {
                brightness(+1)
            }

            TouchAction.BRIGHTNESS_DOWN -> {
                brightness(-1)
            }

            TouchAction.POWER_MENU -> {
                launcher(ACTION_POWER_MENU)
            }

            TouchAction.POWER_KEY -> {
                inject(KeyEvent.KEYCODE_POWER)
            }

            // Android 9 opens its power menu on a power key down flagged FLAG_LONG_PRESS (PhoneWindowManager
            // interceptPowerKeyDown -> powerLongPress), which `input keyevent --longpress` sends.
            TouchAction.POWER_KEY_LONG -> {
                inject(KeyEvent.KEYCODE_POWER, longPress = true)
            }

            TouchAction.ALL_APPS -> {
                launcher(ACTION_ALL_APPS)
            }

            TouchAction.LOCK -> {
                launcher(ACTION_LOCK)
            }

            TouchAction.STANDBY_CLOCK -> {
                launcher(ACTION_STANDBY_CLOCK)
            }
        }
    }

    /** Screens of LibreHU Launcher, by action (the launcher declares them). */
    private fun launcher(action: String) {
        try {
            app.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            _lastAction.value += " (LibreHU Launcher?)"
        }
    }

    /** Android brightness by steps of 1/10 (auto brightness turned off), WRITE_SETTINGS or root. */
    private fun brightness(dir: Int) {
        val cr = app.contentResolver
        val now = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
        val v = (now + dir * BRIGHTNESS_STEP).coerceIn(BRIGHTNESS_MIN, 255)
        val ok =
            Settings.System.canWrite(app) &&
                runCatching {
                    Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                    Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, v)
                }.isSuccess
        if (!ok) Thread { RootShell.run("settings put system screen_brightness_mode 0; settings put system screen_brightness $v") }.start()
        _lastAction.value += " $v"
    }

    private fun volume(step: Int) {
        if (org.librehu.service.overlay.SoundOsd.get(app).volumeKey(step)) return
        if (volumeHook?.invoke(step) == true) return
        val dir =
            when {
                step > 0 -> AudioManager.ADJUST_RAISE
                step < 0 -> AudioManager.ADJUST_LOWER
                else -> AudioManager.ADJUST_TOGGLE_MUTE
            }
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
    }

    /**
     * Media, call and voice assistant keys go to Android Auto while a session runs (AndroidAuto.key); [usual] runs
     * otherwise, or when Android Auto did not take the key.
     */
    private fun toAndroidAuto(
        code: Int,
        usual: () -> Unit,
    ) = org.librehu.service.projection.AndroidAuto
        .key(app, code, usual)

    /** Android's voice assistant (the phone's one while Android Auto runs, see toAndroidAuto). */
    private fun voiceAssistant() {
        try {
            app.startActivity(Intent(Intent.ACTION_VOICE_COMMAND).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            inject(KeyEvent.KEYCODE_VOICE_ASSIST)
        }
    }

    /** Media keys reach the active player without any permission. */
    private fun media(code: Int) {
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    /**
     * Other keys need injection: `input keyevent` as root (INJECT_EVENTS is a platform signature permission). Without
     * root, the accessibility service of the panels does those Android has an action for ([RootlessKeys]).
     */
    private fun inject(
        code: Int,
        longPress: Boolean = false,
    ) {
        Thread {
            if (RootShell.isAvailable()) {
                RootShell.run("input keyevent " + (if (longPress) "--longpress " else "") + code)
                return@Thread
            }
            val action = RootlessKeys.globalAction(code, longPress)
            if (action == null || !PanelLayer.globalAction(action)) {
                Log.w(TAG, "Key $code not sent: no root" + if (action != null) ", accessibility service not connected" else "")
                _lastAction.value += " (root?)"
            }
        }.start()
    }

    companion object {
        private const val TAG = "LibreHU-Touch"
        private const val EASYSOURCE = "org.librehu.easysource"
        private const val EASYSOURCE_KEY = "org.librehu.easysource.action.KEY"
        private const val SWITCHER_MAX_MS = 30_000L
        private val SWITCHER_ACTIONS = setOf(TouchAction.PLAY_PAUSE, TouchAction.NEXT, TouchAction.PREVIOUS)

        private const val KEY_ZONES = "zones"
        private const val KEY_ENABLED = "zones_enabled"
        private const val TICK_MS = 50L
        private const val BRIGHTNESS_STEP = 25
        private const val BRIGHTNESS_MIN = 10
        const val ACTION_POWER_MENU = "org.librehu.action.POWER_MENU"
        const val ACTION_ALL_APPS = "org.librehu.action.ALL_APPS"
        const val ACTION_LOCK = "org.librehu.action.LOCK"
        const val ACTION_STANDBY_CLOCK = "org.librehu.action.STANDBY_CLOCK"

        @Volatile
        private var instance: TouchKeys? = null

        fun get(context: Context): TouchKeys = instance ?: synchronized(this) { instance ?: TouchKeys(context).also { instance = it } }
    }
}
