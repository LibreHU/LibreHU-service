package org.librehu.service.overlay

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/** What a [LevelOverlay] shows: the volume of the audio chip, or the screen brightness. */
enum class OverlayKind(
    val prefsName: String,
) {
    VOLUME("volume_overlay"),
    BRIGHTNESS("brightness_overlay"),
}

enum class OverlayStyle { VERTICAL, HORIZONTAL }

enum class OverlayEdge { RIGHT, LEFT, TOP, BOTTOM }

data class LevelOverlaySettings(
    val enabled: Boolean = true,
    val style: OverlayStyle = OverlayStyle.VERTICAL,
    val edge: OverlayEdge = OverlayEdge.RIGHT,
    /** 0 extra small .. 4 extra large (2 = normal). */
    val size: Int = 2,
    /** Shift along the edge, in % of the screen (-40 = towards the top / left, 40 = towards the bottom / right). */
    val offset: Int = 0,
    /** Distance from the edge (dp). */
    val margin: Int = 24,
    /** Opacity of the panel background (%). */
    val opacity: Int = 95,
    val timeoutMs: Long = 2_500,
    val showNumber: Boolean = true,
    /** Drag on the bar sets the level (a touch on the speaker toggles mute). */
    val touch: Boolean = true,
) {
    companion object {
        val TIMEOUTS = listOf(1_500L, 2_500L, 4_000L, 6_000L)
        const val SIZES = 5
    }
}

/**
 * Level panel over every app (TYPE_APPLICATION_OVERLAY: the "display over other apps" permission), a Material 3
 * Expressive slider ([LevelPanel]) in the colours of LibreHU Launcher (light / dark, accent): volume of the audio chip
 * (replaces ivi-services' volume bar) and screen brightness. Each kind has its own settings. A touch elsewhere on the
 * screen closes it, as Android's own volume panel.
 */
class LevelOverlay private constructor(
    context: Context,
    val kind: OverlayKind,
) {
    private val app = context.applicationContext
    private val prefs = app.createDeviceProtectedStorageContext().getSharedPreferences(kind.prefsName, Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<LevelOverlaySettings> = _settings.asStateFlow()

    /** New level from a drag on the panel (wired to the service). */
    @Volatile
    var onSetLevel: ((Int) -> Unit)? = null

    /** Touch on the icon (volume: mute). */
    @Volatile
    var onIcon: (() -> Unit)? = null

    @Volatile
    private var quietUntil = 0L

    private var level by mutableStateOf(Level())
    private val hide = Runnable { remove() }
    private val window =
        OverlayWindow(app, "${kind.prefsName} panel", onOutside = { hideIn(OverlayWindow.OUTSIDE_DELAY_MS) }, onHeld = ::held) {
            val s by settings.collectAsStateWithLifecycle()
            LevelPanel(
                kind,
                s,
                level,
                onLevel = {
                    level = level.copy(value = it, muted = false)
                    onSetLevel?.invoke(it)
                },
                onIcon = if (s.touch && kind == OverlayKind.VOLUME) ({ onIcon?.invoke() }) else null,
            )
        }

    fun canShow() = Settings.canDrawOverlays(app)

    fun update(transform: (LevelOverlaySettings) -> LevelOverlaySettings) {
        val s = transform(_settings.value)
        prefs
            .edit()
            .putBoolean("enabled", s.enabled)
            .putString("style", s.style.name)
            .putString("edge", s.edge.name)
            .putInt("size5", s.size)
            .putInt("offset", s.offset)
            .putInt("margin", s.margin)
            .putInt("opacity", s.opacity)
            .putLong("timeout", s.timeoutMs)
            .putBoolean("number", s.showNumber)
            .putBoolean("touch", s.touch)
            .apply()
        _settings.value = s
        main.post { remove() }
    }

    /** No panel for changes made in the next [ms] (automatic brightness of the headlights, for instance). */
    fun quiet(ms: Long) {
        quietUntil = SystemClock.uptimeMillis() + ms
    }

    /** Shows (or refreshes) the panel; any thread. */
    fun show(
        level: Int,
        max: Int,
        muted: Boolean = false,
        force: Boolean = false,
    ) {
        main.post {
            val s = _settings.value
            if (!force && (!s.enabled || SystemClock.uptimeMillis() < quietUntil)) return@post
            if (!canShow()) return@post
            this.level = Level(level, max.coerceAtLeast(1), muted)
            if (window.show(s.touch) { place(s) }) hideIn(s.timeoutMs)
        }
    }

    /** Composes the panel ahead of its first use (the slow part on the head unit), when it is on. */
    fun prepare() {
        main.post { if (_settings.value.enabled) window.prepare() }
    }

    private fun WindowManager.LayoutParams.place(s: LevelOverlaySettings) {
        val dm = app.resources.displayMetrics
        val alongEdge = s.offset.coerceIn(-45, 45) / 100f
        val margin = (s.margin.coerceIn(0, 200) * dm.density).roundToInt()
        val side = s.edge == OverlayEdge.LEFT || s.edge == OverlayEdge.RIGHT
        gravity =
            when (s.edge) {
                OverlayEdge.RIGHT -> Gravity.END or Gravity.CENTER_VERTICAL
                OverlayEdge.LEFT -> Gravity.START or Gravity.CENTER_VERTICAL
                OverlayEdge.TOP -> Gravity.TOP or Gravity.CENTER_HORIZONTAL
                OverlayEdge.BOTTOM -> Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            }
        // x / y: distance from the edge, then the shift along it (from the centre).
        x = if (side) margin else (alongEdge * dm.widthPixels).roundToInt()
        y = if (side) (alongEdge * dm.heightPixels).roundToInt() else margin
    }

    private fun hideIn(ms: Long) {
        main.removeCallbacks(hide)
        main.postDelayed(hide, ms)
    }

    /** A finger on the panel keeps it open, whatever the time it takes. */
    private fun held(down: Boolean) = if (down) main.removeCallbacks(hide) else hideIn(_settings.value.timeoutMs)

    private fun remove() {
        main.removeCallbacks(hide)
        window.hide()
    }

    private fun load(): LevelOverlaySettings {
        val d = LevelOverlaySettings()
        // "size" (0..2) of the first volume panel → 0..4.
        val oldSize = if (prefs.contains("size")) prefs.getInt("size", 1) * 2 else d.size
        return LevelOverlaySettings(
            enabled = prefs.getBoolean("enabled", d.enabled),
            style = runCatching { OverlayStyle.valueOf(prefs.getString("style", null)!!) }.getOrDefault(d.style),
            edge = runCatching { OverlayEdge.valueOf(prefs.getString("edge", null)!!) }.getOrDefault(d.edge),
            size = prefs.getInt("size5", oldSize),
            offset = prefs.getInt("offset", d.offset),
            margin = prefs.getInt("margin", d.margin),
            opacity = prefs.getInt("opacity", d.opacity),
            timeoutMs = prefs.getLong("timeout", d.timeoutMs),
            showNumber = prefs.getBoolean("number", d.showNumber),
            touch = prefs.getBoolean("touch", d.touch),
        )
    }

    companion object {
        private val instances = HashMap<OverlayKind, LevelOverlay>()

        fun get(
            context: Context,
            kind: OverlayKind,
        ): LevelOverlay = synchronized(instances) { instances.getOrPut(kind) { LevelOverlay(context, kind) } }

        fun volume(context: Context) = get(context, OverlayKind.VOLUME)

        fun brightness(context: Context) = get(context, OverlayKind.BRIGHTNESS)
    }
}
