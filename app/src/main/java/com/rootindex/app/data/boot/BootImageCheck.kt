package com.rootindex.app.data.boot

import com.rootindex.app.data.usb.BootImageFetcher
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/**
 * Checks that a file really is the Android boot image this phone needs before anything is patched or flashed.
 *
 * Only what can be read reliably is checked: the header magic, the header version, the size against the
 * phone's partition, and whether it is a full `boot` image or an `init_boot` one. Fastboot has no standard way
 * to ask a phone for its Android build, so the Android version and patch level found in the image are shown for
 * the person to compare with what they know about the phone; they are not used to accept or reject.
 */
object BootImageCheck {

    data class Report(
        val sizeBytes: Long,
        val sha256: String,
        val headerVersion: Int?,
        /** For example "Android 14", read from the image header. Null when the header holds none. */
        val android: String?,
        /** For example "2024-05". Null when the header holds none. */
        val patchLevel: String?,
        /** Anything here means the file must not be used. */
        val problems: List<String>,
        /** Worth reading, but does not block. */
        val warnings: List<String>
    ) {
        val usable: Boolean get() = problems.isEmpty()
    }

    private const val MIN_SIZE = 4096L
    private const val MAGIC = "ANDROID!"
    private const val MAX_KNOWN_HEADER_VERSION = 4

    /** [target] is null when the phone is not connected; the checks that need it are skipped and said so. */
    fun inspect(file: File, target: BootImageFetcher.Target?): Report {
        val size = file.length()
        val problems = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        if (size < MIN_SIZE) {
            problems += "The file is too small to be a boot image."
            return Report(size, hash(file), null, null, null, problems, warnings)
        }

        val head = ByteArray(64)
        RandomAccessFile(file, "r").use { it.readFully(head) }
        val buf = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)

        val magic = String(head, 0, 8, Charsets.US_ASCII)
        if (magic != MAGIC) {
            problems += "This is not an Android boot image: it does not start with $MAGIC. " +
                "If the file is a .zip, .tar or .lz4, extract the .img from it first."
            return Report(size, hash(file), null, null, null, problems, warnings)
        }

        val kernelSize = buf.getInt(8).toLong() and 0xFFFFFFFFL
        val headerVersion = buf.getInt(40)
        if (headerVersion !in 0..MAX_KNOWN_HEADER_VERSION) {
            problems += "The boot image header version ($headerVersion) is not one this app recognises."
        }

        // The OS version word sits at a different place from header v3 on.
        val osWord = if (headerVersion in 0..2) buf.getInt(44) else buf.getInt(16)
        val android = decodeAndroid(osWord)
        val patch = decodePatchLevel(osWord)

        if (target != null) {
            val partitionSize = target.size
            if (partitionSize != null && size > partitionSize) {
                problems += "The file (${size / 1024 / 1024} MB) is larger than the phone's ${target.partition} partition " +
                    "(${partitionSize / 1024 / 1024} MB). It is for a different phone."
            }
            when (target.kind) {
                BootImageFetcher.Kind.INIT_BOOT -> if (kernelSize != 0L) {
                    problems += "This is a full boot image, but this phone patches its init_boot partition. " +
                        "Use the init_boot.img from the same firmware."
                }
                BootImageFetcher.Kind.BOOT -> if (kernelSize == 0L) {
                    problems += "This looks like an init_boot image, but this phone needs its boot image."
                }
            }
        } else {
            warnings += "The phone is not connected, so the file could not be compared with its partition."
        }

        if (android == null) {
            warnings += "The image does not say which Android version it is from."
        }

        return Report(size, hash(file), headerVersion, android, patch, problems, warnings)
    }

    /** os_version packs A.B.C into bits 31..11 as (A shl 14) or (B shl 7) or C, and the patch level into bits 10..0. */
    private fun decodeAndroid(osWord: Int): String? {
        val version = osWord ushr 11
        if (version == 0) return null
        val a = version ushr 14
        val b = (version ushr 7) and 0x7F
        val c = version and 0x7F
        if (a !in 1..99) return null
        return if (b == 0 && c == 0) "Android $a" else "Android $a.$b.$c"
    }

    private fun decodePatchLevel(osWord: Int): String? {
        val level = osWord and 0x7FF
        if (level == 0) return null
        val year = (level ushr 4) + 2000
        val month = level and 0xF
        if (month !in 1..12) return null
        return "$year-${month.toString().padStart(2, '0')}"
    }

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
