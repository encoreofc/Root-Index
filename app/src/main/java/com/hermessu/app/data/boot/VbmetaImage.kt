package com.hermessu.app.data.boot

import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Prepares a vbmeta image so a phone starts from a modified boot image.
 *
 * A vbmeta image begins with a 256-byte header. A 32-bit big-endian `flags` field sits at offset 120: bit 0
 * switches off dm-verity (hashtree) checking and bit 1 switches off verification. Setting both bits is exactly
 * what `fastboot --disable-verity --disable-verification flash vbmeta vbmeta.img` does to the file before it
 * is sent, and what the Magisk install guide suggests for phones that have a vbmeta partition.
 *
 * Changing the flags makes the image's own signature stop matching. That is the same result as the fastboot
 * option and is accepted by a phone with an unlocked bootloader; the flashing step still checks the lock state.
 * Everything else in the image (descriptors, rollback index) stays byte for byte as it was, so the stock image
 * the person picked can also be written back unchanged.
 */
object VbmetaImage {

    sealed interface Result {
        /** [stockSha256] is the picked file as it is, [offSha256] the copy with verification switched off. */
        data class Ready(val stockSha256: String, val offSha256: String, val alreadyOff: Boolean) : Result

        data class Rejected(val reason: String) : Result
    }

    /** A real vbmeta image is a few KiB (its partition is usually 64 KiB). This only stops a wrong pick. */
    const val MAX_BYTES = 1L shl 20

    private const val MAGIC = "AVB0"
    private const val HEADER_SIZE = 256
    private const val LIBAVB_MAJOR_AT = 4
    private const val FLAGS_AT = 120
    private const val SUPPORTED_MAJOR = 1
    private const val DISABLE_BITS = 0x03

    /** Checks [stock] and writes the verification-off copy to [off]. */
    fun prepare(stock: File, off: File): Result {
        val size = stock.length()
        if (size < HEADER_SIZE) return Result.Rejected("The file is too small to be a vbmeta image.")
        if (size > MAX_BYTES) return Result.Rejected("The file is too large to be a vbmeta image.")

        val bytes = stock.readBytes()
        if (String(bytes, 0, 4, Charsets.US_ASCII) != MAGIC) {
            return Result.Rejected(
                "This is not a vbmeta image: it does not start with $MAGIC. " +
                    "If the file is a .zip, .tar or .lz4, extract vbmeta.img from it first."
            )
        }
        // ByteBuffer is big-endian unless told otherwise, which is the byte order of the header.
        val header = ByteBuffer.wrap(bytes)
        if (header.getInt(LIBAVB_MAJOR_AT) != SUPPORTED_MAJOR) {
            return Result.Rejected("This vbmeta image is from a verified-boot version this app does not know.")
        }

        val flags = header.getInt(FLAGS_AT)
        val patched = bytes.copyOf()
        ByteBuffer.wrap(patched).putInt(FLAGS_AT, flags or DISABLE_BITS)
        off.writeBytes(patched)
        return Result.Ready(
            stockSha256 = sha256(bytes),
            offSha256 = sha256(patched),
            alreadyOff = (flags and DISABLE_BITS) == DISABLE_BITS
        )
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
