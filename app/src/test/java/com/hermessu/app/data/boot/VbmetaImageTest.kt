package com.hermessu.app.data.boot

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer
import java.security.MessageDigest

class VbmetaImageTest {

    @get:Rule
    val folder = TemporaryFolder()

    /** A 256-byte header with the AVB0 magic, libavb major [major] and the given flags at byte 120. */
    private fun vbmeta(major: Int = 1, flags: Int = 0, size: Int = 256): ByteArray {
        val bytes = ByteArray(size)
        "AVB0".toByteArray(Charsets.US_ASCII).copyInto(bytes)
        ByteBuffer.wrap(bytes).putInt(4, major)
        ByteBuffer.wrap(bytes).putInt(120, flags)
        // Some recognisable filler so a stray write elsewhere would show up.
        for (i in 128 until size) bytes[i] = (i % 251).toByte()
        return bytes
    }

    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun setsBothVerificationBitsAndChangesNothingElse() {
        val input = vbmeta(flags = 0)
        val stock = folder.newFile("vbmeta.img").apply { writeBytes(input) }
        val off = folder.newFile("vbmeta_off.img")

        val result = VbmetaImage.prepare(stock, off)

        assertTrue(result is VbmetaImage.Result.Ready)
        val out = off.readBytes()
        assertEquals(input.size, out.size)
        assertEquals(3, ByteBuffer.wrap(out).getInt(120))
        // Every byte outside the 4-byte flags field is unchanged.
        assertArrayEquals(input.copyOfRange(0, 120), out.copyOfRange(0, 120))
        assertArrayEquals(input.copyOfRange(124, input.size), out.copyOfRange(124, out.size))
    }

    @Test
    fun keepsOtherFlagBits() {
        val stock = folder.newFile("vbmeta.img").apply { writeBytes(vbmeta(flags = 0x08)) }
        val off = folder.newFile("vbmeta_off.img")

        VbmetaImage.prepare(stock, off)

        assertEquals(0x0B, ByteBuffer.wrap(off.readBytes()).getInt(120))
    }

    @Test
    fun reportsHashesAndAlreadyOff() {
        val input = vbmeta(flags = 0)
        val stock = folder.newFile("vbmeta.img").apply { writeBytes(input) }
        val off = folder.newFile("vbmeta_off.img")

        val first = VbmetaImage.prepare(stock, off) as VbmetaImage.Result.Ready
        assertEquals(sha256(input), first.stockSha256)
        assertEquals(sha256(off.readBytes()), first.offSha256)
        assertFalse(first.alreadyOff)

        // Running it on the result: now the bits are already set.
        val second = VbmetaImage.prepare(off, folder.newFile("again.img")) as VbmetaImage.Result.Ready
        assertTrue(second.alreadyOff)
    }

    @Test
    fun rejectsFileWithoutMagic() {
        val bytes = vbmeta().also { it[0] = 'X'.code.toByte() }
        val stock = folder.newFile("vbmeta.img").apply { writeBytes(bytes) }

        assertTrue(VbmetaImage.prepare(stock, folder.newFile("out.img")) is VbmetaImage.Result.Rejected)
    }

    @Test
    fun rejectsTooSmallAndTooLarge() {
        val small = folder.newFile("small.img").apply { writeBytes(ByteArray(100)) }
        assertTrue(VbmetaImage.prepare(small, folder.newFile("o1.img")) is VbmetaImage.Result.Rejected)

        val big = folder.newFile("big.img").apply { writeBytes(vbmeta(size = (VbmetaImage.MAX_BYTES + 1).toInt())) }
        assertTrue(VbmetaImage.prepare(big, folder.newFile("o2.img")) is VbmetaImage.Result.Rejected)
    }

    @Test
    fun rejectsUnknownLibavbMajor() {
        val stock = folder.newFile("vbmeta.img").apply { writeBytes(vbmeta(major = 2)) }

        assertTrue(VbmetaImage.prepare(stock, folder.newFile("out.img")) is VbmetaImage.Result.Rejected)
    }
}
