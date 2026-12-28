package org.librehu.core.platform

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.librehu.core.Resources
import org.librehu.core.mcu.McuProfiles
import org.librehu.core.mcu.ProfileException

/**
 * One test on the fingerprint. Exactly one target ([prop], [file], [pkg] or [board]); for [prop] and [board] exactly
 * one comparison ([equals], or [matches]: a regular expression the whole value must match).
 */
data class Condition(
    val prop: String? = null,
    val equals: String? = null,
    val matches: String? = null,
    val file: String? = null,
    val pkg: String? = null,
    val board: String? = null,
) {
    internal val regex: Regex? by lazy { matches?.let(::Regex) }
}

/** All of [all] and, when [any] is not empty, at least one of [any]. */
data class MatchSpec(
    val all: List<Condition> = emptyList(),
    val any: List<Condition> = emptyList(),
) {
    val size: Int get() = all.size + if (any.isEmpty()) 0 else 1
}

/** What the service does with the MCU on this platform. */
enum class McuMode {
    /** LibreHU drives the MCU (it replaced the maker's service). */
    NATIVE,

    /**
     * The protocol is known but LibreHU cannot hold the port (the maker's service is inside system_server, or the
     * MCU's side is not fully known): the port is only read, on the user's request, for a capture.
     */
    LISTEN,

    /** No MCU, or nothing known of it. */
    OFF,
}

/** A serial port the MCU may be on, and its possible speeds (several: told apart by listening, see McuScan). */
data class SerialCandidate(
    val port: String,
    val bauds: List<Int>,
)

/**
 * A head unit platform: how to recognise it ([match]), its MCU protocol and port, and what works on it. JSON format
 * `librehu-platform-profile`, version 1 (docs/platforms.md): built in (resources of :core), from a ROM
 * ([RomDeclaration]), or imported.
 */
data class PlatformProfile(
    val id: String,
    val name: String,
    val soc: String,
    val vendor: String,
    val mcuProfile: String? = null,
    val mcuMode: McuMode = McuMode.OFF,
    /** Ports to try in this order (the first that exists); empty = the MCU profile's own port. */
    val serial: List<SerialCandidate> = emptyList(),
    val priority: Int = 0,
    val level: SupportLevel = SupportLevel.EXPERIMENTAL,
    val match: MatchSpec = MatchSpec(),
    val capabilities: Map<Capability, Support> = emptyMap(),
    /** Driver chosen per axis (`sound`: `bd37534`…); reserved, kept as read. */
    val drivers: Map<String, String> = emptyMap(),
    val notes: String = "",
    /** Where its data come from (firmware analysed, decompiled service, tester): shown on the Platform page. */
    val sources: List<String> = emptyList(),
    /** Paths, pins and addresses of this head unit's own hardware. */
    val hardware: HardwareSpec = HardwareSpec(),
) {
    /** What the profile says of [c]; a function whose data are missing from [hardware] is absent, whatever it says. */
    fun support(c: Capability): Support = capabilities[c]?.takeIf { hardware.lacks(c) == null } ?: Support.ABSENT
}

object PlatformProfiles {
    const val FORMAT = "librehu-platform-profile"
    const val VERSION = 1
    const val MAX_BYTES = 65536
    const val GENERIC_ID = "generic"

    /**
     * Built-in profiles, one file each in `resources/org/librehu/core/platform`, in the order of its `index.json`
     * (generic last): a new head unit is a file and a line there.
     */
    val BUILT_IN_IDS: List<String> by lazy { Resources.index("platform") }

    private val KEYS =
        setOf(
            "format",
            "version",
            "id",
            "name",
            "soc",
            "vendor",
            "mcuProfile",
            "mcuMode",
            "serial",
            "priority",
            "level",
            "match",
            "capabilities",
            "drivers",
            "notes",
            "sources",
            "hardware",
        )
    private val CONDITION_KEYS = setOf("prop", "equals", "matches", "file", "pkg", "board")
    private val ID = Regex("[a-z0-9][a-z0-9._-]{0,63}")
    private val PORT = Regex("/dev/tty[A-Za-z0-9]{1,16}")
    private val PACKAGE = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")
    private val BAUDS = setOf(9600, 19200, 38400, 57600, 115200, 230400, 460800, 921600)
    private val json = Json { prettyPrint = true }

    val BUILT_IN: List<PlatformProfile> by lazy {
        BUILT_IN_IDS.map { id ->
            parse(Resources.text("platform/$id.json"), McuProfiles.BUILT_IN.map { it.id }.toSet(), requireMatch = id != GENERIC_ID).also {
                check(it.id == id) { "Built-in profile file $id.json holds ${it.id}" }
            }
        }
    }

    val GENERIC: PlatformProfile get() = BUILT_IN.last()

    /**
     * A profile from outside (ROM, import): checked strictly, [ProfileException] when anything is wrong. Written before
     * `hardware` existed, it takes the one of the built-in profile of the same SoC and maker, whose values the code
     * used then. A function that still lacks its data is refused, or with [stored] (a profile already accepted once, or
     * the ROM's) only absent: see [PlatformProfile.support].
     */
    fun fromJson(
        text: String,
        mcuIds: Set<String> = McuProfiles.BUILT_IN.map { it.id }.toSet(),
        stored: Boolean = false,
    ): PlatformProfile {
        var p = parse(text, mcuIds, requireMatch = true)
        if (p.hardware == HardwareSpec()) {
            BUILT_IN.firstOrNull { it.soc == p.soc && it.vendor == p.vendor }?.let { p = p.copy(hardware = it.hardware) }
        }
        if (!stored) {
            for ((c, s) in p.capabilities) {
                val key = p.hardware.lacks(c) ?: continue
                if (s != Support.ABSENT) throw ProfileException("\"${c.key}\" needs hardware.$key")
            }
        }
        return p
    }

    private fun parse(
        text: String,
        mcuIds: Set<String>,
        requireMatch: Boolean,
    ): PlatformProfile {
        if (text.length > MAX_BYTES || text.encodeToByteArray().size > MAX_BYTES) throw ProfileException("Profile larger than $MAX_BYTES bytes")
        val root =
            try {
                Json.parseToJsonElement(text) as? JsonObject ?: throw ProfileException("Not a JSON object")
            } catch (e: ProfileException) {
                throw e
            } catch (e: Exception) {
                throw ProfileException("Not JSON: ${e.message}")
            }
        root.keys.firstOrNull { it !in KEYS }?.let { throw ProfileException("Unknown key \"$it\"") }
        if (root.str("format") != FORMAT) throw ProfileException("Not a $FORMAT")
        if (root["version"]?.jsonPrimitive?.intOrNull != VERSION) throw ProfileException("Version $VERSION only")
        val id = root.str("id") ?: throw ProfileException("No id")
        if (!ID.matches(id)) throw ProfileException("Bad id \"$id\" (a-z, 0-9, . _ -)")
        val name = root.str("name")?.takeIf { it.isNotBlank() && it.length <= 80 } ?: throw ProfileException("name: 1 to 80 characters")
        val soc = root.str("soc")?.takeIf { it.isNotBlank() && it.length <= 64 } ?: throw ProfileException("soc: 1 to 64 characters")
        val vendor = root.str("vendor")?.takeIf { it.isNotBlank() && it.length <= 64 } ?: throw ProfileException("vendor: 1 to 64 characters")
        val caps =
            (root["capabilities"] as? JsonObject ?: JsonObject(emptyMap())).map { (k, v) ->
                val c = Capability.fromKey(k) ?: throw ProfileException("Unknown capability \"$k\"")
                val s =
                    v.jsonPrimitive.contentOrNull?.let { runCatching { Support.valueOf(it) }.getOrNull() }
                        ?: throw ProfileException("Bad support for \"$k\" (${Support.entries.joinToString()})")
                c to s
            }.toMap()
        val match = (root["match"] as? JsonObject)?.let(::matchOf) ?: MatchSpec()
        if (requireMatch && match.all.isEmpty() && match.any.isEmpty()) throw ProfileException("A profile needs at least one condition")
        val mcu = root.str("mcuProfile")
        if (mcu != null && mcu !in mcuIds) throw ProfileException("Unknown MCU profile \"$mcu\"")
        val mode =
            root.str("mcuMode")?.let { m -> runCatching { McuMode.valueOf(m) }.getOrNull() ?: throw ProfileException("Bad mcuMode \"$m\"") }
                ?: if (mcu != null) McuMode.NATIVE else McuMode.OFF
        if (mode != McuMode.OFF && mcu == null) throw ProfileException("mcuMode $mode without an mcuProfile")
        val serial =
            (root["serial"] as? JsonArray ?: JsonArray(emptyList())).map { e ->
                val o = e as? JsonObject ?: throw ProfileException("serial: objects { port, bauds }")
                val port = o.str("port") ?: throw ProfileException("serial: no port")
                if (!PORT.matches(port)) throw ProfileException("Bad serial port \"$port\"")
                val bauds = (o["bauds"] as? JsonArray)?.map { it.jsonPrimitive.intOrNull ?: -1 } ?: throw ProfileException("serial: no bauds")
                if (bauds.isEmpty() || bauds.size > 4 || bauds.any { it !in BAUDS }) throw ProfileException("Bad bauds $bauds")
                SerialCandidate(port, bauds)
            }
        if (serial.size > 6) throw ProfileException("serial: 6 ports at most")
        val priority = root["priority"]?.jsonPrimitive?.intOrNull ?: 0
        if (priority !in -100..1000) throw ProfileException("priority: -100 to 1000")
        val level =
            root.str("level")?.let { l -> runCatching { SupportLevel.valueOf(l) }.getOrNull() ?: throw ProfileException("Bad level \"$l\"") }
                ?: SupportLevel.EXPERIMENTAL
        val drivers =
            (root["drivers"] as? JsonObject ?: JsonObject(emptyMap())).mapValues { (k, v) ->
                v.jsonPrimitive.contentOrNull?.takeIf { it.length <= 64 } ?: throw ProfileException("Bad driver \"$k\"")
            }
        val notes = root.str("notes") ?: ""
        if (notes.length > 2000) throw ProfileException("notes: 2000 characters at most")
        val sources = (root["sources"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }?.take(20) ?: emptyList()
        val hardware =
            when (val h = root["hardware"]) {
                null, is JsonNull -> HardwareSpec()
                is JsonObject -> HardwareJson.parse(h)
                else -> throw ProfileException("hardware: an object")
            }
        return PlatformProfile(id, name, soc, vendor, mcu, mode, serial, priority, level, match, caps, drivers, notes, sources, hardware)
    }

    private fun matchOf(o: JsonObject): MatchSpec {
        o.keys.firstOrNull { it != "all" && it != "any" }?.let { throw ProfileException("match: unknown key \"$it\"") }
        fun list(k: String) = (o[k] as? JsonArray)?.map { conditionOf(it) } ?: emptyList()
        val m = MatchSpec(list("all"), list("any"))
        if (m.all.size + m.any.size > 32) throw ProfileException("match: 32 conditions at most")
        return m
    }

    private fun conditionOf(e: JsonElement): Condition {
        val o = e as? JsonObject ?: throw ProfileException("match: conditions are objects")
        o.keys.firstOrNull { it !in CONDITION_KEYS }?.let { throw ProfileException("Unknown condition key \"$it\"") }
        val c = Condition(o.str("prop"), o.str("equals"), o.str("matches"), o.str("file"), o.str("pkg"), o.str("board"))
        val targets = listOfNotNull(c.prop, c.file, c.pkg, c.board)
        if (targets.size != 1) throw ProfileException("A condition tests one of prop, file, pkg, board")
        val compares = listOfNotNull(c.equals, c.matches).size
        if (c.prop != null || c.board != null) {
            if (compares != 1) throw ProfileException("prop / board: one of equals, matches")
        } else if (compares != 0) {
            throw ProfileException("file / pkg: no equals or matches")
        }
        if (c.prop != null && c.prop !in Fingerprints.PROP_KEYS) throw ProfileException("Property \"${c.prop}\" is not in the fingerprint")
        if (c.pkg != null && !PACKAGE.matches(c.pkg)) throw ProfileException("Bad package \"${c.pkg}\"")
        if (c.file != null && (!c.file.startsWith("/") || c.file.length > 200)) throw ProfileException("Bad file \"${c.file}\"")
        if (c.matches != null) {
            if (c.matches.length > 200) throw ProfileException("Regex too long")
            try {
                Regex(c.matches)
            } catch (e: Exception) {
                throw ProfileException("Bad regex \"${c.matches}\"")
            }
        }
        return c
    }

    fun toJson(p: PlatformProfile): String {
        fun cond(c: Condition) =
            buildJsonObject {
                c.prop?.let { put("prop", it) }
                c.file?.let { put("file", it) }
                c.pkg?.let { put("pkg", it) }
                c.board?.let { put("board", it) }
                c.equals?.let { put("equals", it) }
                c.matches?.let { put("matches", it) }
            }
        val o =
            buildJsonObject {
                put("format", FORMAT)
                put("version", VERSION)
                put("id", p.id)
                put("name", p.name)
                put("soc", p.soc)
                put("vendor", p.vendor)
                put("mcuProfile", p.mcuProfile?.let(::JsonPrimitive) ?: JsonNull)
                put("mcuMode", p.mcuMode.name)
                if (p.serial.isNotEmpty()) {
                    put(
                        "serial",
                        buildJsonArray {
                            p.serial.forEach { s ->
                                add(
                                    buildJsonObject {
                                        put("port", s.port)
                                        put("bauds", buildJsonArray { s.bauds.forEach { add(JsonPrimitive(it)) } })
                                    },
                                )
                            }
                        },
                    )
                }
                put("priority", p.priority)
                put("level", p.level.name)
                put(
                    "match",
                    buildJsonObject {
                        put("all", buildJsonArray { p.match.all.forEach { add(cond(it)) } })
                        put("any", buildJsonArray { p.match.any.forEach { add(cond(it)) } })
                    },
                )
                put("capabilities", JsonObject(p.capabilities.entries.sortedBy { it.key.ordinal }.associate { it.key.key to JsonPrimitive(it.value.name) }))
                HardwareJson.toJson(p.hardware)?.let { put("hardware", it) }
                if (p.drivers.isNotEmpty()) put("drivers", JsonObject(p.drivers.mapValues { JsonPrimitive(it.value) }))
                put("notes", p.notes)
                if (p.sources.isNotEmpty()) put("sources", buildJsonArray { p.sources.forEach { add(JsonPrimitive(it)) } })
            }
        return json.encodeToString(JsonObject.serializer(), o)
    }

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
}
