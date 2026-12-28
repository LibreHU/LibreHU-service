package org.librehu.service.car

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import org.librehu.core.platform.Capability
import org.librehu.core.platform.VideoSwitchSpec
import org.librehu.service.LibreHuService
import org.librehu.service.R
import org.librehu.service.hw.SocGpio
import org.librehu.service.platform.PlatformStore

/**
 * Inputs of the analog video switch in front of the CVBS decoder. The pins of the switch, their levels for each input
 * and the camera of the decoder come from the head unit's profile ([VideoSwitchSpec]).
 */
enum class CvbsPosition(
    /** Its name in the profile ([VideoSwitchSpec.INPUTS]). */
    val key: String,
    private val label: Int,
) {
    /** The maker's AV input (and TV). */
    AV("av", R.string.cvbs_pos_av),

    /** Not used by the maker: maybe a second input on some boards. */
    UNUSED("unused", R.string.cvbs_pos_unused),

    FRONT("front", R.string.cvbs_pos_front),

    /** CVBS rear camera, set before the reverse view. */
    REAR("rear", R.string.cvbs_pos_rear),
    ;

    /** Its name, with the levels of the pins when the profile gives them: "AV (0/0)". */
    fun title(context: Context): String =
        CvbsInput.levels(context, this)?.let { "${context.getString(label)} ($it)" } ?: context.getString(label)
}

data class CvbsSettings(
    /** Switch position of the "CVBS IN 1" RCA (to find with the test buttons of the CVBS IN screen). */
    val in1: CvbsPosition = CvbsPosition.AV,
    val in2: CvbsPosition = CvbsPosition.FRONT,
    /** Android camera of the CVBS decoder. */
    val cameraId: String = "",
    /** Video only with the handbrake on, like the makers' AV apps. */
    val handbrakeOnly: Boolean = true,
    /** Rear view on the CVBS camera: switch set to [reverse] first. */
    val switchForReverse: Boolean = true,
    val reverse: CvbsPosition = CvbsPosition.REAR,
) {
    /** The camera is kept only when it is not the one of the head unit's profile ([d]): another profile, another camera. */
    fun toJson(d: CvbsSettings): JSONObject =
        JSONObject()
            .put("in1", in1.name)
            .put("in2", in2.name)
            .put("camera", if (cameraId == d.cameraId) "" else cameraId)
            .put("handbrake", handbrakeOnly)
            .put("reverse_switch", switchForReverse)
            .put("reverse", reverse.name)

    companion object {
        fun fromJson(
            o: JSONObject,
            d: CvbsSettings,
        ): CvbsSettings {
            fun pos(
                key: String,
                def: CvbsPosition,
            ) = runCatching { CvbsPosition.valueOf(o.optString(key, def.name)) }.getOrDefault(def)
            return CvbsSettings(
                in1 = pos("in1", d.in1),
                in2 = pos("in2", d.in2),
                cameraId = o.optString("camera", d.cameraId).ifEmpty { d.cameraId },
                handbrakeOnly = o.optBoolean("handbrake", d.handbrakeOnly),
                switchForReverse = o.optBoolean("reverse_switch", d.switchForReverse),
                reverse = pos("reverse", d.reverse),
            )
        }
    }
}

/**
 * The two CVBS inputs (CVBS IN 1 / 2 RCAs, video only) without the maker's apps (the VIDEO OUT is [VideoOut]).
 *
 * Inputs: one CVBS decoder behind an analog switch. As Jancar's AV app does through its service: the switch is set, then
 * the decoder's camera opened, and given back to the rear view on reverse when the rear camera is CVBS too.
 */
object CvbsInput {
    private const val TAG = "LibreHU-CVBS"
    private const val PREF = "cvbs_input"

    private val _settings = MutableStateFlow(CvbsSettings())
    val settings: StateFlow<CvbsSettings> = _settings
    private val _position = MutableStateFlow<CvbsPosition?>(null)

    /** Last position written (null = never written since the service started). */
    val position: StateFlow<CvbsPosition?> = _position

    /** The settings of a head unit without any choice, null until they are read. */
    private var default: CvbsSettings? = null

    /** The CVBS IN screen is showing an input (it holds the decoder's camera). */
    @Volatile
    var playing = false

    fun get(context: Context): StateFlow<CvbsSettings> {
        load(context)
        return settings
    }

    fun update(
        context: Context,
        transform: (CvbsSettings) -> CvbsSettings,
    ) {
        load(context)
        val s = transform(_settings.value)
        _settings.value = s
        LibreHuService
            .prefs(context)
            .edit()
            .putString(PREF, s.toJson(default ?: CvbsSettings()).toString())
            .apply()
    }

    @Synchronized
    private fun load(context: Context) {
        // Read again when the head unit chosen changes: its decoder can be another camera.
        val unit = CvbsSettings(cameraId = PlatformStore.get(context).hardware.videoSwitch?.camera.orEmpty())
        if (unit == default) return
        default = unit
        val saved = LibreHuService.prefs(context).getString(PREF, null)
        _settings.value = saved?.let { j -> runCatching { CvbsSettings.fromJson(JSONObject(j), unit) }.getOrNull() } ?: unit
    }

    /** The inputs this head unit's switch has; all of them without a switch (greyed out then). */
    fun positions(context: Context): List<CvbsPosition> {
        val known = PlatformStore.get(context).hardware.videoSwitch?.positions ?: return CvbsPosition.entries
        return CvbsPosition.entries.filter { it.key in known }
    }

    /** Levels of the switch's pins for [position], "1/0"; null when the profile gives none. */
    fun levels(
        context: Context,
        position: CvbsPosition,
    ): String? =
        PlatformStore
            .get(context)
            .hardware.videoSwitch
            ?.positions
            ?.get(position.key)
            ?.joinToString("/") { if (it) "1" else "0" }

    /**
     * Sets the video switch (any thread); false when a GPIO write failed, or on a head unit whose profile has no such
     * switch: a pin does something else on another board.
     */
    fun select(
        context: Context,
        position: CvbsPosition,
    ): Boolean {
        val platform = PlatformStore.get(context)
        if (!platform.has(Capability.VIDEO_INPUT)) return false
        val switch = platform.hardware.videoSwitch ?: return false
        val levels = switch.positions[position.key] ?: return false
        val ok = runCatching { switch.gpios.zip(levels).map { (pin, high) -> SocGpio.set(pin, high) }.all { it } }.getOrDefault(false)
        if (ok) _position.value = position else Log.w(TAG, "select $position: GPIO write failed")
        return ok
    }

    /** Before the rear view opens camera [cameraId]: the rear camera's position when it is the CVBS one. */
    fun beforeReverse(
        context: Context,
        cameraId: String,
    ) {
        val s = get(context).value
        if (s.switchForReverse && cameraId == s.cameraId) select(context, s.reverse)
    }
}
