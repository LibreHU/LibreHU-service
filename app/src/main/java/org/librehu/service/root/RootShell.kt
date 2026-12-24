package org.librehu.service.root

import android.util.Log
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * Root commands (`su` of Magisk, KernelSU, KernelSU Next, APatch, SuperSU) for what Android does not give apps: raw
 * touch events (`/dev/input`, group input), the touch driver's calibration node and Jancar's config partition. Every
 * call first tries without root.
 */
object RootShell {
    private const val TAG = "LibreHU-Root"

    /** A refusal is asked again after this delay: KernelSU grants apps from its manager, without a prompt. */
    private const val RETRY_MS = 30_000L

    @Volatile
    private var available: Boolean? = null

    @Volatile
    private var checkedAt = 0L

    /** Older Android su binaries take a numeric UID instead of supporting `-c`. */
    @Volatile
    private var uidStyleSu = false

    /**
     * True when `su` grants root. Magisk / SuperSU show their prompt the first time; KernelSU and KernelSU Next only
     * give `su` to the apps allowed in their manager (Superuser tab), so a refusal is checked again later.
     */
    /**
     * [s] as one shell word in single quotes: a component name of an inner class (`…/.Outer$Receiver`), a path with
     * spaces or quotes stays as it is (the shell would expand `$Receiver` to nothing).
     */
    fun quote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    fun isAvailable(): Boolean {
        available?.let { if (it || System.currentTimeMillis() - checkedAt < RETRY_MS) return it }
        return recheck()
    }

    /** Asks `su` again now (after allowing the app in the root manager). */
    fun recheck(): Boolean {
        val ok = run("id").let { it != null && it.contains("uid=0") }
        available = ok
        checkedAt = System.currentTimeMillis()
        return ok
    }

    /** Delay between two `su` checks of [waitAvailable], shared by all the threads waiting. */
    private const val WAIT_POLL_MS = 10_000L

    /** How long the start-up steps wait for root (first boot: root granted by the ROM at boot completed). */
    const val START_WAIT_MS = 5 * 60_000L

    /**
     * True once `su` grants root, checking again every [WAIT_POLL_MS] for at most [timeoutMs]; false at the timeout or
     * when the thread is interrupted. Blocking: off the main thread. On a first boot of the LibreHU LineageOS ROM
     * (Format Data, new install) this service starts at LOCKED_BOOT_COMPLETED but the ROM grants its KernelSU root
     * only at sys.boot_completed (librehu_ksugrant): the steps that need root at start-up (touch buttons, ARM2
     * handover, touch calibration, root guard) wait for it here instead of giving up until the next reboot. Several
     * waiting threads share one `su` check per [WAIT_POLL_MS].
     */
    fun waitAvailable(timeoutMs: Long = START_WAIT_MS): Boolean {
        if (isAvailable()) return true
        val end = android.os.SystemClock.elapsedRealtime() + timeoutMs
        while (android.os.SystemClock.elapsedRealtime() < end) {
            try {
                Thread.sleep(WAIT_POLL_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
            if (sharedCheck()) return true
        }
        return false
    }

    @Synchronized
    private fun sharedCheck(): Boolean {
        available?.let { if (it || System.currentTimeMillis() - checkedAt < WAIT_POLL_MS) return it }
        return recheck()
    }

    /** Root managers by package name. */
    private val MANAGERS =
        listOf(
            "com.rifsxd.ksunext" to "KernelSU Next",
            // LibreHU's 32-bit build (AC8227L units: the official app is 64-bit only)
            "org.librehu.ksunext" to "KernelSU Next",
            "me.weishu.kernelsu" to "KernelSU",
            "com.topjohnwu.magisk" to "Magisk",
            "io.github.vvb2060.magisk" to "Magisk Alpha",
            "io.github.huskydg.magisk" to "Kitsune Mask",
            "me.bmax.apatch" to "APatch",
            "eu.chainfire.supersu" to "SuperSU",
            "com.koushikdutta.superuser" to "Superuser",
        )

    /** Files left by root solutions whose manager may be hidden or renamed. */
    private val MARKERS =
        listOf(
            "/data/adb/ksud" to "KernelSU",
            "/data/adb/ksu" to "KernelSU",
            "/data/adb/magisk" to "Magisk",
            "/data/adb/ap" to "APatch",
            "/sbin/.magisk" to "Magisk",
            "/system/xbin/daemonsu" to "SuperSU",
        )

    /** Name of the installed root solution (manager app or marker files), or null when none is found. */
    fun manager(context: android.content.Context): String? {
        val pm = context.packageManager
        for ((pkg, name) in MANAGERS) {
            try {
                pm.getPackageInfo(pkg, 0)
                return name
            } catch (_: Exception) {
            }
        }
        for ((path, name) in MARKERS) if (File(path).exists()) return name
        val su = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/vendor/bin/su")
        return if (su.any { File(it).exists() }) "su" else null
    }

    /**
     * Runs [command] as root; returns its output, or null on failure / timeout. The output is read and [stdin] written
     * on their own threads: the timeout holds even when the command never ends nor closes its output.
     */
    fun run(
        command: String,
        stdin: ByteArray? = null,
        timeoutS: Long = 10,
    ): String? =
        try {
            fun execute(uidStyle: Boolean): Pair<Int, String>? {
                val args = if (uidStyle) arrayOf("su", "0", "sh", "-c", command) else arrayOf("su", "-c", command)
                val p = ProcessBuilder(*args).redirectErrorStream(true).start()
                val out = StringBuilder()
                val reader =
                    Thread({
                        try {
                            val text = p.inputStream.bufferedReader().readText()
                            synchronized(out) { out.append(text) }
                        } catch (_: Exception) {
                        }
                    }, "root-out").apply {
                        isDaemon = true
                        start()
                    }
                Thread({
                    try {
                        p.outputStream.use { if (stdin != null) it.write(stdin) }
                    } catch (_: Exception) {
                    }
                }, "root-in").apply {
                    isDaemon = true
                    start()
                }
                if (!p.waitFor(timeoutS, TimeUnit.SECONDS)) {
                    p.destroy()
                    reader.join(500)
                    Log.w(TAG, "$command: timeout ${timeoutS}s")
                    return null
                }
                reader.join(2_000)
                return p.exitValue() to synchronized(out) { out.toString() }
            }

            var result = execute(uidStyleSu) ?: return null
            // The device's /system/xbin/su uses `su UID COMMAND`; its parser rejects `-c`
            // before the requested command starts, so retrying cannot execute a side effect twice.
            if (!uidStyleSu && result.first != 0 && result.second.contains("invalid uid/gid", ignoreCase = true)) {
                result = execute(uidStyle = true) ?: return null
                if (result.first == 0) uidStyleSu = true
            }
            if (result.first == 0) {
                result.second
            } else {
                Log.w(TAG, "$command: exit ${result.first} ${result.second}")
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "$command: ${e.message}")
            null
        }

    /** File content, directly or as root. */
    fun read(path: String): String? =
        try {
            File(path).readText()
        } catch (_: Exception) {
            if (isAvailable()) run("cat '$path'") else null
        }

    /** Writes [text] to [path], directly or as root. */
    fun write(
        path: String,
        text: String,
    ): Boolean {
        try {
            File(path).writeText(text)
            return true
        } catch (_: Exception) {
        }
        if (!isAvailable()) return false
        val bytes = text.toByteArray()
        return run(writeCommand(path, bytes.size), stdin = bytes) != null
    }

    /**
     * Command writing its input ([size] bytes) to [path]. A file of a partition is only replaced once the whole text is
     * beside it (full disk, input cut short: the old one stays), then in place, so that it keeps its owner and SELinux
     * label. Driver nodes (`/proc`, `/sys`, `/dev`) take the text directly.
     */
    internal fun writeCommand(
        path: String,
        size: Int,
    ): String {
        val f = quote(path)
        if (listOf("/proc/", "/sys/", "/dev/").any { path.startsWith(it) }) return "cat > $f"
        val n = quote("$path.librehu-new")
        return "cat > $n && [ \"\$(wc -c < $n)\" -eq $size ] && cat $n > $f && [ \"\$(wc -c < $f)\" -eq $size ]; r=\$?; rm -f $n; exit \$r"
    }

    /**
     * Long-running root process (a helper run by app_process): the caller keeps its stdin, stdout and stderr, binary;
     * null when root is refused.
     */
    fun spawn(command: String): Process? =
        try {
            if (!isAvailable()) {
                null
            } else {
                ProcessBuilder(*(if (uidStyleSu) arrayOf("su", "0", "sh", "-c", command) else arrayOf("su", "-c", command))).start()
            }
        } catch (e: Exception) {
            Log.w(TAG, "spawn: ${e.message}")
            null
        }

    /** Long-running root reader of a binary file (`/dev/input/eventN`); null when root is refused. */
    fun stream(path: String): Pair<Process, InputStream>? =
        try {
            val direct = File(path)
            if (direct.canRead()) {
                null
            } else if (isAvailable()) {
                val args = if (uidStyleSu) arrayOf("su", "0", "sh", "-c", "cat '$path'") else arrayOf("su", "-c", "cat '$path'")
                val p = ProcessBuilder(*args).start()
                p.outputStream.close()
                p to p.inputStream
            } else {
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "stream $path: ${e.message}")
            null
        }
}
