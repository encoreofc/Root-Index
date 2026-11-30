package com.rootindex.app.data.device

import com.rootindex.app.data.su.RootShell
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Asks THIS phone whether an app can get root right now, and which root solution answered.
 * The answer comes only from a command that really ran as uid 0, never from the presence of a file.
 */
object RootProbe {

    enum class Kind(val label: String) {
        MAGISK("Magisk"), KERNELSU("KernelSU"), APATCH("APatch"), OTHER("Root")
    }

    sealed interface Result {
        /** A command ran as root. [version] is what the root solution reported about itself, if anything. */
        data class Granted(val kind: Kind, val version: String?, val selinux: String?) : Result

        /** `su` exists, but this app was not given root (not allowed, or the prompt was refused). */
        data class Denied(val detail: String?) : Result

        /** There is no `su` at all. */
        data object Missing : Result
    }

    private const val TIMEOUT_SECONDS = 20L

    // One short script: which manager is installed, and what SELinux says. `su` runs it as root.
    private const val INFO_SCRIPT =
        "if command -v magisk >/dev/null 2>&1; then echo \"magisk \$(magisk -v 2>/dev/null)\"; " +
            "elif [ -x /data/adb/ksud ]; then echo \"kernelsu \$(/data/adb/ksud --version 2>/dev/null)\"; " +
            "elif [ -x /data/adb/apd ]; then echo \"apatch \$(/data/adb/apd --version 2>/dev/null)\"; " +
            "else echo \"other \$(su -v 2>/dev/null)\"; fi; " +
            "echo \"selinux \$(getenforce 2>/dev/null)\""

    /** Blocking; call from a background thread. */
    fun probe(): Result {
        val id = run("id") ?: return Result.Missing
        if (!id.first || !Regex("""(^|\n)uid=0\(""").containsMatchIn(id.second)) {
            return Result.Denied(id.second.trim().lineSequence().firstOrNull()?.take(160)?.ifBlank { null })
        }
        val info = run(INFO_SCRIPT)?.second.orEmpty()
        var kind = Kind.OTHER
        var version: String? = null
        var selinux: String? = null
        info.lineSequence().map { it.trim() }.forEach { line ->
            when {
                line.startsWith("magisk") -> { kind = Kind.MAGISK; version = clean(line.removePrefix("magisk")) }
                line.startsWith("kernelsu") -> { kind = Kind.KERNELSU; version = clean(line.removePrefix("kernelsu")) }
                line.startsWith("apatch") -> { kind = Kind.APATCH; version = clean(line.removePrefix("apatch")) }
                line.startsWith("other") -> { kind = Kind.OTHER; version = clean(line.removePrefix("other")) }
                line.startsWith("selinux") -> selinux = line.removePrefix("selinux").trim().ifBlank { null }
            }
        }
        return Result.Granted(kind, version, selinux)
    }

    /** `31.1-rootindex:MAGISK:R` becomes `31.1-rootindex`; empty stays null. */
    private fun clean(text: String): String? =
        text.trim().substringBefore(':').trim().ifBlank { null }

    /** (exit ok, output) or null when `su` could not even be started. */
    private fun run(command: String): Pair<Boolean, String>? = try {
        val process = RootShell.command(command).start()
        if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            false to "Timed out waiting for su."
        } else {
            (process.exitValue() == 0) to process.inputStream.bufferedReader().readText()
        }
    } catch (_: IOException) {
        null
    } catch (e: Exception) {
        false to (e.message ?: e.javaClass.simpleName)
    }
}
