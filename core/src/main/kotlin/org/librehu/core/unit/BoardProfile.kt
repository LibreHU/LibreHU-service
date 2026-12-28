package org.librehu.core.unit

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.librehu.core.Resources
import org.librehu.core.audio.Ak7604
import org.librehu.core.audio.Bd37534
import org.librehu.core.audio.Bu32107
import org.librehu.core.audio.Tm2313
import org.librehu.core.mcu.BoardSpec
import org.librehu.core.platform.Fingerprints
import java.io.File

/** Sound processors LibreHU has a driver for. */
enum class AudioChip(
    val label: String,
    /** I2C address of the chip itself (7 bits). */
    val address: Int,
) {
    BD37534("ROHM BD37534", Bd37534.I2C_ADDRESS),
    BU32107("ROHM BU32107", Bu32107.I2C_ADDRESS),
    AK7604("AKM AK7604", Ak7604.I2C_ADDRESS),
    TM2313("Titan Micro TM2313", Tm2313.I2C_ADDRESS),
    ;

    /** Its name in the data files. */
    val key: String get() = name.lowercase()

    companion object {
        fun of(key: String?): AudioChip? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Audio wiring of one board, as the maker's service sets it for that board (see the notes of the board tables,
 * [AudioTables]).
 *
 * Inputs are the sound processor's physical inputs; gains in dB are the maker's `initAudioInputChannelGain` values for
 * them; [subBaseDb] its `setSubWooferBaseValue`; [iviConfigSection] the section of the maker's configuration file it
 * reads the per-source pre-volumes from.
 */
data class BoardProfile(
    /** Board id as the kernel shows it (`A0_AN`...), null when unknown. */
    val boardId: String?,
    /** The maker's class for this board (for diagnostics). */
    val platform: String,
    /** Null when the board has no sound processor. */
    val chip: AudioChip?,
    val i2cBus: Int,
    val address: Int = chip?.address ?: 0,
    /** -1: none. */
    val resetGpio: Int = -1,
    val androidInput: Int = 0,
    val radioInput: Int = 0,
    val auxInput: Int = 0,
    val avInput: Int = 0,
    val androidGainDb: Int = 0,
    val radioGainDb: Int = 0,
    val auxGainDb: Int = 0,
    val avGainDb: Int = 0,
    val subBaseDb: Int? = null,
    val iviConfigSection: String? = null,
    /** Tuner told by the board id: "T", "W" or null (no tuner chip, the SoC's FM). */
    val tuner: String? = null,
    /** False when the service knows the chip but does not drive it on this board. */
    val driven: Boolean = chip != null,
) {
    /** The board id was read and is in the kernel's table (else defaults of the most common board). */
    val known: Boolean get() = boardId != null

    companion object {
        /**
         * A head unit whose MCU profile names no sound processor: nothing to drive. Without it, the defaults of another
         * board made the volume keys turn a chip that is not there instead of Android's volume.
         */
        val NONE = BoardProfile(boardId = null, platform = "none", chip = null, i2cBus = -1)
    }
}

/**
 * Sound boards of one family of head units, told apart by the board id: `resources/org/librehu/core/audio/<id>.json`
 * (docs/mcu-profiles.md), named by `board.audioTable` of the MCU profile.
 */
class AudioTable internal constructor(
    val id: String,
    val name: String,
    /** `audioChip` that MCU profiles written before the tables used for this one. */
    val legacyChip: String?,
    /** I2C bus of the sound processor, unless the MCU profile or the board gives another one. */
    val bus: Int,
    private val unreadable: Set<String>,
    private val tuners: Map<String, Regex>,
    internal val boards: List<Board>,
) {
    /** One line: applies to the ids that match [id] (null: any, an unknown one included), if its chip answers when [ifAnswers]. */
    internal class Board(
        val id: Regex?,
        val ifAnswers: Boolean,
        val bus: Int?,
        val wiring: BoardProfile,
    )

    /** The board of the raw id [raw]: the first line that applies. [answers] is asked only by a line with `ifAnswers`. */
    fun resolve(
        raw: String?,
        spec: BoardSpec = BoardSpec(),
        answers: (AudioChip, Int) -> Boolean,
    ): BoardProfile {
        val known = raw?.trim()?.takeIf { it.length >= MIN_ID && it !in unreadable }

        fun bus(b: Board) = b.bus ?: spec.audioBus ?: bus
        val b =
            boards.first { b ->
                (b.id == null || (known != null && b.id.matches(known))) && (!b.ifAnswers || answers(b.wiring.chip!!, bus(b)))
            }
        return b.wiring.copy(
            boardId = known,
            i2cBus = bus(b),
            address = spec.audioAddress?.takeIf { b.wiring.chip == AudioChip.BD37534 } ?: b.wiring.address,
            tuner = known?.let { k -> tuners.entries.firstOrNull { it.value.matches(k) }?.key },
        )
    }

    private companion object {
        const val MIN_ID = 4
    }
}

object AudioTables {
    private const val FORMAT = "librehu-audio-boards"

    /** One file per table, in the order of `audio/index.json`. */
    val ALL: List<AudioTable> by lazy { Resources.index("audio").map { id -> parse(Resources.text("audio/$id.json")).also { check(it.id == id) { "Sound boards $id.json holds ${it.id}" } } } }

    fun byId(id: String?): AudioTable? = ALL.firstOrNull { it.id == id }

    /** The table an older MCU profile meant by naming [chip]. */
    fun legacy(chip: String?): AudioTable? = chip?.let { c -> ALL.firstOrNull { it.legacyChip == c } }

    /**
     * The sound board of this head unit: from the table of the MCU profile, the chip it names, or [BoardProfile.NONE].
     * [answers]: whether a chip acknowledges on a bus.
     */
    fun resolve(
        spec: BoardSpec,
        boardId: String?,
        answers: (AudioChip, Int) -> Boolean,
    ): BoardProfile {
        byId(spec.audioTable)?.let { return it.resolve(boardId, spec, answers) }
        val chip = AudioChip.of(spec.audioChip) ?: return BoardProfile.NONE
        // Without a table: the wiring the most boards have with this chip, and what the profile gives.
        val usual = ALL.firstNotNullOfOrNull { t -> t.boards.lastOrNull { it.wiring.chip == chip }?.let { t to it.wiring } }
        val wiring = usual?.second ?: BoardProfile(null, "", chip, 0)
        return wiring.copy(
            platform = "${chip.label} (MCU profile)",
            i2cBus = spec.audioBus ?: usual?.first?.bus ?: 0,
            address = spec.audioAddress ?: chip.address,
            androidInput = spec.audioAndroidInput ?: wiring.androidInput,
            radioInput = spec.audioAndroidInput ?: wiring.radioInput,
            auxInput = spec.audioAuxInput ?: wiring.auxInput,
            avInput = spec.audioAuxInput ?: wiring.avInput,
        )
    }

    private fun parse(text: String): AudioTable {
        val o = Json.parseToJsonElement(text).jsonObject
        check(o.text("format") == FORMAT && o.number("version") == 1) { "Not a $FORMAT" }
        val templates = o["templates"]!!.jsonObject
        val boards =
            o["boards"]!!.jsonArray.map { e ->
                val b = e.jsonObject
                val f = JsonObject(templates[b.text("use")]!!.jsonObject + b)
                f.keys.firstOrNull { it !in KEYS }?.let { error("Sound boards: unknown key $it") }
                val chip = f.text("chip")?.let { AudioChip.of(it) ?: error("Sound boards: unknown chip $it") }
                AudioTable.Board(
                    id = f.text("id")?.let { Regex(it, RegexOption.DOT_MATCHES_ALL) },
                    ifAnswers = f["ifAnswers"]?.jsonPrimitive?.boolean ?: false,
                    bus = f.number("bus"),
                    wiring =
                        BoardProfile(
                            boardId = null,
                            platform = f.text("platform")!!,
                            chip = chip,
                            i2cBus = -1,
                            resetGpio = f.number("resetGpio")!!,
                            androidInput = f.number("androidInput")!!,
                            radioInput = f.number("radioInput")!!,
                            auxInput = f.number("auxInput")!!,
                            avInput = f.number("avInput")!!,
                            androidGainDb = f.number("androidGainDb")!!,
                            radioGainDb = f.number("radioGainDb")!!,
                            auxGainDb = f.number("auxGainDb")!!,
                            avGainDb = f.number("avGainDb")!!,
                            subBaseDb = f.number("subBaseDb"),
                            iviConfigSection = f.text("configSection"),
                            driven = chip != null && f["driven"]?.jsonPrimitive?.boolean ?: true,
                        ),
                )
            }
        check(boards.last().let { it.id == null && !it.ifAnswers }) { "Sound boards: the last line must fit any board" }
        check(boards.none { it.ifAnswers && it.wiring.chip == null }) { "Sound boards: ifAnswers without a chip" }
        return AudioTable(
            id = o.text("id")!!,
            name = o.text("name")!!,
            legacyChip = o.text("legacyChip"),
            bus = o.number("bus")!!,
            unreadable = o["unreadable"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet(),
            tuners = o["tuners"]!!.jsonObject.mapValues { Regex(it.value.jsonPrimitive.content, RegexOption.DOT_MATCHES_ALL) },
            boards = boards,
        )
    }

    private val KEYS =
        setOf("id", "ifAnswers", "use", "platform", "chip", "driven", "bus", "resetGpio", "androidInput", "radioInput") +
            setOf("auxInput", "avInput", "androidGainDb", "radioGainDb", "auxGainDb", "avGainDb", "subBaseDb", "configSection")

    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun JsonObject.number(k: String): Int? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.int
}

/** The board id some makers' kernels show, and its raw value: files of [Fingerprints]. */
object BoardIds {
    /** Null when no file shows it (older kernel) or it says NULL. */
    fun read(files: List<String> = Fingerprints.BOARD_ID_FILES): String? = first(files)?.takeIf { it != "NULL" }

    /** Raw values of the channels the id is read from, for a board missing from the kernel's table; null when unreadable. */
    fun readRaw(files: List<String> = Fingerprints.BOARD_ADC_FILES): String? = first(files)

    private fun first(files: List<String>): String? =
        files.firstNotNullOfOrNull { f -> runCatching { File(f).readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() } }
}
