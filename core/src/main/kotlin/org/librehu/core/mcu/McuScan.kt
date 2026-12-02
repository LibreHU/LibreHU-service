package org.librehu.core.mcu

/**
 * Passive check of what was read on a serial port: how many valid frames of [protocol] came out of it, and how much
 * did not parse. Used to tell the right speed (and port) of an MCU apart without writing a byte: at a wrong speed the
 * bytes are noise, no header with a right checksum survives.
 */
object McuScan {
    data class Result(
        val frames: Int,
        val errors: Int,
        val bytes: Int,
    ) {
        /** At least two valid frames and more frames than errors: this is the MCU's speed. */
        val convincing: Boolean get() = frames >= 2 && frames > errors
    }

    fun score(
        protocol: McuProtocol,
        bytes: ByteArray,
    ): Result {
        var frames = 0
        val parser = protocol.newParser { frames++ }
        parser.feed(bytes)
        return Result(frames, parser.errors, bytes.size)
    }

    /**
     * Best of the [results] (speed → what was read at it): the convincing one with the most frames, null when none is
     * (a silent MCU, or another protocol): the caller keeps its default speed then.
     */
    fun best(results: Map<Int, Result>): Int? =
        results.entries
            .filter { it.value.convincing }
            .maxWithOrNull(compareBy<Map.Entry<Int, Result>> { it.value.frames }.thenBy { -it.value.errors })
            ?.key
}
