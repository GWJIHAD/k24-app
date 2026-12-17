package com.k24.rewards

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest
import java.util.Locale

/**
 * Refuses to run when the APK was re-signed with a different certificate.
 *
 * Add the SHA-256 of YOUR signing certificate (lowercase hex, no colons) to
 * `allowedSha256` before you ship a release build. Find it with:
 *   keytool -list -v -keystore YOUR_KEYSTORE.jks -alias YOUR_ALIAS
 * or, on a signed APK:
 *   apksigner verify --print-certs app-release.apk
 *
 * Until at least one hash is pasted, debug builds skip this check (so the
 * debug APK runs) and release builds refuse to run. A Play Store / release
 * build with the hash in the list rejects any re-signed copy.
 */
object SignatureCheck {

    // Release signing certificate (k24-signing.jks, alias k24).
    private val allowedSha256 = listOf<String>(
        "02272cd478fbb278b2b7f7aa2623e0b3a2a3cacd87beac0781ddd63819689944"
    )

    fun isAllowed(context: Context): Boolean {
        if (allowedSha256.isEmpty()) return BuildConfig.DEBUG
        return try {
            val signatures = currentSignatures(context) ?: return false
            val hashes = signatures.map { sha256(it) }
            hashes.any { allowedSha256.contains(it) }
        } catch (t: Throwable) {
            false
        }
    }

    private fun currentSignatures(context: Context): Array<android.content.pm.Signature>? {
        val pm = context.packageManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val signing = info.signingInfo ?: return null
            if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures
        }
    }

    private fun sha256(signature: android.content.pm.Signature): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
        return bytes.joinToString("") { String.format(Locale.US, "%02x", it) }
    }
}
