package org.librehu.core.mcu

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.librehu.core.Resources
import org.librehu.core.unit.AudioTables

/** What the length byte counts. */
enum class LengthCounts { DATA, CMD_DATA, FRAME, AFTER_LENGTH }

/** One-byte checksum over bytes [from] .. before the checksum, then `+ adjust`. */
enum class ChecksumType { NONE, SUM8, XOR8, TWOS8 }

data class FrameSpec(
    val header: List<Int>,
    val lengthOffset: Int,
    val lengthCounts: LengthCounts,
    val lengthAdd: Int = 0,
    val cmdOffset: Int,
    val checksum: ChecksumType,
    val checksumFrom: Int = 0,
    val checksumAdjust: Int = 0,
    val maxData: Int = 255,
    /**
     * Header the head unit writes, when the MCU's differs (QF: `FF FE FD` from the MCU, `FF FD FE` to it); same size as
     * [header], which is the one looked for in what the MCU sends. Null = the same both ways.
     */
    val txHeader: List<Int>? = null,
    /** Constant bytes between the header and the data, offset → value, written but not checked (QF: frame type 01 at 4). */
    val fixed: Map<Int, Int> = emptyMap(),
    /** Bytes after the checksum (QF: `FF`), written and checked. */
    val trailer: List<Int> = emptyList(),
    /** Size of the length field from [lengthOffset]: 1, or 2 read big-endian (FYT: `88 55 LEN_HI LEN_LO`). */
    val lengthBytes: Int = 1,
) {
    /** Last byte of the length field. */
    val lengthEnd: Int get() = lengthOffset + lengthBytes - 1

    /** Fixed bytes before the data: header, length and command. */
    val prefix: Int get() = maxOf(lengthEnd, cmdOffset) + 1
}

data class AckSpec(
    val cmd: Int,
    /** Data byte holding the acknowledged command. */
    val ackedByte: Int = 0,
    val needs: Set<Int> = emptySet(),
    val timeoutMs: Long = 500,
    val tries: Int = 5,
)

/** Signals a received frame can carry. */
enum class Signal { ACC, HANDBRAKE, HEADLIGHT, BACKLIGHT, REVERSE, VERSION, DATE, TIME, KEY, CAN }

/**
 * How frame [cmd] (whose data bytes match [match], index → value) gives [signal]. Booleans: data byte [byte] and
 * [mask] non zero (inverted by [invert]). VERSION: ASCII from [byte]. CAN: raw bytes from [byte]; with [byte] -1, a
 * copy of the whole frame as received, besides what the other inputs read from it (KSW: the car data are the MCU's
 * own frames, read by a car profile). KEY: channel at [byte], values after. DATE / TIME: data indexes in [fields]
 * (`year` or `yearHi` + `yearLo`, `month`, `day`; `hour`, `minute`, `second`).
 */
data class InputSpec(
    val signal: Signal,
    val cmd: Int,
    val match: Map<Int, Int> = emptyMap(),
    val byte: Int = 0,
    val mask: Int = 0xFF,
    val invert: Boolean = false,
    val fields: Map<String, Int> = emptyMap(),
)

/** Board wiring around the MCU: SoC GPIOs (null = not wired / not used) and audio processor. */
data class BoardSpec(
    val reverseGpio: Int? = null,
    val turnLeftGpio: Int? = null,
    val turnRightGpio: Int? = null,
    val backlightGpio: Int? = null,
    val ampMuteGpio: Int? = null,
    val antennaGpio: Int? = null,
    /** Output pulsed low to reset the USB hub (ivi-services `resetUsbHub()`, GPIO174 on the AC8257 boards). */
    val usbHubResetGpio: Int? = null,
    /** Boards told apart by their id ([org.librehu.core.unit.AudioTables]): their chip, bus and inputs. */
    val audioTable: String? = null,
    /** Without a table: [AUDIO_CHIPS] entry, or null when the service drives no sound processor. */
    val audioChip: String? = null,
    /** I2C bus and address of the sound processor; null = the table's, the chip's. */
    val audioBus: Int? = null,
    val audioAddress: Int? = null,
    /** Chip input of the SoC's audio (TM2313: 0..2 = stereo 1..3); null = the driver's default. */
    val audioAndroidInput: Int? = null,
    /** Chip input of the AUX / AV jack (TM2313: 0..2); null = the driver's default. */
    val audioAuxInput: Int? = null,
) {
    /** The head unit has a sound processor that LibreHU may drive. */
    val hasAudio: Boolean get() = audioTable != null || audioChip != null

    companion object {
        /** Sound processors a profile can name without a table of boards. */
        val AUDIO_CHIPS = setOf("bd37534", "tm2313")
    }
}

/**
 * Port and speed on the units whose system property [prop] is [equals], or matches [matches] (a regular expression,
 * whole value): what is given replaces the profile's. The first variant that applies wins.
 */
data class SerialVariant(
    val prop: String,
    val equals: String? = null,
    val matches: String? = null,
    val port: String? = null,
    val baud: Int? = null,
) {
    private val regex: Regex? by lazy { matches?.let(::Regex) }

    fun applies(value: String?): Boolean {
        val v = value?.trim().orEmpty()
        return v.isNotEmpty() && if (equals != null) v == equals else regex?.matches(v) == true
    }
}

/**
 * The MCU copies the `can` output as it is to the CAN box: LibreHU may talk to the box through it. Only on an MCU seen
 * doing it. [speed] is the frame (output template) that sets the box's speed, `{index}` = the position in [bauds].
 */
data class CanRelaySpec(
    val bauds: List<Int>,
    val speed: String,
)

/**
 * A head unit model's MCU protocol, stored as JSON ("librehu-mcu-profile", version 1) so that users can add other
 * head units without code: see docs/mcu-profiles.md. [outputs] are hex templates (`"08 01"`, first byte = command)
 * with placeholders `{yearHi} {yearLo} {month} {day} {hour} {minute} {second} {data}`; the clock ones work in the
 * date and the time outputs alike (KSW sets both in one frame).
 */
data class McuProfile(
    val id: String,
    val name: String,
    val description: String = "",
    val serial: SerialConfig,
    val frame: FrameSpec,
    val ack: AckSpec? = null,
    val inputs: List<InputSpec> = emptyList(),
    val outputs: Map<String, String> = emptyMap(),
    val board: BoardSpec = BoardSpec(),
    /** Period of the « beat » output (the MCU's heartbeat from the head unit, KSW: 68 08 00 every second); 0 = none. */
    val beatMs: Int = 0,
    /** Named frames (command, then data, as [outputs]) the MCU tab sends on demand: what the profile's MCU also does. */
    val commands: Map<String, String> = emptyMap(),
    /**
     * The maker's packages that hold the MCU port on the original firmware (QF `com.qf.framework`, FYT `com.syu.ms`):
     * while one is enabled the link waits, and LibreHU replaces them only on the user's request (see TakeoverGuard).
     */
    val vendorPackages: List<String> = emptyList(),
    /** Program that adds the dialogue a profile cannot describe, one of [ENGINES]; null = the profile alone. */
    val engine: String? = null,
    val serialVariants: List<SerialVariant> = emptyList(),
    val canRelay: CanRelaySpec? = null,
    /** Where the data come from, what is proven and what is left out. */
    val notes: String = "",
) {
    companion object {
        /** Engines a profile can name. */
        val ENGINES: Map<String, (McuProfile) -> McuProtocol> =
            mapOf(
                "jac" to { p -> JacProtocol(p) },
                "qf" to { p -> QfProtocol(p) },
                "fyt" to { p -> FytProtocol(p) },
                "ts" to { p -> TsProtocol(p) },
            )
        const val FORMAT = "librehu-mcu-profile"
        const val VERSION = 1
        val OUTPUT_KEYS =
            listOf(
                "pcReady",
                "muteOn",
                "muteOff",
                "ampOn",
                "ampOff",
                "antennaOn",
                "antennaOff",
                "date",
                "time",
                "can",
                "queryClock",
                "watchdogOff",
                "resetSoc",
                "sleepTimer",
                "beat",
                "volume",
                "frontLed",
                "frontPwm1",
                "frontPwm2",
            )
    }
}

class ProfileException(
    message: String,
) : Exception(message)

/** JSON reading / writing of [McuProfile]s, and the built-in profiles. */
object McuProfiles {
    private val json = Json { prettyPrint = true }
    private val PORT = Regex("/dev/tty[A-Za-z0-9]{1,16}")
    private const val DEFAULT_BAUD = 115200

    const val FILE_EXTENSION = "json"

    /**
     * The profiles that come with the service, one file each in `resources/org/librehu/core/mcu`, in the order of its
     * `index.json`: a new head unit is a file and a line there.
     */
    val BUILT_IN: List<McuProfile> by lazy {
        Resources.index("mcu").map { id ->
            fromJson(Resources.text("mcu/$id.json")).also { check(it.id == id) { "Built-in MCU profile $id.json holds ${it.id}" } }
        }
    }

    fun builtIn(id: String): McuProfile = BUILT_IN.firstOrNull { it.id == id } ?: throw ProfileException("Unknown MCU profile \"$id\"")

    /** Protocol to run for [profile]: the engine it names, else the profile alone. */
    fun protocolFor(profile: McuProfile): McuProtocol = profile.engine?.let { McuProfile.ENGINES.getValue(it)(profile) } ?: ProfileProtocol(profile)

    // --- JSON ----------------------------------------------------------------------------------------------------

    fun toJson(p: McuProfile): String =
        json.encodeToString(
            JsonElement.serializer(),
            buildJsonObject {
                put("format", McuProfile.FORMAT)
                put("version", McuProfile.VERSION)
                put("id", p.id)
                put("name", p.name)
                put("description", p.description)
                p.engine?.let { put("engine", it) }
                put(
                    "serial",
                    buildJsonObject {
                        put("port", p.serial.port)
                        put("baud", p.serial.baud)
                        if (p.serialVariants.isNotEmpty()) {
                            put(
                                "variants",
                                buildJsonArray {
                                    for (v in p.serialVariants) {
                                        add(
                                            buildJsonObject {
                                                put("prop", v.prop)
                                                v.equals?.let { put("equals", it) }
                                                v.matches?.let { put("matches", it) }
                                                v.port?.let { put("port", it) }
                                                v.baud?.let { put("baud", it) }
                                            },
                                        )
                                    }
                                },
                            )
                        }
                    },
                )
                put(
                    "frame",
                    buildJsonObject {
                        put("header", hex(p.frame.header))
                        put("lengthOffset", p.frame.lengthOffset)
                        put(
                            "lengthCounts",
                            p.frame.lengthCounts.name
                                .lowercase(),
                        )
                        put("lengthAdd", p.frame.lengthAdd)
                        put("cmdOffset", p.frame.cmdOffset)
                        put(
                            "checksum",
                            p.frame.checksum.name
                                .lowercase(),
                        )
                        put("checksumFrom", p.frame.checksumFrom)
                        put("checksumAdjust", p.frame.checksumAdjust)
                        put("maxData", p.frame.maxData)
                        p.frame.txHeader?.let { put("txHeader", hex(it)) }
                        if (p.frame.fixed.isNotEmpty()) {
                            put("fixed", buildJsonObject { p.frame.fixed.toSortedMap().forEach { (k, v) -> put(k.toString(), hex(v)) } })
                        }
                        if (p.frame.trailer.isNotEmpty()) put("trailer", hex(p.frame.trailer))
                        if (p.frame.lengthBytes != 1) put("lengthBytes", p.frame.lengthBytes)
                    },
                )
                p.ack?.let { a ->
                    put(
                        "ack",
                        buildJsonObject {
                            put("cmd", hex(a.cmd))
                            put("ackedByte", a.ackedByte)
                            put("needs", buildJsonArray { a.needs.sorted().forEach { add(JsonPrimitive(hex(it))) } })
                            put("timeoutMs", a.timeoutMs)
                            put("tries", a.tries)
                        },
                    )
                }
                put(
                    "inputs",
                    buildJsonArray {
                        for (i in p.inputs) {
                            add(
                                buildJsonObject {
                                    put("signal", i.signal.name.lowercase())
                                    put("cmd", hex(i.cmd))
                                    if (i.match.isNotEmpty()) {
                                        put("match", buildJsonObject { i.match.forEach { (k, v) -> put(k.toString(), hex(v)) } })
                                    }
                                    if (i.byte != 0) put("byte", i.byte)
                                    if (i.mask != 0xFF) put("mask", hex(i.mask))
                                    if (i.invert) put("invert", true)
                                    if (i.fields.isNotEmpty()) put("fields", buildJsonObject { i.fields.forEach { (k, v) -> put(k, v) } })
                                },
                            )
                        }
                    },
                )
                put("outputs", buildJsonObject { p.outputs.forEach { (k, v) -> put(k, v) } })
                if (p.beatMs > 0) put("beatMs", p.beatMs)
                if (p.commands.isNotEmpty()) put("commands", buildJsonObject { p.commands.forEach { (k, v) -> put(k, v) } })
                if (p.vendorPackages.isNotEmpty()) put("vendorPackages", buildJsonArray { p.vendorPackages.forEach { add(JsonPrimitive(it)) } })
                p.canRelay?.let { r ->
                    put(
                        "canRelay",
                        buildJsonObject {
                            put("bauds", buildJsonArray { r.bauds.forEach { add(JsonPrimitive(it)) } })
                            put("speed", r.speed)
                        },
                    )
                }
                put(
                    "board",
                    buildJsonObject {
                        putNullable("reverseGpio", p.board.reverseGpio)
                        putNullable("turnLeftGpio", p.board.turnLeftGpio)
                        putNullable("turnRightGpio", p.board.turnRightGpio)
                        putNullable("backlightGpio", p.board.backlightGpio)
                        putNullable("ampMuteGpio", p.board.ampMuteGpio)
                        putNullable("antennaGpio", p.board.antennaGpio)
                        putNullable("usbHubResetGpio", p.board.usbHubResetGpio)
                        put("audioTable", p.board.audioTable?.let(::JsonPrimitive) ?: JsonNull)
                        put("audioChip", p.board.audioChip?.let(::JsonPrimitive) ?: JsonNull)
                        p.board.audioBus?.let { put("audioBus", it) }
                        p.board.audioAddress?.let { put("audioAddress", hex(it)) }
                        p.board.audioAndroidInput?.let { put("audioAndroidInput", it) }
                        p.board.audioAuxInput?.let { put("audioAuxInput", it) }
                    },
                )
                if (p.notes.isNotEmpty()) put("notes", p.notes)
            },
        )

    /** Reads a profile; throws [ProfileException] with a readable reason when the file is not valid. */
    fun fromJson(text: String): McuProfile {
        val root =
            try {
                Json.parseToJsonElement(text).jsonObject
            } catch (e: Exception) {
                throw ProfileException("Not JSON: ${e.message}")
            }
        val format = root.str("format")
        if (format != McuProfile.FORMAT) throw ProfileException("Not a LibreHU MCU profile (format = $format)")
        val version = root["version"]?.jsonPrimitive?.intOrNull ?: 0
        if (version > McuProfile.VERSION) throw ProfileException("Profile version $version is newer than this service")
        val id = root.str("id")?.trim().orEmpty()
        if (!Regex("[a-z0-9][a-z0-9._-]{1,63}").matches(id)) throw ProfileException("Invalid id \"$id\" (a-z, 0-9, . _ -)")
        val engine = root.str("engine")
        if (engine != null && engine !in McuProfile.ENGINES) {
            throw ProfileException("Unknown engine \"$engine\" (known: ${McuProfile.ENGINES.keys.joinToString()}; none = the profile alone)")
        }
        val f = root.obj("frame") ?: throw ProfileException("Missing \"frame\"")
        val frame =
            FrameSpec(
                header = parseHex(f.str("header") ?: throw ProfileException("Missing frame.header")),
                lengthOffset = f.int("lengthOffset") ?: throw ProfileException("Missing frame.lengthOffset"),
                lengthCounts = enumOf<LengthCounts>(f.str("lengthCounts") ?: "cmd_data", "frame.lengthCounts"),
                lengthAdd = f.int("lengthAdd") ?: 0,
                cmdOffset = f.int("cmdOffset") ?: throw ProfileException("Missing frame.cmdOffset"),
                checksum = enumOf<ChecksumType>(f.str("checksum") ?: "sum8", "frame.checksum"),
                checksumFrom = f.int("checksumFrom") ?: 0,
                checksumAdjust = f.int("checksumAdjust") ?: 0,
                maxData = f.int("maxData") ?: 255,
                txHeader = f.str("txHeader")?.let { parseHex(it) },
                fixed =
                    f
                        .obj("fixed")
                        ?.entries
                        ?.associate { (k, v) ->
                            val at = k.toIntOrNull() ?: throw ProfileException("frame.fixed: offset \"$k\" is not a number")
                            val bytes = parseHex(v.jsonPrimitive.content)
                            if (bytes.size != 1) throw ProfileException("frame.fixed.$k: one byte")
                            at to bytes[0]
                        }.orEmpty(),
                trailer = f.str("trailer")?.let { parseHex(it) }.orEmpty(),
                lengthBytes = f.int("lengthBytes") ?: 1,
            )
        validate(frame)
        val serial = root.obj("serial") ?: throw ProfileException("Missing \"serial\"")
        val port = serial.str("port") ?: throw ProfileException("Missing serial.port")
        if (!PORT.matches(port)) throw ProfileException("Bad serial.port \"$port\"")
        val variants = (serial["variants"] as? JsonArray)?.map { variantOf(it) }.orEmpty()
        if (variants.size > 16) throw ProfileException("serial.variants: 16 at most")
        val ack =
            root.obj("ack")?.let { a ->
                AckSpec(
                    cmd = hexByte(a.str("cmd") ?: throw ProfileException("Missing ack.cmd"), "ack.cmd"),
                    ackedByte = a.int("ackedByte") ?: 0,
                    needs =
                        a["needs"]
                            ?.jsonArray
                            ?.map { hexByte(it.jsonPrimitive.content, "ack.needs") }
                            ?.toSet()
                            .orEmpty(),
                    timeoutMs = a["timeoutMs"]?.jsonPrimitive?.longOrNull ?: 500,
                    tries = (a.int("tries") ?: 5).coerceIn(1, 20),
                )
            }
        val inputs =
            root["inputs"]
                ?.jsonArray
                ?.map { e ->
                    val o = e.jsonObject
                    InputSpec(
                        signal = enumOf(o.str("signal") ?: throw ProfileException("Input without signal"), "inputs.signal"),
                        cmd = hexByte(o.str("cmd") ?: throw ProfileException("Input without cmd"), "inputs.cmd"),
                        match =
                            o
                                .obj("match")
                                ?.entries
                                ?.associate { (k, v) ->
                                    (k.toIntOrNull() ?: throw ProfileException("Bad match index $k")) to
                                        hexByte(v.jsonPrimitive.content, "inputs.match")
                                }.orEmpty(),
                        byte = o.int("byte") ?: 0,
                        mask = o.str("mask")?.let { hexByte(it, "inputs.mask") } ?: 0xFF,
                        invert = o["invert"]?.jsonPrimitive?.booleanOrNull ?: false,
                        fields =
                            o
                                .obj("fields")
                                ?.entries
                                ?.associate { (k, v) ->
                                    k to
                                        (v.jsonPrimitive.intOrNull ?: throw ProfileException("Bad field $k"))
                                }.orEmpty(),
                    )
                }.orEmpty()
        for (i in inputs) {
            if (i.byte < -1 || (i.byte == -1 && i.signal != Signal.CAN)) {
                throw ProfileException("inputs.byte: 0 or more (-1, the whole frame: CAN inputs only)")
            }
        }
        val outputs =
            root
                .obj("outputs")
                ?.entries
                ?.associate { (k, v) -> k to v.jsonPrimitive.content }
                .orEmpty()
        for ((k, v) in outputs) {
            if (k !in
                McuProfile.OUTPUT_KEYS
            ) {
                throw ProfileException("Unknown output \"$k\" (known: ${McuProfile.OUTPUT_KEYS.joinToString()})")
            }
            try {
                template(v, emptyMap(), ByteArray(0))
            } catch (e: Exception) {
                throw ProfileException("Bad output \"$k\": ${e.message}")
            }
        }
        val commands =
            root
                .obj("commands")
                ?.entries
                ?.associate { (k, v) -> k to v.jsonPrimitive.content }
                .orEmpty()
        for ((k, v) in commands) {
            if (k.isBlank() || k.length > 60) throw ProfileException("Bad command name \"$k\"")
            try {
                template(v, emptyMap(), ByteArray(0))
            } catch (e: Exception) {
                throw ProfileException("Bad command \"$k\": ${e.message}")
            }
        }
        val vendorPackages =
            (root["vendorPackages"] as? JsonArray)
                ?.map { it.jsonPrimitive.content.trim() }
                .orEmpty()
        for (pkg in vendorPackages) {
            if (!Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+").matches(pkg)) throw ProfileException("Bad package \"$pkg\" in vendorPackages")
        }
        val canRelay = root.obj("canRelay")?.let(::relayOf)
        if (canRelay != null && "can" !in outputs) throw ProfileException("canRelay without a \"can\" output")
        if (vendorPackages.size > 8) throw ProfileException("vendorPackages: 8 at most")
        val beatMs = root.int("beatMs") ?: 0
        if (beatMs != 0 && beatMs !in 100..60_000) throw ProfileException("beatMs: 100 to 60000 (or 0)")
        if (beatMs > 0 && "beat" !in outputs) throw ProfileException("beatMs without a \"beat\" output")
        val b = root.obj("board")
        val chip = b?.str("audioChip")?.lowercase()?.takeIf { it.isNotBlank() }
        val tableId = b?.str("audioTable")?.takeIf { it.isNotBlank() }
        if (tableId != null && AudioTables.byId(tableId) == null) {
            throw ProfileException("Unknown board.audioTable \"$tableId\" (known: ${AudioTables.ALL.joinToString { it.id }})")
        }
        // Profiles written before the tables: the chip's name meant the table of its boards.
        val table = tableId ?: if (b != null && "audioTable" !in b) AudioTables.legacy(chip)?.id else null
        val board =
            BoardSpec(
                reverseGpio = b?.int("reverseGpio"),
                turnLeftGpio = b?.int("turnLeftGpio"),
                turnRightGpio = b?.int("turnRightGpio"),
                backlightGpio = b?.int("backlightGpio"),
                ampMuteGpio = b?.int("ampMuteGpio"),
                antennaGpio = b?.int("antennaGpio"),
                usbHubResetGpio = b?.int("usbHubResetGpio"),
                audioTable = table,
                audioChip = chip.takeIf { table == null },
                audioBus = b?.int("audioBus"),
                audioAddress = b?.str("audioAddress")?.let { hexByte(it, "board.audioAddress") },
                audioAndroidInput = b?.int("audioAndroidInput"),
                audioAuxInput = b?.int("audioAuxInput"),
            )
        if (board.audioChip != null && board.audioChip !in BoardSpec.AUDIO_CHIPS) throw ProfileException("Unsupported audio chip ${board.audioChip}")
        if (board.audioChip == "tm2313") {
            for ((name, v) in listOf("audioAndroidInput" to board.audioAndroidInput, "audioAuxInput" to board.audioAuxInput)) {
                if (v != null && v !in 0..2) throw ProfileException("board.$name: 0 to 2 for a TM2313 (stereo inputs 1 to 3)")
            }
        }
        return McuProfile(
            id = id,
            name = root.str("name")?.ifBlank { null } ?: id,
            description = root.str("description").orEmpty(),
            serial = SerialConfig(port, serial.int("baud") ?: DEFAULT_BAUD),
            frame = frame,
            ack = ack,
            inputs = inputs,
            outputs = outputs,
            board = board,
            beatMs = beatMs,
            vendorPackages = vendorPackages,
            commands = commands,
            engine = engine,
            serialVariants = variants,
            canRelay = canRelay,
            notes = root.str("notes").orEmpty().take(4000),
        )
    }

    private fun variantOf(e: JsonElement): SerialVariant {
        val o = e as? JsonObject ?: throw ProfileException("serial.variants: objects { prop, equals or matches, port, baud }")
        val v = SerialVariant(o.str("prop") ?: "", o.str("equals"), o.str("matches"), o.str("port"), o.int("baud"))
        if (!Regex("[A-Za-z0-9._-]{1,90}").matches(v.prop)) throw ProfileException("serial.variants: bad property \"${v.prop}\"")
        if ((v.equals == null) == (v.matches == null)) throw ProfileException("serial.variants: one of equals, matches")
        if (v.port == null && v.baud == null) throw ProfileException("serial.variants: a port or a baud")
        if (v.port != null && !PORT.matches(v.port)) throw ProfileException("serial.variants: bad port \"${v.port}\"")
        if (v.matches != null && (v.matches.length > 200 || runCatching { Regex(v.matches) }.isFailure)) {
            throw ProfileException("serial.variants: bad regex \"${v.matches}\"")
        }
        return v
    }

    private fun relayOf(o: JsonObject): CanRelaySpec {
        val bauds = (o["bauds"] as? JsonArray)?.map { it.jsonPrimitive.intOrNull ?: 0 }.orEmpty()
        if (bauds.isEmpty() || bauds.size > 16 || bauds.any { it !in 1200..921600 }) throw ProfileException("canRelay.bauds: 1 to 16 speeds")
        val speed = o.str("speed") ?: throw ProfileException("Missing canRelay.speed")
        try {
            template(speed, emptyMap(), ByteArray(0))
        } catch (e: Exception) {
            throw ProfileException("Bad canRelay.speed: ${e.message}")
        }
        return CanRelaySpec(bauds, speed)
    }

    private fun validate(f: FrameSpec) {
        if (f.header.isEmpty()) throw ProfileException("frame.header is empty")
        if (f.lengthOffset < f.header.size ||
            f.cmdOffset < f.header.size
        ) {
            throw ProfileException("Length and command must come after the header")
        }
        if (f.lengthBytes !in 1..2) throw ProfileException("frame.lengthBytes: 1 or 2")
        if (f.cmdOffset in f.lengthOffset..f.lengthEnd) throw ProfileException("Length and command at the same offset")
        if (f.maxData !in 1..1024) throw ProfileException("frame.maxData out of 1..1024")
        if (f.txHeader != null && f.txHeader.size != f.header.size) throw ProfileException("frame.txHeader: same size as frame.header")
        val prefix = f.prefix
        for (at in f.fixed.keys) {
            if (at < f.header.size || at >= prefix || at in f.lengthOffset..f.lengthEnd || at == f.cmdOffset) {
                throw ProfileException("frame.fixed: offset $at must be between the header and the data, not the length or the command")
            }
        }
        if (f.trailer.size > 4) throw ProfileException("frame.trailer: 4 bytes at most")
    }

    /** `"EE FA"`, `"eefa"`, `"0xEE 0xFA"` → bytes. */
    fun parseHex(text: String): List<Int> {
        val clean = text.replace("0x", "", ignoreCase = true).replace(",", " ").replace(" ", "")
        if (clean.length % 2 != 0 ||
            !clean.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
        ) {
            throw ProfileException("Bad hex \"$text\"")
        }
        return List(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16) }
    }

    /**
     * Template → frame. Tokens are hex bytes or placeholders; `{data}` expands to [data] bytes, the others to one
     * byte from [values]. The first byte is the command.
     */
    fun template(
        text: String,
        values: Map<String, Int>,
        data: ByteArray,
    ): McuFrame {
        val bytes = ArrayList<Int>()
        for (token in text.trim().split(Regex("\\s+"))) {
            when {
                token == "{data}" -> data.forEach { bytes += it.toInt() and 0xFF }
                token.startsWith("{") && token.endsWith("}") -> bytes += (values[token.substring(1, token.length - 1)] ?: 0) and 0xFF
                else -> bytes += parseHex(token).also { if (it.size != 1) throw ProfileException("Bad byte \"$token\"") }[0]
            }
        }
        if (bytes.isEmpty()) throw ProfileException("Empty template")
        return McuFrame(bytes[0], ByteArray(bytes.size - 1) { bytes[it + 1].toByte() })
    }

    private fun hex(v: Int) = "%02X".format(v and 0xFF)

    private fun hex(v: List<Int>) = v.joinToString(" ") { hex(it) }

    private fun hexByte(
        s: String,
        what: String,
    ): Int = parseHex(s).singleOrNull() ?: throw ProfileException("$what: one byte expected, got \"$s\"")

    private inline fun <reified E : Enum<E>> enumOf(
        s: String,
        what: String,
    ): E =
        enumValues<E>().firstOrNull { it.name.equals(s, ignoreCase = true) }
            ?: throw ProfileException("$what: unknown \"$s\" (${enumValues<E>().joinToString { it.name.lowercase() }})")

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject

    private fun kotlinx.serialization.json.JsonObjectBuilder.putNullable(
        k: String,
        v: Int?,
    ) {
        if (v == null) put(k, JsonNull) else put(k, v)
    }
}

/** Generic engine: a [McuProfile] alone. */
class ProfileProtocol(
    val profile: McuProfile,
) : McuProtocol {
    override val id get() = profile.id
    override val name get() = profile.name
    override val serial get() = profile.serial
    override val ackTimeoutMs get() = profile.ack?.timeoutMs ?: 500
    override val maxTries get() = profile.ack?.tries ?: 1

    private val f = profile.frame

    /** Fixed bytes before the data: header, length and command. */
    private val prefix = f.prefix

    /** Checksum byte count (0 or 1). */
    private val cs = if (f.checksum == ChecksumType.NONE) 0 else 1

    /** Bytes after the checksum. */
    private val tail = f.trailer.size

    override fun encode(frame: McuFrame): ByteArray {
        require(frame.data.size <= f.maxData) { "MCU frame data too long: ${frame.data.size}" }
        val total = prefix + frame.data.size + cs + tail
        val out = ByteArray(total)
        (f.txHeader ?: f.header).forEachIndexed { i, b -> out[i] = b.toByte() }
        f.fixed.forEach { (at, b) -> out[at] = b.toByte() }
        val len = lengthValue(frame.data.size, total) + f.lengthAdd
        for (i in 0 until f.lengthBytes) out[f.lengthEnd - i] = (len shr (8 * i)).toByte()
        out[f.cmdOffset] = frame.cmd.toByte()
        frame.data.copyInto(out, prefix)
        val csAt = total - tail - 1
        if (cs == 1) out[csAt] = checksum(out, csAt).toByte()
        f.trailer.forEachIndexed { i, b -> out[total - tail + i] = b.toByte() }
        return out
    }

    private fun lengthValue(
        dataSize: Int,
        total: Int,
    ): Int =
        when (f.lengthCounts) {
            LengthCounts.DATA -> dataSize
            LengthCounts.CMD_DATA -> dataSize + 1
            LengthCounts.FRAME -> total
            LengthCounts.AFTER_LENGTH -> total - f.lengthEnd - 1
        }

    /** Total frame size announced by the length field [len], or -1 when impossible. */
    internal fun totalFromLength(len: Int): Int {
        val v = len - f.lengthAdd
        val total =
            when (f.lengthCounts) {
                LengthCounts.DATA -> prefix + v + cs + tail
                LengthCounts.CMD_DATA -> prefix + v - 1 + cs + tail
                LengthCounts.FRAME -> v
                LengthCounts.AFTER_LENGTH -> v + f.lengthEnd + 1
            }
        val data = total - prefix - cs - tail
        return if (data < 0 || data > f.maxData) -1 else total
    }

    internal fun checksum(
        bytes: ByteArray,
        end: Int,
    ): Int {
        var acc = 0
        for (i in f.checksumFrom until end) {
            val b = bytes[i].toInt() and 0xFF
            acc = if (f.checksum == ChecksumType.XOR8) acc xor b else acc + b
        }
        val base =
            when (f.checksum) {
                ChecksumType.TWOS8 -> -acc
                else -> acc
            }
        return (base + f.checksumAdjust) and 0xFF
    }

    override fun newParser(onFrame: (McuFrame) -> Unit): FrameParser = Parser(onFrame)

    private inner class Parser(
        private val onFrame: (McuFrame) -> Unit,
    ) : FrameParser {
        private val buf = ByteArray(prefix + f.maxData + 1 + tail)
        private var pos = 0
        private var expected = -1

        override var errors = 0
            private set

        override fun reset() {
            pos = 0
            expected = -1
        }

        override fun feed(
            bytes: ByteArray,
            offset: Int,
            length: Int,
        ) {
            for (i in offset until offset + length) push(bytes[i].toInt() and 0xFF)
        }

        private fun push(b: Int) {
            if (pos < f.header.size) {
                if (b == f.header[pos]) {
                    buf[pos++] = b.toByte()
                } else {
                    reset()
                    if (b == f.header[0]) buf[pos++] = b.toByte()
                }
                return
            }
            buf[pos++] = b.toByte()
            if (pos == f.lengthEnd + 1) {
                var len = 0
                for (i in f.lengthOffset..f.lengthEnd) len = (len shl 8) or (buf[i].toInt() and 0xFF)
                expected = totalFromLength(len)
                if (expected < prefix || expected > buf.size) {
                    errors++
                    resync()
                    return
                }
            }
            if (expected > 0 && pos == expected) complete()
        }

        private fun complete() {
            val len = pos
            val dataEnd = len - tail - cs
            val trailerOk = f.trailer.indices.all { (buf[len - tail + it].toInt() and 0xFF) == f.trailer[it] }
            val ok = trailerOk && (cs == 0 || (buf[dataEnd].toInt() and 0xFF) == checksum(buf, dataEnd))
            if (ok) {
                onFrame(McuFrame(buf[f.cmdOffset].toInt() and 0xFF, buf.copyOfRange(prefix, dataEnd)))
                reset()
            } else {
                errors++
                resync()
            }
        }

        /** Looks for a new header inside the rejected bytes. */
        private fun resync() {
            val rest = buf.copyOfRange(1, pos)
            reset()
            for (x in rest) push(x.toInt() and 0xFF)
        }
    }

    override fun ackedCommand(frame: McuFrame): Int? {
        val a = profile.ack ?: return null
        if (frame.cmd != a.cmd || frame.data.size <= a.ackedByte) return null
        return frame.u(a.ackedByte)
    }

    override fun needsAck(frame: McuFrame) = profile.ack?.needs?.contains(frame.cmd) == true

    override fun decode(frame: McuFrame): McuEvent {
        if (ackedCommand(frame) != null) return McuEvent.Ack(ackedCommand(frame)!!)
        for (i in profile.inputs) {
            if (!i.matches(frame) || (i.signal == Signal.CAN && i.byte < 0)) continue
            val event = toEvent(i, frame) ?: continue
            return event
        }
        return McuEvent.Other(frame)
    }

    private fun InputSpec.matches(frame: McuFrame): Boolean =
        cmd == frame.cmd && match.none { (idx, v) -> idx >= frame.data.size || frame.u(idx) != v }

    override fun canCopy(frame: McuFrame): ByteArray? =
        if (profile.inputs.any { it.signal == Signal.CAN && it.byte < 0 && it.matches(frame) }) encode(frame) else null

    private fun toEvent(
        i: InputSpec,
        frame: McuFrame,
    ): McuEvent? {
        val n = frame.data.size

        fun bool(): Boolean? = if (i.byte < n) ((frame.u(i.byte) and i.mask) != 0) != i.invert else null

        fun field(k: String): Int? = i.fields[k]?.let { if (it < n) frame.u(it) else null }
        return when (i.signal) {
            Signal.ACC -> {
                bool()?.let { McuEvent.Acc(it) }
            }

            Signal.HANDBRAKE -> {
                bool()?.let { McuEvent.Handbrake(it) }
            }

            Signal.HEADLIGHT -> {
                bool()?.let { McuEvent.Headlight(it) }
            }

            Signal.BACKLIGHT -> {
                bool()?.let { McuEvent.Backlight(it) }
            }

            Signal.REVERSE -> {
                bool()?.let { McuEvent.Reverse(it) }
            }

            Signal.VERSION -> {
                McuEvent.Version(String(frame.data.copyOfRange(i.byte.coerceAtMost(n), n), Charsets.US_ASCII).trim { it <= ' ' })
            }

            Signal.CAN -> {
                McuEvent.Can(frame.data.copyOfRange(i.byte.coerceAtMost(n), n))
            }

            Signal.KEY -> {
                if (i.byte + 1 <
                    n
                ) {
                    McuEvent.Key(frame.u(i.byte), IntArray(n - i.byte - 1) { frame.u(i.byte + 1 + it) }, false)
                } else {
                    null
                }
            }

            Signal.DATE -> {
                val year = field("year")?.let { 2000 + it } ?: field("yearHi")?.let { hi -> field("yearLo")?.let { hi * 100 + it } }
                val month = field("month")
                val day = field("day")
                if (year != null && month != null && day != null) McuEvent.Date(year, month, day) else null
            }

            Signal.TIME -> {
                val h = field("hour")
                val m = field("minute")
                val s = field("second") ?: 0
                if (h != null && m != null) McuEvent.Time(h, m, s) else null
            }
        }
    }

    private fun out(
        key: String,
        values: Map<String, Int> = emptyMap(),
        data: ByteArray = ByteArray(0),
    ): McuFrame? = profile.outputs[key]?.let { McuProfiles.template(it, values, data) }

    private fun variant(prop: (String) -> String?) = profile.serialVariants.firstOrNull { it.applies(prop(it.prop)) }

    override fun serialFor(prop: (String) -> String?): SerialConfig =
        variant(prop)?.let { SerialConfig(it.port ?: serial.port, it.baud ?: serial.baud) } ?: serial

    override fun serialDecided(prop: (String) -> String?): Boolean = variant(prop)?.baud != null

    override fun pcReady() = out("pcReady")

    override fun mute(on: Boolean) = out(if (on) "muteOn" else "muteOff")

    override fun externalAmp(on: Boolean) = out(if (on) "ampOn" else "ampOff")

    override fun antenna(on: Boolean) = out(if (on) "antennaOn" else "antennaOff")

    /**
     * Every clock placeholder, from the system clock, for an output that sets the date and the time in one frame
     * (KSW): the values given to [date] and [time] replace them, the date given last is kept for [time].
     */
    private fun clock(): Map<String, Int> {
        val t = java.time.LocalDateTime.now()
        return mapOf(
            "yearHi" to t.year / 100,
            "yearLo" to t.year % 100,
            "month" to t.monthValue,
            "day" to t.dayOfMonth,
            "hour" to t.hour,
            "minute" to t.minute,
            "second" to t.second,
        )
    }

    @Volatile
    private var lastDate: Map<String, Int> = emptyMap()

    override fun date(
        year: Int,
        month: Int,
        day: Int,
    ): McuFrame? {
        lastDate = mapOf("yearHi" to year / 100, "yearLo" to year % 100, "month" to month, "day" to day)
        return out("date", clock() + lastDate)
    }

    override fun time(
        hour: Int,
        minute: Int,
        second: Int,
    ) = out("time", clock() + lastDate + mapOf("hour" to hour, "minute" to minute, "second" to second))

    override fun beat() = out("beat")

    override val beatMs: Long get() = profile.beatMs.toLong()

    /** The profile's command [name] as a frame, null when it has none. */
    fun command(name: String): McuFrame? = profile.commands[name]?.let { McuProfiles.template(it, emptyMap(), ByteArray(0)) }

    override fun canData(bytes: ByteArray) = out("can", data = bytes)

    override val canBauds: List<Int>? get() = profile.canRelay?.bauds

    override fun canSpeed(baud: Int): McuFrame? {
        val r = profile.canRelay ?: return null
        val i = r.bauds.indexOf(baud)
        return if (i < 0) null else McuProfiles.template(r.speed, mapOf("index" to i), ByteArray(0))
    }

    override fun frontLed(
        red: Int,
        green: Int,
        blue: Int,
        mode: Int,
    ) = out(
        "frontLed",
        mapOf("red" to red.coerceIn(0, 99), "green" to green.coerceIn(0, 99), "blue" to blue.coerceIn(0, 99), "mode" to mode),
    )

    override fun frontPwm(
        channel: Int,
        percent: Int,
    ) = out(if (channel == 2) "frontPwm2" else "frontPwm1", mapOf("percent" to percent.coerceIn(5, 100)))

    override fun queryClock() = out("queryClock")

    override val readsClock: Boolean get() = "queryClock" in profile.outputs || profile.inputs.any { it.signal == Signal.TIME }

    override fun watchdogOff() = out("watchdogOff")

    override fun resetSoc() = out("resetSoc")

    override fun sleepTimer(units: Int) = out("sleepTimer", mapOf("units" to units.coerceIn(0, 255)))

    override val audioOnMcu: Boolean get() = "volume" in profile.outputs

    /** `{level}`: the service's level as is (a profile with another scale says so in its own driver). */
    override fun volume(
        level: Int,
        max: Int,
    ) = out("volume", mapOf("level" to level.coerceIn(0, 255)))
}
