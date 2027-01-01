package org.librehu.service.touch

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.librehu.core.platform.TouchPanelSpec
import org.librehu.core.touch.Gt9xxMatrix
import org.librehu.core.touch.InputEventParser
import org.librehu.core.touch.Pointercal
import org.librehu.core.touch.TouchSample
import org.librehu.service.platform.PlatformStore
import org.librehu.service.root.RootShell
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.concurrent.CopyOnWriteArraySet

/**
 * The touch panel of the head unit: calibration matrix of its driver, raw events (front panel "buttons" printed outside
 * the LCD are only seen there: Android drops touches outside the screen). Its input device, its driver's files and the
 * maker's come from the head unit's profile ([TouchPanelSpec]); what the profile does not give is left alone.
 */
class TouchPanel private constructor(
    context: Context,
) {
    private val app = context.applicationContext
    private val prefs = context.applicationContext.createDeviceProtectedStorageContext().getSharedPreferences("touch", Context.MODE_PRIVATE)

    private val spec: TouchPanelSpec? get() = PlatformStore.get(app).hardware.touchPanel

    private fun matrixNode(): String? = spec?.matrixNode { File(it).exists() }

    private val listeners = CopyOnWriteArraySet<(TouchSample) -> Unit>()

    @Volatile
    private var reader: Thread? = null

    @Volatile
    private var process: Process? = null

    private val _last = MutableStateFlow<TouchSample?>(null)

    /** Last raw sample (while something listens). */
    val last: StateFlow<TouchSample?> = _last.asStateFlow()

    private val _readerError = MutableStateFlow("")
    val readerError: StateFlow<String> = _readerError.asStateFlow()

    // --- Calibration ---------------------------------------------------------------------------------------------

    fun readMatrix(): Gt9xxMatrix? = matrixNode()?.let { Gt9xxMatrix.parse(RootShell.read(it)) }

    /** Panel id used by the maker's calibration files: first 19 characters of the driver's file. */
    fun panelId(): String? = spec?.panelId?.let { RootShell.read(it) }?.take(19)?.takeIf { it.isNotBlank() }

    /** Same text as ivi-services (`TouchEventUtil.initTouchParameter`): the 7 values, each followed by a space. */
    fun writeMatrix(m: Gt9xxMatrix): Boolean = matrixNode()?.let { node -> RootShell.write(node, m.values().joinToString("") { "$it " }) } ?: false

    /** The maker keeps the calibration of this head unit in files. */
    val hasFactoryCalibration: Boolean get() = !spec?.calibration.isNullOrEmpty()

    /**
     * The maker's calibration of this panel, as its service applies it at boot: the first of [pointercalFiles] with the
     * node of the panel id (or a single node).
     */
    fun factoryMatrix(): Gt9xxMatrix? {
        val id = panelId()
        for (path in pointercalFiles()) {
            val nodes = RootShell.read(path)?.let(Pointercal::parse) ?: continue
            val m =
                nodes[id]
                    ?: id?.let { wanted -> nodes.entries.firstOrNull { it.key.trim() == wanted.trim() }?.value }
                    ?: nodes.values.singleOrNull()
            if (m != null) return m
        }
        return null
    }

    /** Calibration files the maker's service reads for this screen, in its order. */
    fun pointercalFiles(): List<String> {
        val dm = app.resources.displayMetrics
        val wm = app.getSystemService(android.view.WindowManager::class.java)
        val size = android.graphics.Point()
        @Suppress("DEPRECATION")
        runCatching { wm.defaultDisplay.getRealSize(size) }
        val w = maxOf(size.x, size.y).takeIf { it > 0 } ?: maxOf(dm.widthPixels, dm.heightPixels)
        val h = minOf(size.x, size.y).takeIf { it > 0 } ?: minOf(dm.widthPixels, dm.heightPixels)
        return spec?.calibrationFiles(w, h).orEmpty()
    }

    /** The maker's calibration back in the driver (and LibreHU's own forgotten). */
    fun restoreFactory(): Boolean {
        val m = factoryMatrix() ?: return false
        if (!writeMatrix(m)) return false
        prefs.edit().remove(KEY_MATRIX).apply()
        return true
    }

    /**
     * Applies and remembers [m]; also stores it in the maker's file when [forMaker]. [previous] (the matrix in
     * force before the calibration) is kept once as the backup.
     */
    fun saveCalibration(
        m: Gt9xxMatrix,
        forMaker: Boolean,
        previous: Gt9xxMatrix? = readMatrix(),
    ): Boolean {
        if (!writeMatrix(m)) return false
        val e = prefs.edit().putString(KEY_MATRIX, m.toString())
        if (previous != null && prefs.getString(KEY_BACKUP, null) == null) e.putString(KEY_BACKUP, previous.toString())
        e.apply()
        if (forMaker) {
            val id = panelId()
            // The file the maker's service reads first for this screen.
            val files = pointercalFiles()
            val target = files.firstOrNull { RootShell.read(it) != null } ?: files.lastOrNull()
            if (id != null && target != null) RootShell.write(target, Pointercal.upsert(RootShell.read(target), id, m))
        }
        return true
    }

    fun savedMatrix(): Gt9xxMatrix? = Gt9xxMatrix.parse(prefs.getString(KEY_MATRIX, null))

    fun backupMatrix(): Gt9xxMatrix? = Gt9xxMatrix.parse(prefs.getString(KEY_BACKUP, null))

    /** Matrix in force before the first LibreHU calibration. */
    fun restoreBackup(): Boolean {
        val b = backupMatrix() ?: return false
        if (!writeMatrix(b)) return false
        prefs.edit().remove(KEY_MATRIX).apply()
        return true
    }

    /**
     * At service start: the driver forgets the matrix at each boot and only the maker's service wrote it (from its
     * file); without it the touches land in the wrong place, as in TWRP. LibreHU's calibration when there is one, else
     * the maker's. Nothing on a head unit whose profile gives no such driver.
     */
    fun applySaved() {
        if (spec?.matrix == null) return
        val m = savedMatrix() ?: factoryMatrix()
        if (m == null) {
            Log.w(TAG, "No touch calibration to apply (no LibreHU calibration, no pointercal entry for ${panelId()})")
            return
        }
        if (readMatrix() != m && !writeMatrix(m)) Log.w(TAG, "Cannot apply the touch calibration")
    }

    // --- Panel missing at boot ----------------------------------------------------------------------------------

    private val recovering = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * No touch device (30/11/2026: Android started with the ignition off, the controller had no supply and every touch
     * driver failed its one probe; LibreHU/android_device_alps_ac8257_demo#3). Kernels of 01/12/2026 try the drivers
     * again at each screen on, and at once when asked ([TouchPanelSpec.retryProbe]). Once the panel is back: the calibration again
     * and the raw reader (front panel keys) started again; Android takes the device by itself. Nothing to do when the
     * panel is there, nor on a head unit without this request. Blocking (root, [RECOVER_WAIT_MS] at most): off the
     * main thread.
     */
    fun recoverIfMissing(reason: String) {
        val retry = spec?.retryProbe ?: return
        if (devicePath() != null) return
        if (!recovering.compareAndSet(false, true)) return
        try {
            val asked = RootShell.write(retry, "1")
            Log.i(TAG, "Touch panel missing ($reason): " + if (asked) "kernel asked to probe again" else "kernel without retry_probe, waiting for its screen-on try")
            val deadline = android.os.SystemClock.uptimeMillis() + RECOVER_WAIT_MS
            while (android.os.SystemClock.uptimeMillis() < deadline) {
                Thread.sleep(RECOVER_POLL_MS)
                if (devicePath() != null) {
                    Log.i(TAG, "Touch panel back ($reason): calibration and front panel keys again")
                    applySaved()
                    if (listeners.isNotEmpty()) ensureReader()
                    return
                }
            }
            Log.w(TAG, "Touch panel still missing ($reason)")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            recovering.set(false)
        }
    }

    // --- Raw events ----------------------------------------------------------------------------------------------

    fun addListener(l: (TouchSample) -> Unit) {
        listeners += l
        ensureReader()
    }

    fun removeListener(l: (TouchSample) -> Unit) {
        listeners -= l
        if (listeners.isEmpty()) stopReader()
    }

    private fun devicePath(): String? {
        val name = spec?.device ?: return null
        val devices = RootShell.read("/proc/bus/input/devices") ?: return null
        return InputEventParser.findHandler(devices, name)?.let { "/dev/input/$it" }
    }

    @Synchronized
    private fun ensureReader() {
        if (reader != null) return
        reader =
            Thread({
                try {
                    val path = devicePath() ?: throw IllegalStateException("touch panel \"${spec?.device ?: "?"}\" not found")
                    // Size of the records: that of the process reading the device, this one or root's cat
                    var reader64Bit = android.os.Process.is64Bit()
                    val input: InputStream =
                        if (File(path).canRead()) {
                            FileInputStream(path)
                        } else {
                            // First boot of the LibreHU ROM: root only comes at boot completed (touch buttons dead
                            // until the next reboot otherwise)
                            if (!RootShell.waitAvailable()) throw IllegalStateException("root needed to read $path")
                            val s = RootShell.stream(path) ?: throw IllegalStateException("root needed to read $path")
                            process = s.first
                            reader64Bit = android.os.Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()
                            s.second
                        }
                    _readerError.value = ""
                    val recordSize = InputEventParser.recordSize(reader64Bit)
                    Log.i(TAG, "Touch reader: $path, records of $recordSize bytes")
                    val parser =
                        InputEventParser(recordSize) { s ->
                            _last.value = s
                            for (l in listeners) l(s)
                        }
                    val buf = ByteArray(recordSize * 32)
                    input.use {
                        while (!Thread.currentThread().isInterrupted) {
                            val n = it.read(buf)
                            if (n < 0) break
                            parser.feed(buf, n)
                        }
                    }
                } catch (e: Exception) {
                    if (reader != null) _readerError.value = e.message ?: e.javaClass.simpleName
                    Log.w(TAG, "Touch reader: ${e.message}")
                } finally {
                    synchronized(this) { reader = null }
                }
            }, "touch-raw").apply {
                isDaemon = true
                start()
            }
    }

    @Synchronized
    private fun stopReader() {
        val t = reader
        reader = null
        process?.destroy()
        process = null
        t?.interrupt()
    }

    companion object {
        private const val TAG = "LibreHU-Touch"

        /** The kernel's own try comes 1 s after the screen on; a probe with its reset takes about 1 s more. */
        private const val RECOVER_WAIT_MS = 6_000L
        private const val RECOVER_POLL_MS = 500L
        private const val KEY_MATRIX = "matrix"
        private const val KEY_BACKUP = "backup"

        @Volatile
        private var instance: TouchPanel? = null

        fun get(context: Context): TouchPanel = instance ?: synchronized(this) { instance ?: TouchPanel(context).also { instance = it } }
    }
}
