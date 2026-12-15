package com.k24.rewards

import android.os.Build
import java.io.File

data class DeviceRisk(
    val rooted: Boolean,
    val emulator: Boolean
)

/**
 * Basic root and emulator detection. It never throws and never blocks the
 * whole app: the flags are sent to the server on bind, and the server blocks
 * only earning for such devices. The owner can reset the block from the admin
 * app (Reset lock) if it was a false positive.
 */
object DeviceRiskDetector {

    private val rootPaths = listOf(
        "/system/app/Superuser.apk",
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/su/bin/su",
        "/data/local/su",
        "/data/local/bin/su",
        "/data/local/xbin/su",
        "/system/sd/xbin/su",
        "/system/bin/failsafe/su",
        "/system/xbin/daemonsu",
        "/system/xbin/busybox",
        "/sbin/.magisk",
        "/data/adb/magisk",
        "/data/adb/modules"
    )

    private val emulatorFiles = listOf(
        "/dev/qemu_pipe",
        "/dev/qemu_trace",
        "/dev/socket/qemud",
        "/dev/socket/genyd",
        "/dev/socket/baseband_genyd"
    )

    fun detect(): DeviceRisk {
        return DeviceRisk(rooted = detectRoot(), emulator = detectEmulator())
    }

    private fun detectRoot(): Boolean {
        return try {
            if (rootPaths.any { path -> safeExists(path) }) return true
            val tags = Build.TAGS
            if (tags != null && tags.contains("test-keys")) return true
            false
        } catch (t: Throwable) {
            false
        }
    }

    private fun detectEmulator(): Boolean {
        return try {
            if (emulatorFiles.any { path -> safeExists(path) }) return true
            val fingerprint = (Build.FINGERPRINT ?: "").lowercase()
            val model = (Build.MODEL ?: "").lowercase()
            val product = (Build.PRODUCT ?: "").lowercase()
            val hardware = (Build.HARDWARE ?: "").lowercase()
            val brand = (Build.BRAND ?: "").lowercase()
            val manufacturer = (Build.MANUFACTURER ?: "").lowercase()

            if (fingerprint.startsWith("generic") || fingerprint.startsWith("unknown")) return true
            if (fingerprint.contains("generic") && fingerprint.contains("sdk")) return true
            if (model.contains("sdk") || model.contains("emulator") || model.contains("android sdk built for")) return true
            if (product.contains("sdk") || product.contains("emulator") || product.contains("google_sdk") ||
                product.contains("vbox") || product.contains("genymotion")
            ) return true
            if (hardware == "goldfish" || hardware == "ranchu" || hardware.contains("vbox") || hardware.contains("qemu")) return true
            if (brand.startsWith("generic") || manufacturer.contains("genymotion")) return true
            false
        } catch (t: Throwable) {
            false
        }
    }

    private fun safeExists(path: String): Boolean {
        return try {
            File(path).exists()
        } catch (t: Throwable) {
            false
        }
    }
}
