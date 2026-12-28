package org.librehu.service.atc

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.util.Log
import android.view.WindowManager
import org.librehu.core.platform.BootCounterSpec
import org.librehu.core.platform.Capability
import org.librehu.core.unit.BootCounter
import org.librehu.core.unit.Mtz
import org.librehu.service.platform.PlatformStore
import org.librehu.service.root.RootShell
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Rear camera format, as Jancar's settings set it on the AC8257 (`ImportSingleConfigUtil.importBackCarVideoSource`,
 * index = `BackCarVideoSource` of `ivi-customer.ini`): 0 CVBS, 1 AHD 720p 25 fps, 2 AHD 720p 30, 3 AHD 1080p 25,
 * 4 AHD 1080p 30. The AHD camera goes through source 3 (the 360 / AVM path of Autochips' list), mode = index + 2 in
 * both camera mode addresses, and a crop of the 720p picture. Read at start-up (LK, ARM2, camera driver): restart.
 */
object CameraFormat {
    const val COUNT = 5

    fun values(index: Int): Map<Int, Int> {
        if (index <= 0) return mapOf(Mtz.SOURCE to 1)
        val i = index.coerceAtMost(COUNT - 1)
        val crop = if (i <= 2) intArrayOf(12, 0, 1268, 720) else IntArray(4)
        return mapOf(
            Mtz.SOURCE to 3,
            Mtz.SENSOR to intArrayOf(0, 0, 2, 1, 3)[i],
            Mtz.AHD_MODE to i + 2,
            Mtz.AVM_MODE to i + 2,
        ) + (0..3).associate { Mtz.MIPI_CROP + it to crop[it] }
    }

    /** Index of the metazone values, null when they match none (set by hand or by ATC Settings). */
    fun current(values: Map<Int, Int>): Int? =
        when (values[Mtz.SOURCE]) {
            1 -> 0
            3 -> values[Mtz.AHD_MODE]?.minus(2)?.takeIf { it in 1 until COUNT }
            else -> null
        }
}

/**
 * Autochips features of the stock ROM, without ATC Settings: metazone values (fast reverse of the ARM2, USB mode) and
 * the boot logo through [AtcHelper] run as root, the USB port role, and the hidden tools (Engineer Mode…). Blocking
 * calls: not on the main thread.
 */
object AtcTools {
    private const val TAG = "LibreHU-ATC"
    private const val SECOND_PANEL_CHECK_DELAY_MS = 30_000L

    val ENGINEER_MODE = ComponentName("com.mediatek.engineermode", "com.mediatek.engineermode.EngineerMode")
    val ATC_SETTINGS = ComponentName("com.android.settings", "com.autochips.atcsettings.mainui.MainActivity")
    val ATC_LOGGER = ComponentName("com.autochips.atclogger", "com.autochips.atclogger.MainActivity")

    /** MediaTek GPS test tool (`system/app/YGPS`): satellites, signal, cold / warm / hot start, NMEA log. */
    val YGPS = ComponentName("com.mediatek.ygps", "com.mediatek.ygps.YgpsActivity")

    fun installed(
        context: Context,
        c: ComponentName,
    ): Boolean = runCatching { context.packageManager.getActivityInfo(c, 0) }.isSuccess

    /** Opens an activity, as root (`am start`) when it is not exported. */
    fun launch(
        context: Context,
        c: ComponentName,
    ): Boolean =
        try {
            context.startActivity(Intent().setComponent(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            Log.w(TAG, "open $c: ${e.message}")
            RootShell.isAvailable() && RootShell.run("am start -n ${RootShell.quote(c.flattenToShortString())}") != null
        }

    /**
     * Lines `key=value` of [AtcHelper]; null without root. [bits32]: in the 32-bit app_process (32-bit-only libraries).
     * [ownLibs]: this app's native libraries can be loaded there too: app_process looks for them in LD_LIBRARY_PATH
     * only, and they may be inside the APK (`<apk>!/lib/<abi>`, as Android itself names them).
     */
    private fun helper(
        context: Context,
        args: String,
        bits32: Boolean = false,
        ownLibs: Boolean = false,
    ): Map<String, String>? {
        if (!RootShell.isAvailable()) return null
        val apk = context.applicationInfo.sourceDir
        val runtime = if (bits32) "app_process32" else "app_process"
        val abi = (if (bits32) Build.SUPPORTED_32_BIT_ABIS else Build.SUPPORTED_ABIS).firstOrNull()
        val libs = if (ownLibs) "LD_LIBRARY_PATH='${context.applicationInfo.nativeLibraryDir}:$apk!/lib/$abi' " else ""
        val out =
            RootShell.run("${libs}CLASSPATH='$apk' $runtime /system/bin ${AtcHelper::class.java.name} $args", timeoutS = 40) ?: return null
        return out
            .lineSequence()
            .mapNotNull { line ->
                line
                    .trim()
                    .split('=', limit = 2)
                    .takeIf { it.size == 2 }
                    ?.let { it[0] to it[1] }
            }.toMap()
    }

    sealed class Result {
        data class Values(
            val values: Map<Int, Int>,
        ) : Result()

        data class Error(
            val message: String,
        ) : Result()

        data object NoRoot : Result()
    }

    fun read(
        context: Context,
        addresses: List<Int>,
    ): Result {
        val r = helper(context, "get " + addresses.joinToString(" ")) ?: return Result.NoRoot
        return parseRead(r, addresses)
    }

    /** An address the driver refused has no value: left out, never taken for a 0. All refused: an error. */
    internal fun parseRead(
        r: Map<String, String>,
        addresses: List<Int>,
    ): Result {
        r["error"]?.let { return Result.Error(it) }
        val values = addresses.mapNotNull { a -> r[a.toString()]?.toIntOrNull()?.let { a to it } }.toMap()
        if (values.isEmpty() && addresses.isNotEmpty()) return Result.Error("metazone: no answer")
        return Result.Values(values)
    }

    /** Null when every address of [addresses] was written (status 0), else the first refusal. */
    internal fun parseWrite(
        r: Map<String, String>,
        addresses: Collection<Int>,
    ): String? {
        r["error"]?.let { return it }
        val refused = addresses.firstOrNull { r[it.toString()] != "0" } ?: return null
        return "metazone $refused: ${r[refused.toString()] ?: "no answer"}"
    }

    /**
     * Second LVDS panel (metazone 65550) on while the boot loader finds none (`ext(0, 0)` in `/proc/pl_lk`): stripes
     * on the screen from the boot logo (29/10, the switch taken for VIDEO OUT). Written in the standby journal with
     * how to turn it off, nothing changed. In the background, a while after the start.
     */
    fun checkSecondPanelAtStart(context: Context) {
        val app = context.applicationContext
        Thread({
            Thread.sleep(SECOND_PANEL_CHECK_DELAY_MS)
            val on = (read(app, listOf(Mtz.REAR_DISPLAY)) as? Result.Values)?.values?.get(Mtz.REAR_DISPLAY) == 1
            if (!on) return@Thread
            val ext = RootShell.run("grep -m1 -o 'ext([0-9]*, [0-9]*)' /proc/pl_lk")?.trim().orEmpty()
            if (ext.isNotEmpty() && ext != "ext(0, 0)") return@Thread
            val line =
                "Second LVDS panel on (metazone 65550 = 1) but the boot loader finds none (${ext.ifEmpty { "no /proc/pl_lk" }}): " +
                    "stripes on the screen. Off: Autochips → Fast reverse → Second LVDS panel, or as root: " +
                    "CLASSPATH=\$(pm path org.librehu.service | cut -d: -f2) app_process /system/bin " +
                    "org.librehu.service.atc.AtcHelper set 65550=0 (docs/atc.md), then restart"
            Log.w(TAG, line)
            org.librehu.service.power.StandbyJournal
                .get(app)
                .add(line)
        }, "atc-second-panel").start()
    }

    /** Writes and saves (flush) the fast reverse settings; null = done, else the error. Never on another platform. */
    fun write(
        context: Context,
        values: Map<Int, Int>,
    ): String? {
        if (values.isEmpty()) return null
        PlatformStore.get(context).absent(Capability.FAST_REVERSE)?.let { return it }
        return writeZone(context, values)
    }

    private fun writeZone(
        context: Context,
        values: Map<Int, Int>,
    ): String? {
        val r = helper(context, "set " + values.entries.joinToString(" ") { "${it.key}=${it.value}" }) ?: return "root"
        return parseWrite(r, values.keys)
    }

    /** The 32-bit app_process loaded the ROM's libPQjni.so where the default one could not; null until known. */
    @Volatile
    private var pq32: Boolean? = null

    /**
     * MediaTek's picture quality engine ([AtcHelper] `pq`): sets [values] (key to index), then `<key>=<index>/<range>` of
     * every setting, `set.<key>`, or `error`; null without root. The ROM may ship libPQjni.so for one ABI only: the
     * 32-bit app_process is tried when the default one cannot load it, and remembered.
     */
    fun pq(
        context: Context,
        values: Map<String, Int> = emptyMap(),
    ): Map<String, String>? {
        if (!RootShell.isAvailable()) return null
        val args = "pq" + values.entries.joinToString("") { " ${it.key}=${it.value}" }
        pq32?.let { return helper(context, args, bits32 = it) ?: PQ_STOPPED }
        val r = helper(context, args)
        if (r != null && r["error"] == null) {
            pq32 = false
            return r
        }
        val r32 = helper(context, args, bits32 = true)
        if (r32 != null && r32["error"] == null) {
            pq32 = true
            return r32
        }
        return r ?: r32 ?: PQ_STOPPED
    }

    /** The helper ended without a line (a crash in the native library, or a refusal of su after all). */
    private val PQ_STOPPED = mapOf("error" to "the root helper stopped without an answer")

    /**
     * The boot loader's counter that [spec] describes, set back to 0 with [reset]. One helper for the reading and the write: a
     * value that is not a count is never overwritten. See [BootCounterReset].
     */
    fun bootCounter(
        context: Context,
        spec: BootCounterSpec,
        reset: Boolean,
    ): BootCounter.Reading {
        if (!RootShell.isAvailable()) return BootCounter.Reading.NoRoot
        // The driver's calls are those of a 32-bit program, made from this app's own library.
        val driver = spec.access == BootCounterSpec.Access.IOCTL
        val args = BootCounter.arguments(spec, reset)
        // Root is there: no answer at all is a failure of the helper, not a missing root.
        return BootCounter.parse(helper(context, args, bits32 = driver, ownLibs = driver) ?: emptyMap(), spec.max)
    }

    /** The ARM2 (fast reverse before Android) takes the metazone settings. */
    fun applyArm2(context: Context): String? {
        PlatformStore.get(context).absent(Capability.FAST_REVERSE)?.let { return it }
        val r = helper(context, "arm2") ?: return "root"
        return r["error"]
    }

    /**
     * Tells the ARM2 that Android is ready (`BackCar.sendReadyToArm2()`) when it has not handed the display over yet:
     * `before`, `ready`, `after` (status 2 = handed over) or `error`; null without root. See [Arm2Handover].
     */
    fun arm2Ready(context: Context): Map<String, String>? = helper(context, "arm2ready")

    /** Data role files of the USB OTG port ("host" / "device"), from the head unit's profile (checked when it is read). */
    private fun roleFiles(context: Context): String =
        PlatformStore
            .get(context)
            .hardware.usbRole
            .joinToString(" ")

    /** Current data role of the port ("host" / "device"), null when unknown. */
    fun usbRole(context: Context): String? {
        val files = roleFiles(context)
        if (files.isEmpty() || !RootShell.isAvailable()) return null
        return RootShell
            .run("for f in $files; do [ -f \"\$f\" ] && cat \"\$f\" && break; done")
            ?.trim()
            ?.lineSequence()
            ?.firstOrNull()
            ?.let { r -> listOf("host", "device").firstOrNull { r.contains(it) } }
    }

    /**
     * USB port 0 as host (USB keys, phones for Android Auto / CarPlay) or device (adb from a PC), at once: its data
     * role file (what Jancar writes; Android 9's `set-port-roles` does nothing here, no USB HAL port), plus the
     * metazone value read at start-up (as ATC Settings) so that it stays after a restart. adb is turned on in device
     * mode. Null = done, else the error.
     */
    fun setUsbMode(
        context: Context,
        host: Boolean,
    ): String? {
        PlatformStore.get(context).absent(Capability.USB_ROLE)?.let { return it }
        if (!RootShell.isAvailable()) return "root"
        val role = if (host) "host" else "device"
        RootShell.run(
            "for f in ${roleFiles(context)}; do [ -f \"\$f\" ] && echo $role > \"\$f\" && break; done",
        )
        writeZone(context, mapOf(Mtz.USB_MODE to if (host) 2 else 1))
        if (!host) RootShell.run("settings put global adb_enabled 1")
        return if (usbRole(context) == role) null else "data_role"
    }

    fun reboot() {
        if (RootShell.run("svc power reboot") == null) RootShell.run("reboot")
    }

    /** Block device of the logo partition, null without root or partition. */
    private fun logoBlock(): String? =
        RootShell
            .run("ls /dev/block/by-name/logo /dev/block/platform/*/by-name/logo /dev/block/platform/*/*/by-name/logo 2>/dev/null")
            ?.lineSequence()
            ?.map { it.trim() }
            ?.firstOrNull { it.isNotEmpty() }

    /** Copy of the logo partition (boot logo and the panel's start-up description) on the internal storage. */
    fun backupLogo(): String? {
        if (!RootShell.isAvailable()) return null
        val block = logoBlock() ?: return null
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
        val out = "/sdcard/LibreHU/logo-$stamp.img"
        return RootShell.run("mkdir -p /sdcard/LibreHU && dd if=$block of=$out bs=1M 2>&1 && sync", timeoutS = 60)?.let { out }
    }

    /**
     * What is known of the screen: panel of the MetaZone (size, interface, rotation), what the kernel drives
     * (`/sys/class/graphics/fb0/modes`), what Android shows, the boot loader's `lcm=` name, the logo partition's header.
     * The panel's part number is stored nowhere on the unit: not shown.
     */
    data class ScreenInfo(
        val mzWidth: Int?,
        val mzHeight: Int?,
        val mzRotation: Int?,
        val mzLcmType: Int?,
        val mipiLanes: Int?,
        val mipiClock: Int?,
        val mipiCommands: Int?,
        val bits: Int?,
        val propRotation: Int?,
        val kernelMode: String?,
        val androidSize: String,
        val lcmName: String?,
        val logo: org.librehu.core.unit.LogoHeader?,
    ) {
        /** MIPI DSI panel driven directly (start-up commands in the MetaZone), or LVDS through a bridge. */
        val isMipi: Boolean? get() = mipiCommands?.let { it > 0 }

        fun plan(extraRotation: Int = 0) =
            org.librehu.core.unit.LogoPlan.plan(logo, mzWidth, mzHeight, mzRotation, propRotation, extraRotation)
    }

    fun screenInfo(context: Context): ScreenInfo? {
        if (!RootShell.isAvailable()) return null
        val mz =
            (read(context, listOf(Mtz.ROTATION, Mtz.LCM_TYPE, Mtz.MIPI_LANE, Mtz.MIPI_TABLE_LEN, Mtz.MIPI_CLK, Mtz.WIDTH, Mtz.HEIGHT, Mtz.BIT)) as? Result.Values)
                ?.values
        val logo =
            logoBlock()?.let { block ->
                RootShell
                    .run("od -An -tx1 -v -N ${org.librehu.core.unit.LogoHeader.HEADER_BYTES} $block", timeoutS = 20)
                    ?.let { org.librehu.core.unit.LogoHeader.parseOd(it) }
            }
        val size = Point()
        @Suppress("DEPRECATION")
        context.getSystemService(WindowManager::class.java).defaultDisplay.getRealSize(size)
        val cmdline = RootShell.read("/proc/cmdline").orEmpty()
        return ScreenInfo(
            mzWidth = mz?.get(Mtz.WIDTH),
            mzHeight = mz?.get(Mtz.HEIGHT),
            mzRotation = mz?.get(Mtz.ROTATION),
            mzLcmType = mz?.get(Mtz.LCM_TYPE),
            mipiLanes = mz?.get(Mtz.MIPI_LANE),
            mipiClock = mz?.get(Mtz.MIPI_CLK),
            mipiCommands = mz?.get(Mtz.MIPI_TABLE_LEN),
            bits = mz?.get(Mtz.BIT),
            propRotation = RootShell.run("getprop persist.vendor.hwc.hwrotation")?.trim()?.toIntOrNull(),
            kernelMode = RootShell.read("/sys/class/graphics/fb0/modes")?.trim()?.lineSequence()?.firstOrNull(),
            androidSize = "${size.x}x${size.y}",
            lcmName = Regex("""(?:^|\s)lcm=(\S+)""").find(cmdline)?.groupValues?.get(1),
            logo = logo,
        )
    }

    /**
     * New boot logo from a picture, in the format the boot loader draws: the panel's own size and orientation (the
     * MetaZone's, checked against the logo descriptor at 0x500: [org.librehu.core.unit.LogoPlan]), BGRA, top row first,
     * alpha 0xFF. The picture is fitted, black around, in the screen as the driver sees it, then turned like ATC
     * Settings does (MetaZone rotation 0x10033) plus [extraRotation]. Nothing is written when the header disagrees with
     * the panel, or without a copy of the partition first ([backupLogo]).
     */
    fun writeLogo(
        context: Context,
        uri: Uri,
        extraRotation: Int = 0,
    ): LogoResult {
        // The logo partition's format is the Autochips one: never written on another platform (a Unisoc or MediaTek
        // unit also has a "logo" partition, in its own format).
        if (!PlatformStore.get(context).has(Capability.BOOT_LOGO)) return LogoResult(false, null, "platform")
        if (!RootShell.isAvailable()) return LogoResult(false, null, "root")
        val info = screenInfo(context) ?: return LogoResult(false, null, "root")
        val plan = info.plan(extraRotation)
        plan.refused?.let { return LogoResult(false, null, it) }
        val backup = backupLogo() ?: return LogoResult(false, null, "backup")
        val src =
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                ?: return LogoResult(false, backup, "image")
        // Screen as the driver sees it: the panel turned back by the rotation.
        val sideways = plan.rotation == 90 || plan.rotation == 270
        val vw = if (sideways) plan.height else plan.width
        val vh = if (sideways) plan.width else plan.height
        val view = Bitmap.createBitmap(vw, vh, Bitmap.Config.ARGB_8888)
        Canvas(view).apply {
            drawColor(Color.BLACK)
            val scale = min(vw.toFloat() / src.width, vh.toFloat() / src.height)
            val dw = (src.width * scale).roundToInt()
            val dh = (src.height * scale).roundToInt()
            val left = (vw - dw) / 2
            val top = (vh - dh) / 2
            drawBitmap(src, null, Rect(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val bmp =
            if (plan.rotation == 0) {
                view
            } else {
                Bitmap.createBitmap(view, 0, 0, vw, vh, Matrix().apply { postRotate(plan.rotation.toFloat()) }, true)
            }
        if (bmp.width != plan.width || bmp.height != plan.height) return LogoResult(false, backup, "logo_rotation")
        // ARGB_8888 is stored R, G, B, A: swapped to B, G, R, A.
        val buf = ByteBuffer.allocate(plan.width * plan.height * 4)
        bmp.copyPixelsToBuffer(buf)
        val px = buf.array()
        for (i in px.indices step 4) {
            val r = px[i]
            px[i] = px[i + 2]
            px[i + 2] = r
            px[i + 3] = -1
        }
        val file = File(context.cacheDir, "logo.bgra")
        file.writeBytes(px)
        file.setReadable(true, false)
        val r = helper(context, "logo '${file.absolutePath}'")
        file.delete()
        val done = "${plan.width}x${plan.height}, ${plan.rotation}°"
        return when {
            r == null -> LogoResult(false, backup, "root")
            r["error"] != null -> LogoResult(false, backup, r["error"])
            r["logo"] == "0" -> LogoResult(true, backup, done)
            else -> LogoResult(false, backup, "writelogo=${r["logo"]}")
        }
    }

    data class LogoResult(
        val ok: Boolean,
        val backup: String?,
        val detail: String?,
    )
}
