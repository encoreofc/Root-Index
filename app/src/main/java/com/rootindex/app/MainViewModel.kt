package com.rootindex.app

import android.app.Application
import android.content.BroadcastReceiver
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rootindex.app.data.boot.BootImageCheck
import com.rootindex.app.data.usb.BootImageFetcher
import com.rootindex.app.data.usb.BootloaderUnlock
import com.rootindex.app.data.usb.FastbootClient
import com.rootindex.app.data.usb.UsbFastbootManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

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

/**
 * IDLE    nothing chosen yet (or the phone declined to hand its image over, see [BootImageState.notice])
 * WORKING reading from the phone, or checking a chosen file
 * DONE    an image is in hand and checked; [BootImageState.report] says whether it is usable
 * FAILED  the transfer or the file could not be handled
 */
enum class BootPhase { IDLE, WORKING, DONE, FAILED }

enum class BootSource { PHONE, FILE }

data class BootImageState(
    val phase: BootPhase = BootPhase.IDLE,
    /** Which partition the phone needs patched; filled in once the phone has been asked. */
    val target: BootImageFetcher.Target? = null,
    val source: BootSource? = null,
    /** What the busy card says while WORKING. */
    val working: String? = null,
    val file: File? = null,
    val report: BootImageCheck.Report? = null,
    /** Soft message: reading from the phone was not possible, pick a file instead. */
    val notice: String? = null,
    val failure: String? = null,
    /** The phone's own words, shown under a failure so it can be diagnosed. */
    val reply: String? = null,
    /** Result of "save a copy". */
    val saveMessage: String? = null
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val usb = UsbFastbootManager(app)
    private var client: FastbootClient? = null
    private var attachReceiver: BroadcastReceiver? = null

    var ui by mutableStateOf(UiState())
        private set

    var unlock by mutableStateOf(UnlockState())
        private set

    var bootImage by mutableStateOf(BootImageState())
        private set

    /** Bytes received so far while reading from the phone. Separate state so progress ticks never race a copy(). */
    var bootProgress by mutableLongStateOf(0L)
        private set

    private var lastSerial: String? = null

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
            // A different phone must never inherit the previous phone's boot image.
            if (info.serial != lastSerial) {
                lastSerial = info.serial
                bootImage = BootImageState()
                bootProgress = 0L
            } else {
                bootImage = bootImage.copy(target = null)
            }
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

    // ---- Boot image step ----

    private fun bootDir(): File = File(getApplication<Application>().filesDir, "boot").apply { mkdirs() }

    /** Asks the phone which partition has to be patched (boot or init_boot) and how big it is. */
    fun detectBootTarget() {
        val c = client ?: return
        if (bootImage.target != null || bootImage.phase == BootPhase.WORKING) return
        viewModelScope.launch {
            val target = withContext(Dispatchers.IO) {
                try {
                    BootImageFetcher.detectTarget(c)
                } catch (_: Exception) {
                    null
                }
            }
            if (target != null && bootImage.phase != BootPhase.WORKING) {
                bootImage = bootImage.copy(target = target)
            }
        }
    }

    /** Tries to read the partition straight from the phone. Falls back to a notice when the phone refuses. */
    fun fetchBootImage() {
        val c = client ?: return
        if (bootImage.phase == BootPhase.WORKING) return
        bootProgress = 0L
        bootImage = bootImage.copy(
            phase = BootPhase.WORKING, source = BootSource.PHONE, working = "Reading from the phone",
            file = null, report = null, notice = null, failure = null, reply = null, saveMessage = null
        )
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    val target = bootImage.target ?: BootImageFetcher.detectTarget(c)
                    val file = File(bootDir(), "stock_${target.partition}.img")
                    val result = BootImageFetcher.fetch(c, target, file) { bootProgress = it }
                    val report = if (result is BootImageFetcher.Result.Done) BootImageCheck.inspect(file, target) else null
                    FetchOutcome(target, file, result, report)
                } catch (e: Exception) {
                    FetchOutcome(
                        bootImage.target, null,
                        BootImageFetcher.Result.Failed("USB error: ${e.message ?: e.javaClass.simpleName}", null), null
                    )
                }
            }
            when (val result = outcome.result) {
                is BootImageFetcher.Result.Done -> bootImage = bootImage.copy(
                    phase = BootPhase.DONE, target = outcome.target, working = null,
                    file = outcome.file, report = outcome.report
                )
                is BootImageFetcher.Result.Unavailable -> bootImage = bootImage.copy(
                    phase = BootPhase.IDLE, target = outcome.target, working = null,
                    notice = result.reason, reply = result.reply
                )
                is BootImageFetcher.Result.Failed -> {
                    bootImage = bootImage.copy(
                        phase = BootPhase.FAILED, target = outcome.target, working = null,
                        failure = result.reason, reply = result.reply
                    )
                    // The link may be out of step with the phone after a broken transfer; open it afresh.
                    scan()
                }
            }
        }
    }

    private class FetchOutcome(
        val target: BootImageFetcher.Target?,
        val file: File?,
        val result: BootImageFetcher.Result,
        val report: BootImageCheck.Report?
    )

    /** Copies a file the person picked into the app's storage and checks it against the phone's partition. */
    fun pickBootImage(uri: Uri) {
        if (bootImage.phase == BootPhase.WORKING) return
        bootImage = bootImage.copy(
            phase = BootPhase.WORKING, source = BootSource.FILE, working = "Checking the file",
            file = null, report = null, notice = null, failure = null, reply = null, saveMessage = null
        )
        viewModelScope.launch {
            val target = bootImage.target
            val outcome = withContext(Dispatchers.IO) {
                try {
                    val file = File(bootDir(), "picked.img")
                    val input = getApplication<Application>().contentResolver.openInputStream(uri)
                        ?: throw IOException("The file could not be opened")
                    input.use { source ->
                        file.outputStream().use { sink ->
                            val buffer = ByteArray(64 * 1024)
                            var copied = 0L
                            while (true) {
                                val n = source.read(buffer)
                                if (n < 0) break
                                copied += n
                                if (copied > MAX_PICKED_BYTES) {
                                    throw IOException("That file is too large to be a boot image")
                                }
                                sink.write(buffer, 0, n)
                            }
                        }
                    }
                    PickOutcome(file, BootImageCheck.inspect(file, target), null)
                } catch (e: Exception) {
                    File(bootDir(), "picked.img").delete()
                    PickOutcome(null, null, e.message ?: e.javaClass.simpleName)
                }
            }
            bootImage = if (outcome.file != null && outcome.report != null) {
                bootImage.copy(phase = BootPhase.DONE, working = null, file = outcome.file, report = outcome.report)
            } else {
                bootImage.copy(
                    phase = BootPhase.FAILED, working = null,
                    failure = "Could not read that file: ${outcome.error ?: "unknown error"}"
                )
            }
        }
    }

    private companion object {
        /** Real boot images are well under this; it only stops a wrong pick (a whole firmware zip) from filling storage. */
        const val MAX_PICKED_BYTES = 256L * 1024 * 1024
    }

    private class PickOutcome(val file: File?, val report: BootImageCheck.Report?, val error: String?)

    /** Writes a copy of the current stock image to a place the person chose, as a recovery backup. */
    fun saveBootImageCopy(uri: Uri) {
        val file = bootImage.file ?: return
        viewModelScope.launch {
            val message = withContext(Dispatchers.IO) {
                try {
                    val sink = getApplication<Application>().contentResolver.openOutputStream(uri)
                        ?: throw IOException("The destination could not be opened")
                    sink.use { out -> file.inputStream().use { it.copyTo(out) } }
                    "Copy saved."
                } catch (e: Exception) {
                    "Could not save the copy: ${e.message ?: e.javaClass.simpleName}"
                }
            }
            bootImage = bootImage.copy(saveMessage = message)
        }
    }

    /** Back to choosing an image, keeping what is known about the phone's partition. */
    fun resetBootImage() {
        if (bootImage.phase == BootPhase.WORKING) return
        bootProgress = 0L
        bootImage = BootImageState(target = bootImage.target)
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
