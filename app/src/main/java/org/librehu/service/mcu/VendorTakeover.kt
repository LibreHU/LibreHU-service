package org.librehu.service.mcu

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import org.librehu.core.mcu.TakeoverGuard
import org.librehu.service.LibreHuService
import org.librehu.service.root.RootShell
import java.io.File

/**
 * LibreHU replacing the maker's service that holds the MCU port on other head units (QF `com.qf.framework`, FYT
 * `com.syu.ms`, KSW `com.wits.pms`: the profile's `vendorPackages`), as it replaces ivi-services on Jancar. Nothing
 * happens without the user's request (MCU tab). Before: proof that the maker's process holds the profile's port. After:
 * [TakeoverGuard] gives the MCU back (packages enabled again) when the MCU does not answer.
 */
object VendorTakeover {
    private const val TAG = "VendorTakeover"
    private const val KEY_PACKAGES = "takeover_packages"
    private const val KEY_FAILED = "takeover_failed_starts"
    private const val KEY_BOOT = "takeover_boot"

    private class PrefsStore(
        context: Context,
    ) : TakeoverGuard.Store {
        private val prefs = LibreHuService.prefs(context)

        // commit(), not apply(): the unit may lose power right after a start.
        override var disabled: List<String>
            get() = prefs.getString(KEY_PACKAGES, "").orEmpty().split(',').filter { it.isNotBlank() }
            set(v) {
                prefs.edit().putString(KEY_PACKAGES, v.joinToString(",")).commit()
            }

        override var failedStarts: Int
            get() = prefs.getInt(KEY_FAILED, 0)
            set(v) {
                prefs.edit().putInt(KEY_FAILED, v).commit()
            }

        override var lastBoot: String
            get() = prefs.getString(KEY_BOOT, "").orEmpty()
            set(v) {
                prefs.edit().putString(KEY_BOOT, v).commit()
            }
    }

    fun guard(context: Context) = TakeoverGuard(PrefsStore(context.applicationContext))

    /** A system property, null when unset or unreadable (QF and FYT pick the MCU port by platform). */
    fun systemProperty(name: String): String? =
        runCatching {
            Class
                .forName("android.os.SystemProperties")
                .getMethod("get", String::class.java, String::class.java)
                .invoke(null, name, "") as String
        }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** This boot's id (kernel boot_id), to count each boot once. */
    fun bootId(): String =
        runCatching { File("/proc/sys/kernel/random/boot_id").readText().trim() }.getOrNull()?.ifEmpty { null }
            ?: (System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime()).div(60_000).toString()

    /** [packages] that are installed and enabled. */
    fun enabledPackages(
        context: Context,
        packages: List<String>,
    ): List<String> {
        val pm = context.packageManager
        return packages.filter { pkg ->
            try {
                val info = pm.getApplicationInfo(pkg, 0)
                val setting = pm.getApplicationEnabledSetting(pkg)
                info.enabled &&
                    setting != PackageManager.COMPONENT_ENABLED_STATE_DISABLED &&
                    setting != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
            } catch (_: PackageManager.NameNotFoundException) {
                false
            } catch (_: IllegalArgumentException) {
                false
            }
        }
    }

    /** Command lines of the processes that have [port] open (root); null when root is missing. */
    fun portHolders(port: String): List<String>? {
        // The fd link ends with the port: "/dev/ttyS2" does not match "/dev/ttyS21".
        val q = RootShell.quote("-> $port\$")
        val out =
            RootShell.run(
                "for d in /proc/[0-9]*; do if ls -l \$d/fd 2>/dev/null | grep -q -- $q; then " +
                    "tr '\\0' ' ' < \$d/cmdline 2>/dev/null; echo; fi; done",
                timeoutS = 20,
            ) ?: return null
        return out.lines().map { it.trim().substringBefore(' ') }.filter { it.isNotEmpty() }
    }

    /**
     * Disables [packages] after checking they hold [port]; returns null when done, else why not (English, shown as
     * is). Runs as root, off the main thread.
     */
    fun takeOver(
        context: Context,
        packages: List<String>,
        port: String,
    ): String? {
        if (packages.isEmpty()) return "this profile names no maker's service"
        if (!RootShell.isAvailable()) return "root is needed"
        val holders = portHolders(port) ?: return "root is needed"
        TakeoverGuard.portProof(port, packages, holders)?.let { return it }
        for (pkg in packages) {
            val q = RootShell.quote(pkg)
            if (RootShell.run("pm disable $q") == null) {
                // Undo what was done: never leave the unit with half of the maker's packages.
                packages.forEach { RootShell.run("pm enable ${RootShell.quote(it)}") }
                return "pm disable $pkg failed"
            }
            RootShell.run("am force-stop $q")
        }
        guard(context).tookOver(packages, bootId())
        Log.i(TAG, "took over from ${packages.joinToString()} on $port")
        return null
    }

    /** Enables the maker's packages again; returns them (empty when there was no takeover). */
    fun rollBack(
        context: Context,
        why: String,
    ): List<String> {
        val g = guard(context)
        if (!g.active) return emptyList()
        val pkgs = g.packages
        for (pkg in pkgs) {
            if (RootShell.run("pm enable ${RootShell.quote(pkg)}") == null) Log.w(TAG, "pm enable $pkg failed")
        }
        g.rolledBack()
        Log.w(TAG, "MCU given back to ${pkgs.joinToString()}: $why")
        return pkgs
    }
}
