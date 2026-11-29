package com.rootindex.app.data.usb

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * A device in fastboot/bootloader mode always exposes a USB interface with this exact
 * class/subclass/protocol triple (AOSP fastboot README + bootloader source across every OEM
 * agree on this; it is how host-side `fastboot` itself finds the right interface on composite
 * devices, instead of matching by vendor/product ID).
 */
private const val FASTBOOT_CLASS = 0xFF
private const val FASTBOOT_SUBCLASS = 0x42
private const val FASTBOOT_PROTOCOL = 0x03
/** ADB uses the same class and subclass as fastboot, with its own protocol number. */
private const val ADB_PROTOCOL = 0x01

private const val ACTION_USB_PERMISSION = "com.rootindex.app.USB_PERMISSION"

/** Finds, requests permission for, and opens a connection to a phone sitting in fastboot mode. */
class UsbFastbootManager(private val context: Context) {

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager

    /** True once the user has confirmed access was granted (or revoked) for [device]. */
    fun hasPermission(device: UsbDevice): Boolean = usbManager.hasPermission(device)

    /** The currently attached device that is in fastboot mode, if any. */
    fun findFastbootDevice(): UsbDevice? =
        usbManager.deviceList.values.firstOrNull { device -> fastbootInterfaceOf(device) != null }

    private fun fastbootInterfaceOf(device: UsbDevice): UsbInterface? =
        (0 until device.interfaceCount)
            .map { device.getInterface(it) }
            .firstOrNull {
                it.interfaceClass == FASTBOOT_CLASS &&
                    it.interfaceSubclass == FASTBOOT_SUBCLASS &&
                    it.interfaceProtocol == FASTBOOT_PROTOCOL
            }

    /**
     * Shows the system's "allow this app to access the USB device" dialog. [onResult] is called
     * exactly once, on whatever thread the system broadcast arrives on.
     */
    fun requestPermission(device: UsbDevice, onResult: (Boolean) -> Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.action != ACTION_USB_PERMISSION) return
                context.unregisterReceiver(this)
                onResult(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false))
            }
        }
        val piFlags = android.app.PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) android.app.PendingIntent.FLAG_MUTABLE else 0
        // setPackage keeps the intent explicit: apps targeting Android 14+ crash on a mutable PendingIntent
        // wrapping an implicit intent, and the system needs it mutable to attach the grant result.
        val pi = android.app.PendingIntent.getBroadcast(
            context, 0, Intent(ACTION_USB_PERMISSION).setPackage(context.packageName), piFlags
        )
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(ACTION_USB_PERMISSION), ContextCompat.RECEIVER_NOT_EXPORTED
        )
        usbManager.requestPermission(device, pi)
    }

    /** Claims the fastboot interface and returns a ready-to-use client, or null if that failed. */
    fun openConnection(device: UsbDevice): FastbootClient? {
        val intf = fastbootInterfaceOf(device) ?: return null
        val connection = usbManager.openDevice(device) ?: return null
        if (!connection.claimInterface(intf, true)) {
            connection.close()
            return null
        }
        var epIn: android.hardware.usb.UsbEndpoint? = null
        var epOut: android.hardware.usb.UsbEndpoint? = null
        for (i in 0 until intf.endpointCount) {
            val ep = intf.getEndpoint(i)
            if (ep.type != UsbConstants.USB_ENDPOINT_XFER_BULK) continue
            if (ep.direction == UsbConstants.USB_DIR_IN) epIn = ep else epOut = ep
        }
        if (epIn == null || epOut == null) {
            connection.releaseInterface(intf)
            connection.close()
            return null
        }
        return FastbootClient(connection, intf, epIn, epOut)
    }

    /** The attached device exposing the USB debugging (ADB) interface, if any. */
    fun findAdbDevice(): UsbDevice? =
        usbManager.deviceList.values.firstOrNull { adbInterfaceOf(it) != null }

    private fun adbInterfaceOf(device: UsbDevice): UsbInterface? =
        (0 until device.interfaceCount)
            .map { device.getInterface(it) }
            .firstOrNull {
                it.interfaceClass == FASTBOOT_CLASS &&
                    it.interfaceSubclass == FASTBOOT_SUBCLASS &&
                    it.interfaceProtocol == ADB_PROTOCOL
            }

    /** Claims the ADB interface of a booted phone, or null if that failed. */
    fun openAdb(device: UsbDevice): UsbAdbTransport? {
        val intf = adbInterfaceOf(device) ?: return null
        val connection = usbManager.openDevice(device) ?: return null
        val endpoints = (0 until intf.endpointCount)
            .map { intf.getEndpoint(it) }
            .filter { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
        val epIn = endpoints.firstOrNull { it.direction == UsbConstants.USB_DIR_IN }
        val epOut = endpoints.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT }
        if (epIn == null || epOut == null || !connection.claimInterface(intf, true)) {
            connection.close()
            return null
        }
        return UsbAdbTransport(connection, intf, epIn, epOut)
    }

    /** Registers for cable attach/detach so the UI can react live. Call [unregister] when done. */
    fun registerAttachDetach(onChange: () -> Unit): BroadcastReceiver {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) = onChange()
        }
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        return receiver
    }

    fun unregister(receiver: BroadcastReceiver) {
        try {
            context.unregisterReceiver(receiver)
        } catch (_: IllegalArgumentException) {
            // already unregistered - fine
        }
    }
}
