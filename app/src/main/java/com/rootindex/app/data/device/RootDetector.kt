package com.rootindex.app.data.device

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

enum class BootState { LOCKED, UNLOCKED, UNKNOWN }

data class BootInfo(val state: BootState, val details: String)

/** Things readable without any permission. These are hints only, never "confirmed". */
data class PassiveSignals(
    val suBinaries: List<String>,
    val managerApps: List<String>,
    val testKeys: Boolean
) {
    val any get() = suBinaries.isNotEmpty() || managerApps.isNotEmpty() || testKeys
}

data class SuProbe(
    val granted: Boolean,
    val footprint: List<String>, // files/processes left by Magisk / KernelSU / APatch
    val raw: String,
    val error: String?
)

enum class Verdict { NO_ROOT, PERSISTENT, TEMP, AMBIGUOUS }

data class Decision(val verdict: Verdict, val evidence: String, val note: String)

object RootDetector {

    private val SU_PATHS = listOf(
        "/system/bin/su", "/system/xbin/su", "/sbin/su", "/vendor/bin/su",
        "/system/sbin/su", "/su/bin/su", "/product/bin/su", "/odm/bin/su"
    )

    private val MANAGER_PACKAGES = mapOf(
        "com.topjohnwu.magisk" to "Magisk",
        "io.github.vvb2060.magisk" to "Magisk (Alpha)",
        "me.weishu.kernelsu" to "KernelSU",
        "com.rifsxd.ksunext" to "KernelSU Next",
        "me.bmax.apatch" to "APatch"
    )

    fun passiveScan(context: Context): PassiveSignals {
        val pm = context.packageManager
        val apps = MANAGER_PACKAGES.filter { (pkg, _) ->
            try {
                pm.getPackageInfo(pkg, 0); true
            } catch (e: PackageManager.NameNotFoundException) {
                false
            }
        }.values.toList()
        return PassiveSignals(
            suBinaries = SU_PATHS.filter { File(it).exists() },
            managerApps = apps,
            testKeys = android.os.Build.TAGS.orEmpty().contains("test-keys")
        )
    }

    private fun prop(key: String): String = try {
        val p = ProcessBuilder("getprop", key).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText().trim()
        p.waitFor()
        out
    } catch (e: Exception) {
        ""
    }

    /**
     * Reads three properties; a single one is not trusted because some OEMs do not set
     * ro.boot.flash.locked. Conflicting/missing data => UNKNOWN.
     */
    suspend fun readBoot(): BootInfo = withContext(Dispatchers.IO) {
        val vb = prop("ro.boot.verifiedbootstate").lowercase()
        val dev = prop("ro.boot.vbmeta.device_state").lowercase()
        val fl = prop("ro.boot.flash.locked")
        val locked = vb == "green" || vb == "yellow" || dev == "locked" || fl == "1"
        val unlocked = vb == "orange" || dev == "unlocked" || fl == "0"
        val state = when {
            locked && !unlocked -> BootState.LOCKED
            unlocked && !locked -> BootState.UNLOCKED
            else -> BootState.UNKNOWN
        }
        BootInfo(
            state,
            "ro.boot.verifiedbootstate=$vb\nro.boot.vbmeta.device_state=$dev\nro.boot.flash.locked=$fl"
        )
    }

    private val SCRIPT = listOf(
        "echo '[ID]'",
        "id",
        "echo '[FILES]'",
        "ls -d /data/adb/magisk /data/adb/magisk.db /data/adb/ksu /data/adb/ksud /data/adb/ap /data/adb/apd 2>/dev/null",
        "echo '[PROCS]'",
        "ps -A 2>/dev/null | grep -wE 'magiskd|ksud|apd' | grep -v grep",
        "echo '[END]'",
        "exit"
    ).joinToString("\n", postfix = "\n")

    /** Opens one root shell (the root manager shows its own allow/deny popup) and reads the footprint. */
    suspend fun probeSu(): SuProbe = withContext(Dispatchers.IO) {
        var proc: Process? = null
        try {
            proc = ProcessBuilder("su").redirectErrorStream(true).start()
            proc.outputStream.bufferedWriter().use { it.write(SCRIPT) }
            if (!proc.waitFor(30, TimeUnit.SECONDS)) {
                proc.destroyForcibly()
                return@withContext SuProbe(false, emptyList(), "", "No response from root manager within 30 s")
            }
            val out = proc.inputStream.bufferedReader().readText()

            val sections = mutableMapOf<String, MutableList<String>>()
            var cur: String? = null
            out.lines().forEach { line ->
                val t = line.trim()
                if (t.startsWith("[") && t.endsWith("]")) {
                    cur = t
                    sections[t] = mutableListOf()
                } else if (t.isNotEmpty()) {
                    cur?.let { sections[it]?.add(t) }
                }
            }
            val granted = sections["[ID]"].orEmpty().any { it.contains("uid=0") }
            val footprint = sections["[FILES]"].orEmpty() + sections["[PROCS]"].orEmpty()
            SuProbe(granted, footprint, out.trim(), if (granted) null else "su did not return uid=0")
        } catch (e: Exception) {
            SuProbe(false, emptyList(), "", e.message ?: "su not available")
        } finally {
            proc?.destroy()
        }
    }

    /**
     * Rules:
     *  - no uid=0                                  -> NO_ROOT
     *  - uid=0 + Magisk/KSU/APatch footprint       -> PERSISTENT (footprint overrides the bootloader
     *                                                 properties, because hide/spoof modules can fake "locked")
     *  - uid=0 + no footprint + bootloader locked  -> TEMP (flashing is impossible on a locked bootloader)
     *  - uid=0 + no footprint + unlocked/unknown   -> AMBIGUOUS (needs a reboot test; not submitted)
     *
     * TODO: read the root manager's own mode (e.g. KernelSU "jailbreak" / dynamic mode) once the exact
     * interface of the installed version is known, and add it as a fourth signal.
     */
    fun decide(boot: BootInfo, probe: SuProbe): Decision = when {
        !probe.granted ->
            Decision(Verdict.NO_ROOT, "", probe.error ?: "No root access")
        probe.footprint.isNotEmpty() ->
            Decision(
                Verdict.PERSISTENT, "footprint",
                if (boot.state == BootState.LOCKED)
                    "Bootloader reports locked but root-manager files exist; the lock state may be spoofed."
                else ""
            )
        boot.state == BootState.LOCKED ->
            Decision(Verdict.TEMP, "locked_bootloader", "Root works while the bootloader is locked, so it came from an exploit.")
        else ->
            Decision(Verdict.AMBIGUOUS, "", "Root works but type cannot be proven. A reboot test is needed.")
    }
}
