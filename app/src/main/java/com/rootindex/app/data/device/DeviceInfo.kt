package com.rootindex.app.data.device

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.view.Display
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

enum class SpecIcon { PHONE, TAG, CHIP, MEMORY, STORAGE, DISPLAY, BATTERY, SYSTEM, CALENDAR, TERMINAL, LOCK, SHIELD, KEY }

/** [value] null means the phone did not report it. Nothing is guessed. */
data class Spec(val icon: SpecIcon, val label: String, val value: String?)

data class SpecSection(val title: String, val items: List<Spec>)

/** Read-only device details for display. None of this needs root or a runtime permission. */
object DeviceInfo {

    suspend fun read(context: Context): List<SpecSection> = withContext(Dispatchers.IO) {
        listOf(
            SpecSection("Hardware", hardware(context)),
            SpecSection("Display and memory", displayAndMemory(context)),
            SpecSection("Battery", battery(context)),
            SpecSection("Software", software()),
            SpecSection("Security", security())
        )
    }

    private fun String?.known(): String? =
        this?.trim()?.takeIf { it.isNotEmpty() && !it.equals(Build.UNKNOWN, ignoreCase = true) }

    private fun run(vararg cmd: String): String? = try {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        if (!p.waitFor(3, TimeUnit.SECONDS)) {
            p.destroyForcibly()
            null
        } else {
            val out = p.inputStream.bufferedReader().readText()
            if (p.exitValue() == 0) out.known() else null
        }
    } catch (e: Exception) {
        null
    }

    private fun prop(key: String) = run("getprop", key)

    private fun hardware(context: Context): List<Spec> {
        val soc = if (Build.VERSION.SDK_INT >= 31) {
            listOfNotNull(Build.SOC_MANUFACTURER.known(), Build.SOC_MODEL.known()).joinToString(" ").known()
        } else null
        return listOf(
            Spec(SpecIcon.PHONE, "Manufacturer", Build.MANUFACTURER.known()),
            Spec(SpecIcon.TAG, "Brand", Build.BRAND.known()),
            Spec(SpecIcon.PHONE, "Model", Build.MODEL.known()),
            Spec(SpecIcon.TAG, "Codename", Build.DEVICE.known()),
            Spec(SpecIcon.TAG, "Product", Build.PRODUCT.known()),
            Spec(SpecIcon.CHIP, "Chipset", soc),
            Spec(SpecIcon.CHIP, "Hardware", Build.HARDWARE.known()),
            Spec(SpecIcon.CHIP, "Board", Build.BOARD.known()),
            Spec(SpecIcon.CHIP, "Supported ABIs", Build.SUPPORTED_ABIS.joinToString(", ").known()),
            Spec(SpecIcon.CHIP, "CPU cores available", Runtime.getRuntime().availableProcessors().toString())
        )
    }

    private fun gb(bytes: Long) = String.format(Locale.US, "%.1f GB", bytes / 1_000_000_000.0)

    private fun displayAndMemory(context: Context): List<Spec> {
        val display = (context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
            .getDisplay(Display.DEFAULT_DISPLAY)
        val mode = display?.mode
        val ram = runCatching {
            val info = ActivityManager.MemoryInfo()
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
            "${gb(info.availMem)} free of ${gb(info.totalMem)}"
        }.getOrNull()
        val storage = runCatching {
            val fs = StatFs(Environment.getDataDirectory().path)
            "${gb(fs.availableBytes)} free of ${gb(fs.totalBytes)}"
        }.getOrNull()
        return listOf(
            Spec(SpecIcon.DISPLAY, "Resolution", mode?.let { "${it.physicalWidth} x ${it.physicalHeight}" }),
            Spec(SpecIcon.DISPLAY, "Density", "${context.resources.displayMetrics.densityDpi} dpi"),
            Spec(SpecIcon.DISPLAY, "Current refresh rate", mode?.let { "${it.refreshRate.roundToInt()} Hz" }),
            Spec(SpecIcon.MEMORY, "RAM (usable by system)", ram),
            Spec(SpecIcon.STORAGE, "Data partition", storage)
        )
    }

    private fun battery(context: Context): List<Spec> {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        fun extra(key: String) = i?.getIntExtra(key, -1)?.takeIf { it >= 0 }
        val level = extra(BatteryManager.EXTRA_LEVEL)
        val scale = extra(BatteryManager.EXTRA_SCALE)?.takeIf { it > 0 }
        val health = when (extra(BatteryManager.EXTRA_HEALTH)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheating"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure"
            else -> null
        }
        val status = when (extra(BatteryManager.EXTRA_STATUS)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
            else -> null
        }
        // Most phones report millivolts, a few report volts.
        val volts = extra(BatteryManager.EXTRA_VOLTAGE)?.takeIf { it > 0 }
            ?.let { if (it > 100) it / 1000.0 else it.toDouble() }
        val temp = extra(BatteryManager.EXTRA_TEMPERATURE)
        return listOf(
            Spec(SpecIcon.BATTERY, "Level", if (level != null && scale != null) "${level * 100 / scale}%" else null),
            Spec(SpecIcon.BATTERY, "Status", status),
            Spec(SpecIcon.BATTERY, "Health", health),
            Spec(SpecIcon.BATTERY, "Temperature", temp?.let { String.format(Locale.US, "%.1f °C", it / 10.0) }),
            Spec(SpecIcon.BATTERY, "Voltage", volts?.let { String.format(Locale.US, "%.2f V", it) }),
            Spec(SpecIcon.BATTERY, "Technology", i?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY).known())
        )
    }

    private fun software(): List<Spec> = listOf(
        Spec(SpecIcon.SYSTEM, "Android version", Build.VERSION.RELEASE.known()),
        Spec(SpecIcon.SYSTEM, "SDK level", Build.VERSION.SDK_INT.toString()),
        Spec(SpecIcon.CALENDAR, "Security patch", Build.VERSION.SECURITY_PATCH.known()),
        Spec(SpecIcon.TAG, "Build number", Build.DISPLAY.known()),
        Spec(SpecIcon.TAG, "Build ID", Build.ID.known()),
        Spec(SpecIcon.TAG, "Build type and tags", "${Build.TYPE} / ${Build.TAGS}".known()),
        Spec(SpecIcon.TERMINAL, "Kernel", System.getProperty("os.version").known()),
        Spec(SpecIcon.TERMINAL, "Bootloader version", Build.BOOTLOADER.known()),
        Spec(SpecIcon.TERMINAL, "Baseband", runCatching { Build.getRadioVersion() }.getOrNull().known()),
        Spec(SpecIcon.TAG, "Build fingerprint", Build.FINGERPRINT.known())
    )

    private suspend fun security(): List<Spec> {
        val boot = RootDetector.readBoot()
        val state = when (boot.state) {
            BootState.LOCKED -> "Locked (as reported)"
            BootState.UNLOCKED -> "Unlocked (as reported)"
            BootState.UNKNOWN -> null
        }
        val treble = when (prop("ro.treble.enabled")) {
            "true" -> "Supported"
            "false" -> "Not supported"
            else -> null
        }
        return listOf(
            Spec(SpecIcon.LOCK, "Bootloader", state),
            Spec(SpecIcon.SHIELD, "Verified boot state", prop("ro.boot.verifiedbootstate")),
            Spec(SpecIcon.SHIELD, "vbmeta device state", prop("ro.boot.vbmeta.device_state")),
            Spec(SpecIcon.LOCK, "Flash locked flag", prop("ro.boot.flash.locked")),
            Spec(SpecIcon.SHIELD, "SELinux", run("getenforce")),
            Spec(SpecIcon.KEY, "Storage encryption", prop("ro.crypto.state")),
            Spec(SpecIcon.SYSTEM, "Active slot", prop("ro.boot.slot_suffix")),
            Spec(SpecIcon.SYSTEM, "Project Treble", treble)
        )
    }
}
