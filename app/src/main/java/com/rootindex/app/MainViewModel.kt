package com.rootindex.app

import android.app.Application
import android.content.BroadcastReceiver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rootindex.app.data.usb.BootloaderUnlock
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

/**
 * IDLE      nothing started yet
 * WAITING   unlock command sent; the phone is showing its own confirmation prompt
 * AWAITING  command accepted or the phone restarted; the new lock state is checked on reconnect
 * UNLOCKED  the phone itself reports an unlocked bootloader
 * FAILED    the phone refused or never answered
 */
enum class UnlockPhase { IDLE, WAITING, AWAITING, UNLOCKED, FAILED }

data class UnlockState(
    val phase: UnlockPhase = UnlockPhase.IDLE,
    /** Whether the phone says OEM unlocking is switched on; null when it did not say. */
    val oemUnlock: Boolean? = null,
    /** Human reason for a failure. */
    val failure: String? = null,
    /** The phone's own words, shown under the reason so a failure can be diagnosed. */
    val reply: String? = null,
    /** Extra line shown while waiting for the phone to come back. */
    val note: String? = null
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val usb = UsbFastbootManager(app)
    private var client: FastbootClient? = null
    private var attachReceiver: BroadcastReceiver? = null

    var ui by mutableStateOf(UiState())
        private set

    var unlock by mutableStateOf(UnlockState())
        private set

    /** Which wizard stage the screen should show; grows as later stages are added. */
    val currentStep: WizardStep
        get() = when {
            unlock.phase == UnlockPhase.WAITING || unlock.phase == UnlockPhase.AWAITING -> WizardStep.UNLOCK
            ui.status != ConnectStatus.CONNECTED -> WizardStep.CONNECT
            ui.device?.isUnlocked == true -> WizardStep.BOOT_IMAGE
            else -> WizardStep.DEVICE
        }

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
            reconcileUnlock(info)
        }
    }

    /**
     * Asks the phone whether OEM unlocking is switched on. Informational only: some phones do not
     * answer this, so it never blocks the unlock itself.
     */
    fun checkUnlockReadiness() {
        val c = client ?: return
        if (unlock.phase != UnlockPhase.IDLE && unlock.phase != UnlockPhase.FAILED) return
        viewModelScope.launch {
            val allowed = withContext(Dispatchers.IO) {
                try {
                    BootloaderUnlock.parseAbility(c.sendCommand("flashing get_unlock_ability"))
                } catch (_: Exception) {
                    null
                }
            }
            unlock = unlock.copy(oemUnlock = allowed)
        }
    }

    /** Sends the unlock command. The person then answers a prompt on the target phone itself. */
    fun startUnlock() {
        val c = client ?: return
        if (unlock.phase == UnlockPhase.WAITING) return
        unlock = unlock.copy(phase = UnlockPhase.WAITING, failure = null, reply = null, note = null)
        viewModelScope.launch {
            val reply = withContext(Dispatchers.IO) {
                try {
                    BootloaderUnlock.run(c)
                } catch (e: Exception) {
                    FastbootClient.Response(false, "USB error: ${e.message}", emptyList())
                }
            }
            // A phone that confirmed and restarted drops off the bus, so "no answer" can mean success.
            val gone = withContext(Dispatchers.IO) { usb.findFastbootDevice() == null }
            settleUnlock(reply, gone)
        }
    }

    /** Back to the start of the unlock step, e.g. after a wait that never finished. */
    fun resetUnlock() {
        unlock = UnlockState(oemUnlock = unlock.oemUnlock)
    }

    private fun settleUnlock(reply: FastbootClient.Response, deviceGone: Boolean) {
        if (unlock.phase == UnlockPhase.UNLOCKED) return
        val raw = (reply.info + reply.message).filter { it.isNotBlank() }.joinToString("\n")
        unlock = when {
            BootloaderUnlock.isAlreadyUnlocked(reply) -> unlock.copy(phase = UnlockPhase.UNLOCKED, reply = raw)
            reply.okay || deviceGone -> unlock.copy(phase = UnlockPhase.AWAITING, reply = raw)
            else -> unlock.copy(phase = UnlockPhase.FAILED, failure = BootloaderUnlock.explain(reply), reply = raw)
        }
    }

    /** Runs after every (re)connect: if an unlock was in flight, the phone's own lock state decides the outcome. */
    private fun reconcileUnlock(info: DeviceInfo) {
        if (unlock.phase != UnlockPhase.WAITING && unlock.phase != UnlockPhase.AWAITING) return
        unlock = when {
            info.isUnlocked == true -> unlock.copy(phase = UnlockPhase.UNLOCKED, note = null)
            unlock.phase == UnlockPhase.AWAITING && info.isUnlocked == false ->
                unlock.copy(note = "The phone still reports a locked bootloader. Confirm the prompt on its screen.")
            else -> unlock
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
