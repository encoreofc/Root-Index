package com.rootindex.app.data.device

import android.content.Context
import android.os.Build
import android.provider.Settings
import java.security.MessageDigest

data class DeviceFingerprint(
    val manufacturer: String,
    val brand: String,
    val model: String,
    val device: String,      // internal codename (Build.DEVICE)
    val product: String,
    val board: String,
    val hardware: String,
    val sdkInt: Int,
    val release: String,
    val securityPatch: String,
    val buildId: String,
    val fingerprint: String, // full Build.FINGERPRINT, kept raw for reference
    val tags: String,
    val deviceKey: String    // SHA-256, dedup key (never the raw ANDROID_ID)
) {
    val brandName: String
        get() = manufacturer.ifBlank { brand }.replaceFirstChar { it.uppercase() }

    companion object {
        fun read(context: Context): DeviceFingerprint {
            val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
            // Key deliberately excludes Build.FINGERPRINT / patch: those change on every OTA update,
            // which would make the same phone look like a new device. Patch lives in the vote bucket.
            val key = sha256("$androidId|${Build.MANUFACTURER}|${Build.DEVICE}|${Build.BOARD}|${Build.HARDWARE}")
            return DeviceFingerprint(
                manufacturer = Build.MANUFACTURER.orEmpty(),
                brand = Build.BRAND.orEmpty(),
                model = Build.MODEL.orEmpty(),
                device = Build.DEVICE.orEmpty(),
                product = Build.PRODUCT.orEmpty(),
                board = Build.BOARD.orEmpty(),
                hardware = Build.HARDWARE.orEmpty(),
                sdkInt = Build.VERSION.SDK_INT,
                release = Build.VERSION.RELEASE.orEmpty(),
                securityPatch = Build.VERSION.SECURITY_PATCH.orEmpty(),
                buildId = Build.ID.orEmpty(),
                fingerprint = Build.FINGERPRINT.orEmpty(),
                tags = Build.TAGS.orEmpty(),
                deviceKey = key
            )
        }

        private fun sha256(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
