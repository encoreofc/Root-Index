package com.rootindex.app.data.usb

import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import com.rootindex.app.data.adb.AdbTransport

/** Bulk transfers on a claimed ADB interface. */
class UsbAdbTransport internal constructor(
    private val connection: UsbDeviceConnection,
    private val usbInterface: UsbInterface,
    private val epIn: UsbEndpoint,
    private val epOut: UsbEndpoint
) : AdbTransport {

    override fun write(data: ByteArray): Boolean =
        connection.bulkTransfer(epOut, data, data.size, WRITE_TIMEOUT_MS) == data.size

    override fun read(buffer: ByteArray, length: Int, timeoutMs: Int): Int =
        connection.bulkTransfer(epIn, buffer, length, timeoutMs)

    override fun close() {
        try {
            connection.releaseInterface(usbInterface)
        } finally {
            connection.close()
        }
    }

    private companion object {
        const val WRITE_TIMEOUT_MS = 5000
    }
}
