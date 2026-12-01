package org.librehu.service

import android.content.pm.PackageManager
import android.content.pm.Signature
import java.security.MessageDigest

/**
 * "Signed like us" for the LibreHU apps, key rotation included (the apps move from the first LibreHU key to the LibreHU
 * apps key 2026 by APK key rotation, `tools/ci/sign_apps_key_2026.sh`).
 *
 * Android 9 to 12 `checkSignatures` only compares the current signers: during the rotation an app still on the first
 * key and an app already rotated would not match. Here an app is signed like [us] when its current signer is ours, or
 * when its signing history (proof of rotation, oldest first) holds our current signer: it is newer than us. An app
 * signed only with an older key of ours (the first key is public) is not.
 */
object Signers {
    /** The app of [uid] is signed like the package [us]. */
    fun uidSignedLike(
        pm: PackageManager,
        us: String,
        uid: Int,
    ): Boolean = pm.getPackagesForUid(uid).orEmpty().any { signedLike(pm, us, it) }

    /** [pkg] is signed like the package [us] (same current signer, or ours in its signing history). */
    fun signedLike(
        pm: PackageManager,
        us: String,
        pkg: String,
    ): Boolean {
        if (runCatching { pm.checkSignatures(us, pkg) == PackageManager.SIGNATURE_MATCH }.getOrDefault(false)) return true
        val ours = runCatching { current(pm, us) }.getOrNull().orEmpty()
        val theirs = runCatching { history(pm, pkg) }.getOrNull().orEmpty()
        return ours.isNotEmpty() && theirs.containsAll(ours)
    }

    /** SHA-256 of the current signing certificates of [pkg]. */
    fun current(
        pm: PackageManager,
        pkg: String,
    ): Set<String> {
        val s = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo ?: return emptySet()
        val certs = if (s.hasMultipleSigners()) s.apkContentsSigners else s.signingCertificateHistory?.takeLast(1)?.toTypedArray()
        return digests(certs)
    }

    /** SHA-256 of every certificate [pkg] has proven it may use (current signers and rotation history). */
    fun history(
        pm: PackageManager,
        pkg: String,
    ): Set<String> {
        val s = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo ?: return emptySet()
        return digests(if (s.hasMultipleSigners()) s.apkContentsSigners else s.signingCertificateHistory)
    }

    private fun digests(certs: Array<Signature>?): Set<String> =
        certs.orEmpty().map { c -> MessageDigest.getInstance("SHA-256").digest(c.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
}
