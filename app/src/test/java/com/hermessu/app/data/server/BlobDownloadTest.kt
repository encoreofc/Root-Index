package com.hermessu.app.data.server

import com.hermessu.app.data.server.BlobDownload.Check
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

class BlobDownloadTest {

    private val data = ByteArray(200_000) { (it % 251).toByte() }

    private fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    private fun sha(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun copy(
        packed: ByteArray,
        sha256: String = sha(data),
        size: Long = data.size.toLong(),
        out: ByteArrayOutputStream = ByteArrayOutputStream(),
        progress: (Long) -> Unit = {}
    ): Check = BlobDownload.copyVerified(ByteArrayInputStream(packed), out, sha256, size, progress)

    @Test
    fun savesTheFileWhenSizeAndHashMatch() {
        val out = ByteArrayOutputStream()
        val seen = ArrayList<Long>()
        val check = copy(gzip(data), out = out) { seen += it }
        assertEquals(Check.Ok(data.size.toLong()), check)
        assertArrayEquals(data, out.toByteArray())
        assertEquals(data.size.toLong(), seen.last())
    }

    @Test
    fun acceptsAnUpperCaseHashFromTheList() {
        assertEquals(Check.Ok(data.size.toLong()), copy(gzip(data), sha256 = sha(data).uppercase()))
    }

    @Test
    fun refusesAHashThatDoesNotMatch() {
        assertEquals(Check.HashMismatch, copy(gzip(data), sha256 = "0".repeat(64)))
    }

    @Test
    fun refusesAFileSmallerThanAnnounced() {
        assertEquals(Check.WrongSize(data.size.toLong()), copy(gzip(data), size = data.size + 10L))
    }

    @Test
    fun stopsWhenMoreArrivesThanAnnounced() {
        assertEquals(Check.TooBig, copy(gzip(data), size = data.size - 1L))
    }

    @Test
    fun refusesSomethingThatIsNotGzip() {
        assertTrue(copy("hello, this is not gzip".toByteArray()) is Check.Unreadable)
    }

    @Test
    fun refusesATruncatedDownload() {
        val packed = gzip(data)
        assertTrue(copy(packed.copyOf(packed.size / 2)) is Check.Unreadable)
    }

    @Test
    fun everyOutcomeHasAnExplanation() {
        val all = listOf(Check.Ok(1), Check.TooBig, Check.WrongSize(1), Check.HashMismatch, Check.Unreadable("x"))
        assertTrue(all.all { BlobDownload.describe(it).isNotBlank() })
    }
}
