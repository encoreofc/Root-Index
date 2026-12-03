package com.hermessu.app.data.server

import android.content.SharedPreferences
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Talks to the RootIndex server. Blocking: call from a background thread.
 *
 * The phone has no account. The first time it needs one it asks the server for an anonymous install id
 * and token (`POST /v1/register`) and keeps the token in private preferences. If the server ever stops
 * accepting that token (401) a new one is requested once and the call is repeated once.
 *
 * Every call ends in a [Reply], never in an exception, so a dropped connection is an ordinary answer.
 */
class ApiClient(
    private val prefs: SharedPreferences,
    private val baseUrl: String = ServerProtocol.BASE_URL
) {

    sealed interface Reply {
        /** The server answered 2xx; [body] is its JSON (or, from [ensureToken], the token). */
        data class Ok(val status: Int, val body: String) : Reply

        /** The server answered with an error. [code] is its own word for it, or "http_<status>". */
        data class Error(val status: Int, val code: String, val detail: String?) : Reply

        /** No answer at all: no network, timeout, or a reply that was too big or unreadable. */
        data class Offline(val reason: String) : Reply
    }

    /** Public, no sign-in: `/v1/health`, `/v1/stats`, `/v1/match?...`. */
    fun get(path: String): Reply = call("GET", path, null, null, READ_MS)

    /** Needs the install token; it is fetched first if there is none yet. */
    fun post(path: String, json: String): Reply =
        authorized("POST", path, bytes(json.toByteArray(Charsets.UTF_8), "application/json"), READ_MS)

    /**
     * Sends [file] as the body of a PUT (the image as it is, for an upload). Same token handling as [post].
     * The wait for the answer is longer: the server's storage hashes the file while it receives it.
     */
    fun putFile(path: String, file: File): Reply {
        val payload = Payload(file.length(), "application/octet-stream") { out ->
            FileInputStream(file).use { it.copyTo(out, 64 * 1024) }
        }
        return authorized("PUT", path, payload, UPLOAD_READ_MS)
    }

    /**
     * Sends [file] straight to R2 on the presigned address [url] (a file too big for the Worker). No token here: the
     * address itself is the permission. The SHA-256 goes along in the header the address was signed with, so R2
     * refuses bytes that do not hash to it. Blocking.
     */
    fun putFileDirect(url: String, file: File, sha256Hex: String): Reply {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = "PUT"
            conn.connectTimeout = CONNECT_MS
            conn.readTimeout = DIRECT_READ_MS
            conn.setRequestProperty("User-Agent", "RootIndex-App")
            conn.setRequestProperty("x-amz-checksum-sha256", hexToBase64(sha256Hex))
            conn.setRequestProperty("Content-Type", "application/octet-stream")
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(file.length())
            conn.outputStream.use { out -> FileInputStream(file).use { it.copyTo(out, 64 * 1024) } }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { readLimited(it) } ?: ""
            if (status in 200..299) {
                Reply.Ok(status, text)
            } else {
                val code = R2_CODE.find(text)?.groupValues?.get(1)?.lowercase()?.let { "r2_$it" } ?: "http_$status"
                Reply.Error(status, code, null)
            }
        } catch (e: TooBig) {
            Reply.Offline("The storage's reply was too big")
        } catch (e: Exception) {
            Reply.Offline(e.message?.take(160) ?: e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }

    /** The stored token, or a newly registered one. [Reply.Ok.body] is the token. */
    fun ensureToken(): Reply {
        val saved = prefs.getString(KEY_TOKEN, null)
        if (ServerProtocol.isToken(saved)) return Reply.Ok(200, saved!!)
        return register()
    }

    /** Forgets the stored token; the next authorized call registers again. */
    fun forgetToken() {
        prefs.edit().remove(KEY_TOKEN).apply()
    }

    private fun register(): Reply {
        val r = call("POST", "/v1/register", bytes(ByteArray(0), null), null, READ_MS)
        if (r !is Reply.Ok) return r
        val token = ServerProtocol.parseRegister(r.body)
            ?: return Reply.Offline("The server's registration reply was not understood")
        prefs.edit().putString(KEY_TOKEN, token).apply()
        return Reply.Ok(r.status, token)
    }

    /** What is sent as the body: how long it is, its content type, and how to write it to the connection. */
    private class Payload(val length: Long, val type: String?, val write: (OutputStream) -> Unit)

    private fun bytes(data: ByteArray, type: String?) = Payload(data.size.toLong(), type) { it.write(data) }

    private fun authorized(method: String, path: String, payload: Payload, readMs: Int): Reply {
        var first = ensureToken()
        if (first !is Reply.Ok) return first
        var reply = call(method, path, payload, first.body, readMs)
        if (reply is Reply.Error && reply.status == 401) {
            forgetToken()
            first = ensureToken()
            if (first !is Reply.Ok) return first
            reply = call(method, path, payload, first.body, readMs)
        }
        return reply
    }

    private fun call(method: String, path: String, payload: Payload?, token: String?, readMs: Int): Reply {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(baseUrl + path).openConnection() as HttpURLConnection
            conn.requestMethod = method
            conn.connectTimeout = CONNECT_MS
            conn.readTimeout = readMs
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "RootIndex-App")
            if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
            if (payload != null) {
                conn.doOutput = true
                if (payload.type != null) conn.setRequestProperty("Content-Type", payload.type)
                conn.setFixedLengthStreamingMode(payload.length)
                conn.outputStream.use { payload.write(it) }
            }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { readLimited(it) } ?: ""
            if (status in 200..299) {
                Reply.Ok(status, text)
            } else {
                Reply.Error(status, ServerProtocol.errorCode(text) ?: "http_$status", ServerProtocol.errorDetail(text))
            }
        } catch (e: TooBig) {
            Reply.Offline("The server's reply was too big")
        } catch (e: Exception) {
            Reply.Offline(e.message?.take(160) ?: e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }

    private class TooBig : Exception()

    private fun readLimited(input: InputStream): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_REPLY_BYTES) throw TooBig()
        }
        return out.toString("UTF-8")
    }

    private companion object {
        const val KEY_TOKEN = "token"
        const val CONNECT_MS = 10_000
        const val READ_MS = 30_000
        const val UPLOAD_READ_MS = 180_000
        const val DIRECT_READ_MS = 900_000
        val R2_CODE = Regex("<Code>([A-Za-z0-9]{1,60})</Code>")

        /** The 64 hex characters of a SHA-256 as Base64, the form of the `x-amz-checksum-sha256` header. */
        fun hexToBase64(hex: String): String {
            val raw = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
            return java.util.Base64.getEncoder().encodeToString(raw)
        }
        const val MAX_REPLY_BYTES = 256 * 1024
    }
}
