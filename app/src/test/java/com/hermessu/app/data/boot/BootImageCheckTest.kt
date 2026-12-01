package com.hermessu.app.data.boot

import com.hermessu.app.data.usb.BootImageFetcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class BootImageCheckTest {

    @get:Rule
    val folder = TemporaryFolder()

    /** os_version word: Android 14.0.0, patch level 2024-05. */
    private val osWord = (14 shl 25) or ((2024 - 2000) shl 4) or 5

    private fun image(headerVersion: Int, kernelSize: Int, osVersion: Int = osWord, size: Int = 8192): File {
        val bytes = ByteArray(size)
        "ANDROID!".toByteArray(Charsets.US_ASCII).copyInto(bytes)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(8, kernelSize)
        buf.putInt(40, headerVersion)
        // The OS version word moved with header v3.
        buf.putInt(if (headerVersion in 0..2) 44 else 16, osVersion)
        return folder.newFile().apply { writeBytes(bytes) }
    }

    @Test
    fun readsAndroidVersionAndPatchLevel() {
        val report = BootImageCheck.inspect(image(headerVersion = 4, kernelSize = 1234), null)

        assertTrue(report.usable)
        assertEquals(4, report.headerVersion)
        assertEquals("Android 14", report.android)
        assertEquals("2024-05", report.patchLevel)
        assertEquals(64, report.sha256.length)
    }

    @Test
    fun readsOsWordFromTheOldHeaderPlace() {
        val report = BootImageCheck.inspect(image(headerVersion = 2, kernelSize = 1234), null)

        assertEquals("Android 14", report.android)
        assertEquals("2024-05", report.patchLevel)
    }

    @Test
    fun withoutAPhoneItWarnsButStaysUsable() {
        val report = BootImageCheck.inspect(image(headerVersion = 4, kernelSize = 1234), null)

        assertTrue(report.usable)
        assertFalse(report.warnings.isEmpty())
    }

    @Test
    fun noOsVersionMeansNoAndroidLabel() {
        val report = BootImageCheck.inspect(image(headerVersion = 4, kernelSize = 1234, osVersion = 0), null)

        assertNull(report.android)
        assertNull(report.patchLevel)
        assertTrue(report.usable)
    }

    @Test
    fun rejectsSmallFilesAndWrongMagic() {
        val small = folder.newFile().apply { writeBytes(ByteArray(100)) }
        assertFalse(BootImageCheck.inspect(small, null).usable)

        val wrong = folder.newFile().apply { writeBytes(ByteArray(8192)) }
        assertFalse(BootImageCheck.inspect(wrong, null).usable)
    }

    @Test
    fun rejectsUnknownHeaderVersion() {
        assertFalse(BootImageCheck.inspect(image(headerVersion = 9, kernelSize = 1234), null).usable)
    }

    @Test
    fun fullBootImageIsWrongForAnInitBootPhone() {
        val target = BootImageFetcher.Target("init_boot", BootImageFetcher.Kind.INIT_BOOT, null, "_a")

        assertFalse(BootImageCheck.inspect(image(headerVersion = 4, kernelSize = 1234), target).usable)
        assertTrue(BootImageCheck.inspect(image(headerVersion = 4, kernelSize = 0), target).usable)
    }

    @Test
    fun initBootImageIsWrongForABootPhone() {
        val target = BootImageFetcher.Target("boot", BootImageFetcher.Kind.BOOT, null, "_a")

        assertFalse(BootImageCheck.inspect(image(headerVersion = 4, kernelSize = 0), target).usable)
        assertTrue(BootImageCheck.inspect(image(headerVersion = 4, kernelSize = 1234), target).usable)
    }

    @Test
    fun rejectsImageLargerThanThePartition() {
        val target = BootImageFetcher.Target("boot", BootImageFetcher.Kind.BOOT, 4096L, "_a")

        assertFalse(BootImageCheck.inspect(image(headerVersion = 4, kernelSize = 1234, size = 8192), target).usable)
    }
}
