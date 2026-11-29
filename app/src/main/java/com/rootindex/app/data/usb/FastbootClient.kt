package com.rootindex.app.data.usb

import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface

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
 * This client only implements the getvar-style request/response exchange needed to identify a
 * connected device. Flashing (the DATA phase, large transfers) is a separate, later step.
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
    fun sendCommand(command: String, readTimeoutMs: Int = TIMEOUT_MS): Response {
        val info = mutableListOf<String>()
        val cmdBytes = command.toByteArray(Charsets.US_ASCII)
        val written = connection.bulkTransfer(epOut, cmdBytes, cmdBytes.size, TIMEOUT_MS)
        if (written < 0) return Response(false, "USB write failed", info)

        val buf = ByteArray(RESPONSE_BUFFER_SIZE)
        repeat(MAX_PACKETS) {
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
    }
}
