package com.rootindex.app.data.patch

import android.content.Context
import android.os.Build
import android.system.Os
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Patches a stock image file on this phone by running the bundled patch script (see NOTICE.md in the
 * repository). Nothing on the target phone is touched here: the input is a file and the output is a file.
 *
 * The script and the tool names it expects are used unmodified. The one binary that has to run on this phone
 * ships as a native library, because Android does not execute files an app writes into its own storage.
 */
class BootPatcher(private val context: Context) {

    /** These describe the TARGET phone. The script must never guess them from the phone it is running on. */
    data class Options(
        val keepVerity: Boolean,
        val keepForceEncrypt: Boolean,
        val patchVbmetaFlag: Boolean
    )

    sealed interface Result {
        data class Done(val output: File, val alreadyPatched: Boolean, val log: String) : Result
        data class Failed(val reason: String, val log: String?) : Result
    }

    /** Null when this phone can run the patch tool, otherwise why it cannot. */
    fun hostProblem(): String? = when {
        "arm64-v8a" !in Build.SUPPORTED_64_BIT_ABIS ->
            "Patching needs a 64-bit ARM phone to run on. This phone is not one."
        !tool().exists() ->
            "The patch tool is missing from this build of the app."
        else -> null
    }

    private fun tool(): File = File(context.applicationInfo.nativeLibraryDir, "libbootimg.so")

    /** Blocking; call from a background thread. [onLine] receives the script's output as it appears. */
    fun patch(stock: File, options: Options, out: File, onLine: (String) -> Unit): Result {
        hostProblem()?.let { return Result.Failed(it, null) }
        val work = File(context.filesDir, "patch-work")
        val log = StringBuilder()
        out.delete()
        try {
            prepare(work, stock)

            val builder = ProcessBuilder("/system/bin/sh", "run.sh")
                .directory(work)
                .redirectErrorStream(true)
            builder.environment().apply {
                put("KEEPVERITY", options.keepVerity.toString())
                put("KEEPFORCEENCRYPT", options.keepForceEncrypt.toString())
                put("PATCHVBMETAFLAG", options.patchVbmetaFlag.toString())
                put("RECOVERYMODE", "false")
                put("LEGACYSAR", "false")
            }
            val process = builder.start()
            val reader = thread {
                try {
                    process.inputStream.bufferedReader().forEachLine { raw ->
                        val line = clean(raw)
                        synchronized(log) { log.appendLine(line) }
                        onLine(line)
                    }
                } catch (_: IOException) {
                    // The stream closes when a stuck process is killed.
                }
            }
            if (!process.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                process.destroyForcibly()
                return Result.Failed("Patching took too long and was stopped.", text(log))
            }
            reader.join(5_000)

            if (process.exitValue() != 0) {
                return Result.Failed("The patch tool could not patch this image.", text(log))
            }
            val produced = File(work, "new-boot.img")
            if (!looksLikeBootImage(produced)) {
                return Result.Failed("Patching finished but did not produce a valid image.", text(log))
            }
            out.parentFile?.mkdirs()
            produced.copyTo(out, overwrite = true)
            val full = text(log)
            return Result.Done(out, full.contains(ALREADY_PATCHED, ignoreCase = true), full)
        } catch (e: Exception) {
            out.delete()
            return Result.Failed("Patching failed: ${e.message ?: e.javaClass.simpleName}", text(log))
        } finally {
            work.deleteRecursively()
        }
    }

    /** A fresh folder every time, so nothing from an earlier image can leak into this one. */
    private fun prepare(work: File, stock: File) {
        work.deleteRecursively()
        if (!work.mkdirs()) throw IOException("The working folder could not be created")
        File(work, "tmp").mkdirs()
        for (name in ASSET_FILES) {
            context.assets.open("patch/$name").use { input ->
                File(work, name).outputStream().use { input.copyTo(it) }
            }
        }
        Os.symlink(tool().absolutePath, File(work, "magiskboot").absolutePath)
        stock.copyTo(File(work, "boot.img"))
        File(work, "run.sh").writeText(WRAPPER)
    }

    private fun looksLikeBootImage(file: File): Boolean {
        if (!file.isFile || file.length() < 4096) return false
        val head = ByteArray(8)
        file.inputStream().use { if (it.read(head) != head.size) return false }
        return String(head, Charsets.US_ASCII) == "ANDROID!"
    }

    private fun text(log: StringBuilder): String = synchronized(log) { log.toString().trim() }

    /** Keeps third-party product names out of what the app shows. */
    private fun clean(line: String): String = line.replace(PRODUCT_NAME, "patch tool")

    private companion object {
        const val TIMEOUT_MINUTES = 5L
        const val ALREADY_PATCHED = "patched boot image detected"
        val PRODUCT_NAME = Regex("magisk\\w*", RegexOption.IGNORE_CASE)
        val ASSET_FILES = listOf("boot_patch.sh", "util_functions.sh", "magiskinit", "magisk", "init-ld")

        /*
         * The helper file decides for itself whether it is running on a booted phone, and points its
         * temporary folder at a system path. Both are overridden AFTER it is loaded: "not booted" stops the
         * patch script from probing this phone's own partitions.
         */
        val WRAPPER = """
            . ./util_functions.sh
            BOOTMODE=false
            TMPDIR="${'$'}PWD/tmp"
            ui_print() { echo "${'$'}1"; }
            abort() { echo "${'$'}1"; exit 1; }
            SOURCEDMODE=true
            set -- boot.img
            . ./boot_patch.sh
        """.trimIndent() + "\n"
    }
}
