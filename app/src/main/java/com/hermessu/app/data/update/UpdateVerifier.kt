package com.hermessu.app.data.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.hermessu.app.BuildConfig
import java.io.File
import java.security.MessageDigest

/**
 * Everything that must be true before a downloaded APK is handed to the installer:
 * same size and SHA-256 as the manifest, same package, a newer versionCode, and a signing
 * certificate equal both to the manifest's and to the certificate of the app that is running now.
 * Android would also refuse a different key, but this check says so before anything is installed.
 */
object UpdateVerifier {

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return hex(md.digest())
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    /** SHA-256 of the signing certificate that is in force for this package info, or null if unreadable. */
    @Suppress("DEPRECATION")
    private fun currentCertDigest(info: PackageInfo): String? {
        var sig: Signature? = null
        if (Build.VERSION.SDK_INT >= 28) {
            val signing = info.signingInfo
            if (signing != null && !signing.hasMultipleSigners()) {   // this app is signed by one key only
                sig = signing.signingCertificateHistory?.lastOrNull()
            }
        } else {
            val all = info.signatures
            if (all != null && all.size == 1) sig = all[0]
        }
        if (sig == null) return null
        return hex(MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()))
    }

    @Suppress("DEPRECATION")
    private fun certFlags(): Int =
        if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    /** Certificate digest of the app that is running now. */
    fun ownCertDigest(context: Context): String? = try {
        currentCertDigest(context.packageManager.getPackageInfo(context.packageName, certFlags()))
    } catch (e: Exception) {
        null
    }

    /** Null when the APK may be installed, otherwise the reason it may not. */
    fun problem(context: Context, apk: File, manifest: UpdateManifest): String? {
        if (!apk.isFile) return "The downloaded file is missing"
        if (apk.length() != manifest.size) return "The downloaded file has the wrong size"
        if (sha256(apk) != manifest.sha256) return "The downloaded file does not match its SHA-256"

        val info = context.packageManager.getPackageArchiveInfo(apk.path, certFlags())
            ?: return "The downloaded file is not a readable APK"
        if (info.packageName != context.packageName) return "The APK is for a different app"
        if (PackageInfoCompat.getLongVersionCode(info) != manifest.versionCode.toLong())
            return "The APK's version does not match update.json"
        if (manifest.versionCode <= BuildConfig.VERSION_CODE) return "The APK is not newer than this app"

        val apkCert = currentCertDigest(info) ?: return "The APK's signing certificate could not be read"
        if (apkCert != manifest.certSha256) return "The APK is signed with a different key than update.json says"
        val own = ownCertDigest(context) ?: return "This app's own signing certificate could not be read"
        if (apkCert != own) return "The APK is signed with a different key than this app"
        return null
    }
}
