package org.librehu.service.atc

import android.os.Looper
import com.mediatek.galleryfeature.pq.filter.Filter
import org.librehu.core.platform.BootCounterSpec
import org.librehu.core.unit.BootCounter
import org.librehu.core.unit.Mtz
import org.librehu.service.hw.NativeHw
import java.io.File
import java.io.IOException

/**
 * Runs as root in its own process (`CLASSPATH=<LibreHU apk> app_process / org.librehu.service.atc.AtcHelper …`, see
 * [AtcTools]): calls Autochips' framework (`/system/framework/autochips.jar`, on the boot class path) where the app's
 * SELinux domain cannot reach the metazone (`/dev/mtz`) nor the logo partition. One line per result on stdout.
 *
 * - `get <addr>…` → `<addr>=<value>` (`AtcMetazone.readval`), `fail.<addr>=<status>` when the driver refuses
 * - `set <addr>=<value>…` → writes them, then `AtcMetazone.flush(true)`: `<addr>=<status>` for each, 0 = written
 * - `arm2` → `new BackCar().updateArm2MdpSetting()`: the ARM2 fast reverse takes the metazone settings
 * - `arm2ready` → `before=<status>`, then when the ARM2 has not handed the display over (status 2):
 *   `ready=<BackCar.sendReadyToArm2()>` and `after=<status>` once it is 2 or after [ARM2_WAIT_MS] (what Jancar's
 *   hd2cam does at start-up; without it hardware-decoded video stays green, docs/atc.md)
 * - `logo <file>` → `AtcLogo.writelogo(2, 0, size, data)` with the file's BGRA pixels (screen size, top row first)
 * - `pq [<key>=<index>]…` → MediaTek's picture quality engine ([Filter], the ROM's libPQjni.so, what Jancar's
 *   com.jancar.tftdisplay uses): `set.<key>=true|false` for each pair given, then `<key>=<index>/<range>` for each
 *   setting ([PQ_KEYS])
 * - `bootcount <access> <address> <max> [reset]` → `before=<count>` of the boot loader's counter ([BootCounter]); with
 *   `reset`, a count from 1 to <max> is set back to 0, saved, and read again: `after=<count>`. All three come from the
 *   head unit's profile ([BootCounterSpec]), never from a trial: <access> is `framework` (AtcMetazone) or `ioctl` (the
 *   driver of the AC8227L); an address of the MetaZone already known for something else is refused
 */
object AtcHelper {
    private const val METAZONE = "com.autochips.metazone.AtcMetazone"
    private const val BACKCAR = "com.autochips.backcar.BackCar"
    private const val LOGO = "com.autochips.logo.AtcLogo"

    /** ARM2 status once it has exited and handed the display over to Android. */
    private const val ARM2_HANDED_OVER = 2
    private const val ARM2_WAIT_MS = 20_000L

    @JvmStatic
    fun main(args: Array<String>) {
        try {
            when (args.firstOrNull()) {
                "get" -> {
                    val read = cls(METAZONE).getMethod("readval", Int::class.javaPrimitiveType, IntArray::class.java)
                    for (a in args.drop(1)) {
                        val out = IntArray(4)
                        // 0 = read; a refusal gives no line, never a 0 that would pass for the value.
                        val status = read.invoke(null, a.toInt(), out)
                        println(if (status == 0) "$a=${out[0]}" else "fail.$a=$status")
                    }
                }

                "set" -> {
                    val c = cls(METAZONE)
                    val write = c.getMethod("writeval", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                    for (pair in args.drop(1)) {
                        val (a, v) = pair.split('=')
                        println("$a=${write.invoke(null, a.toInt(), v.toInt())}")
                    }
                    c.getMethod("flush", Boolean::class.javaPrimitiveType).invoke(null, true)
                    println("ok")
                }

                "arm2" -> {
                    val c = cls(BACKCAR)
                    c.getMethod("updateArm2MdpSetting").invoke(newBackCar(c))
                    println("ok")
                }

                "arm2ready" -> {
                    val c = cls(BACKCAR)
                    val backcar = newBackCar(c)
                    val status = c.getMethod("getArm2Status", IntArray::class.java)

                    fun read(): Int {
                        val v = intArrayOf(-1)
                        return if (status.invoke(backcar, v) == true) v[0] else -1
                    }
                    var now = read()
                    println("before=$now")
                    if (now != ARM2_HANDED_OVER) {
                        println("ready=${c.getMethod("sendReadyToArm2").invoke(backcar)}")
                        val deadline = System.currentTimeMillis() + ARM2_WAIT_MS
                        while (now != ARM2_HANDED_OVER && System.currentTimeMillis() < deadline) {
                            Thread.sleep(500)
                            now = read()
                        }
                    }
                    println("after=$now")
                    runCatching { c.getMethod("release").invoke(backcar) }
                }

                "logo" -> {
                    val data = File(args[1]).readBytes()
                    val write =
                        cls(LOGO).getMethod(
                            "writelogo",
                            Int::class.javaPrimitiveType,
                            Int::class.javaPrimitiveType,
                            Int::class.javaPrimitiveType,
                            ByteArray::class.java,
                        )
                    println("logo=${write.invoke(null, 2, 0, data.size, data)}")
                }

                "pq" -> pq(args.drop(1))

                "bootcount" -> bootCount(args[1], args[2].toInt(), args[3].toInt(), reset = args.getOrNull(4) == "reset")

                else -> {
                    println("error=usage: get|set|arm2|arm2ready|logo|pq|bootcount")
                }
            }
        } catch (e: Throwable) {
            // A missing libPQjni.so comes as ExceptionInInitializerError (Filter's static block) around the link error.
            val cause =
                when (e) {
                    is java.lang.reflect.InvocationTargetException -> e.targetException
                    is ExceptionInInitializerError -> e.cause ?: e
                    else -> e
                }
            println("error=${cause.javaClass.simpleName}: ${cause.message?.replace('\n', ' ')}")
        }
    }

    /** The MetaZone; a refusal of the driver throws, so that it is never taken for a value. */
    private interface Metazone {
        fun read(address: Int): Int

        /** Writes and saves to the eMMC. */
        fun write(
            address: Int,
            value: Int,
        )
    }

    private class FrameworkMetazone : Metazone {
        private val c = cls(METAZONE)
        private val int = Int::class.javaPrimitiveType

        override fun read(address: Int): Int {
            val out = IntArray(4)
            check("read", c.getMethod("readval", int, IntArray::class.java).invoke(null, address, out))
            return out[0]
        }

        override fun write(
            address: Int,
            value: Int,
        ) {
            check("write", c.getMethod("writeval", int, int).invoke(null, address, value))
            check("flush", c.getMethod("flush", Boolean::class.javaPrimitiveType).invoke(null, true))
        }

        /** AtcMetazone's methods return 0 when done. */
        private fun check(
            what: String,
            status: Any?,
        ) {
            if (status != 0) throw IOException("$what: status $status")
        }
    }

    private class DriverMetazone : Metazone {
        override fun read(address: Int): Int {
            val v = NativeHw.mtzRead(address)
            if (v < 0) throw IOException("read: errno ${-v}")
            return v.toInt()
        }

        override fun write(
            address: Int,
            value: Int,
        ) {
            val r = NativeHw.mtzWrite(address, value)
            if (r < 0) throw IOException("write: errno ${-r}")
        }
    }

    private fun bootCount(
        access: String,
        address: Int,
        max: Int,
        reset: Boolean,
    ) {
        require(address in Mtz.DWORDS && address !in Mtz.KNOWN && max in 1..20) { "address $address, max $max" }
        val metazone =
            when (access) {
                BootCounterSpec.Access.FRAMEWORK.key -> FrameworkMetazone()
                BootCounterSpec.Access.IOCTL.key -> DriverMetazone()
                else -> throw IllegalArgumentException("access $access")
            }
        val before = metazone.read(address)
        println("before=$before")
        if (!reset || !BootCounter.needsReset(before, max)) return
        metazone.write(address, 0)
        println("after=${metazone.read(address)}")
    }

    /** Keys of the `pq` settings, in the order they are printed. */
    val PQ_KEYS =
        listOf(
            "brightness", "contrast", "hue", "saturation", "sharpness",
            "skin_h", "skin_s", "grass_h", "grass_s", "sky_h", "sky_s",
        )

    private class PqSetting(
        val index: () -> Int,
        val range: () -> Int,
        val set: (Int) -> Boolean,
    )

    private fun pq(pairs: List<String>) {
        val f = Filter()
        val settings =
            mapOf(
                "brightness" to PqSetting(f::nativeGetBrightnessAdjIndex, f::nativeGetBrightnessAdjRange, f::nativeSetBrightnessAdjIndex),
                "contrast" to PqSetting(f::nativeGetContrastAdjIndex, f::nativeGetContrastAdjRange, f::nativeSetContrastAdjIndex),
                "hue" to PqSetting(f::nativeGetHueAdjIndex, f::nativeGetHueAdjRange, f::nativeSetHueAdjIndex),
                "saturation" to PqSetting(f::nativeGetSatAdjIndex, f::nativeGetSatAdjRange, f::nativeSetSatAdjIndex),
                "sharpness" to PqSetting(f::nativeGetSharpAdjIndex, f::nativeGetSharpAdjRange, f::nativeSetSharpAdjIndex),
                "skin_h" to PqSetting(f::nativeGetSkinToneHIndex, f::nativeGetSkinToneHRange, f::nativeSetSkinToneHIndex),
                "skin_s" to PqSetting(f::nativeGetSkinToneSIndex, f::nativeGetSkinToneSRange, f::nativeSetSkinToneSIndex),
                "grass_h" to PqSetting(f::nativeGetGrassToneHIndex, f::nativeGetGrassToneHRange, f::nativeSetGrassToneHIndex),
                "grass_s" to PqSetting(f::nativeGetGrassToneSIndex, f::nativeGetGrassToneSRange, f::nativeSetGrassToneSIndex),
                "sky_h" to PqSetting(f::nativeGetSkyToneHIndex, f::nativeGetSkyToneHRange, f::nativeSetSkyToneHIndex),
                "sky_s" to PqSetting(f::nativeGetSkyToneSIndex, f::nativeGetSkyToneSRange, f::nativeSetSkyToneSIndex),
            )
        for (pair in pairs) {
            val (key, value) = pair.split('=', limit = 2)
            val index = value.toIntOrNull()
            println("set.$key=${index != null && settings[key]?.set?.invoke(index) == true}")
        }
        for (key in PQ_KEYS) settings.getValue(key).let { println("$key=${it.index()}/${it.range()}") }
    }

    /** app_process does not prepare a Looper, but BackCar constructs a Handler in its no-arg constructor. */
    private fun newBackCar(c: Class<*>): Any {
        if (Looper.myLooper() == null) Looper.prepare()
        return c.getDeclaredConstructor().newInstance()
    }

    private fun cls(name: String): Class<*> = Class.forName(name)
}
