package org.librehu.service.overlay

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.librehu.service.R
import kotlin.math.roundToInt

/** A volume the sound menu can change: the audio chip's (all the sound of the head unit) or one of Android's streams. */
enum class SoundChannel(
    val label: Int,
    /** AudioManager stream, -1 for the audio chip. */
    val stream: Int,
) {
    UNIT(R.string.sound_unit, -1),
    MEDIA(R.string.sound_media, AudioManager.STREAM_MUSIC),
    CALL(R.string.sound_call, AudioManager.STREAM_VOICE_CALL),
    RING(R.string.sound_ring, AudioManager.STREAM_RING),
    NOTIFICATION(R.string.sound_notification, AudioManager.STREAM_NOTIFICATION),
    ALARM(R.string.sound_alarm, AudioManager.STREAM_ALARM),
    SYSTEM(R.string.sound_system, AudioManager.STREAM_SYSTEM),
}

data class SoundOsdSettings(
    /** Off by default: the volume keys change the audio chip's volume, as before. */
    val enabled: Boolean = false,
    val channels: Set<SoundChannel> = SoundChannel.entries.toSet(),
    /** Each time the menu opens it starts on the head unit's volume (else on the last one chosen). */
    val backToUnit: Boolean = true,
    val timeoutMs: Long = 4_000,
) {
    companion object {
        val TIMEOUTS = listOf(2_500L, 4_000L, 6_000L, 10_000L)
    }
}

/**
 * Advanced sound menu (option of LibreHU-service, off by default): the volume keys open a panel listing the volumes
 * (head unit, Android media, calls, ring, notifications, alarm, system); while it shows, ▶▶ / ◀◀ (the wheel, the knob)
 * choose the volume and the volume keys change it; ▶‖, a touch elsewhere on the screen or a few seconds without a key
 * close it. Touch: a row chooses, a drag on its bar sets the level. Over every app (TYPE_APPLICATION_OVERLAY), in
 * Material 3 Expressive ([SoundMenu]) with the colours of LibreHU Launcher.
 */
class SoundOsd private constructor(
    context: Context,
) {
    private val app = context.applicationContext
    private val prefs = app.createDeviceProtectedStorageContext().getSharedPreferences("sound_osd", Context.MODE_PRIVATE)
    private val audio = app.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<SoundOsdSettings> = _settings.asStateFlow()

    /** Audio chip: one step (+1 / -1, 0 = mute) and the current level / maximum / muted; set by the service. */
    @Volatile
    var unitStep: ((Int) -> Boolean)? = null

    @Volatile
    var unitLevel: (() -> Triple<Int, Int, Boolean>)? = null

    /** Audio chip: a level set by a drag on the panel. */
    @Volatile
    var unitSet: ((Int) -> Unit)? = null

    private var selected by mutableStateOf(SoundChannel.UNIT)
    private var rows by mutableStateOf<List<SoundRow>>(emptyList())
    private val hide = Runnable { remove() }
    private val window =
        OverlayWindow(app, "sound menu", onOutside = { hideIn(OverlayWindow.OUTSIDE_DELAY_MS) }, onHeld = ::held) {
            SoundMenu(
                rows,
                selected,
                onChoose = {
                    selected = it
                    refresh()
                },
                onLevel = { c, v ->
                    selected = c
                    set(c, v)
                    // At once under the finger: the audio chip answers a little later.
                    rows = rows.map { if (it.channel == c) it.copy(level = it.level.copy(value = v, muted = false)) else it }
                    LevelOverlay.volume(app).quiet(settings.value.timeoutMs)
                },
            )
        }

    /** Asked by the key threads too. */
    @Volatile
    var visible = false
        private set

    fun update(transform: (SoundOsdSettings) -> SoundOsdSettings) {
        val s = transform(_settings.value)
        prefs
            .edit()
            .putBoolean("enabled", s.enabled)
            .putStringSet("channels", s.channels.map { it.name }.toSet())
            .putBoolean("back_to_unit", s.backToUnit)
            .putLong("timeout", s.timeoutMs)
            .apply()
        _settings.value = s
        main.post { remove() }
    }

    private fun channels() = SoundChannel.entries.filter { it in _settings.value.channels || it == SoundChannel.UNIT }

    /**
     * A volume key ([step] +1 / -1, 0 = mute): with the menu on, it changes the volume chosen (and shows the menu).
     * False when the menu is off (the key does its usual action).
     */
    fun volumeKey(step: Int): Boolean {
        val s = _settings.value
        if (!s.enabled || !PanelLayer.canShow(app)) return false
        main.post {
            if (!visible && s.backToUnit) selected = SoundChannel.UNIT
            if (selected !in channels()) selected = SoundChannel.UNIT
            change(selected, step)
            show()
        }
        return true
    }

    /** Opens the menu without changing anything (settings screen). */
    fun open() {
        if (!PanelLayer.canShow(app)) return
        main.post {
            if (!visible && _settings.value.backToUnit) selected = SoundChannel.UNIT
            show()
        }
    }

    /** ▶▶ / ◀◀ while the menu shows: the next / previous volume. False when it does not show. */
    fun navKey(delta: Int): Boolean {
        if (!visible) return false
        main.post {
            val list = channels()
            val i = list.indexOf(selected).coerceAtLeast(0)
            selected = list[Math.floorMod(i + delta, list.size)]
            show()
        }
        return true
    }

    /** ▶‖ while the menu shows: closes it. False when it does not show. */
    fun closeKey(): Boolean {
        if (!visible) return false
        main.post { remove() }
        return true
    }

    private fun change(
        c: SoundChannel,
        step: Int,
    ) {
        if (c == SoundChannel.UNIT) {
            unitStep?.invoke(step)
            return
        }
        val dir =
            when {
                step > 0 -> AudioManager.ADJUST_RAISE
                step < 0 -> AudioManager.ADJUST_LOWER
                else -> AudioManager.ADJUST_TOGGLE_MUTE
            }
        runCatching { audio.adjustStreamVolume(c.stream, dir, 0) }
    }

    private fun level(c: SoundChannel): Level =
        if (c == SoundChannel.UNIT) {
            unitLevel?.invoke()?.let { (v, max, muted) -> Level(v, max, muted) } ?: Level()
        } else {
            Level(audio.getStreamVolume(c.stream), audio.getStreamMaxVolume(c.stream).coerceAtLeast(1), audio.isStreamMute(c.stream))
        }

    private fun set(
        c: SoundChannel,
        value: Int,
    ) {
        if (c == SoundChannel.UNIT) unitSet?.invoke(value) else runCatching { audio.setStreamVolume(c.stream, value, 0) }
    }

    /** The audio chip kept another level than the one under the finger. */
    fun sync() {
        main.post { if (visible) refresh() }
    }

    private fun refresh() {
        rows = channels().map { c -> SoundRow(c, level(c)) }
    }

    private fun show() {
        refresh()
        val timeout = _settings.value.timeoutMs
        val shown =
            window.show {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                x = (24 * app.resources.displayMetrics.density).roundToInt()
            }
        if (!shown) return
        visible = true
        hideIn(timeout)
        // The plain volume panel would show over it
        LevelOverlay.volume(app).quiet(timeout)
    }

    /** Composes the menu ahead of its first use (the slow part on the head unit), when it is on. */
    fun prepare() {
        main.post {
            if (!_settings.value.enabled) return@post
            refresh()
            window.prepare()
        }
    }

    private fun hideIn(ms: Long) {
        main.removeCallbacks(hide)
        main.postDelayed(hide, ms)
    }

    /** A finger on the menu keeps it open, whatever the time it takes. */
    private fun held(down: Boolean) {
        if (down) main.removeCallbacks(hide) else hideIn(_settings.value.timeoutMs)
        LevelOverlay.volume(app).quiet(_settings.value.timeoutMs)
    }

    private fun remove() {
        main.removeCallbacks(hide)
        window.hide()
        visible = false
    }

    private fun load(): SoundOsdSettings {
        val d = SoundOsdSettings()
        return SoundOsdSettings(
            enabled = prefs.getBoolean("enabled", d.enabled),
            channels =
                prefs
                    .getStringSet("channels", null)
                    ?.mapNotNull { n -> SoundChannel.entries.firstOrNull { it.name == n } }
                    ?.toSet() ?: d.channels,
            backToUnit = prefs.getBoolean("back_to_unit", d.backToUnit),
            timeoutMs = prefs.getLong("timeout", d.timeoutMs),
        )
    }

    companion object {
        @Volatile
        private var instance: SoundOsd? = null

        fun get(context: Context): SoundOsd = instance ?: synchronized(this) { instance ?: SoundOsd(context).also { instance = it } }
    }
}
