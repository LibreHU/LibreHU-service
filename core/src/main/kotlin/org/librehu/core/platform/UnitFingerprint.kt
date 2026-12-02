package org.librehu.core.platform

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.security.MessageDigest

/**
 * What the service knows of the head unit to choose its platform: an allow list of system properties, known files
 * and packages, the `Hardware` line of /proc/cpuinfo, the Qualcomm soc_id and the Jancar board id. Never a serial
 * number, an IMEI or a MAC / Bluetooth address: this is what « Export the fingerprint » sends to the project.
 */
data class UnitFingerprint(
    val props: Map<String, String> = emptyMap(),
    val files: Set<String> = emptySet(),
    val packages: Set<String> = emptySet(),
    val cpuHardware: String? = null,
    val socId: String? = null,
    val boardId: String? = null,
    val sdk: Int = 0,
) {
    fun prop(key: String): String? = props[key]

    /** SHA-256 of the canonical JSON (sorted keys): changes when the ROM or the hardware changes. */
    fun hash(): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(Fingerprints.toJson(this, pretty = false).toByteArray())
            .joinToString("") { "%02x".format(it) }
}

object Fingerprints {
    /** Properties read (nothing else is ever collected). */
    val PROP_KEYS: List<String> =
        listOf(
            // Android and the SoC
            "ro.board.platform",
            "ro.hardware",
            "ro.boot.hardware",
            "ro.product.board",
            "ro.product.model",
            "ro.product.brand",
            "ro.product.manufacturer",
            "ro.product.device",
            "ro.product.vendor.model",
            "ro.product.vendor.device",
            "ro.product.vendor.brand",
            "ro.product.odm.device",
            "ro.build.display.id",
            "ro.build.version.release",
            "ro.build.type",
            "ro.mediatek.platform",
            // Custom ROMs
            "ro.lineage.version",
            "ro.lineage.device",
            "ro.crdroid.version",
            // What a ROM declares to LibreHU (RomDeclaration)
            RomDeclaration.PROP_PLATFORM,
            RomDeclaration.PROP_MCU,
            // Makers' own properties, read from their firmwares (vault: FIRMWARES-A-ANALYSER.md, PROTOCOLE-XY.md)
            "ro.lsec.platform",
            "ro.fyt.mcu_type",
            "ro.qf.platform",
            "ro.xy.mcu.chip",
            "ro.xy.system.chip",
            "ro.xy.system.version",
            "ro.xy.mcu.version",
        )

    /** Serial ports an MCU was seen on, among all the analysed head units. */
    val SERIAL_PORTS: List<String> =
        listOf(
            "/dev/ttyS0",
            "/dev/ttyS1",
            "/dev/ttyS2",
            "/dev/ttyS3",
            "/dev/ttyS4",
            "/dev/ttyMT0",
            "/dev/ttyMT1",
            "/dev/ttyMT2",
            "/dev/ttyMT3",
            "/dev/ttyHS1",
            "/dev/ttyHS2",
            "/dev/ttyHS3",
            "/dev/ttyHSL1",
            "/dev/ttyMSM1",
            "/dev/ttySPRD0",
        )

    /** Files whose presence is noted (devices, maker's frameworks, MCU serial ports). */
    val FILES: List<String> =
        listOf(
            JANCAR_BOARD_NODE,
            "/dev/gpios_ioctl",
            "/dev/mtz",
            "/dev/mygpio",
            "/system/framework/autochips.jar",
            "/jancar/config/ivi-config.ini",
            RomDeclaration.FILE_SYSTEM,
            RomDeclaration.FILE_VENDOR,
        ) + SERIAL_PORTS

    /** Packages looked for (the manifest's <queries> lists the same ones). */
    val PACKAGES: List<String> =
        listOf(
            "com.jancar.services",
            "com.jancar.settings",
            "com.autochips.quickbootmanager",
            "com.syu.ms",
            "com.qf.framework",
            "com.wits.pms",
            "com.ts.MainUI",
        )

    const val JANCAR_BOARD_NODE = "/sys/devices/virtual/mtk-adc-cali/mtk-adc-cali/jancar_board_id"

    private val json = Json { prettyPrint = true }

    fun collect(
        prop: (String) -> String?,
        exists: (String) -> Boolean,
        installed: (String) -> Boolean,
        cpuinfo: String?,
        socId: String?,
        boardId: String?,
        sdk: Int,
    ): UnitFingerprint =
        UnitFingerprint(
            props =
                PROP_KEYS
                    .mapNotNull { k -> prop(k)?.trim()?.takeIf { it.isNotEmpty() }?.let { k to it.take(MAX_VALUE) } }
                    .toMap(),
            files = FILES.filter { runCatching { exists(it) }.getOrDefault(false) }.toSet(),
            packages = PACKAGES.filter { runCatching { installed(it) }.getOrDefault(false) }.toSet(),
            cpuHardware = cpuinfo?.let(::cpuHardware),
            socId = socId?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_VALUE),
            boardId = boardId?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_VALUE),
            sdk = sdk,
        )

    /** Value of the `Hardware` line of /proc/cpuinfo, null when absent (most arm64 kernels). */
    fun cpuHardware(cpuinfo: String): String? =
        cpuinfo
            .lineSequence()
            .firstOrNull { it.substringBefore(':').trim() == "Hardware" }
            ?.substringAfter(':')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.take(MAX_VALUE)

    fun toJson(
        fp: UnitFingerprint,
        pretty: Boolean = true,
    ): String {
        val o =
            buildJsonObject {
                put("format", FORMAT)
                put("version", VERSION)
                put("props", JsonObject(fp.props.toSortedMap().mapValues { JsonPrimitive(it.value) }))
                put("files", buildJsonArray { fp.files.sorted().forEach { add(JsonPrimitive(it)) } })
                put("packages", buildJsonArray { fp.packages.sorted().forEach { add(JsonPrimitive(it)) } })
                fp.cpuHardware?.let { put("cpuHardware", it) }
                fp.socId?.let { put("socId", it) }
                fp.boardId?.let { put("boardId", it) }
                put("sdk", fp.sdk)
            }
        return if (pretty) json.encodeToString(JsonObject.serializer(), o) else o.toString()
    }

    /** Reads an exported fingerprint; properties outside the allow list are dropped, as at collection. */
    fun fromJson(text: String): UnitFingerprint {
        val o = Json.parseToJsonElement(text).jsonObject
        fun strings(key: String) = (o[key] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }?.toSet() ?: emptySet()
        return UnitFingerprint(
            props =
                (o["props"] as? JsonObject)
                    ?.mapNotNull { (k, v) -> v.jsonPrimitive.contentOrNull?.let { k to it } }
                    ?.filter { it.first in PROP_KEYS }
                    ?.toMap() ?: emptyMap(),
            files = strings("files"),
            packages = strings("packages"),
            cpuHardware = o["cpuHardware"]?.jsonPrimitive?.contentOrNull,
            socId = o["socId"]?.jsonPrimitive?.contentOrNull,
            boardId = o["boardId"]?.jsonPrimitive?.contentOrNull,
            sdk = o["sdk"]?.jsonPrimitive?.intOrNull ?: 0,
        )
    }

    const val FORMAT = "librehu-unit-fingerprint"
    const val VERSION = 1
    private const val MAX_VALUE = 128
}
