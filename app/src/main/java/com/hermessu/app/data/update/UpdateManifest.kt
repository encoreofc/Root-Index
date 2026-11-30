package com.hermessu.app.data.update

import org.json.JSONObject

/** Any problem in the update flow that should be shown to the person as plain text. */
class UpdateException(message: String) : Exception(message)

/**
 * The update.json that CI attaches to every GitHub release (scripts/make_update_manifest.py).
 * Nothing in it is trusted until the downloaded APK itself has been checked against it.
 */
data class UpdateManifest(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val size: Long,
    val certSha256: String,
    val notes: String
) {
    companion object {
        const val MAX_JSON_BYTES = 64 * 1024
        const val MAX_APK_BYTES = 250L * 1024 * 1024

        private val HEX64 = Regex("[0-9a-fA-F]{64}")
        private const val LATEST_SUFFIX = "latest/download/update.json"

        /**
         * The only place an APK may come from: this repo's own release downloads.
         * From ".../releases/latest/download/update.json" this gives ".../releases/download/".
         * Null when the update address is empty or not in that shape (the updater then stays off).
         */
        fun releasePrefix(updateUrl: String): String? =
            if (updateUrl.startsWith("https://github.com/") && updateUrl.endsWith(LATEST_SUFFIX))
                updateUrl.removeSuffix(LATEST_SUFFIX) + "download/"
            else null

        /** Throws [UpdateException] for anything that does not look exactly like a manifest CI would write. */
        fun parse(text: String, releasePrefix: String): UpdateManifest {
            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                throw UpdateException("update.json is not valid JSON")
            }
            val code = json.optInt("versionCode", -1)
            if (code <= 0) throw UpdateException("update.json has no valid versionCode")

            val name = json.optString("versionName", "")
            if (name.isEmpty() || name.length > 40) throw UpdateException("update.json has no valid versionName")

            val url = json.optString("apkUrl", "")
            if (!url.startsWith(releasePrefix) || url.length > 300 || url.any { it.isWhitespace() } || url.contains(".."))
                throw UpdateException("The APK address is not from this app's own GitHub releases")

            val sha = json.optString("sha256", "")
            if (!HEX64.matches(sha)) throw UpdateException("update.json has no valid sha256")

            val cert = json.optString("certSha256", "")
            if (!HEX64.matches(cert)) throw UpdateException("update.json has no valid certSha256")

            val size = json.optLong("size", -1L)
            if (size <= 0L || size > MAX_APK_BYTES) throw UpdateException("update.json has no valid size")

            return UpdateManifest(
                versionCode = code,
                versionName = name,
                apkUrl = url,
                sha256 = sha.lowercase(),
                size = size,
                certSha256 = cert.lowercase(),
                notes = json.optString("notes", "").take(2000)
            )
        }
    }
}
