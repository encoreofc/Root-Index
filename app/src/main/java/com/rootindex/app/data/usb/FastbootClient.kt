package com.rootindex.app.data.usb

import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import com.rootindex.app.data.log.DebugLog
import java.io.File
import java.io.OutputStream

/**
 * Minimal fastboot protocol client over an already-claimed USB bulk interface.
 *
 * Fastboot is a simple request/response protocol (see AOSP system/core/fastboot/README.md):
 * the host writes an ASCII command as one bulk OUT transfer, then reads one or more bulk IN
 * packets until a final status line arrives. Every response packet starts with a 4-byte header:
 *   OKAY<text>  - success, <text> is the (often empty) payload
 *   FAIL<text>  - failure, <text> is a human-readable reason
 *   INFO<text>  - a line to show the user; more packets follow
 *   DATA<hex8>  - a data phase of <hex8> (8 hex digits) bytes is about to follow
 *
 * [sendCommand] handles the plain request/response exchange (getvar, unlock, flash, reboot). [download]
 * moves data phone to host (`fetch`) and [upload] host to phone: DATA<hex8>, the raw bytes, then OKAY.
 */
class FastbootClient internal constructor(
    private val connection: UsbDeviceConnection,
    private val usbInterface: UsbInterface,
    private val epIn: UsbEndpoint,
    private val epOut: UsbEndpoint
) {
    data class Response(val okay: Boolean, val message: String, val info: List<String>)

    /** Runs "getvar:<name>" and returns just the value, or null if the device didn't answer OKAY. */
    fun getVar(name: String): String? {
        val r = sendCommand("getvar:$name")
        return if (r.okay) r.message else null
    }

    /**
     * Sends one fastboot command and reads packets until a final OKAY/FAIL (or we give up).
     * Blocking; call this from a background thread/coroutine, never the main thread.
     *
     * [readTimeoutMs] is how long to wait for each reply packet. Commands that need a person to act on
     * the phone (like unlocking) pass a long value; everything else keeps the short default.
     * Synchronized because the device handles one command at a time.
     */
    @Synchronized
    fun sendCommand(command: String, readTimeoutMs: Int = TIMEOUT_MS, maxPackets: Int = MAX_PACKETS): Response {
        DebugLog.add("fastboot > $command")
        val info = mutableListOf<String>()
        val reply = if (!writeCommand(command)) {
            Response(false, "USB write failed", info)
        } else {
            readFinal(info, readTimeoutMs, maxPackets)
        }
        // A serial number comes back as a bare value, so the question decides whether the answer is private.
        record(reply, private = command.contains("serialno"))
        return reply
    }

    private fun record(reply: Response, private: Boolean = false) {
        reply.info.forEach { DebugLog.add("fastboot < INFO $it") }
        val message = if (private && reply.okay) "(hidden)" else reply.message
        DebugLog.add("fastboot < ${if (reply.okay) "OKAY" else "FAIL"} $message")
    }

    /**
     * Runs a command that makes the phone send data back (such as `fetch:<partition>:<offset>:<size>`).
     * The phone answers DATA<hex8>, streams exactly that many bytes, then closes with OKAY. The bytes are
     * written to [out] as they arrive and [onBytes] is told how many came in with each read, so a caller can
     * show progress. The returned Response is the final OKAY/FAIL; on a failure part of the data may already
     * have been written. Blocking; call from a background thread.
     */
    @Synchronized
    fun download(command: String, out: OutputStream, onBytes: (Int) -> Unit = {}): Response {
        // One image takes many of these, so only failures are logged.
        val reply = receiveData(command, out, onBytes)
        if (!reply.okay) {
            DebugLog.add("fastboot > $command")
            record(reply)
        }
        return reply
    }

    private fun receiveData(command: String, out: OutputStream, onBytes: (Int) -> Unit): Response {
        val info = mutableListOf<String>()
        if (!writeCommand(command)) return Response(false, "USB write failed", info)

        // Wait for DATA. A phone may send INFO lines first, or refuse with FAIL.
        val header = ByteArray(RESPONSE_BUFFER_SIZE)
        var expected = -1L
        var packets = 0
        while (expected < 0) {
            if (++packets > MAX_PACKETS) return Response(false, "Device kept sending INFO with no data", info)
            val read = connection.bulkTransfer(epIn, header, header.size, TIMEOUT_MS)
            if (read < 4) return Response(false, "No response from device", info)
            val tag = String(header, 0, 4, Charsets.US_ASCII)
            val rest = String(header, 4, read - 4, Charsets.US_ASCII).trimEnd('\u0000')
            when (tag) {
                "INFO" -> info += rest
                "FAIL" -> return Response(false, rest, info)
                "OKAY" -> return Response(false, "The phone answered without sending any data", info)
                "DATA" -> expected = rest.trim().toLongOrNull(16)
                    ?: return Response(false, "Unreadable data length: $rest", info)
                else -> return Response(false, "Unexpected response: $tag$rest", info)
            }
        }

        // Data phase: read exactly [expected] bytes, never more, so the closing OKAY stays in its own read.
        val chunk = ByteArray(DATA_CHUNK)
        var remaining = expected
        var empty = 0
        while (remaining > 0) {
            val want = minOf(remaining, DATA_CHUNK.toLong()).toInt()
            val n = connection.bulkTransfer(epIn, chunk, want, DATA_TIMEOUT_MS)
            if (n < 0) return Response(false, "USB read failed or timed out with $remaining bytes still to come", info)
            if (n == 0) {
                if (++empty > MAX_EMPTY_READS) return Response(false, "The phone stopped sending data", info)
                continue
            }
            empty = 0
            out.write(chunk, 0, n)
            remaining -= n
            onBytes(n)
        }
        return readFinal(info, TIMEOUT_MS)
    }

    /**
     * Sends [file] to the phone's download buffer: `download:<hex8>`, the phone answers DATA<hex8>, the raw
     * bytes follow, then OKAY. This only fills the buffer; nothing is written until a `flash:` command.
     * Blocking; call from a background thread.
     */
    @Synchronized
    fun upload(file: File, onBytes: (Int) -> Unit = {}): Response {
        DebugLog.add("fastboot > download (${file.length()} bytes)")
        val reply = sendData(file, onBytes)
        record(reply)
        return reply
    }

    private fun sendData(file: File, onBytes: (Int) -> Unit): Response {
        val length = file.length()
        if (length <= 0 || length > 0xFFFFFFFFL) return Response(false, "The file size cannot be sent", emptyList())
        val command = "download:" + java.lang.Long.toHexString(length).padStart(8, '0')
        if (!writeCommand(command)) return Response(false, "USB write failed", emptyList())

        val info = mutableListOf<String>()
        val ready = readData(info) ?: return Response(false, "No response from device", info)
        if (!ready.first) return Response(false, ready.second, info)
        if (ready.second.trim().toLongOrNull(16) != length) {
            return Response(false, "The phone asked for a different amount of data", info)
        }

        file.inputStream().use { input ->
            val chunk = ByteArray(DATA_CHUNK)
            var remaining = length
            while (remaining > 0) {
                val n = input.read(chunk, 0, minOf(remaining, DATA_CHUNK.toLong()).toInt())
                if (n <= 0) return Response(false, "The file ended early", info)
                val sent = connection.bulkTransfer(epOut, chunk, n, DATA_TIMEOUT_MS)
                if (sent != n) return Response(false, "USB write failed with $remaining bytes still to send", info)
                remaining -= n
                onBytes(n)
            }
        }
        return readFinal(info, FINISH_TIMEOUT_MS)
    }

    /** Waits for DATA. Returns (true, length text), (false, reason), or null when nothing arrived. */
    private fun readData(info: MutableList<String>): Pair<Boolean, String>? {
        val buf = ByteArray(RESPONSE_BUFFER_SIZE)
        repeat(MAX_PACKETS) {
            val read = connection.bulkTransfer(epIn, buf, buf.size, TIMEOUT_MS)
            if (read < 4) return null
            val tag = String(buf, 0, 4, Charsets.US_ASCII)
            val rest = String(buf, 4, read - 4, Charsets.US_ASCII).trimEnd('\u0000')
            when (tag) {
                "INFO" -> info += rest
                "DATA" -> return true to rest
                "FAIL" -> return false to rest
                else -> return false to "Unexpected response: $tag$rest"
            }
        }
        return null
    }

    private fun writeCommand(command: String): Boolean {
        val cmdBytes = command.toByteArray(Charsets.US_ASCII)
        return connection.bulkTransfer(epOut, cmdBytes, cmdBytes.size, TIMEOUT_MS) >= 0
    }

    /** Reads packets until a final OKAY/FAIL arrives (collecting INFO lines on the way) or we give up. */
    private fun readFinal(info: MutableList<String>, readTimeoutMs: Int, maxPackets: Int = MAX_PACKETS): Response {
        val buf = ByteArray(RESPONSE_BUFFER_SIZE)
        repeat(maxPackets) {
            val read = connection.bulkTransfer(epIn, buf, buf.size, readTimeoutMs)
            if (read < 4) return Response(false, "No response from device", info)
            val header = String(buf, 0, 4, Charsets.US_ASCII)
            val rest = String(buf, 4, read - 4, Charsets.US_ASCII).trimEnd('\u0000')
            when (header) {
                "OKAY" -> return Response(true, rest, info)
                "FAIL" -> return Response(false, rest, info)
                "INFO" -> info += rest
                "DATA" -> return Response(true, rest, info) // caller asked for a data phase elsewhere
                else -> return Response(false, "Unexpected response: $header$rest", info)
            }
        }
        return Response(false, "Device kept sending INFO with no final answer", info)
    }

    fun close() {
        try {
            connection.releaseInterface(usbInterface)
        } finally {
            connection.close()
        }
    }

    companion object {
        private const val TIMEOUT_MS = 5000
        // Spec packets are historically <=64 bytes, but some bootloaders send longer INFO lines;
        // a generous buffer is tolerant of both without risking a truncated read.
        private const val RESPONSE_BUFFER_SIZE = 256
        private const val MAX_PACKETS = 64
        // Android's USB stack is happiest with bulk reads of at most 16 KiB; larger ones can fail on some builds.
        private const val DATA_CHUNK = 16 * 1024
        private const val DATA_TIMEOUT_MS = 15_000
        private const val MAX_EMPTY_READS = 20
        private const val FINISH_TIMEOUT_MS = 30_000
    }
}
