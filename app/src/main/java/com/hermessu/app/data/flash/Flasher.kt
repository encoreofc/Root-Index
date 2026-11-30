package com.hermessu.app.data.flash

import com.hermessu.app.data.usb.BootImageFetcher
import com.hermessu.app.data.usb.FastbootClient
import java.io.File
import java.security.MessageDigest

/**
 * Writes one image to the phone's boot or init_boot partition. Every check is repeated against the phone
 * right before writing, because the cable, the slot or the file may have changed since the earlier steps.
 */
object Flasher {

    sealed interface Result {
        data object Done : Result

        /** [mayBePartlyWritten] is true only when the failure came after the write command was sent. */
        data class Failed(val reason: String, val reply: String?, val mayBePartlyWritten: Boolean) : Result
    }

    private const val WRITE_TIMEOUT_MS = 120_000
    private val ALLOWED = Regex("(init_)?boot(_[ab])?")
    private val VBMETA = Regex("vbmeta(_[ab])?")

    /**
     * [partition] is the one the image was made for and [sha256] the hash it had when it was checked.
     * Blocking; call from a background thread.
     */
    fun flash(
        client: FastbootClient,
        image: File,
        partition: String,
        sha256: String,
        onStage: (String) -> Unit,
        onBytes: (Int) -> Unit
    ): Result {
        var writing = false
        try {
            onStage("Checking the phone and the image")
            if (!ALLOWED.matches(partition)) return refuse("This app only writes boot or init_boot, not $partition.")

            val unlocked = client.getVar("unlocked")
            val isUnlocked = unlocked == "yes" || (unlocked != "no" && client.getVar("secure") == "no")
            if (!isUnlocked) return refuse("The phone does not report an unlocked bootloader.")

            val target = BootImageFetcher.detectTarget(client)
            val size = target.size
                ?: return refuse("The phone did not report its partition. Reconnect the cable and try again.")
            if (target.partition != partition) {
                return refuse(
                    "The image was made for $partition, but the phone now needs ${target.partition}. " +
                        "Its active slot may have changed. Start again from the Boot image step."
                )
            }
            if (!image.isFile) return refuse("The image file is no longer there.")
            if (image.length() > size) return refuse("The image is larger than the $partition partition.")
            if (hash(image) != sha256) return refuse("The image changed after it was checked.")
            val limit = BootImageFetcher.parseSize(client.getVar("max-download-size"))
            if (limit != null && image.length() > limit) {
                return refuse("The image is larger than the phone accepts in one transfer.")
            }

            onStage("Sending the image")
            val sent = client.upload(image, onBytes)
            if (!sent.okay) {
                return Result.Failed("The image did not reach the phone. Nothing was written.", raw(sent), false)
            }

            onStage("Writing $partition")
            writing = true
            val written = client.sendCommand("flash:$partition", WRITE_TIMEOUT_MS)
            return if (written.okay) {
                Result.Done
            } else {
                Result.Failed("The phone did not confirm the write.", raw(written), true)
            }
        } catch (e: Exception) {
            return Result.Failed("Flashing failed: ${e.message ?: e.javaClass.simpleName}", null, writing)
        }
    }

    /**
     * Writes one vbmeta image (made by [com.hermessu.app.data.boot.VbmetaImage], or the untouched stock one) to
     * the vbmeta partition of the slot in use. Same rules as [flash]: the checks are repeated against the phone
     * right before the write. [sha256] is the hash the image had when it was prepared.
     * Blocking; call from a background thread.
     */
    fun flashVbmeta(
        client: FastbootClient,
        image: File,
        sha256: String,
        onStage: (String) -> Unit,
        onBytes: (Int) -> Unit
    ): Result {
        var writing = false
        try {
            onStage("Checking the phone and the image")
            val unlocked = client.getVar("unlocked")
            val isUnlocked = unlocked == "yes" || (unlocked != "no" && client.getVar("secure") == "no")
            if (!isUnlocked) return refuse("The phone does not report an unlocked bootloader.")

            val target = BootImageFetcher.detectVbmeta(client)
                ?: return refuse("This phone has no vbmeta partition, so there is nothing to change here.")
            if (!VBMETA.matches(target.partition)) return refuse("This app only writes vbmeta, not ${target.partition}.")
            if (!image.isFile) return refuse("The image file is no longer there.")
            if (image.length() > target.size) return refuse("The image is larger than the ${target.partition} partition.")
            if (hash(image) != sha256) return refuse("The image changed after it was checked.")
            val limit = BootImageFetcher.parseSize(client.getVar("max-download-size"))
            if (limit != null && image.length() > limit) {
                return refuse("The image is larger than the phone accepts in one transfer.")
            }

            onStage("Sending the image")
            val sent = client.upload(image, onBytes)
            if (!sent.okay) {
                return Result.Failed("The image did not reach the phone. Nothing was written.", raw(sent), false)
            }

            onStage("Writing ${target.partition}")
            writing = true
            val written = client.sendCommand("flash:${target.partition}", WRITE_TIMEOUT_MS)
            return if (written.okay) {
                Result.Done
            } else {
                Result.Failed("The phone did not confirm the write.", raw(written), true)
            }
        } catch (e: Exception) {
            return Result.Failed("Flashing failed: ${e.message ?: e.javaClass.simpleName}", null, writing)
        }
    }

    private fun refuse(reason: String) = Result.Failed(reason, null, false)

    private fun raw(reply: FastbootClient.Response): String? =
        (reply.info + reply.message).filter { it.isNotBlank() }.joinToString("\n").ifBlank { null }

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
