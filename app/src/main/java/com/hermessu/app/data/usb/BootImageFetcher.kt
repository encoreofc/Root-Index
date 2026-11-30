package com.hermessu.app.data.usb

import java.io.File
import java.io.FileOutputStream

/**
 * Reads the phone's own boot partition over the cable with the fastboot `fetch` command.
 *
 * Be realistic about it: Google's reference bootloader only answers `fetch` for `vendor_boot`, and only on an
 * unlocked phone. Many manufacturers do the same, so for `boot` / `init_boot` the phone may well refuse. That is
 * not an error in this app; [Result.Unavailable] tells the caller to fall back to a file the person picks.
 */
object BootImageFetcher {

    /** Which partition patching has to touch. Newer phones keep the ramdisk in `init_boot`. */
    enum class Kind { BOOT, INIT_BOOT }

    /**
     * The partition to read and later patch. [partition] already carries the slot suffix on A/B phones
     * (for example `init_boot_a`). [size] is what the phone reports, or null when it did not say.
     */
    data class Target(val partition: String, val kind: Kind, val size: Long?, val slot: String?)

    sealed interface Result {
        /** The whole partition was written to the file. */
        data class Done(val bytes: Long) : Result

        /** The phone declined before sending anything (or could not be asked). Nothing useful was written. */
        data class Unavailable(val reason: String, val reply: String?) : Result

        /** The transfer started and then broke. The file is incomplete. */
        data class Failed(val reason: String, val reply: String?) : Result
    }

    /** Used only when the phone does not report `max-fetch-size`. */
    private const val DEFAULT_CHUNK = 1L shl 20

    /**
     * Works out which partition holds what has to be patched. If the phone has an `init_boot` partition, that
     * is the one (patching `boot` on such a phone does not give root); otherwise it is `boot`.
     * Blocking; call from a background thread.
     */
    fun detectTarget(client: FastbootClient): Target {
        val slot = client.getVar("current-slot")
            ?.trim()?.trimStart('_')?.lowercase()
            ?.takeIf { it == "a" || it == "b" }
        val suffix = slot?.let { "_$it" } ?: ""

        val initBootSize = parsePartitionSize(client.getVar("partition-size:init_boot$suffix"))
        if (initBootSize != null && initBootSize > 0) {
            return Target("init_boot$suffix", Kind.INIT_BOOT, initBootSize, slot)
        }
        val bootSize = parsePartitionSize(client.getVar("partition-size:boot$suffix"))
        return Target("boot$suffix", Kind.BOOT, bootSize, slot)
    }

    /** The vbmeta partition of the slot in use ([partition] carries the slot suffix on A/B phones). */
    data class VbmetaTarget(val partition: String, val size: Long)

    /** Finds the phone's vbmeta partition, or null when it has none (then verification lives in boot). */
    fun detectVbmeta(client: FastbootClient): VbmetaTarget? {
        val slot = client.getVar("current-slot")
            ?.trim()?.trimStart('_')?.lowercase()
            ?.takeIf { it == "a" || it == "b" }
        val suffix = slot?.let { "_$it" } ?: ""
        for (name in listOf("vbmeta$suffix", "vbmeta").distinct()) {
            val size = parsePartitionSize(client.getVar("partition-size:$name"))
            if (size != null && size > 0) return VbmetaTarget(name, size)
        }
        return null
    }

    /**
     * Pulls [target] into [out], one `fetch:<partition>:<offset>:<size>` request at a time, each no larger than
     * the phone's `max-fetch-size`. [onTotal] is called with the running total of bytes received.
     * Blocking; call from a background thread. A partial file is deleted on any failure.
     */
    fun fetch(client: FastbootClient, target: Target, out: File, onTotal: (Long) -> Unit): Result {
        val total = target.size
            ?: return Result.Unavailable(
                "The phone did not report the size of ${target.partition}, so it cannot be read in pieces.", null
            )

        val maxFetch = parseSize(client.getVar("max-fetch-size"))
        val chunkLimit = maxFetch ?: DEFAULT_CHUNK
        if (chunkLimit <= 0) {
            return Result.Unavailable("The phone reports that it cannot send partition data (max-fetch-size is 0).", null)
        }

        out.parentFile?.mkdirs()
        var received = 0L
        var offset = 0L
        try {
            FileOutputStream(out).use { stream ->
                while (offset < total) {
                    val size = minOf(chunkLimit, total - offset)
                    val command = "fetch:${target.partition}:${hex8(offset)}:${hex8(size)}"
                    var thisChunk = 0L
                    val reply = client.download(command, stream) { n ->
                        thisChunk += n
                        received += n
                        onTotal(received)
                    }
                    if (!reply.okay) {
                        out.delete()
                        val raw = rawText(reply)
                        return if (received == 0L) {
                            Result.Unavailable(explainRefusal(reply, target), raw)
                        } else {
                            Result.Failed("The transfer stopped part of the way through. Unplug the cable, plug it back in and try again.", raw)
                        }
                    }
                    if (thisChunk != size) {
                        out.delete()
                        return Result.Failed("The phone sent $thisChunk bytes when $size were expected.", null)
                    }
                    offset += size
                }
            }
        } catch (e: Exception) {
            out.delete()
            return Result.Failed("The transfer failed: ${e.message ?: e.javaClass.simpleName}", null)
        }
        return Result.Done(received)
    }

    private fun explainRefusal(reply: FastbootClient.Response, target: Target): String {
        val t = (reply.info + reply.message).joinToString(" ").lowercase()
        return when {
            "unknown command" in t || "invalid command" in t || "not supported" in t || "unsupported" in t ->
                "This phone's bootloader does not support reading partitions (the fetch command)."
            "not allowed" in t || "denied" in t || "permission" in t || "locked" in t || "only" in t ->
                "This phone's bootloader will not hand over ${target.partition}. Many phones only allow vendor_boot."
            "no response" in t ->
                "The phone did not answer the fetch command."
            else ->
                "The phone refused to hand over ${target.partition}."
        }
    }

    private fun rawText(reply: FastbootClient.Response): String? =
        (reply.info + reply.message).filter { it.isNotBlank() }.joinToString("\n").ifBlank { null }

    /**
     * The answer to `partition-size:<name>`. The reference fastboot tool reads it as hexadecimal even when a
     * bootloader leaves off the `0x` (it adds the prefix itself), so `4000000` means 0x4000000 here too.
     * Spaces around the value are ignored. Returns null for anything else.
     */
    internal fun parsePartitionSize(text: String?): Long? {
        val t = text?.trim()?.lowercase()?.removePrefix("0x")?.takeIf { it.isNotEmpty() } ?: return null
        return t.toLongOrNull(16)
    }

    /**
     * Other fastboot sizes (`max-download-size`, `max-fetch-size`): `0x2000000` is hexadecimal, a bare number
     * is decimal, which is how the reference tool reads them. Returns null for anything else.
     */
    internal fun parseSize(text: String?): Long? {
        val t = text?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        return if (t.startsWith("0x")) t.drop(2).toLongOrNull(16) else t.toLongOrNull()
    }

    private fun hex8(value: Long): String = java.lang.Long.toHexString(value).padStart(8, '0')
}
