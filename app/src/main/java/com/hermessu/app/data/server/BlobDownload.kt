package com.hermessu.app.data.server

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * Downloads one stored file from the RootIndex server and saves it where the person chose. No root and no
 * storage permission: the destination is a document the person created in the system "save as" dialog.
 *
 * The server keeps files gzip-compressed. The app unpacks them itself while saving, hashing every byte, and
 * the saved file is kept only when its size and SHA-256 are exactly what the server's list announced.
 * Anything else is deleted again, so a half or damaged file never stays behind to be flashed by mistake.
 */
object BlobDownload {

    sealed interface State {
        data object Idle : State
        data class Working(val part: String, val text: String) : State
        data class Done(val part: String, val name: String, val bytes: Long) : State
        data class Failed(val part: String, val message: String) : State
    }

    /** What came of copying and checking a stream. */
    sealed interface Check {
        data class Ok(val bytes: Long) : Check
        data object TooBig : Check
        data class WrongSize(val bytes: Long) : Check
        data object HashMismatch : Check
        data class Unreadable(val why: String) : Check
    }

    private val HEX64 = Regex("[0-9a-f]{64}")
    private const val BUFFER = 64 * 1024

    /**
     * Unpacks [source] (gzip) into [out] and checks the result against [sha256] and [size]. Stops early when
     * more bytes arrive than [size]. Pure streams, no Android: unit tests reach it. [onProgress] gets the
     * number of bytes written so far.
     */
    fun copyVerified(source: InputStream, out: OutputStream, sha256: String, size: Long, onProgress: (Long) -> Unit): Check {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(BUFFER)
        var total = 0L
        try {
            GZIPInputStream(source, BUFFER).use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > size) return Check.TooBig
                    out.write(buf, 0, n)
                    md.update(buf, 0, n)
                    onProgress(total)
                }
            }
            out.flush()
        } catch (e: IOException) {
            return Check.Unreadable(e.message ?: "read error")
        }
        if (total != size) return Check.WrongSize(total)
        val hash = md.digest().joinToString("") { "%02x".format(it) }
        return if (hash == sha256.lowercase()) Check.Ok(total) else Check.HashMismatch
    }

    fun describe(check: Check): String = when (check) {
        is Check.Ok -> "Saved."
        Check.TooBig -> "The file is bigger than the server announced, so it was deleted."
        is Check.WrongSize -> "The file arrived incomplete or the wrong size, so it was deleted."
        Check.HashMismatch -> "The SHA-256 of the download does not match the database, so it was deleted."
        is Check.Unreadable -> "The download broke off (${check.why}), so the file was deleted."
    }

    /**
     * Downloads [image] into the document [target]. Blocking: call from a background thread. [onProgress] gets
     * the bytes written so far. On any failure [target] is deleted.
     */
    fun run(context: Context, image: MatchResult.Image, target: Uri, onProgress: (Long) -> Unit): State {
        val part = image.part
        val resolver = context.contentResolver

        fun fail(message: String): State {
            try {
                DocumentsContract.deleteDocument(resolver, target)
            } catch (_: Exception) {
                try {
                    resolver.delete(target, null, null)
                } catch (_: Exception) {
                    // Nothing more can be done; the empty file stays and the message says it failed.
                }
            }
            return State.Failed(part, message)
        }

        if (!HEX64.matches(image.sha256) || image.size < 1L || image.size > UploadRules.MAX_RAW) {
            return fail("The server's file details are not usable.")
        }
        val conn = try {
            URL(ServerProtocol.BASE_URL + "/v1/blob/" + image.sha256).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            return fail("Could not start the download: ${e.message ?: e.javaClass.simpleName}".take(200))
        }
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("User-Agent", "RootIndex-App")
            val status = conn.responseCode
            if (status != 200) {
                return fail(
                    when (status) {
                        404 -> "The server does not have this file any more."
                        410 -> "The server has withdrawn this file."
                        else -> "The server answered with error $status."
                    }
                )
            }
            val out = resolver.openOutputStream(target, "wt")
                ?: return fail("The chosen location could not be opened for writing.")
            val check = out.use { copyVerified(conn.inputStream, it, image.sha256, image.size, onProgress) }
            if (check is Check.Ok) return State.Done(part, "$part.img", check.bytes)
            return fail(describe(check))
        } catch (e: Exception) {
            return fail("Could not download: ${e.message ?: e.javaClass.simpleName}".take(200))
        } finally {
            conn.disconnect()
        }
    }
}
