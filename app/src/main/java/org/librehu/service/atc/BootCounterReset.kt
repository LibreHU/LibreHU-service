package org.librehu.service.atc

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.librehu.core.unit.BootCounter
import org.librehu.service.LibreHuService
import org.librehu.service.ServiceState
import org.librehu.service.platform.PlatformStore
import org.librehu.service.power.StandbyJournal
import org.librehu.service.root.RootShell
import org.librehu.service.ui.UiPrefs

/**
 * Sets the boot loader's counter ([BootCounter]) back to 0 once Android has started, as Jancar's own Android does:
 * without it, LineageOS leaves the count going up and the sixth start does not go straight to Android. On by default,
 * and only on the two Jancar units that have the counter, once the head unit is settled ([BootCounter.allowed]).
 */
object BootCounterReset {
    private const val TAG = "LibreHU-BootCounter"

    /** Saved choice ([LibreHuService.prefs]), true by default. */
    const val PREF_AUTO = "boot_counter_auto"
    private const val PREF_BOOT = "boot_counter_boot"
    private const val PREF_FOUND = "boot_counter_found"
    private const val POLL_MS = 3_000L

    /** After that, the setup is left for a later start. */
    private const val WAIT_MS = 10 * 60_000L

    private val _reading = MutableStateFlow<BootCounter.Reading?>(null)

    /** Last answer of the MetaZone, null before the first one. */
    val reading: StateFlow<BootCounter.Reading?> = _reading.asStateFlow()

    private val _found = MutableStateFlow<Int?>(null)

    /** Count found when Android started this time, null when it was not looked at. */
    val found: StateFlow<Int?> = _found.asStateFlow()

    fun enabled(context: Context): Boolean = LibreHuService.prefs(context).getBoolean(PREF_AUTO, true)

    fun setEnabled(
        context: Context,
        on: Boolean,
    ) {
        LibreHuService.prefs(context).edit().putBoolean(PREF_AUTO, on).apply()
    }

    /** [found] kept across a restart of the service: the reset is made once per start of Android. */
    private fun foundAtThisStart(context: Context): Int? {
        val p = LibreHuService.prefs(context)
        val boot = bootNumber(context) ?: return null
        return if (p.getInt(PREF_BOOT, -1) == boot) p.getInt(PREF_FOUND, 0) else null
    }

    /** Reads the counter, and sets it back to 0 with [reset]; nothing is done on another head unit. Blocking. */
    @Synchronized
    fun check(
        context: Context,
        reset: Boolean,
    ): BootCounter.Reading? {
        val unit = unitAllowed(context) ?: return null
        return AtcTools.bootCounter(context, unit, reset).also { _reading.value = it }
    }

    /** At the service's start: once per boot, after Android has finished starting. */
    fun start(context: Context) {
        val app = context.applicationContext
        if (BootCounter.unit(PlatformStore.get(app).match.value.profile) == null) return
        _found.value = foundAtThisStart(app)
        if (_found.value != null || !enabled(app)) return
        Thread({ run(app) }, "boot-counter").start()
    }

    private fun run(context: Context) {
        if (!waitStarted(context)) return
        if (!RootShell.waitAvailable()) {
            log("Boot counter: no root, left as it is")
            return
        }
        when (val r = check(context, reset = true)) {
            is BootCounter.Reading.Value -> {
                bootNumber(context)?.let {
                    LibreHuService.prefs(context).edit().putInt(PREF_BOOT, it).putInt(PREF_FOUND, r.before).apply()
                }
                _found.value = r.before
                // 1 is this very start; more: earlier starts did not reach this point.
                if (r.before > 1) {
                    StandbyJournal.get(context).add("Boot counter: ${r.before} starts since the last reset, set back to ${r.now}")
                } else {
                    log("Boot counter: ${r.before} -> ${r.now}")
                }
            }

            is BootCounter.Reading.Unexpected -> log("Boot counter: ${r.value} is not a count, left as it is")

            is BootCounter.Reading.Failed -> log("Boot counter: ${r.reason}")

            BootCounter.Reading.NoRoot -> log("Boot counter: no root, left as it is")

            null -> Unit
        }
    }

    /** Waits for the end of Android's start and for the head unit to be settled (quick setup); false after [WAIT_MS]. */
    private fun waitStarted(context: Context): Boolean {
        var waited = 0L
        while (waited < WAIT_MS) {
            if (property("sys.boot_completed") == "1" && unitAllowed(context) != null) return true
            try {
                Thread.sleep(POLL_MS)
            } catch (_: InterruptedException) {
                return false
            }
            waited += POLL_MS
        }
        return false
    }

    private fun unitAllowed(context: Context): BootCounter.JancarUnit? {
        val match = PlatformStore.get(context).match.value
        return if (BootCounter.allowed(match, UiPrefs.isSetupDone(context))) BootCounter.unit(match.profile) else null
    }

    /** Android's own count of its starts: tells this start from the previous one. */
    private fun bootNumber(context: Context): Int? =
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1).takeIf { it >= 0 }

    @SuppressLint("PrivateApi")
    private fun property(name: String): String =
        runCatching {
            Class
                .forName("android.os.SystemProperties")
                .getMethod("get", String::class.java)
                .invoke(null, name) as String
        }.getOrDefault("")

    private fun log(message: String) {
        Log.i(TAG, message)
        ServiceState.addLog(message)
    }
}
