package org.librehu.core.can

/**
 * The firmware version a Hiworld CAN box reports in its `F0` message, e.g. `AA 55 11 F0 H1N4JPF20A-220524 CS`: the data
 * is the version as ASCII (`<family><car code>-<YYMMDD>`), the same string as the head unit's own "Version Info" screen.
 *
 * Only the two Hiworld framings ([CanBoxFamilies.HIWORLD], [CanBoxFamilies.HIWORLD_AA55]) are read: a Raise-type box
 * uses `F0` for a one-byte answer of its own (see `box_answers` of the Raise box types), not for a version.
 */
object BoxVersion {
    /** The message that carries the version. */
    const val CMD = 0xF0

    /** Longest version accepted (the longest seen, `H1H2JP063A-231006`, is 17). */
    private const val MAX_LENGTH = 32

    /** True for the box families whose `F0` message is the version. */
    fun isHiworld(family: CanBoxFamily): Boolean = family.id == CanBoxFamilies.HIWORLD.id || family.id == CanBoxFamilies.HIWORLD_AA55.id

    /** The version in [f] when it is the version message of a [family] box with a good checksum, else null. */
    fun of(
        family: CanBoxFamily,
        f: CanboxFrame,
    ): String? = if (f.cmd == CMD && f.checksumOk && isHiworld(family)) parse(f.data) else null

    /**
     * The text of [data]: printable ASCII up to the first 0x00, trimmed. Null when it is empty, longer than [MAX_LENGTH],
     * has no letter or digit, or holds any other byte (it is then not a version).
     */
    fun parse(data: ByteArray): String? {
        val nul = data.indexOf(0.toByte())
        val end = if (nul < 0) data.size else nul
        if (end == 0 || end > MAX_LENGTH) return null
        for (i in 0 until end) if ((data[i].toInt() and 0xFF) !in 0x20..0x7E) return null
        val text = String(data, 0, end, Charsets.US_ASCII).trim()
        return text.takeIf { t -> t.any { it.isLetterOrDigit() } }
    }
}
