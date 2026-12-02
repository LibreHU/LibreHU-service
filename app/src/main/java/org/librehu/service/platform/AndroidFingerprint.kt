package org.librehu.service.platform

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import org.librehu.core.platform.Fingerprints
import org.librehu.core.platform.RomDeclaration
import org.librehu.core.platform.PlatformProfiles
import org.librehu.core.platform.UnitFingerprint
import org.librehu.core.mcu.ProfileException
import org.librehu.service.R
import java.io.File

/** Reads the head unit's fingerprint (allow list of core's [Fingerprints]) and what its ROM declares. */
object AndroidFingerprint {
    fun read(context: Context): UnitFingerprint {
        val pm = context.packageManager
        return Fingerprints.collect(
            prop = ::systemProperty,
            exists = { File(it).exists() },
            installed = { pkg -> installed(pm, pkg) },
            cpuinfo = runCatching { File("/proc/cpuinfo").readText() }.getOrNull(),
            socId = runCatching { File("/sys/devices/soc0/soc_id").readText() }.getOrNull(),
            boardId = runCatching { File(Fingerprints.JANCAR_BOARD_NODE).readText() }.getOrNull(),
            sdk = Build.VERSION.SDK_INT,
        )
    }

    /** Installed, enabled or not: a disabled maker's service still says which unit this is. */
    private fun installed(
        pm: PackageManager,
        pkg: String,
    ): Boolean =
        try {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS or PackageManager.MATCH_UNINSTALLED_PACKAGES)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }

    fun systemProperty(name: String): String? =
        runCatching {
            Class
                .forName("android.os.SystemProperties")
                .getMethod("get", String::class.java, String::class.java)
                .invoke(null, name, "") as String
        }.getOrNull()?.takeIf { it.isNotEmpty() }

    /**
     * What the ROM declares, in this order: the system property `ro.librehu.platform`, an overlay (RRO) on the string
     * `librehu_rom_platform`, a profile file in /vendor or /system. A broken file is logged and skipped.
     */
    fun romDeclaration(
        context: Context,
        fp: UnitFingerprint,
        log: (String) -> Unit,
    ): RomDeclaration? {
        RomDeclaration.fromProps(fp)?.let { return it }
        val overlay = runCatching { context.getString(R.string.librehu_rom_platform).trim() }.getOrDefault("")
        if (overlay.isNotEmpty()) {
            val mcu = runCatching { context.getString(R.string.librehu_rom_mcu).trim() }.getOrDefault("").ifEmpty { null }
            return RomDeclaration(overlay, mcu, RomDeclaration.SOURCE_OVERLAY)
        }
        for (path in listOf(RomDeclaration.FILE_VENDOR, RomDeclaration.FILE_SYSTEM)) {
            val f = File(path)
            if (!f.isFile) continue
            try {
                if (f.length() > PlatformProfiles.MAX_BYTES) throw ProfileException("larger than ${PlatformProfiles.MAX_BYTES} bytes")
                val p = PlatformProfiles.fromJson(f.readText(), PlatformStore.mcuIds(context))
                return RomDeclaration(p.id, fp.prop(RomDeclaration.PROP_MCU), path, p)
            } catch (e: Exception) {
                log("Platform: ROM profile $path refused: ${e.message}")
            }
        }
        return null
    }
}
