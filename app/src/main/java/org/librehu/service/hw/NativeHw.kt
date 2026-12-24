package org.librehu.service.hw

import org.librehu.core.audio.RegisterWriter
import org.librehu.core.mcu.SerialChannel
import org.librehu.core.unit.Gpio
import java.io.IOException

/** JNI bindings of `librehu_hw.c`. Negative results are `-errno`. */
object NativeHw {
    init {
        System.loadLibrary("librehu_hw")
    }

    @JvmStatic external fun serialOpen(
        path: String,
        baud: Int,
    ): Int

    @JvmStatic external fun read(
        fd: Int,
        buffer: ByteArray,
        timeoutMs: Int,
    ): Int

    @JvmStatic external fun write(
        fd: Int,
        data: ByteArray,
    ): Int

    @JvmStatic external fun close(fd: Int)

    @JvmStatic external fun gpioSet(
        gpio: Int,
        high: Boolean,
    ): Int

    @JvmStatic external fun gpioRead(gpio: Int): Int

    @JvmStatic external fun i2cOpen(
        bus: Int,
        address: Int,
    ): Int

    @JvmStatic external fun i2cWriteReg(
        fd: Int,
        address: Int,
        register: Int,
        value: Int,
    ): Int

    /** Writes [data] then reads [readLen] bytes (0 = write only); null on error. */
    @JvmStatic external fun i2cTransfer(
        fd: Int,
        address: Int,
        data: ByteArray,
        readLen: Int,
    ): ByteArray?

    /** 16-bit select address then [data] (at most 64 bytes). */
    @JvmStatic external fun i2cWriteBlock(
        fd: Int,
        address: Int,
        register: Int,
        data: ByteArray,
    ): Int

    /** Value at a MetaZone address of an AC8227L (0 to 0xFFFFFFFF), 32-bit process and root only. */
    @JvmStatic external fun mtzRead(address: Int): Long

    /** Writes a value in the MetaZone of an AC8227L and saves it to the eMMC. */
    @JvmStatic external fun mtzWrite(
        address: Int,
        value: Int,
    ): Int
}

/** A serial port that did not open, with the system's reason ([errno]). */
class PortException(
    val errno: Int,
    message: String,
) : IOException(message)

/** MCU serial port (`/dev/ttyS1`, 115200 8N1). */
class TtySerialChannel private constructor(
    private val fd: Int,
) : SerialChannel {
    @Volatile
    private var closed = false

    override fun read(
        buffer: ByteArray,
        timeoutMs: Int,
    ): Int {
        if (closed) return -1
        val n = NativeHw.read(fd, buffer, timeoutMs)
        if (n < 0) throw IOException("read: errno ${-n}")
        return n
    }

    override fun write(bytes: ByteArray) {
        val n = NativeHw.write(fd, bytes)
        if (n < 0) throw IOException("write: errno ${-n}")
    }

    override fun close() {
        if (!closed) {
            closed = true
            NativeHw.close(fd)
        }
    }

    companion object {
        const val MCU_PORT = "/dev/ttyS1"
        const val MCU_BAUD = 115200

        fun open(
            path: String = MCU_PORT,
            baud: Int = MCU_BAUD,
        ): TtySerialChannel {
            val fd = NativeHw.serialOpen(path, baud)
            if (fd < 0) throw PortException(-fd, "open $path: errno ${-fd}")
            return TtySerialChannel(fd)
        }
    }
}

/** SoC GPIOs through `/dev/gpios_ioctl`. */
object SocGpio : Gpio {
    override fun set(
        gpio: Int,
        high: Boolean,
    ): Boolean = NativeHw.gpioSet(gpio, high) == 0

    override fun read(gpio: Int): Int = NativeHw.gpioRead(gpio).let { if (it < 0) -1 else it }
}

/** One I2C device driven with raw transfers (AKM AK7604). */
class I2cRawDevice private constructor(
    private val fd: Int,
    private val address: Int,
) : org.librehu.core.audio.Ak7604.Bus {
    override fun write(data: ByteArray): Boolean = NativeHw.i2cTransfer(fd, address, data, 0) != null

    override fun read(
        command: ByteArray,
        length: Int,
    ): ByteArray? = NativeHw.i2cTransfer(fd, address, command, length)

    companion object {
        fun open(
            bus: Int,
            address: Int,
        ): I2cRawDevice {
            val fd = NativeHw.i2cOpen(bus, address)
            if (fd < 0) throw IOException("open /dev/i2c-$bus @0x${address.toString(16)}: errno ${-fd}")
            return I2cRawDevice(fd, address)
        }
    }
}

/** One I2C device with 16-bit select addresses (ROHM BU32107). */
class I2cBlockDevice private constructor(
    private val fd: Int,
    private val address: Int,
) : org.librehu.core.audio.BlockWriter,
    org.librehu.core.audio.BlockReader {
    override fun write(
        address: Int,
        data: ByteArray,
    ): Boolean = NativeHw.i2cWriteBlock(fd, this.address, address, data) == 0

    override fun read(
        command: ByteArray,
        length: Int,
    ): ByteArray? = NativeHw.i2cTransfer(fd, address, command, length)

    companion object {
        fun open(
            bus: Int,
            address: Int,
        ): I2cBlockDevice {
            val fd = NativeHw.i2cOpen(bus, address)
            if (fd < 0) throw IOException("open /dev/i2c-$bus @0x${address.toString(16)}: errno ${-fd}")
            return I2cBlockDevice(fd, address)
        }
    }
}

/** One I2C device. */
class I2cDevice private constructor(
    private val fd: Int,
    private val address: Int,
) : RegisterWriter {
    override fun write(
        register: Int,
        value: Int,
    ): Boolean = NativeHw.i2cWriteReg(fd, address, register, value) == 0

    companion object {
        fun open(
            bus: Int,
            address: Int,
        ): I2cDevice {
            val fd = NativeHw.i2cOpen(bus, address)
            if (fd < 0) throw IOException("open /dev/i2c-$bus @0x${address.toString(16)}: errno ${-fd}")
            return I2cDevice(fd, address)
        }
    }
}
