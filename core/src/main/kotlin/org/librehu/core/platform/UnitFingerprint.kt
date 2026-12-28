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
import org.librehu.core.Resources
import java.security.MessageDigest

/**
 * What the service knows of the head unit to choose its platform: an allow list of system properties, known files
 * and packages, the `Hardware` line of /proc/cpuinfo, the Qualcomm soc_id and the board id. Never a serial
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
    /** `detect/fingerprint.json`: what is looked at on a head unit, nothing else is ever collected. */
    private val lists: Map<String, List<String>> by lazy {
        Json.parseToJsonElement(Resources.text("detect/fingerprint.json")).jsonObject.mapValues { (_, v) -> (v as JsonArray).map { it.jsonPrimitive.content } }
    }

    /** System properties: Android's and the SoC's, those of custom ROMs, and the makers' own, read from their firmwares. */
    val PROP_KEYS: List<String> by lazy { lists.getValue("props") }

    /** Serial ports an MCU was seen on, among all the analysed head units. */
    val SERIAL_PORTS: List<String> by lazy { lists.getValue("serialPorts") }

    /** Files whose presence is noted (devices, makers' frameworks, MCU serial ports). */
    val FILES: List<String> by lazy { lists.getValue("files") + SERIAL_PORTS }

    /** Packages looked for (the manifest's <queries> lists the same ones). */
    val PACKAGES: List<String> by lazy { lists.getValue("packages") }

    /** Files where a maker's kernel shows the id of the board, then the raw values it is read from. */
    val BOARD_ID_FILES: List<String> by lazy { lists.getValue("boardId") }
    val BOARD_ADC_FILES: List<String> by lazy { lists.getValue("boardAdc") }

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
