package com.rootindex.app

import android.app.Application
import android.content.BroadcastReceiver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rootindex.app.data.usb.FastbootClient
import com.rootindex.app.data.usb.UsbFastbootManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ConnectStatus { WAITING_FOR_CABLE, NEEDS_PERMISSION, CONNECTING, CONNECTED, ERROR }

data class DeviceInfo(
    val product: String? = null,
    val serial: String? = null,
    val bootloaderVersion: String? = null,
    val secure: String? = null,
    val unlocked: String? = null
) {
    /**
     * Bootloader lock state. `unlocked` is the standard fastboot variable; a few bootloaders only
     * expose `secure`, so that is the fallback. Null means the device answered neither.
     */
    val isUnlocked: Boolean?
        get() = when {
            unlocked == "yes" -> true
            unlocked == "no" -> false
            secure == "yes" -> false
            secure == "no" -> true
            else -> null
        }
}

data class UiState(
    val status: ConnectStatus = ConnectStatus.WAITING_FOR_CABLE,
    val device: DeviceInfo? = null,
    val error: String? = null
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val usb = UsbFastbootManager(app)
    private var client: FastbootClient? = null
    private var attachReceiver: BroadcastReceiver? = null

    var ui by mutableStateOf(UiState())
        private set

    /** Which wizard stage the screen should show; grows as later stages are added. */
    val currentStep: WizardStep
        get() = if (ui.status == ConnectStatus.CONNECTED) WizardStep.DEVICE else WizardStep.CONNECT

    init {
        attachReceiver = usb.registerAttachDetach { scan() }
        scan()
    }

    /** Looks for a phone already sitting in fastboot mode and connects to it if found. */
    fun scan() {
        val device = usb.findFastbootDevice()
        if (device == null) {
            disconnectClient()
            ui = UiState(status = ConnectStatus.WAITING_FOR_CABLE)
            return
        }
        if (!usb.hasPermission(device)) {
            ui = ui.copy(status = ConnectStatus.NEEDS_PERMISSION, error = null)
            usb.requestPermission(device) { granted ->
                if (granted) connect(device)
                else ui = ui.copy(status = ConnectStatus.ERROR, error = "USB permission was not granted")
            }
            return
        }
        connect(device)
    }

    private fun connect(device: android.hardware.usb.UsbDevice) {
        // Re-scanning while already connected must not leak the previous claimed interface.
        disconnectClient()
        ui = ui.copy(status = ConnectStatus.CONNECTING, error = null)
        viewModelScope.launch {
            val opened = withContext(Dispatchers.IO) { usb.openConnection(device) }
            if (opened == null) {
                ui = ui.copy(status = ConnectStatus.ERROR, error = "Could not open the fastboot interface")
                return@launch
            }
            client = opened
            val info = withContext(Dispatchers.IO) {
                DeviceInfo(
                    product = opened.getVar("product"),
                    serial = opened.getVar("serialno"),
                    bootloaderVersion = opened.getVar("version-bootloader"),
                    secure = opened.getVar("secure"),
                    unlocked = opened.getVar("unlocked")
                )
            }
            ui = ui.copy(status = ConnectStatus.CONNECTED, device = info, error = null)
        }
    }

    private fun disconnectClient() {
        client?.close()
        client = null
    }

    override fun onCleared() {
        super.onCleared()
        disconnectClient()
        attachReceiver?.let { usb.unregister(it) }
    }
}
