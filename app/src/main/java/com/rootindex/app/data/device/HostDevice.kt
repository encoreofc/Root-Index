package com.rootindex.app.data.device

import android.os.Build
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * What can be read about THIS phone without root: model, Android, kernel, bootloader state, slot.
 * Everything comes from the system's own properties, so it works on any phone and needs no permission.
 */
data class HostDevice(
    val name: String,
    val codename: String,
    val android: String,
    val securityPatch: String?,
    val kernel: String,
    val abi: String,
    val bootloader: Bootloader,
    val verifiedBoot: String?,
    val slot: String?,
    val selinux: String?,
    val build: String
) {
    enum class Bootloader { LOCKED, UNLOCKED, UNKNOWN }

    companion object {

        /** Reads everything. Blocking, a few milliseconds; call from a background thread. */
        fun read(): HostDevice {
            val props = allProperties()
            fun p(key: String): String? = props[key]?.trim()?.takeIf { it.isNotEmpty() }

            val maker = Build.MANUFACTURER.orEmpty().trim()
            val model = Build.MODEL.orEmpty().trim()
            val name = when {
                model.isEmpty() -> maker.ifEmpty { "Unknown phone" }
                maker.isEmpty() || model.startsWith(maker, ignoreCase = true) -> model
                else -> "${maker.replaceFirstChar { it.titlecase(Locale.ROOT) }} $model"
            }

            val locked = when (p("ro.boot.vbmeta.device_state")) {
                "locked" -> Bootloader.LOCKED
                "unlocked" -> Bootloader.UNLOCKED
                else -> when (p("ro.boot.flash.locked")) {
                    "1" -> Bootloader.LOCKED
                    "0" -> Bootloader.UNLOCKED
                    else -> Bootloader.UNKNOWN
                }
            }

            val suffix = p("ro.boot.slot_suffix")?.removePrefix("_")?.uppercase(Locale.ROOT)

            return HostDevice(
                name = name,
                codename = Build.DEVICE.orEmpty(),
                android = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                securityPatch = Build.VERSION.SECURITY_PATCH?.takeIf { it.isNotBlank() },
                kernel = System.getProperty("os.version").orEmpty().ifBlank { "Unknown" },
                abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "Unknown",
                bootloader = locked,
                verifiedBoot = p("ro.boot.verifiedbootstate"),
                slot = suffix,
                selinux = readSelinux(),
                build = Build.DISPLAY.orEmpty()
            )
        }

        /** `getprop` with no argument lists every property as `[name]: [value]`; one call is far cheaper than many. */
        private fun allProperties(): Map<String, String> = try {
            val process = ProcessBuilder("getprop").redirectErrorStream(true).start()
            val text = process.inputStream.bufferedReader().readText()
            process.waitFor(5, TimeUnit.SECONDS)
            val result = HashMap<String, String>()
            val line = Regex("""^\[(.+?)]: \[(.*)]$""")
            text.lineSequence().forEach { raw ->
                line.find(raw.trim())?.let { result[it.groupValues[1]] = it.groupValues[2] }
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }

        /** Most phones hide this from apps; null then. With root the Home screen asks `getenforce` instead. */
        private fun readSelinux(): String? = try {
            when (File("/sys/fs/selinux/enforce").readText().trim()) {
                "1" -> "Enforcing"
                "0" -> "Permissive"
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }
}
