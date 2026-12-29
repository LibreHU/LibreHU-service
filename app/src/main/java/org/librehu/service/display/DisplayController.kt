package org.librehu.service.display

import android.app.UiModeManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.res.Resources
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.librehu.core.display.HeadlightBrightness
import org.librehu.core.display.HeadlightLevels
import org.librehu.service.LibreHuService
import org.librehu.service.ServiceState
import org.librehu.service.overlay.LevelOverlay
import org.librehu.service.platform.MakerServices
import org.librehu.service.root.RootShell
import java.util.concurrent.Executors

/** Android dark mode choice. */
enum class DarkMode { UNCHANGED, LIGHT, DARK, HEADLIGHTS }

data class DisplaySettings(
    val darkMode: DarkMode = DarkMode.HEADLIGHTS,
    /**
     * One brightness with the headlights on, another with them off, each learnt from what the user sets. On by default:
     * until 29/12/2026 it was an option, off, and the level set at night stayed for the day.
     */
    val brightnessPerLights: Boolean = true,
    /** Android brightness 0..255 of each state. */
    val levels: HeadlightLevels = HeadlightLevels(),
)

/**
 * Night driving: Android's dark mode and the screen brightness follow the headlights. The headlight state comes from
 * the service's own MCU link, or from Jancar ivi-services (`ICar.getHeadLightStatus`, raw binder transaction 14) while
 * it still owns the MCU.
 *
 * Needs MODIFY_DAY_NIGHT_MODE (privileged install) for the dark mode and WRITE_SETTINGS (granted to privileged
 * apps, or by the user in Android's "Modify system settings") for the brightness. LibreHU Launcher can also switch
 * the dark mode: use one of the two.
 */
class DisplayController private constructor(
    context: Context,
) {
    private val app = context.applicationContext
    private val prefs = app.createDeviceProtectedStorageContext().getSharedPreferences("display", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())

    private val memory = HeadlightBrightness { SystemClock.elapsedRealtime() }
    private val _settings = MutableStateFlow(load().also { memory.levels = it.levels })
    val settings: StateFlow<DisplaySettings> = _settings.asStateFlow()

    private val _headlights = MutableStateFlow<Boolean?>(null)

    /** Headlights on, null while unknown. */
    val headlights: StateFlow<Boolean?> = _headlights.asStateFlow()

    private val _darkModeAllowed = MutableStateFlow(true)
    val darkModeAllowed: StateFlow<Boolean> = _darkModeAllowed.asStateFlow()

    private val _brightnessAllowed = MutableStateFlow(true)
    val brightnessAllowed: StateFlow<Boolean> = _brightnessAllowed.asStateFlow()

    private var ivi: IviHeadlights? = null
    private var started = false

    fun start() {
        if (started) return
        started = true
        val maker = MakerServices.mcuHolder(app)
        val pkg = maker?.service
        // The only way to read them so far: Jancar's (MakerApps.HEADLIGHT_DRIVERS).
        if (pkg != null && maker.headlights != null) ivi = IviHeadlights(app, pkg) { on -> main.post { setHeadlights(on, fromIvi = true) } }
        applyDark()
    }

    fun stop() {
        started = false
        ivi?.release()
        ivi = null
    }

    /** Headlight state from the service's MCU link. */
    fun onHeadlights(on: Boolean) = main.post { setHeadlights(on, fromIvi = false) }

    private fun setHeadlights(
        on: Boolean?,
        fromIvi: Boolean,
    ) {
        // The MCU link wins over ivi-services when both report.
        if (fromIvi && ServiceState.link.value.state == LibreHuService.Link.RUNNING) return
        val was = _headlights.value
        if (was == on) return
        _headlights.value = on
        applyDark()
        if (on != null) followLights(was, on)
        // Button backlight brightness (MCU) day / night
        org.librehu.service.car.FrontLed.get(app).onHeadlights(on)
    }

    @Synchronized
    fun update(transform: (DisplaySettings) -> DisplaySettings) {
        val old = _settings.value
        var s = transform(old)
        val lights = _headlights.value
        // Switched on: the level on screen is the one of the current state, nothing jumps.
        if (s.brightnessPerLights && !old.brightnessPerLights && lights != null) s = s.copy(levels = s.levels.with(lights, brightness()))
        save(s)
        applyDark()
        if (s.brightnessPerLights && lights != null) s.levels[lights]?.takeIf { it != brightness() }?.let(::setBrightness)
    }

    private fun save(s: DisplaySettings) {
        val e =
            prefs
                .edit()
                .putString("dark_mode", s.darkMode.name)
                .putBoolean("per_lights", s.brightnessPerLights)
        for ((key, level) in listOf("day" to s.levels.day, "night" to s.levels.night)) if (level == null) e.remove(key) else e.putInt(key, level)
        e.apply()
        memory.levels = s.levels
        _settings.value = s
    }

    /** The brightness of the state [lightsOn]: the one kept, else the one on screen. */
    fun level(lightsOn: Boolean): Int = _settings.value.levels[lightsOn] ?: brightness()

    fun setLevel(
        lightsOn: Boolean,
        value: Int,
    ) = update { it.copy(levels = it.levels.with(lightsOn, value.coerceIn(MIN_BRIGHTNESS, 255))) }

    /** Android's brightness now, 0..255. */
    private fun brightness(): Int = Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)

    /**
     * Android sets the brightness itself, from a light sensor (the ROM has the function and the user switched it on):
     * its values are nobody's choice, and writing one would switch it off.
     */
    private fun automaticBrightness(): Boolean {
        if (Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) != Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) return false
        // The resource Android's own settings read before they offer it.
        val res = Resources.getSystem()
        val id = res.getIdentifier("config_automatic_brightness_available", "bool", "android")
        return id != 0 && res.getBoolean(id)
    }

    /** Shortcut "day / night" (LibreHU-service#2): the other mode than the one shown now, kept (light or dark). */
    fun toggleNight() {
        val darkNow = app.getSystemService(UiModeManager::class.java)?.nightMode == UiModeManager.MODE_NIGHT_YES
        update { it.copy(darkMode = if (darkNow) DarkMode.LIGHT else DarkMode.DARK) }
    }

    fun canWriteSettings(): Boolean = Settings.System.canWrite(app)

    /** Screen to grant "Modify system settings" when the install is not privileged. */
    fun writeSettingsIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:" + app.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun applyDark() {
        val dark =
            when (_settings.value.darkMode) {
                DarkMode.UNCHANGED -> null
                DarkMode.LIGHT -> false
                DarkMode.DARK -> true
                DarkMode.HEADLIGHTS -> _headlights.value
            }
        if (dark != null) setNightMode(dark)
    }

    /** The headlights changed: the brightness of the new state, the old one kept for the next time. */
    @Synchronized
    private fun followLights(
        was: Boolean?,
        on: Boolean,
    ) {
        val s = _settings.value
        if (!s.brightnessPerLights || automaticBrightness()) return
        val level = memory.onLights(was, on, brightness())
        if (memory.levels != s.levels) save(s.copy(levels = memory.levels))
        if (level != null) setBrightness(level)
    }

    private fun setNightMode(dark: Boolean) {
        val ui = app.getSystemService(UiModeManager::class.java)
        val mode = if (dark) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO
        try {
            ui.nightMode = mode
            _darkModeAllowed.value = ui.nightMode == mode
        } catch (e: SecurityException) {
            _darkModeAllowed.value = false
            Log.i(TAG, "setNightMode: ${e.message}")
        }
    }

    /** Brightness chosen by the user (brightness panel): WRITE_SETTINGS, else root. */
    fun setUserBrightness(value: Int) {
        val v = value.coerceIn(MIN_BRIGHTNESS, 255)
        if (canWriteSettings()) {
            val r = app.contentResolver
            Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, v)
        } else {
            Thread { RootShell.run("settings put system screen_brightness_mode 0; settings put system screen_brightness $v") }.start()
        }
    }

    private fun setBrightness(value: Int) {
        val v = value.coerceIn(MIN_BRIGHTNESS, 255)
        val direct = canWriteSettings()
        // Automatic change (headlights): no brightness panel for it. As root it takes about a second.
        LevelOverlay.brightness(app).quiet(if (direct) 1_500 else 4_000)
        android.util.Log.i(TAG, "brightness $v for the headlights ${if (_headlights.value == true) "on" else "off"}${if (direct) "" else ", as root"}")
        memory.written(v)
        if (direct) {
            _brightnessAllowed.value = true
            val r = app.contentResolver
            Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, v)
            return
        }
        // One thread, always the latest level: two quick changes of the headlights cannot end in the wrong order.
        rootLevel = v
        rootWriter.execute {
            val ok = RootShell.isAvailable()
            _brightnessAllowed.value = ok
            if (ok) RootShell.run("settings put system screen_brightness_mode 0; settings put system screen_brightness $rootLevel")
        }
    }

    @Volatile
    private var rootLevel = 0
    private val rootWriter by lazy { Executors.newSingleThreadExecutor { Thread(it, "brightness-root") } }

    /**
     * Android's brightness changed (brightness panel, Android settings, touch keys, launcher, phone app): the user's
     * value becomes the one of the current state of the headlights. Before, 100 % set by hand came back as the saved
     * day / night value after a restart (the service applies it when the MCU reports the headlights), as seen in a
     * LibreHU Helper report (02/11: Android read 255, the service wrote over it).
     */
    @Synchronized
    fun onBrightnessChanged(value: Int) {
        val s = _settings.value
        if (!s.brightnessPerLights || automaticBrightness()) return
        if (memory.onChanged(_headlights.value, value)) save(s.copy(levels = memory.levels))
    }

    private fun load(): DisplaySettings {
        val d = DisplaySettings()
        // Before "per_lights" the levels were written with every setting, whether the user had chosen them or not:
        // they count only when the option of that time ("dim") was on.
        val known = prefs.contains("per_lights") || prefs.getBoolean("dim", false)

        fun level(
            key: String,
            old: Int,
        ) = if (!known) null else if (prefs.contains(key)) prefs.getInt(key, old) else old.takeIf { !prefs.contains("per_lights") }
        return DisplaySettings(
            darkMode = runCatching { DarkMode.valueOf(prefs.getString("dark_mode", null)!!) }.getOrDefault(d.darkMode),
            brightnessPerLights = prefs.getBoolean("per_lights", d.brightnessPerLights),
            levels = HeadlightLevels(day = level("day", 255), night = level("night", 90)),
        )
    }

    /** Driver `jancar-icar`: polls `ICar.getHeadLightStatus` of ivi-services every 2 s (raw binder call, no Jancar classes). */
    private class IviHeadlights(
        private val context: Context,
        pkg: String,
        private val onChange: (Boolean?) -> Unit,
    ) {
        private val thread = HandlerThread("ivi-headlights").apply { start() }
        private val worker = Handler(thread.looper)

        @Volatile
        private var binder: IBinder? = null
        private var bound = false

        private val connection =
            object : ServiceConnection {
                override fun onServiceConnected(
                    name: ComponentName?,
                    service: IBinder?,
                ) {
                    binder = service
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    binder = null
                }
            }

        private val poll =
            object : Runnable {
                override fun run() {
                    onChange(read())
                    worker.postDelayed(this, POLL_MS)
                }
            }

        init {
            bound =
                try {
                    context.bindService(
                        Intent("com.jancar.services.action.car").setPackage(pkg),
                        connection,
                        Context.BIND_AUTO_CREATE,
                    )
                } catch (e: SecurityException) {
                    false
                }
            worker.postDelayed(poll, 1000)
        }

        private fun read(): Boolean? {
            val b = binder ?: return null
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            return try {
                data.writeInterfaceToken("com.jancar.services.car.ICar")
                b.transact(TX_HEADLIGHT, data, reply, 0)
                reply.readException()
                reply.readInt() != 0
            } catch (e: Exception) {
                null
            } finally {
                data.recycle()
                reply.recycle()
            }
        }

        fun release() {
            worker.removeCallbacks(poll)
            thread.quitSafely()
            if (bound) {
                try {
                    context.unbindService(connection)
                } catch (_: IllegalArgumentException) {
                }
            }
        }

        private companion object {
            const val POLL_MS = 2000L
            const val TX_HEADLIGHT = 14
        }
    }

    companion object {
        private const val TAG = "LibreHU-Display"
        private const val MIN_BRIGHTNESS = 10

        @Volatile
        private var instance: DisplayController? = null

        fun get(context: Context): DisplayController =
            instance ?: synchronized(this) { instance ?: DisplayController(context).also { instance = it } }
    }
}
