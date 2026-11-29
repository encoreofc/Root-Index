package com.rootindex.app.data.su

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Finishes setting up root on THIS phone, after it was patched and started.
 *
 * The patched boot image only carries the root daemon itself. The daemon also wants a folder of helper
 * files, `/data/adb/magisk`. Until `busybox` is in there it stops early at every start: `su` is never put
 * on the system PATH (so other apps cannot find it) and modules and boot scripts do not run. This copies
 * the files bundled with the app into that folder through `su`. The daemon picks them up at the next
 * start.
 *
 * It only acts on a daemon built by Root Index (its version name ends in `-rootindex`), so root provided
 * by anything else on the phone is never touched.
 */
object MagiskSetup {

    /** Everything that goes into `/data/adb/magisk`. */
    val FILES = listOf(
        "busybox", "magisk", "magiskboot", "magiskinit", "magiskpolicy", "init-ld",
        "util_functions.sh", "boot_patch.sh"
    )

    enum class Status {
        /** The helper files are missing or from another build. */
        NEEDED,

        /** The files are in place, and the daemon has not started with them yet. */
        RESTART_NEEDED,

        /** `su` is on the system PATH. */
        READY,

        /** The root on this phone is not Root Index's own. */
        UNSUPPORTED,

        /** The check itself did not run. */
        UNKNOWN
    }

    sealed interface Result {
        data object Done : Result
        data class Failed(val reason: String) : Result
    }

    private const val TIMEOUT_SECONDS = 60L
    private const val DONE_MARK = "SETUP-DONE"

    /** A freshly patched phone has `magisk` only in the daemon's own folder. */
    private const val PREPARE = "PATH=\$PATH:/debug_ramdisk:/sbin\n"

    private const val OUR_DAEMON = "case \"\$(magisk -v 2>/dev/null)\" in *-rootindex:*) ;; *)"

    /** Prints one word naming the [Status]. */
    internal val STATUS_SCRIPT: String = PREPARE + """
        $OUR_DAEMON echo UNSUPPORTED; exit 0 ;; esac
        D=/data/adb/magisk
        for f in ${FILES.joinToString(" ")}; do
          [ -s "${'$'}D/${'$'}f" ] || { echo NEEDED; exit 0; }
        done
        grep -q "^MAGISK_VER_CODE=${'$'}(magisk -V)${'$'}" "${'$'}D/util_functions.sh" || { echo NEEDED; exit 0; }
        for s in /system/bin/su /system/xbin/su /system_ext/bin/su /product/bin/su /vendor/bin/su; do
          [ -e "${'$'}s" ] && { echo READY; exit 0; }
        done
        echo RESTART_NEEDED
    """.trimIndent() + "\n"

    /**
     * `$1` is the folder holding [FILES]. The new folder is built and checked beside the old one and only
     * then swapped in, so a failure part of the way leaves what was there before.
     */
    internal val INSTALL_SCRIPT: String = PREPARE + """
        SRC="${'$'}1"
        D=/data/adb/magisk
        NEW=/data/adb/magisk.new
        OLD=/data/adb/magisk.old
        fail() { echo "${'$'}1"; rm -rf "${'$'}NEW"; exit 1; }
        $OUR_DAEMON fail "The root on this phone was not set up by Root Index. Nothing was changed." ;; esac
        [ -d /data/adb ] || fail "The root data folder is missing."
        rm -rf "${'$'}NEW" "${'$'}OLD"
        mkdir "${'$'}NEW" || fail "Could not create the new folder."
        for f in ${FILES.joinToString(" ")}; do
          [ -s "${'$'}SRC/${'$'}f" ] || fail "Missing file: ${'$'}f"
          cp "${'$'}SRC/${'$'}f" "${'$'}NEW/${'$'}f" || fail "Could not copy ${'$'}f"
          cmp -s "${'$'}SRC/${'$'}f" "${'$'}NEW/${'$'}f" || fail "The copy of ${'$'}f is damaged."
        done
        chmod -R 755 "${'$'}NEW" || fail "Could not set permissions."
        chown -R 0:0 "${'$'}NEW" || fail "Could not set the owner."
        "${'$'}NEW/busybox" true || fail "busybox does not run on this phone."
        if [ -e "${'$'}D" ]; then
          mv "${'$'}D" "${'$'}OLD" || fail "Could not move the old folder aside."
        fi
        if ! mv "${'$'}NEW" "${'$'}D"; then
          [ -e "${'$'}OLD" ] && mv "${'$'}OLD" "${'$'}D"
          fail "Could not put the new folder in place."
        fi
        rm -rf "${'$'}OLD"
        chmod 700 /data/adb
        sync
        echo $DONE_MARK
    """.trimIndent() + "\n"

    /** Blocking. */
    fun status(): Status {
        val result = exec(STATUS_SCRIPT)
        if (!result.ok) return Status.UNKNOWN
        val word = result.output.trim().lines().last()
        return Status.entries.firstOrNull { it.name == word } ?: Status.UNKNOWN
    }

    /**
     * Writes [FILES] into the app's own folder [stage] using [open], then installs them as root. [stage]
     * is removed afterwards. Blocking; only one install runs at a time.
     */
    @Synchronized
    fun install(stage: File, open: (String) -> InputStream): Result = try {
        stage.deleteRecursively()
        if (!stage.mkdirs()) throw IOException("The working folder could not be created.")
        for (name in FILES) {
            open(name).use { input -> File(stage, name).outputStream().use { input.copyTo(it) } }
        }
        val script = File(stage, "setup.sh").apply { writeText(INSTALL_SCRIPT) }
        val result = exec("sh ${quote(script.absolutePath)} ${quote(stage.absolutePath)}")
        if (result.ok && result.output.trim().lines().last() == DONE_MARK) Result.Done
        else Result.Failed(result.output.trim().ifBlank { "The root daemon did not run the setup." })
    } catch (e: Exception) {
        Result.Failed(e.message ?: e.javaClass.simpleName)
    } finally {
        stage.deleteRecursively()
    }

    private data class Exec(val ok: Boolean, val output: String)

    /** Runs one command through `su -c`. The output is read on the side so the time limit still applies. */
    private fun exec(command: String): Exec = try {
        val process = RootShell.command(command).start()
        val output = StringBuffer()
        val reader = thread(isDaemon = true) {
            runCatching { process.inputStream.bufferedReader().forEachLine { output.appendLine(it) } }
        }
        if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            Exec(false, "Timed out waiting for su.")
        } else {
            reader.join(5_000)
            Exec(process.exitValue() == 0, output.toString())
        }
    } catch (e: Exception) {
        Exec(false, e.message ?: e.javaClass.simpleName)
    }

    private fun quote(text: String): String = "'" + text.replace("'", "'\\''") + "'"
}
