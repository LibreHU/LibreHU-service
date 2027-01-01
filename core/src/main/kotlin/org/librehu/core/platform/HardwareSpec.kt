package org.librehu.core.platform

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import org.librehu.core.mcu.ProfileException
import org.librehu.core.touch.TouchAction
import org.librehu.core.touch.TouchZone
import org.librehu.core.touch.ZoneAction
import org.librehu.core.unit.Mtz

/** Apps of the maker that do the same work as LibreHU: package names. */
data class MakerApps(
    /** Service that holds the MCU: LibreHU leaves the MCU alone while it is enabled. */
    val service: String? = null,
    /** How to read the headlights from [service] while it runs ([HEADLIGHT_DRIVERS]); null: not known. */
    val headlights: String? = null,
    /** Bluetooth service: LibreHU's Bluetooth module stays passive while it is enabled. */
    val bluetooth: String? = null,
    /** Rear camera apps, the preferred one first. */
    val cameras: List<String> = emptyList(),
) {
    companion object {
        /** `jancar-icar`: the binder interface `ICar` of Jancar's service. */
        val HEADLIGHT_DRIVERS = setOf("jancar-icar")
    }
}

/** Counter of the boot loader, kept in the MetaZone (see [org.librehu.core.unit.BootCounter]). */
data class BootCounterSpec(
    val access: Access,
    /** Address of the number in the MetaZone. */
    val address: Int,
    /** Highest count the boot loader writes: at this value the next start leaves the normal path. */
    val max: Int,
    val overflow: Overflow,
) {
    /** How the root helper reaches the MetaZone. */
    enum class Access(
        val key: String,
    ) {
        /** Autochips' framework class, on the boot class path of the ROM. */
        FRAMEWORK("framework"),

        /** The driver of the MetaZone called directly, on ROMs without that class. */
        IOCTL("ioctl"),
    }

    /** What the start after [max] does instead of starting Android. */
    enum class Overflow(
        val key: String,
    ) {
        UPDATE("update"),
        RECOVERY("recovery"),
    }
}

/** The touch panel: its input device, and the files of its driver and of the maker. Every part but [device] is optional. */
data class TouchPanelSpec(
    /** Name of the input device, as in `/proc/bus/input/devices`. */
    val device: String,
    /** Node of the driver with the calibration matrix. */
    val matrix: String? = null,
    /** File that starts with the panel's id, the key of the maker's calibration files. */
    val panelId: String? = null,
    /** The maker's calibration files, in the order they are read; `{w}` and `{h}`: size of the screen. */
    val calibration: List<String> = emptyList(),
    /** Screen size (`1024x600`) whose file with `{w}` and `{h}` the maker does not read. */
    val calibrationSkip: String? = null,
    /** Kernel parameter that makes the touch drivers look for the panel again. */
    val retryProbe: String? = null,
    /** The maker's list of the front buttons that are zones of the panel. */
    val keysFile: String? = null,
    /** The same buttons, known without the file. */
    val keys: List<TouchZone> = emptyList(),
    /** Alternate sysfs layout for the same panel on older kernels. */
    val matrixFallback: String? = null,
) {
    fun matrixNode(exists: (String) -> Boolean): String? {
        val primary = matrix ?: return null
        val alternate = matrixFallback ?: return primary
        // Root may see nodes hidden from the app. Keep the primary if neither is visible.
        return if (!exists(primary) && exists(alternate)) alternate else primary
    }

    /** The front buttons this head unit came with can be put back. */
    val hasFactoryKeys: Boolean get() = keysFile != null || keys.isNotEmpty()

    /** [calibration] for a screen of [width] x [height] (landscape). */
    fun calibrationFiles(
        width: Int,
        height: Int,
    ): List<String> =
        calibration
            .filterNot { "{w}" in it && calibrationSkip == "${width}x$height" }
            .map { it.replace("{w}", "$width").replace("{h}", "$height") }
}

/** Analog video switch in front of the CVBS decoder: SoC pins, and their levels for each input. */
data class VideoSwitchSpec(
    val gpios: List<Int>,
    /** Android camera of the decoder. */
    val camera: String,
    /** Input ([INPUTS]) to the levels of [gpios], in their order. */
    val positions: Map<String, List<Boolean>>,
) {
    companion object {
        val INPUTS = listOf("av", "unused", "front", "rear")
    }
}

/** Android cameras of a rear camera wired to the head unit, by the kind of camera, in the order they are tried. */
data class RearCameraSpec(
    val cvbs: List<String> = emptyList(),
    val ahd: List<String> = emptyList(),
)

/**
 * What is particular to the hardware of a head unit and that no standard of Android gives: `hardware` of a platform
 * profile. The code only knows how to use each part; where it is comes from here, so that another head unit is another
 * file. All of it goes to programs that run as root: every value is checked when the profile is read.
 */
data class HardwareSpec(
    val makerApps: MakerApps = MakerApps(),
    val bootCounter: BootCounterSpec? = null,
    val touchPanel: TouchPanelSpec? = null,
    /** Data role files of the USB port, the first that exists is used (`*`: any name). */
    val usbRole: List<String> = emptyList(),
    /** Property where the maker keeps the gain of the microphones. */
    val microphoneGain: String? = null,
    /** File of the CAN box's settings that this head unit's TWRP reads, in `TWRP/` of the storage. */
    val twrpCan: String? = null,
    /** Serial port of a CAN box wired to the SoC (not through the MCU). */
    val canPort: String? = null,
    val videoSwitch: VideoSwitchSpec? = null,
    /** Null: the back cameras Android declares. */
    val rearCameras: RearCameraSpec? = null,
    /** What each Android camera is on this head unit ([CAMERA_ROLES]), when the maker says it. */
    val cameraRoles: Map<String, String> = emptyMap(),
) {
    /** The key of this section that [c] cannot do without and that is not given, null when all is there. */
    fun lacks(c: Capability): String? =
        when (c) {
            Capability.BOOT_COUNTER -> "bootCounter".takeIf { bootCounter == null }
            Capability.TOUCH_KEYS -> "touchPanel".takeIf { touchPanel == null }
            Capability.USB_ROLE -> "usbRole".takeIf { usbRole.isEmpty() }
            Capability.TWRP_CAN -> "twrpCan".takeIf { twrpCan == null }
            Capability.VIDEO_INPUT -> "videoSwitch".takeIf { videoSwitch == null }
            else -> null
        }

    companion object {
        /** `usb`: the camera of the HAL that stands for a USB (UVC) camera. */
        val CAMERA_ROLES = listOf("rear_cvbs", "rear_ahd", "rear_ahd_dvr", "rear_ahd_9963", "front", "front_9963", "left", "right", "usb")
    }
}

/** `hardware` of a platform profile, read strictly and written back. */
internal object HardwareJson {
    private val PACKAGE = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")
    private val DEVICE = Regex("[A-Za-z0-9 ._:-]{1,64}")
    private val SYSFS = Regex("/sys/(devices|class|bus)/[A-Za-z0-9._:@/-]{1,180}")
    private val READ_ONLY = Regex("/(proc|sys)/[A-Za-z0-9._:@/-]{1,180}")
    private val PROBE = Regex("/sys/module/[A-Za-z0-9_]{1,64}/parameters/[a-z0-9_]*probe[a-z0-9_]*")
    private val ROLE = Regex("/sys/(devices|class|bus)/[A-Za-z0-9._:*/-]{1,160}/data_role")
    private val XML = Regex("/([a-z][a-z0-9_]*)(/[A-Za-z0-9._{}-]+)+\\.xml")
    private val SIZE = Regex("[0-9]{3,4}x[0-9]{3,4}")
    private val GAIN = Regex("persist\\.([a-z0-9_]+\\.)*mic\\.[a-z0-9_.]*[a-z0-9_]")
    private val TWRP = Regex("[a-z0-9_]{1,40}\\.conf")
    private val HEX = Regex("0x[0-9A-Fa-f]{1,8}")
    private val CAMERA = Regex("[0-9]{1,3}")

    /** Partitions of Android itself and special file systems: never a file of the maker that LibreHU writes. */
    private val ANDROID_ROOTS =
        setOf("acct", "apex", "bin", "cache", "config", "data", "dev", "etc", "init", "linkerconfig", "metadata") +
            setOf("odm", "oem", "postinstall", "proc", "product", "sbin", "sys", "system", "vendor")

    fun parse(o: JsonObject): HardwareSpec {
        o.only("hardware", "makerApps", "bootCounter", "touchPanel", "usbRole", "microphoneGain", "twrpCan", "canPort", "videoSwitch", "rearCameras", "cameraRoles")
        return HardwareSpec(
            makerApps = o.obj("makerApps")?.let(::makerApps) ?: MakerApps(),
            bootCounter = o.obj("bootCounter")?.let(::bootCounter),
            touchPanel = o.obj("touchPanel")?.let(::touchPanel),
            usbRole = o.strings("usbRole", 8).onEach { check(ROLE.matches(it) && ".." !in it, "usbRole", it) },
            microphoneGain = o.str("microphoneGain")?.also { check(GAIN.matches(it) && it.length <= 64, "microphoneGain", it) },
            twrpCan = o.str("twrpCan")?.also { check(TWRP.matches(it), "twrpCan", it) },
            canPort = o.str("canPort")?.also { check(McuPorts.isPort(it), "canPort", it) },
            videoSwitch = o.obj("videoSwitch")?.let(::videoSwitch),
            rearCameras = o.obj("rearCameras")?.let(::rearCameras),
            cameraRoles = o.obj("cameraRoles")?.let(::cameraRoles).orEmpty(),
        )
    }

    private fun makerApps(o: JsonObject): MakerApps {
        o.only("makerApps", "service", "headlights", "bluetooth", "cameras")

        fun pkg(
            key: String,
            v: String,
        ) = v.also { check(PACKAGE.matches(it) && it.length <= 128, "makerApps.$key", it) }
        val service = o.str("service")?.let { pkg("service", it) }
        val headlights = o.str("headlights")
        if (headlights != null) {
            check(headlights in MakerApps.HEADLIGHT_DRIVERS, "makerApps.headlights", "$headlights (known: ${MakerApps.HEADLIGHT_DRIVERS.joinToString()})")
            if (service == null) throw ProfileException("hardware.makerApps.headlights without a service")
        }
        return MakerApps(service, headlights, o.str("bluetooth")?.let { pkg("bluetooth", it) }, o.strings("cameras", 4).map { pkg("cameras", it) })
    }

    private fun bootCounter(o: JsonObject): BootCounterSpec {
        o.only("bootCounter", "access", "address", "max", "overflow")
        val access = o.str("access")
        val overflow = o.str("overflow")
        val address = o.str("address").orEmpty()
        check(HEX.matches(address), "bootCounter.address", "$address (as 0x10170)")
        val a = address.removePrefix("0x").toLong(16)
        check(a in Mtz.DWORDS.first.toLong()..Mtz.DWORDS.last.toLong(), "bootCounter.address", "$address: outside the numbers of the MetaZone")
        check(a.toInt() !in Mtz.KNOWN, "bootCounter.address", "$address: already another setting of the MetaZone")
        val max = o.int("max") ?: throw ProfileException("hardware.bootCounter: no max")
        check(max in 1..20, "bootCounter.max", "$max (1 to 20)")
        return BootCounterSpec(
            BootCounterSpec.Access.entries.firstOrNull { it.key == access } ?: throw bad("bootCounter.access", "$access"),
            a.toInt(),
            max,
            BootCounterSpec.Overflow.entries.firstOrNull { it.key == overflow } ?: throw bad("bootCounter.overflow", "$overflow"),
        )
    }

    private fun touchPanel(o: JsonObject): TouchPanelSpec {
        o.only("touchPanel", "device", "matrix", "matrixFallback", "panelId", "calibration", "calibrationSkip", "retryProbe", "keysFile", "keys")
        val device = o.str("device") ?: throw ProfileException("hardware.touchPanel: no device")
        check(DEVICE.matches(device), "touchPanel.device", device)
        return TouchPanelSpec(
            device = device,
            matrixFallback =
                o.str("matrixFallback")?.also {
                    check(o.str("matrix") != null && SYSFS.matches(it) && ".." !in it, "touchPanel.matrixFallback", it)
                },
            matrix = o.str("matrix")?.also { check(SYSFS.matches(it) && ".." !in it, "touchPanel.matrix", it) },
            panelId = o.str("panelId")?.also { check(READ_ONLY.matches(it) && ".." !in it, "touchPanel.panelId", it) },
            calibration = o.strings("calibration", 4).onEach { makerFile("touchPanel.calibration", it) },
            calibrationSkip = o.str("calibrationSkip")?.also { check(SIZE.matches(it), "touchPanel.calibrationSkip", it) },
            retryProbe = o.str("retryProbe")?.also { check(PROBE.matches(it), "touchPanel.retryProbe", it) },
            keysFile = o.str("keysFile")?.also { makerFile("touchPanel.keysFile", it) },
            keys = o.arr("keys", 16).mapIndexed { i, e -> key(i + 1, e as? JsonObject ?: throw bad("touchPanel.keys", "$e")) },
        )
    }

    /** An .xml file of the maker, on a partition of its own. */
    private fun makerFile(
        key: String,
        path: String,
    ) {
        val root = XML.matchEntire(path)?.groupValues?.get(1)
        val names = path.replace("{w}", "").replace("{h}", "")
        check(root != null && root !in ANDROID_ROOTS && ".." !in path && '{' !in names && '}' !in names && path.length <= 160, key, path)
    }

    private fun key(
        id: Int,
        o: JsonObject,
    ): TouchZone {
        o.only("touchPanel.keys", "name", "x", "y", "radius", "click", "long", "repeat", "longMs")

        fun action(k: String): ZoneAction {
            val name = o.str(k) ?: return ZoneAction()
            val a = TouchAction.entries.firstOrNull { it.name == name } ?: throw bad("touchPanel.keys.$k", name)
            check(a != TouchAction.LAUNCH_APP && a != TouchAction.KEYCODE, "touchPanel.keys.$k", name)
            return ZoneAction(a)
        }

        fun number(
            k: String,
            range: IntRange,
            default: Int?,
        ): Int {
            val v = o.int(k) ?: default ?: throw ProfileException("hardware.touchPanel.keys: no $k")
            check(v in range, "touchPanel.keys.$k", "$v")
            return v
        }
        return TouchZone(
            id = id,
            name = o.str("name").orEmpty().take(40),
            x = number("x", -4096..8192, null),
            y = number("y", -4096..8192, null),
            radius = number("radius", 5..500, 40),
            click = action("click"),
            longPress = action("long"),
            repeat = (o["repeat"] as? JsonPrimitive)?.booleanOrNull ?: false,
            longMs = number("longMs", 200..3000, 600),
        )
    }

    private fun videoSwitch(o: JsonObject): VideoSwitchSpec {
        o.only("videoSwitch", "gpios", "camera", "positions")
        val gpios = o.arr("gpios", 4).map { (it as? JsonPrimitive)?.intOrNull ?: -1 }
        check(gpios.isNotEmpty() && gpios.all { it in 0..511 } && gpios.toSet().size == gpios.size, "videoSwitch.gpios", "$gpios")
        val camera = o.str("camera").orEmpty()
        check(CAMERA.matches(camera), "videoSwitch.camera", camera)
        val positions =
            o.obj("positions").orEmpty().map { (k, v) ->
                check(k in VideoSwitchSpec.INPUTS, "videoSwitch.positions", "$k (known: ${VideoSwitchSpec.INPUTS.joinToString()})")
                val levels = (v as? JsonArray)?.map { (it as? JsonPrimitive)?.intOrNull ?: -1 }.orEmpty()
                check(levels.size == gpios.size && levels.all { it == 0 || it == 1 }, "videoSwitch.positions.$k", "$v")
                k to levels.map { it == 1 }
            }
        check(positions.isNotEmpty(), "videoSwitch.positions", "none")
        return VideoSwitchSpec(gpios, camera, positions.sortedBy { VideoSwitchSpec.INPUTS.indexOf(it.first) }.toMap())
    }

    private fun rearCameras(o: JsonObject): RearCameraSpec {
        o.only("rearCameras", "cvbs", "ahd")

        fun ids(k: String) = o.strings(k, 8).onEach { check(CAMERA.matches(it), "rearCameras.$k", it) }
        return RearCameraSpec(ids("cvbs"), ids("ahd"))
    }

    private fun cameraRoles(o: JsonObject): Map<String, String> {
        check(o.size <= 16, "cameraRoles", "more than 16")
        return o.keys.associateWith { id ->
            check(CAMERA.matches(id), "cameraRoles", id)
            val role = o.str(id)
            check(role in HardwareSpec.CAMERA_ROLES, "cameraRoles.$id", "$role (known: ${HardwareSpec.CAMERA_ROLES.joinToString()})")
            role!!
        }
    }

    /** Null when there is nothing to write. */
    fun toJson(h: HardwareSpec): JsonObject? =
        buildJsonObject {
            val m = h.makerApps
            if (m != MakerApps()) {
                put(
                    "makerApps",
                    buildJsonObject {
                        text("service", m.service)
                        text("headlights", m.headlights)
                        text("bluetooth", m.bluetooth)
                        texts("cameras", m.cameras)
                    },
                )
            }
            h.bootCounter?.let { b ->
                put(
                    "bootCounter",
                    buildJsonObject {
                        put("access", b.access.key)
                        put("address", "0x%X".format(b.address))
                        put("max", b.max)
                        put("overflow", b.overflow.key)
                    },
                )
            }
            h.touchPanel?.let { t ->
                put(
                    "touchPanel",
                    buildJsonObject {
                        put("device", t.device)
                        text("matrix", t.matrix)
                        text("matrixFallback", t.matrixFallback)
                        text("panelId", t.panelId)
                        texts("calibration", t.calibration)
                        text("calibrationSkip", t.calibrationSkip)
                        text("retryProbe", t.retryProbe)
                        text("keysFile", t.keysFile)
                        if (t.keys.isNotEmpty()) put("keys", buildJsonArray { t.keys.forEach { add(keyJson(it)) } })
                    },
                )
            }
            texts("usbRole", h.usbRole)
            text("microphoneGain", h.microphoneGain)
            text("twrpCan", h.twrpCan)
            text("canPort", h.canPort)
            h.videoSwitch?.let { v ->
                put(
                    "videoSwitch",
                    buildJsonObject {
                        put("gpios", buildJsonArray { v.gpios.forEach { add(JsonPrimitive(it)) } })
                        put("camera", v.camera)
                        put(
                            "positions",
                            buildJsonObject {
                                v.positions.forEach { (k, levels) -> put(k, buildJsonArray { levels.forEach { add(JsonPrimitive(if (it) 1 else 0)) } }) }
                            },
                        )
                    },
                )
            }
            h.rearCameras?.let { c ->
                put(
                    "rearCameras",
                    buildJsonObject {
                        texts("cvbs", c.cvbs)
                        texts("ahd", c.ahd)
                    },
                )
            }
            if (h.cameraRoles.isNotEmpty()) put("cameraRoles", buildJsonObject { h.cameraRoles.forEach { (id, role) -> put(id, role) } })
        }.takeIf { it.isNotEmpty() }

    private fun keyJson(z: TouchZone) =
        buildJsonObject {
            put("name", z.name)
            put("x", z.x)
            put("y", z.y)
            put("radius", z.radius)
            put("click", z.click.action.name)
            put("long", z.longPress.action.name)
            put("repeat", z.repeat)
            put("longMs", z.longMs)
        }

    private fun JsonObjectBuilder.text(
        k: String,
        v: String?,
    ) {
        if (v != null) put(k, v)
    }

    private fun JsonObjectBuilder.texts(
        k: String,
        v: List<String>,
    ) {
        if (v.isNotEmpty()) put(k, buildJsonArray { v.forEach { add(JsonPrimitive(it)) } })
    }

    private fun bad(
        key: String,
        value: String,
    ) = ProfileException("Bad hardware.$key \"${value.take(120)}\"")

    private fun check(
        ok: Boolean,
        key: String,
        value: String,
    ) {
        if (!ok) throw bad(key, value)
    }

    private fun JsonObject.only(
        where: String,
        vararg keys: String,
    ) {
        this.keys.firstOrNull { it !in keys }?.let { throw ProfileException("$where: unknown key \"$it\"") }
    }

    private fun JsonObject.value(k: String): JsonElement? = this[k]?.takeIf { it !is JsonNull }

    private fun JsonObject.str(k: String): String? =
        value(k)?.let { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull ?: throw bad(k, "$it (a text)") }

    private fun JsonObject.int(k: String): Int? = value(k)?.let { (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.intOrNull ?: throw bad(k, "$it (a number)") }

    private fun JsonObject.obj(k: String): JsonObject? = value(k)?.let { it as? JsonObject ?: throw bad(k, "$it (an object)") }

    private fun JsonObject.arr(
        k: String,
        max: Int,
    ): JsonArray =
        value(k)?.let { it as? JsonArray ?: throw bad(k, "$it (a list)") }?.also { check(it.size <= max, k, "more than $max") } ?: JsonArray(emptyList())

    private fun JsonObject.strings(
        k: String,
        max: Int,
    ): List<String> = arr(k, max).map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull ?: throw bad(k, "$it (texts)") }
}
