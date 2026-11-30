package com.rootindex.app.data.flash

import com.rootindex.app.data.usb.BootImageFetcher
import com.rootindex.app.data.usb.FastbootClient
import java.io.File
import java.security.MessageDigest

/**
 * Temporary root: starts the phone once from the patched image with the fastboot `boot` command.
 * Nothing is written to the phone, so the next restart brings the stock system back.
 *
 * Only a `boot` image can be started this way. On a phone whose ramdisk lives in `init_boot` the patched
 * file is not a bootable image on its own, so this refuses and the person is pointed at permanent root.
 * Every check the flasher makes is repeated here, because the cable, the slot or the file may have
 * changed since the earlier steps.
 */
object BootOnce {

    sealed interface Result {
        /** The phone accepted the command. [note] is set when it dropped the link before confirming. */
        data class Done(val note: String?) : Result

        data class Failed(val reason: String, val reply: String?) : Result
    }

    private const val BOOT_TIMEOUT_MS = 60_000
    private val ALLOWED = Regex("boot(_[ab])?")

    /** Blocking; call from a background thread. */
    fun run(
        client: FastbootClient,
        image: File,
        partition: String,
        sha256: String,
        onStage: (String) -> Unit,
        onBytes: (Int) -> Unit
    ): Result {
        try {
            onStage("Checking the phone and the image")
            if (!ALLOWED.matches(partition)) {
                return refuse(
                    "This phone keeps its ramdisk in $partition, which cannot be started on its own. " +
                        "Use permanent root instead."
                )
            }

            val unlocked = client.getVar("unlocked")
            val isUnlocked = unlocked == "yes" || (unlocked != "no" && client.getVar("secure") == "no")
            if (!isUnlocked) return refuse("The phone does not report an unlocked bootloader.")

            val target = BootImageFetcher.detectTarget(client)
            if (target.partition != partition) {
                return refuse(
                    "The image was made for $partition, but the phone now needs ${target.partition}. " +
                        "Start again from the Boot image step."
                )
            }
            if (!image.isFile) return refuse("The image file is no longer there.")
            if (hash(image) != sha256) return refuse("The image changed after it was checked.")
            val limit = BootImageFetcher.parseSize(client.getVar("max-download-size"))
            if (limit != null && image.length() > limit) {
                return refuse("The image is larger than the phone accepts in one transfer.")
            }

            onStage("Sending the image")
            val sent = client.upload(image, onBytes)
            if (!sent.okay) return Result.Failed("The image did not reach the phone. Nothing was changed.", raw(sent))

            onStage("Starting the phone with the image")
            val booted = client.sendCommand("boot", BOOT_TIMEOUT_MS)
            return when {
                booted.okay -> Result.Done(null)
                // A phone that starts booting often drops the cable before it can say OKAY.
                booted.message == "No response from device" && booted.info.isEmpty() ->
                    Result.Done("The phone closed the link before it answered. If its screen shows the start-up logo, it worked.")
                else -> Result.Failed(
                    "The phone refused to start from this image. Many phones do not allow it. Nothing was changed.",
                    raw(booted)
                )
            }
        } catch (e: Exception) {
            return Result.Failed("Starting failed: ${e.message ?: e.javaClass.simpleName}", null)
        }
    }

    private fun refuse(reason: String) = Result.Failed(reason, null)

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
