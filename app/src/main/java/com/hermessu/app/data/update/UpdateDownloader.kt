package com.hermessu.app.data.update

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Plain HTTPS download with resume. The partial file stays next to the target as "<name>.part",
 * so after a lost connection or a killed process the next run continues from where it stopped.
 */
object UpdateDownloader {
    private const val USER_AGENT = "HermesSU-updater"
    private const val CONNECT_MS = 15_000
    private const val READ_MS = 30_000

    private fun open(url: String, rangeFrom: Long = 0L): HttpURLConnection {
        if (!url.startsWith("https://")) throw UpdateException("Only https addresses are allowed")
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = CONNECT_MS
        conn.readTimeout = READ_MS
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", USER_AGENT)
        // A resumed part must never be mixed with a compressed stream.
        conn.setRequestProperty("Accept-Encoding", "identity")
        if (rangeFrom > 0L) conn.setRequestProperty("Range", "bytes=$rangeFrom-")
        conn.connect()
        // A redirect must not have left https.
        if (conn.url.protocol != "https") {
            conn.disconnect()
            throw UpdateException("The server redirected to a non-https address")
        }
        return conn
    }

    /** A small text file (update.json). */
    suspend fun fetchText(url: String, maxBytes: Int): String = withContext(Dispatchers.IO) {
        val conn = try {
            open(url)
        } catch (e: IOException) {
            throw UpdateException("No connection: ${e.message ?: e.javaClass.simpleName}")
        }
        try {
            if (conn.responseCode != 200) throw UpdateException("Server answered ${conn.responseCode}")
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8 * 1024)
            conn.inputStream.use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) throw UpdateException("The answer is too large")
                }
            }
            out.toString("UTF-8")
        } catch (e: IOException) {
            throw UpdateException("Download failed: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Downloads [url] into [dest], reporting the bytes done so far. Throws [UpdateException] when the
     * transfer stops early (the part file is kept, so calling again resumes). The caller still has to
     * check the finished file's SHA-256.
     */
    suspend fun download(
        url: String,
        dest: File,
        expectedSize: Long,
        onProgress: (done: Long) -> Unit
    ) = withContext(Dispatchers.IO) {
        val part = File(dest.path + ".part")
        dest.parentFile?.mkdirs()

        var have = if (part.exists()) part.length() else 0L
        if (have > expectedSize) {
            part.delete()
            have = 0L
        }

        if (have < expectedSize) {
            val conn = try {
                open(url, have)
            } catch (e: IOException) {
                throw UpdateException("No connection: ${e.message ?: e.javaClass.simpleName}")
            }
            try {
                when (conn.responseCode) {
                    206 -> Unit                       // the server continues from "have"
                    200 -> {                          // the server ignored Range: start over
                        part.delete()
                        have = 0L
                    }
                    416 -> {                          // our part does not fit the file any more
                        part.delete()
                        throw UpdateException("The partial download was discarded, try again")
                    }
                    else -> throw UpdateException("Server answered ${conn.responseCode}")
                }
                onProgress(have)
                var lastReport = 0L
                FileOutputStream(part, have > 0L).use { out ->
                    val buf = ByteArray(64 * 1024)
                    conn.inputStream.use { input ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            have += n
                            if (have > expectedSize) throw UpdateException("The file is larger than announced")
                            val now = System.currentTimeMillis()
                            if (now - lastReport >= 150L) {
                                lastReport = now
                                onProgress(have)
                            }
                        }
                    }
                }
            } catch (e: UpdateException) {
                throw e
            } catch (e: IOException) {
                throw UpdateException("Download stopped: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                conn.disconnect()
            }
        }

        if (part.length() != expectedSize) {
            throw UpdateException("Download incomplete (${part.length()} of $expectedSize bytes)")
        }
        onProgress(expectedSize)
        dest.delete()
        if (!part.renameTo(dest)) throw UpdateException("Could not save the downloaded file")
    }
}
