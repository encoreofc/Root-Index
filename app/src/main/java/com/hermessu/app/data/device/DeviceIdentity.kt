package com.hermessu.app.data.device

import android.os.Build
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * What the RootIndex server is told about a phone's build, and nothing else.
 *
 * The fields are exactly the ones the Worker's `/v1/report` accepts under `identity`: the build
 * fingerprint, the vbmeta digest (together they name one exact signed firmware), and the model
 * details. Never read, never sent: IMEI, serial number, accounts, Android ID, location, IP.
 *
 * The parsing is plain Kotlin on a `Map` of system properties ([fromProps]), so unit tests can reach
 * it. [readThisPhone] is the thin part that asks the phone. For a phone on a cable the same
 * [parseGetprop] + [fromProps] work on the text that `adb shell getprop` returns.
 *
 * The limits below copy the server's own (`cleanIdentity` in worker.js). The server throws a whole
 * report away when the vbmeta digest is not plain hex, so anything doubtful is dropped here first.
 */
data class DeviceIdentity(
    val fingerprint: String,
    /** Lowercase hex, 40 to 128 characters, or "" when the phone does not say. */
    val vbmetaDigest: String,
    val brand: String,
    val manufacturer: String,
    val model: String,
    val device: String,
    val product: String,
    val board: String,
    val region: String,
    val displayId: String,
    val incremental: String,
    val android: String,
    val sdk: Int?,
    val securityPatch: String,
    /** "a" or "b" or "". No underscore: the server stores the slot as plain metadata. */
    val slot: String
) {

    /** The server refuses a report without a fingerprint of at least 10 characters and a model. */
    val usable: Boolean
        get() = fingerprint.length >= MIN_FINGERPRINT && model.isNotEmpty()

    /**
     * True when [vbmetaDigest] is known. Only then can the server answer "exact match": without it
     * the best answer is "same fingerprint", which is a warning, not a green light.
     */
    val hasDigest: Boolean
        get() = vbmetaDigest.isNotEmpty()

    /** The `identity` object of a `POST /v1/report` body. Same key names as the server reads. */
    fun toJson(): String {
        val sb = StringBuilder("{")
        fun text(key: String, value: String) {
            if (sb.length > 1) sb.append(',')
            sb.append('"').append(key).append("\":\"").append(escape(value)).append('"')
        }
        text("fingerprint", fingerprint)
        text("vbmeta_digest", vbmetaDigest)
        text("brand", brand)
        text("manufacturer", manufacturer)
        text("model", model)
        text("device", device)
        text("product", product)
        text("board", board)
        text("region", region)
        text("display_id", displayId)
        text("incremental", incremental)
        text("android", android)
        if (sdk != null) sb.append(",\"sdk\":").append(sdk)
        text("security_patch", securityPatch)
        text("slot", slot)
        return sb.append('}').toString()
    }

    companion object {

        const val MIN_FINGERPRINT = 10

        private val HEX_DIGEST = Regex("[0-9a-f]{40,128}")
        private val PROP_LINE = Regex("""^\[(.+?)]: \[(.*)]$""")

        /** `getprop` with no argument prints one `[name]: [value]` per line. Anything else is skipped. */
        fun parseGetprop(text: String): Map<String, String> {
            val result = HashMap<String, String>()
            text.lineSequence().forEach { raw ->
                PROP_LINE.find(raw.trim())?.let { result[it.groupValues[1]] = it.groupValues[2] }
            }
            return result
        }

        /** Builds the identity from system properties. Pure: no phone, no Android. */
        fun fromProps(props: Map<String, String>): DeviceIdentity {
            fun first(max: Int, vararg keys: String): String {
                for (k in keys) {
                    val v = props[k]?.trim().orEmpty()
                    if (v.isNotEmpty()) return v.take(max)
                }
                return ""
            }

            val digest = first(128, "ro.boot.vbmeta.digest").lowercase(Locale.ROOT)
            val sdkValue = first(4, "ro.build.version.sdk").toIntOrNull()

            return DeviceIdentity(
                fingerprint = first(300, "ro.build.fingerprint", "ro.system.build.fingerprint"),
                vbmetaDigest = if (HEX_DIGEST.matches(digest)) digest else "",
                brand = first(60, "ro.product.brand", "ro.product.system.brand", "ro.product.vendor.brand"),
                manufacturer = first(
                    60, "ro.product.manufacturer", "ro.product.system.manufacturer", "ro.product.vendor.manufacturer"
                ),
                model = first(80, "ro.product.model", "ro.product.system.model", "ro.product.vendor.model"),
                device = first(80, "ro.product.device", "ro.product.system.device", "ro.product.vendor.device"),
                product = first(80, "ro.product.name", "ro.product.system.name", "ro.product.vendor.name"),
                board = first(80, "ro.product.board", "ro.board.platform"),
                region = first(40, "ro.csc.sales_code", "ro.boot.hwc", "ro.boot.hwcountry", "ro.vendor.oplus.regionmark"),
                displayId = first(120, "ro.build.display.id"),
                incremental = first(80, "ro.build.version.incremental"),
                android = first(20, "ro.build.version.release"),
                sdk = sdkValue?.takeIf { it in 1..99 },
                securityPatch = first(20, "ro.build.version.security_patch"),
                slot = first(4, "ro.boot.slot_suffix").removePrefix("_")
            )
        }

        /**
         * Asks THIS phone. No root and no permission needed: `getprop` is open to every app.
         * Blocking, a few milliseconds; call from a background thread.
         */
        fun readThisPhone(): DeviceIdentity {
            val props = HashMap(readAllProperties())
            // The framework's own copies fill in whatever `getprop` would not show.
            fun fill(key: String, value: String?) {
                if (props[key].isNullOrBlank() && !value.isNullOrBlank()) props[key] = value
            }
            fill("ro.build.fingerprint", Build.FINGERPRINT)
            fill("ro.product.brand", Build.BRAND)
            fill("ro.product.manufacturer", Build.MANUFACTURER)
            fill("ro.product.model", Build.MODEL)
            fill("ro.product.device", Build.DEVICE)
            fill("ro.product.name", Build.PRODUCT)
            fill("ro.build.display.id", Build.DISPLAY)
            fill("ro.build.version.incremental", Build.VERSION.INCREMENTAL)
            fill("ro.build.version.release", Build.VERSION.RELEASE)
            fill("ro.build.version.sdk", Build.VERSION.SDK_INT.toString())
            fill("ro.build.version.security_patch", Build.VERSION.SECURITY_PATCH)
            return fromProps(props)
        }

        private fun readAllProperties(): Map<String, String> = try {
            val process = ProcessBuilder("getprop").redirectErrorStream(true).start()
            val text = process.inputStream.bufferedReader().readText()
            process.waitFor(5, TimeUnit.SECONDS)
            parseGetprop(text)
        } catch (_: Exception) {
            emptyMap()
        }

        /** JSON string escaping: quote, backslash and control characters. */
        internal fun escape(s: String): String {
            val sb = StringBuilder(s.length + 8)
            for (c in s) {
                when {
                    c == '"' -> sb.append("\\\"")
                    c == '\\' -> sb.append("\\\\")
                    c == '\n' -> sb.append("\\n")
                    c == '\r' -> sb.append("\\r")
                    c == '\t' -> sb.append("\\t")
                    c < ' ' -> sb.append(String.format(Locale.ROOT, "\\u%04x", c.code))
                    else -> sb.append(c)
                }
            }
            return sb.toString()
        }
    }
}
