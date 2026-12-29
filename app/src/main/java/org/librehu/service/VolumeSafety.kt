package org.librehu.service

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.librehu.core.audio.LoudGuard
import org.librehu.core.unit.HeadUnitSettings
import org.librehu.service.overlay.LoudWarning

data class VolumeSafetySettings(
    /** After a standby the sound comes back little by little, in this time (ms); 0 = at once. */
    val softStartMs: Long = 4_000,
    /** Asks before the volume goes over [warnFrom]. */
    val warn: Boolean = true,
    /** Step of the audio chip (0..40): the last one without a question. */
    val warnFrom: Int = 30,
) {
    companion object {
        val SOFT_STARTS = listOf(0L, 2_000L, 4_000L, 8_000L)
        const val WARN_MIN = 10
        const val WARN_MAX = 39
    }
}

/** No loud surprise: the volume climbs back after a standby, and a question comes before a loud one ([LoudGuard]). */
class VolumeSafety private constructor(
    context: Context,
) {
    private val app = context.applicationContext
    private val prefs = LibreHuService.prefs(app)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<VolumeSafetySettings> = _settings.asStateFlow()

    /** Changes the settings of the audio chip, on its thread; given by the service. */
    @Volatile
    var change: ((HeadUnitSettings) -> HeadUnitSettings) -> Unit = {}

    /** A volume was refused: the sliders and panels that show it go back to the real one. */
    @Volatile
    var onHeld: (Int) -> Unit = {}

    private val guard = LoudGuard({ settings.value.run { if (warn) warnFrom else null } }, SystemClock::elapsedRealtime) { q -> warning.ask(q) }
    private val warning: LoudWarning =
        LoudWarning(
            app,
            onRaise = { never ->
                if (never) neverAgain()
                guard.accept()?.let { v -> change { it.copy(volume = v, muted = false) } }
            },
            onStay = { never ->
                if (never) neverAgain()
                guard.refuse()
            },
        )

    /**
     * [s] with the volume the user asks for, or the threshold while the question is on screen. [key]: a press on a key
     * (steering wheel, front panel), not a finger on a slider. On the audio chip's thread.
     */
    fun raise(
        s: HeadUnitSettings,
        volume: Int,
        key: Boolean,
        muted: Boolean = false,
    ): HeadUnitSettings {
        val wanted = volume.coerceIn(0, s.maxVolume)
        val asking = guard.asking
        val given = guard.allow(s.volume, wanted, key)
        if (given != wanted) onHeld(given) else if (asking) warning.close()
        return s.copy(volume = given, muted = muted)
    }

    /** Standby or start: the next loud volume is asked about again. */
    fun reset() {
        if (guard.asking) warning.close()
        guard.reset()
    }

    private fun neverAgain() {
        Log.i("LibreHU", "loud volume: no more questions")
        update { it.copy(warn = false) }
    }

    fun update(transform: (VolumeSafetySettings) -> VolumeSafetySettings) {
        val s = transform(_settings.value).clean()
        prefs
            .edit()
            .putLong(KEY_SOFT_START, s.softStartMs)
            .putBoolean(KEY_WARN, s.warn)
            .putInt(KEY_WARN_FROM, s.warnFrom)
            .apply()
        _settings.value = s
    }

    private fun VolumeSafetySettings.clean() =
        copy(softStartMs = softStartMs.coerceIn(0, 20_000), warnFrom = warnFrom.coerceIn(VolumeSafetySettings.WARN_MIN, VolumeSafetySettings.WARN_MAX))

    private fun load(): VolumeSafetySettings {
        val d = VolumeSafetySettings()
        return VolumeSafetySettings(
            softStartMs = prefs.getLong(KEY_SOFT_START, d.softStartMs),
            warn = prefs.getBoolean(KEY_WARN, d.warn),
            warnFrom = prefs.getInt(KEY_WARN_FROM, d.warnFrom),
        ).clean()
    }

    companion object {
        private const val KEY_SOFT_START = "soft_start_ms"
        private const val KEY_WARN = "loud_warning"
        private const val KEY_WARN_FROM = "loud_warning_from"

        @Volatile
        private var instance: VolumeSafety? = null

        fun get(context: Context): VolumeSafety = instance ?: synchronized(this) { instance ?: VolumeSafety(context).also { instance = it } }
    }
}
