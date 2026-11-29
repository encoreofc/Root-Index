package com.rootindex.app.data.local

import com.rootindex.app.data.su.RootShell
import com.rootindex.app.data.usb.BootImageFetcher
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Patches and writes the boot partition on THIS phone, the one the app is running on, through an
 * `su` binary it did not provide: the phone already answers a root request, from temporary root, or
 * from KernelSU or Magisk already installed. No cable, no second phone and no fastboot are used here;
 * every step below is the same read/patch/write the cable flow does, aimed at this phone's own
 * partitions instead of a connected one's.
 *
 * This path skips the one safety net the cable flow leans on. There, flashing only ever follows a
 * bootloader the phone itself just reported as unlocked, which is the maker's own way of saying an
 * unofficial boot image will be accepted. Here that check cannot be made: a locked bootloader can
 * still grant root through a kernel issue, and Verified Boot judges the written image on its own
 * terms after a restart, independent of anything this app checked beforehand. On many phones a
 * mismatch there just bootloops back to the current slot, and the stock backup this flow insists on
 * first is the way out; on a phone with stricter Verified Boot enforcement it may not be. That risk
 * cannot be removed by code, which is why the backup step here is not skippable and the UI keeps the
 * warning in front of the person rather than softening it.
 */
object LocalRoot {

    data class Target(
        val partition: String,
        val kind: BootImageFetcher.Kind,
        val devicePath: String,
        val size: Long?
    )

    sealed interface ReadResult {
        data class Done(val file: File, val sha256: String) : ReadResult
        data class Failed(val reason: String, val detail: String?) : ReadResult
    }

    sealed interface WriteResult {
        data object Done : WriteResult
        data class Failed(val reason: String, val detail: String?) : WriteResult
    }

    private const val SU_TIMEOUT_SECONDS = 30L
    private const val DD_TIMEOUT_SECONDS = 180L
    private val BY_NAME_DIRS = listOf("/dev/block/by-name", "/dev/block/bootdevice/by-name")

    /** True only once a command has actually run as uid 0; a present-but-unapproved `su` answers false. */
    fun hasRoot(): Boolean {
        val result = exec("id", SU_TIMEOUT_SECONDS)
        return result.ok && Regex("""(^|\n)uid=0\(""").containsMatchIn(result.output)
    }

    /** Whether this phone keeps AVB metadata in its own partition; mirrors the cable flow's own check. */
    fun hasVbmeta(): Boolean = pathFor("vbmeta") != null || pathFor("vbmeta_a") != null

    /**
     * Which partition this phone needs patched, the same init_boot-before-boot rule the cable flow
     * uses, with the current slot read from the running system instead of asked of a bootloader.
     */
    fun detectTarget(): Target? {
        val suffix = property("ro.boot.slot_suffix")?.trim()?.takeIf { it == "_a" || it == "_b" }.orEmpty()
        val initBoot = "init_boot$suffix"
        val boot = "boot$suffix"
        pathFor(initBoot)?.let { return Target(initBoot, BootImageFetcher.Kind.INIT_BOOT, it, sizeOf(it)) }
        val bootPath = pathFor(boot) ?: return null
        return Target(boot, BootImageFetcher.Kind.BOOT, bootPath, sizeOf(bootPath))
    }

    /** Copies the live partition to [out] through `su`. Blocking; call from a background thread. */
    fun backup(target: Target, out: File): ReadResult {
        out.parentFile?.mkdirs()
        out.delete()
        val result = exec("dd if=${sh(target.devicePath)} of=${sh(out.absolutePath)} bs=1m", DD_TIMEOUT_SECONDS)
        if (!result.ok || !out.isFile || out.length() == 0L) {
            out.delete()
            return ReadResult.Failed("Could not read ${target.partition} from this phone.", result.output.ifBlank { null })
        }
        return ReadResult.Done(out, hash(out))
    }

    /**
     * Writes [image] to [target], then reads the partition back to confirm the write really landed.
     * [sha256] is the hash the caller last saw for [image]; checked again so a file that changed after
     * it was checked, or after a previous failed attempt, is never written. Blocking.
     */
    fun write(target: Target, image: File, sha256: String): WriteResult {
        if (!image.isFile) return WriteResult.Failed("The image file is no longer there.", null)
        if (hash(image) != sha256) return WriteResult.Failed("The image changed after it was checked.", null)
        val length = image.length()
        val size = target.size
        if (size != null && length > size) {
            return WriteResult.Failed("The image is larger than the ${target.partition} partition.", null)
        }

        val sent = exec("dd if=${sh(image.absolutePath)} of=${sh(target.devicePath)} bs=4096", DD_TIMEOUT_SECONDS)
        if (!sent.ok) return WriteResult.Failed("The phone did not confirm the write.", sent.output.ifBlank { null })

        val verify = File(image.parentFile, "${image.name}.verify")
        return try {
            val blocks = (length + 4095) / 4096
            val read = exec(
                "dd if=${sh(target.devicePath)} of=${sh(verify.absolutePath)} bs=4096 count=$blocks",
                DD_TIMEOUT_SECONDS
            )
            val matches = read.ok && verify.isFile && runCatching {
                RandomAccessFile(verify, "rw").use { it.setLength(length) }
                hash(verify) == sha256
            }.getOrDefault(false)
            if (matches) WriteResult.Done
            else WriteResult.Failed(
                "The write could not be confirmed by reading the partition back.",
                read.output.ifBlank { null }
            )
        } finally {
            verify.delete()
        }
    }

    /** Asks the phone to restart. True only once `su` itself accepted the command. */
    fun reboot(): Boolean = exec("reboot", 10L).ok

    /** Hashes a file the same way the rest of the app does, so the caller can compare across steps. */
    fun sha256(file: File): String = hash(file)

    private fun pathFor(partition: String): String? =
        BY_NAME_DIRS.map { "$it/$partition" }.firstOrNull { exec("test -e ${sh(it)}", 10L).ok }

    private fun sizeOf(devicePath: String): Long? =
        exec("blockdev --getsize64 ${sh(devicePath)}", 10L).takeIf { it.ok }?.output?.trim()?.toLongOrNull()

    /** Plain `getprop`; reading the current slot needs no root. */
    private fun property(name: String): String? = try {
        val process = ProcessBuilder("getprop", name).redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().readText()
        process.waitFor(5, TimeUnit.SECONDS)
        text.trim().ifBlank { null }
    } catch (_: Exception) {
        null
    }

    private data class Exec(val ok: Boolean, val output: String)

    /** Runs one command through `su -c`, the same door any already-approved root app uses. */
    private fun exec(command: String, timeoutSeconds: Long): Exec = try {
        val process = RootShell.command(command).start()
        val output = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            Exec(false, output.ifBlank { "Timed out waiting for su." })
        } else {
            Exec(process.exitValue() == 0, output)
        }
    } catch (e: Exception) {
        Exec(false, e.message ?: e.javaClass.simpleName)
    }

    /** Single-quotes a path for the su shell. Every path passed here is one this app built itself. */
    private fun sh(path: String): String = "'" + path.replace("'", "'\\''") + "'"

    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val chunk = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                digest.update(chunk, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
