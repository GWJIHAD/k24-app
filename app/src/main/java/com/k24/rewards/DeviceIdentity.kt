package com.k24.rewards

import android.content.Context
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowManager
import java.security.MessageDigest
import java.util.Locale
import java.util.TimeZone

data class DeviceFingerprint(
    val model: String,
    val screen: String,
    val timezone: String,
    val locale: String
)

object DeviceIdentity {

    /** Raw ANDROID_ID. It is sent once to /api/device/bind and hashed on the server. */
    fun androidId(context: Context): String {
        return try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)?.trim().orEmpty()
        } catch (t: Throwable) {
            ""
        }
    }

    fun fingerprint(context: Context): DeviceFingerprint {
        val metrics = DisplayMetrics()
        try {
            @Suppress("DEPRECATION")
            val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
        } catch (t: Throwable) {
            val fallback = context.resources.displayMetrics
            metrics.widthPixels = fallback.widthPixels
            metrics.heightPixels = fallback.heightPixels
            metrics.densityDpi = fallback.densityDpi
        }
        val longSide = maxOf(metrics.widthPixels, metrics.heightPixels)
        val shortSide = minOf(metrics.widthPixels, metrics.heightPixels)
        val model = listOf(Build.MANUFACTURER, Build.MODEL)
            .map { it?.trim().orEmpty() }
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .ifBlank { "Android" }
            .take(120)
        return DeviceFingerprint(
            model = model,
            screen = "${longSide}x${shortSide}@${metrics.densityDpi}",
            timezone = TimeZone.getDefault().id,
            locale = Locale.getDefault().toLanguageTag()
        )
    }

    /** Same string the server hashes: model|screen|timezone|locale */
    fun fingerprintHash(fingerprint: DeviceFingerprint): String {
        return sha256(
            listOf(fingerprint.model, fingerprint.screen, fingerprint.timezone, fingerprint.locale)
                .joinToString("|")
        )
    }

    /**
     * Apps inside a dual space / clone space run as a secondary Android user.
     * Their app UID is userId * 100000 + appId, so it is >= 100000. The owner
     * user (user 0) has UIDs between 10000 and 99999.
     */
    fun isCloneSpace(): Boolean {
        return Process.myUid() / 100000 != 0
    }

    private fun sha256(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { String.format(Locale.US, "%02x", it) }
    }
}
