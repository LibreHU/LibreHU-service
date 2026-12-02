package org.librehu.service.bt

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import org.librehu.service.root.RootShell

/**
 * Runtime permissions of the Bluetooth APIs from Android 12 (API 31): BLUETOOTH_CONNECT (name, bonded devices,
 * profiles, connect) and BLUETOOTH_SCAN (discovery). Below Android 12 they do not exist and nothing is asked.
 *
 * The UJC201 ROMs (Android 9 / 10) never need them; a head unit on Android 12+ (crDroid, other units) does: without
 * them the first Bluetooth call threw SecurityException in LibreHuService.onCreate and the app never started.
 */
object BtPermissions {
    private const val TAG = "LibreHU-BT"

    val RUNTIME: Array<String> =
        if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        } else {
            emptyArray()
        }

    fun granted(context: Context): Boolean = RUNTIME.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /**
     * With root, grants the missing ones to this app (a fresh install, before anyone opened it). Blocking: call it off
     * the main thread. True when all are granted afterwards.
     */
    fun grantWithRoot(context: Context): Boolean {
        if (granted(context)) return true
        val missing = RUNTIME.filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        val command = missing.joinToString("; ") { "pm grant ${context.packageName} $it" }
        val out = RootShell.run(command, timeoutS = 15)
        Log.i(TAG, "Bluetooth permissions by root (${missing.joinToString()}): ${if (out == null) "no root" else "done"}")
        return granted(context)
    }
}
