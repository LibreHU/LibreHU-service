package org.librehu.service

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.SystemClock
import java.security.MessageDigest

/**
 * The LibreHU apps signed with the **LibreHU apps key 2026** (alias `librehu-apps`), the key of the apps made since
 * 30/11/2026 (LibreHU Dashcam first); the older apps move to it by APK key rotation (`tools/ci/sign_apps_key_2026.sh`,
 * the 2026 key then follows the first one in their signing history).
 *
 * Android 9 cannot grant them the signature permission [LibreHu.PERMISSION_VEHICLE] (defined by this service with the
 * first key; `knownSigner` needs Android 12), so the vehicle broadcasts also go to each of them by package name
 * ([send]): an explicit broadcast reaches that app only, and only once its signing certificate was checked here. Their
 * receivers still require [LibreHu.PERMISSION_VEHICLE] from the sender (held by this service), so nothing else can fake
 * the values. The service's API ([ServiceAccess]) allows them at once, like the apps signed with the first key.
 */
object NewKeyApps {
    /** SHA-256 of the certificate of the LibreHU apps key 2026 (CN=LibreHU Apps, O=LibreHU). */
    const val CERT_SHA256 = "a6953f51d21979450cfe38729eb0b71b7642a3a2536f5fa806eed5fd7c42afc4"

    private const val REFRESH_MS = 60_000L

    @Volatile
    private var cache: List<String> = emptyList()

    @Volatile
    private var cachedAt = Long.MIN_VALUE / 2

    /** Installed apps signed with the 2026 key, refreshed at most once a minute. */
    fun packages(context: Context): List<String> {
        val now = SystemClock.elapsedRealtime()
        if (now - cachedAt < REFRESH_MS) return cache
        val found =
            runCatching {
                @Suppress("DEPRECATION")
                context.packageManager
                    .getInstalledPackages(PackageManager.GET_SIGNING_CERTIFICATES)
                    .filter { signedWithNewKey(it) }
                    .map { it.packageName }
            }.getOrDefault(cache)
        cache = found
        cachedAt = now
        return found
    }

    /** [pkg] is signed with the 2026 key (or has it in its signing history after a rotation). */
    fun isSigned(
        context: Context,
        pkg: String,
    ): Boolean =
        runCatching {
            signedWithNewKey(context.packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES))
        }.getOrDefault(false)

    /**
     * Sends [intent] to every app signed with the 2026 key that does not hold [LibreHu.PERMISSION_VEHICLE], one
     * explicit copy each. An app that holds it already got the broadcast sent under that permission: after the key
     * rotation of the LibreHU apps (first key → 2026 key) every LibreHU app has the 2026 key in its history and Android
     * grants them the permission (same current signer as this service), so they would get each broadcast twice.
     */
    fun send(
        context: Context,
        intent: Intent,
    ) {
        val pm = context.packageManager
        for (pkg in packages(context)) {
            if (runCatching { pm.checkPermission(LibreHu.PERMISSION_VEHICLE, pkg) == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)) continue
            runCatching { context.sendBroadcast(Intent(intent).setPackage(pkg)) }
        }
    }

    private fun signedWithNewKey(info: PackageInfo): Boolean {
        val signing = info.signingInfo ?: return false
        val certs = if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory
        return certs.orEmpty().any { sha256(it.toByteArray()) == CERT_SHA256 }
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
