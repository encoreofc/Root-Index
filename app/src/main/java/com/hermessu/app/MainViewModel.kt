package com.hermessu.app

import android.app.Application
import android.content.BroadcastReceiver
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hermessu.app.data.adb.AdbClient
import com.hermessu.app.data.adb.AdbKey
import com.hermessu.app.data.adb.InstallResult
import com.hermessu.app.data.adb.RootCheck
import com.hermessu.app.data.boot.BootImageCheck
import com.hermessu.app.data.boot.VbmetaImage
import com.hermessu.app.data.console.ConsoleCommand
import com.hermessu.app.data.device.BootImageKind
import com.hermessu.app.data.device.BootState
import com.hermessu.app.data.log.DebugLog
import com.hermessu.app.data.flash.BootOnce
import com.hermessu.app.data.flash.Flasher
import com.hermessu.app.data.local.LocalRoot
import com.hermessu.app.data.patch.BootPatcher
import com.hermessu.app.data.usb.BootImageFetcher
import com.hermessu.app.data.usb.BootloaderUnlock
import com.hermessu.app.data.usb.FastbootClient
import com.hermessu.app.data.usb.UsbFastbootManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.coroutines.resume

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

enum class PatchPhase { IDLE, WORKING, DONE, FAILED }

data class PatchState(
    val phase: PatchPhase = PatchPhase.IDLE,
    /** Both match what a stock, encrypted, modern phone needs. They describe the target phone. */
    val keepVerity: Boolean = true,
    val keepForceEncrypt: Boolean = true,
    /** Latest line from the patch script while it runs. */
    val line: String? = null,
    val output: File? = null,
    /** The partition the output was made for; flashing it anywhere else would be wrong. */
    val partition: String? = null,
    val sha256: String? = null,
    val warning: String? = null,
    val failure: String? = null,
    val log: String? = null,
    val saveMessage: String? = null
)

enum class FlashPhase { IDLE, WORKING, DONE, FAILED }

/** PATCHED writes the patched image; STOCK puts the original back. */
enum class FlashKind { PATCHED, STOCK }

data class FlashState(
    val phase: FlashPhase = FlashPhase.IDLE,
    val kind: FlashKind = FlashKind.PATCHED,
    val stage: String? = null,
    val total: Long = 0L,
    val failure: String? = null,
    val reply: String? = null,
    /** True when a failed write may have left the partition half written. */
    val partlyWritten: Boolean = false,
    /** Result of the restart request. */
    val rebootMessage: String? = null
)

/**
 * READY   a vbmeta image was picked and checked; either version of it can be written
 * WORKING sending or writing it
 * DONE    the phone confirmed the write
 * FAILED  the file was refused or the write did not go through (a refused file leaves no image behind)
 */
enum class VbmetaPhase { IDLE, READY, WORKING, DONE, FAILED }

/** DISABLE writes the copy with verification switched off; STOCK writes the picked file unchanged. */
enum class VbmetaKind { DISABLE, STOCK }

data class VbmetaState(
    val phase: VbmetaPhase = VbmetaPhase.IDLE,
    val kind: VbmetaKind = VbmetaKind.DISABLE,
    /** The picked file as it is, and its hash. */
    val stock: File? = null,
    val stockSha256: String? = null,
    /** The same file with verification switched off, and its hash. */
    val off: File? = null,
    val offSha256: String? = null,
    /** Soft note, such as "this image already has verification switched off". */
    val note: String? = null,
    val stage: String? = null,
    val failure: String? = null,
    val reply: String? = null,
    val partlyWritten: Boolean = false
)

/** Temporary root starts the phone once from the patched image; permanent root writes it. */
enum class RootMode { TEMPORARY, PERMANENT }

enum class BootOncePhase { IDLE, WORKING, DONE, FAILED }

data class BootOnceState(
    val phase: BootOncePhase = BootOncePhase.IDLE,
    val stage: String? = null,
    val total: Long = 0L,
    val failure: String? = null,
    val reply: String? = null,
    /** Soft note under a finished start, such as "the phone closed the link before it answered". */
    val note: String? = null
)

enum class VerifyPhase { IDLE, WORKING, DONE, FAILED }

data class VerifyState(
    val phase: VerifyPhase = VerifyPhase.IDLE,
    val line: String? = null,
    val report: RootCheck.Report? = null,
    /** False when the booted phone's serial differs from the one seen in fastboot; null when unknown. */
    val samePhone: Boolean? = null,
    val failure: String? = null
)

/** Putting HermesSU itself, which is the root manager now, on the started target phone. */
data class ManagerState(
    val working: Boolean = false,
    val line: String? = null,
    /** Null until an attempt has finished. */
    val ok: Boolean? = null,
    val message: String? = null
)

data class ConsoleState(
    /** Title of the command now running, or null when idle. */
    val running: String? = null,
    /** Extra line while waiting, such as a prompt to answer on the target phone. */
    val note: String? = null,
    val resultTitle: String? = null,
    val output: String? = null,
    val ok: Boolean = true
)

/**
 * IDLE       nothing started
 * CHECKING   asking `su` for root right now
 * NO_ROOT    the phone did not grant it
 * READY      root works and a partition to patch was found
 * BACKING_UP reading that partition into the app's own storage
 * BACKED_UP  a checked copy is in hand; patching can start
 * PATCHING   running the patch tool on this same phone
 * PATCHED    a patched image is in hand; writing it can start
 * FLASHING   writing it to the live partition, then reading it back to confirm
 * DONE       the write was confirmed; a restart is the last step
 * FAILED     something above did not go through; [LocalRootState.failure] says what
 */
enum class LocalPhase { IDLE, CHECKING, NO_ROOT, READY, BACKING_UP, BACKED_UP, PATCHING, PATCHED, FLASHING, DONE, FAILED }

/** Patching and writing this same phone's own boot partition through root it already has. No cable involved. */
data class LocalRootState(
    val phase: LocalPhase = LocalPhase.IDLE,
    val target: LocalRoot.Target? = null,
    val backupFile: File? = null,
    val backupSha256: String? = null,
    val patchedFile: File? = null,
    val patchedSha256: String? = null,
    val keepVerity: Boolean = true,
    val keepForceEncrypt: Boolean = true,
    /** Latest line shown while a step is working. */
    val line: String? = null,
    val failure: String? = null,
    /** Raw detail under a failure, such as what `su` printed. */
    val detail: String? = null,
    val log: String? = null,
    val saveMessage: String? = null,
    val rebootMessage: String? = null,
    /** Something worth reading about the backup, for example that an earlier stock copy was kept. */
    val note: String? = null
)

/**
 * IDLE       nothing started
 * CHECKING   asking `su` for root, or checking the image that was chosen
 * NO_ROOT    the phone did not grant root
 * READY      root works and the partition is known; an image is chosen once [RestoreState.image] is set
 * WORKING    writing the stock image to the live partition, then reading it back
 * DONE       the write was confirmed; a restart is the last step
 * FAILED     something did not go through; [RestoreState.failure] says what
 */
enum class RestorePhase { IDLE, CHECKING, NO_ROOT, READY, WORKING, DONE, FAILED }

/** Putting this phone's original boot image back, through root it already has. No cable involved. */
data class RestoreState(
    val phase: RestorePhase = RestorePhase.IDLE,
    val target: LocalRoot.Target? = null,
    /** The stock copy this app saved earlier on this phone, when there is one that can be used. */
    val saved: File? = null,
    /** The image chosen to be written; set only after it passed every check. */
    val image: File? = null,
    val report: BootImageCheck.Report? = null,
    val line: String? = null,
    val failure: String? = null,
    val detail: String? = null,
    val note: String? = null,
    val rebootMessage: String? = null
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

    var patch by mutableStateOf(PatchState())
        private set

    private val patcher = BootPatcher(app)

    var flash by mutableStateOf(FlashState())
        private set

    var flashSent by mutableLongStateOf(0L)
        private set

    var vbmeta by mutableStateOf(VbmetaState())
        private set

    /** Which of the two flows the person chose on Home. */
    var mode by mutableStateOf(RootMode.PERMANENT)
        private set

    var bootOnce by mutableStateOf(BootOnceState())
        private set

    var bootOnceSent by mutableLongStateOf(0L)
        private set

    fun chooseMode(value: RootMode) {
        if (flash.phase == FlashPhase.WORKING || bootOnce.phase == BootOncePhase.WORKING) return
        mode = value
    }

    var verify by mutableStateOf(VerifyState())
        private set

    var console by mutableStateOf(ConsoleState())
        private set

    var manager by mutableStateOf(ManagerState())
        private set

    var local by mutableStateOf(LocalRootState())
        private set

    var restore by mutableStateOf(RestoreState())
        private set

    private var lastSerial: String? = null

    /** Which wizard stage the screen should show; grows as later stages are added. */
    val currentStep: WizardStep
        get() = when {
            unlock.phase == UnlockPhase.WAITING || unlock.phase == UnlockPhase.AWAITING -> WizardStep.UNLOCK
            verify.phase != VerifyPhase.IDLE -> WizardStep.VERIFY
            bootOnce.phase != BootOncePhase.IDLE -> WizardStep.FLASH
            flash.phase != FlashPhase.IDLE -> WizardStep.FLASH
            ui.status != ConnectStatus.CONNECTED -> WizardStep.CONNECT
            ui.device?.isUnlocked == true ->
                if (patch.phase == PatchPhase.IDLE) WizardStep.BOOT_IMAGE else WizardStep.PATCH
            else -> WizardStep.DEVICE
        }

    /**
     * Why an app update must wait right now, or null. An install restarts the app, which must never
     * happen in the middle of a write to the phone or while waiting for its unlock prompt.
     */
    private val busyProbe: () -> String? = {
        when {
            unlock.phase == UnlockPhase.WAITING || unlock.phase == UnlockPhase.AWAITING -> "the bootloader unlock"
            bootImage.phase == BootPhase.WORKING -> "reading the boot image"
            patch.phase == PatchPhase.WORKING -> "patching the boot image"
            flash.phase == FlashPhase.WORKING -> "flashing"
            vbmeta.phase == VbmetaPhase.WORKING -> "writing vbmeta"
            bootOnce.phase == BootOncePhase.WORKING -> "the temporary boot"
            verify.phase == VerifyPhase.WORKING -> "the root check"
            manager.working -> "installing the manager"
            local.phase == LocalPhase.BACKING_UP ||
                local.phase == LocalPhase.PATCHING ||
                local.phase == LocalPhase.FLASHING -> "rooting this phone"
            restore.phase == RestorePhase.WORKING -> "restoring the stock image"
            else -> null
        }
    }

    init {
        attachReceiver = usb.registerAttachDetach { scan() }
        AppBusy.register(busyProbe)
        scan()
    }

    /** Looks for a phone already sitting in fastboot mode and connects to it if found. */
    fun scan() {
        // Any USB event triggers a scan. Reopening the link in the middle of a write would cut it off.
        if (flash.phase == FlashPhase.WORKING || bootOnce.phase == BootOncePhase.WORKING ||
            vbmeta.phase == VbmetaPhase.WORKING
        ) return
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
                clearPatch()
                flash = FlashState()
                vbmeta = VbmetaState()
                bootOnce = BootOnceState()
                verify = VerifyState()
                manager = ManagerState()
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
        if (console.running != null) return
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
        if (console.running != null) return
        if (bootImage.phase == BootPhase.WORKING || imagesInUse()) return
        clearPatch()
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
            DebugLog.add(
                "boot image: " + when (val r = outcome.result) {
                    is BootImageFetcher.Result.Done -> "read ${r.bytes} bytes; problems: ${outcome.report?.problems}"
                    is BootImageFetcher.Result.Unavailable -> "not available: ${r.reason}"
                    is BootImageFetcher.Result.Failed -> "failed: ${r.reason}"
                }
            )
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
        if (bootImage.phase == BootPhase.WORKING || imagesInUse()) return
        clearPatch()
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
        const val CONSOLE_TIMEOUT_MS = 15_000
        const val CONSOLE_MAX_PACKETS = 2000
        /** Keeps third-party product names, which the installer may print, out of what the app shows. */
        val PRODUCT_NAME = Regex("[\\w.]*magisk[\\w.]*", RegexOption.IGNORE_CASE)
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
        if (bootImage.phase == BootPhase.WORKING || imagesInUse()) return
        clearPatch()
        bootProgress = 0L
        bootImage = BootImageState(target = bootImage.target)
    }

    // ---- Patch step ----

    fun patchHostProblem(): String? = patcher.hostProblem()

    fun setPatchOptions(keepVerity: Boolean, keepForceEncrypt: Boolean) {
        if (patch.phase == PatchPhase.WORKING) return
        patch = patch.copy(keepVerity = keepVerity, keepForceEncrypt = keepForceEncrypt)
    }

    /**
     * Patches the checked stock image. The target phone must be connected: the image is checked against its
     * partition again, and whether it has a separate vbmeta partition is asked of the phone itself.
     */
    fun startPatch() {
        val c = client ?: return
        if (console.running != null) return
        val stock = bootImage.file ?: return
        val checked = bootImage.report ?: return
        if (!checked.usable || bootImage.phase != BootPhase.DONE || imagesInUse()) return

        val serial = ui.device?.serial
        val options = PatchState(keepVerity = patch.keepVerity, keepForceEncrypt = patch.keepForceEncrypt)
        patch = options.copy(phase = PatchPhase.WORKING, line = "Checking the image against the phone")

        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    val target = BootImageFetcher.detectTarget(c)
                    // Without a size the phone has not really answered, so nothing can be trusted.
                    if (target.size == null) {
                        return@withContext options.failed(
                            "The phone did not report its ${target.partition} partition. Reconnect the cable and try again."
                        )
                    }
                    val report = BootImageCheck.inspect(stock, target)
                    if (!report.usable) return@withContext options.failed(report.problems.joinToString("\n"))
                    if (report.sha256 != checked.sha256) {
                        return@withContext options.failed("The image changed after it was checked. Choose it again.")
                    }

                    // Only a phone with no vbmeta partition needs the flag patched inside the boot image.
                    val hasVbmeta = listOf("vbmeta", "vbmeta_a").any {
                        BootImageFetcher.parsePartitionSize(c.getVar("partition-size:$it")) != null
                    }
                    val out = File(bootDir(), "patched_${target.partition}.img")
                    val result = patcher.patch(
                        stock,
                        BootPatcher.Options(options.keepVerity, options.keepForceEncrypt, !hasVbmeta),
                        out
                    ) { line ->
                        if (line.isNotBlank()) viewModelScope.launch {
                            if (patch.phase == PatchPhase.WORKING) patch = patch.copy(line = line)
                        }
                    }
                    when (result) {
                        is BootPatcher.Result.Failed -> options.failed(result.reason, result.log)
                        is BootPatcher.Result.Done -> {
                            val size = result.output.length()
                            if (size > target.size) {
                                result.output.delete()
                                options.failed("The patched image is larger than the ${target.partition} partition.", result.log)
                            } else {
                                options.copy(
                                    phase = PatchPhase.DONE,
                                    output = result.output,
                                    partition = target.partition,
                                    sha256 = BootImageCheck.inspect(result.output, target).sha256,
                                    warning = if (result.alreadyPatched) {
                                        "The image you started from was already patched, so it is not a stock image. " +
                                            "Keep an untouched copy from the phone's firmware for recovery."
                                    } else null,
                                    log = result.log
                                )
                            }
                        }
                    }
                } catch (e: Exception) {
                    options.failed("Patching failed: ${e.message ?: e.javaClass.simpleName}")
                }
            }
            // A different phone may have been plugged in while this ran; its result must be thrown away.
            DebugLog.add("patch: ${outcome.phase} ${outcome.failure.orEmpty()}")
            outcome.log?.let { DebugLog.add(it) }
            // lastSerial survives an unplugged cable, so only a different phone discards the result.
            if (lastSerial == serial) {
                patch = outcome
            } else {
                outcome.output?.delete()
                patch = PatchState()
            }
        }
    }

    private fun PatchState.failed(reason: String, log: String? = null) =
        copy(phase = PatchPhase.FAILED, failure = reason, log = log)

    fun savePatchedCopy(uri: Uri) {
        val file = patch.output ?: return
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
            patch = patch.copy(saveMessage = message)
        }
    }

    /** A patched image belongs to one stock image and one phone; it goes when either does. */
    private fun clearPatch() {
        if (imagesInUse()) return
        patch.output?.delete()
        patch = PatchState()
        flash = FlashState()
        verify = VerifyState()
    }

    private fun imagesInUse(): Boolean =
        patch.phase == PatchPhase.WORKING || flash.phase == FlashPhase.WORKING ||
            bootOnce.phase == BootOncePhase.WORKING || vbmeta.phase == VbmetaPhase.WORKING

    // ---- Flash step ----

    /** Writes the patched image, or the stock one to undo it. The screen asks for confirmation first. */
    fun startFlash(kind: FlashKind) {
        val c = client ?: return
        if (console.running != null) return
        if (imagesInUse() || bootImage.phase != BootPhase.DONE || ui.status != ConnectStatus.CONNECTED) return

        val image: File
        val partition: String
        val sha: String
        if (kind == FlashKind.PATCHED) {
            image = patch.output ?: return
            partition = patch.partition ?: return
            sha = patch.sha256 ?: return
        } else {
            val report = bootImage.report?.takeIf { it.usable } ?: return
            image = bootImage.file ?: return
            partition = bootImage.target?.partition ?: return
            sha = report.sha256
        }

        flashSent = 0L
        verify = VerifyState()
        flash = FlashState(phase = FlashPhase.WORKING, kind = kind, stage = "Starting", total = image.length())
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                var sent = 0L
                Flasher.flash(
                    c, image, partition, sha,
                    onStage = { stage -> viewModelScope.launch {
                        if (flash.phase == FlashPhase.WORKING) flash = flash.copy(stage = stage)
                    } },
                    onBytes = { n -> sent += n; flashSent = sent }
                )
            }
            DebugLog.add(
                "flash $kind $partition: " + when (result) {
                    is Flasher.Result.Done -> "done"
                    is Flasher.Result.Failed -> "failed: ${result.reason}"
                }
            )
            when (result) {
                is Flasher.Result.Done -> flash = flash.copy(phase = FlashPhase.DONE, stage = null)
                is Flasher.Result.Failed -> {
                    flash = flash.copy(
                        phase = FlashPhase.FAILED, stage = null, failure = result.reason,
                        reply = result.reply, partlyWritten = result.mayBePartlyWritten
                    )
                    // The link may be out of step after a broken transfer; open it afresh.
                    scan()
                }
            }
        }
    }

    fun rebootTarget() {
        val c = client ?: return
        if (flash.phase == FlashPhase.WORKING) return
        viewModelScope.launch {
            val reply = withContext(Dispatchers.IO) {
                try {
                    c.sendCommand("reboot")
                } catch (e: Exception) {
                    FastbootClient.Response(false, "USB error: ${e.message}", emptyList())
                }
            }
            flash = flash.copy(
                rebootMessage = if (reply.okay) {
                    "The phone is restarting. The first start can take a few minutes."
                } else {
                    "The phone did not confirm the restart. Restart it from its own screen."
                }
            )
        }
    }

    fun resetFlash() {
        if (flash.phase == FlashPhase.WORKING) return
        flashSent = 0L
        flash = FlashState()
    }

    // ---- vbmeta: switch verified boot off (optional), or put the stock image back ----

    /** Copies a vbmeta image the person picked into the app's storage, checks it and prepares both versions. */
    fun pickVbmeta(uri: Uri) {
        if (vbmeta.phase == VbmetaPhase.WORKING || imagesInUse()) return
        vbmeta = VbmetaState(phase = VbmetaPhase.WORKING, stage = "Checking the file")
        viewModelScope.launch {
            val next = withContext(Dispatchers.IO) {
                val stock = File(bootDir(), "vbmeta_stock.img")
                val off = File(bootDir(), "vbmeta_off.img")
                try {
                    val input = getApplication<Application>().contentResolver.openInputStream(uri)
                        ?: throw IOException("The file could not be opened")
                    input.use { source ->
                        stock.outputStream().use { sink ->
                            val buffer = ByteArray(16 * 1024)
                            var copied = 0L
                            while (true) {
                                val n = source.read(buffer)
                                if (n < 0) break
                                copied += n
                                if (copied > VbmetaImage.MAX_BYTES) {
                                    throw IOException("That file is too large to be a vbmeta image")
                                }
                                sink.write(buffer, 0, n)
                            }
                        }
                    }
                    when (val result = VbmetaImage.prepare(stock, off)) {
                        is VbmetaImage.Result.Rejected -> {
                            stock.delete()
                            off.delete()
                            VbmetaState(phase = VbmetaPhase.FAILED, failure = result.reason)
                        }
                        is VbmetaImage.Result.Ready -> VbmetaState(
                            phase = VbmetaPhase.READY,
                            stock = stock, stockSha256 = result.stockSha256,
                            off = off, offSha256 = result.offSha256,
                            note = if (result.alreadyOff) "This image already has verification switched off." else null
                        )
                    }
                } catch (e: Exception) {
                    stock.delete()
                    off.delete()
                    VbmetaState(
                        phase = VbmetaPhase.FAILED,
                        failure = "Could not read that file: ${e.message ?: e.javaClass.simpleName}"
                    )
                }
            }
            vbmeta = next
        }
    }

    /** Writes the vbmeta image. The screen asks for confirmation first. */
    fun startVbmeta(kind: VbmetaKind) {
        val c = client ?: return
        if (console.running != null) return
        if (imagesInUse() || ui.status != ConnectStatus.CONNECTED) return
        val image = (if (kind == VbmetaKind.DISABLE) vbmeta.off else vbmeta.stock) ?: return
        val sha = (if (kind == VbmetaKind.DISABLE) vbmeta.offSha256 else vbmeta.stockSha256) ?: return

        vbmeta = vbmeta.copy(
            phase = VbmetaPhase.WORKING, kind = kind, stage = "Starting",
            failure = null, reply = null, partlyWritten = false
        )
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                Flasher.flashVbmeta(
                    c, image, sha,
                    onStage = { stage -> viewModelScope.launch {
                        if (vbmeta.phase == VbmetaPhase.WORKING) vbmeta = vbmeta.copy(stage = stage)
                    } },
                    onBytes = { }
                )
            }
            DebugLog.add(
                "vbmeta $kind: " + when (result) {
                    is Flasher.Result.Done -> "done"
                    is Flasher.Result.Failed -> "failed: ${result.reason}"
                }
            )
            when (result) {
                is Flasher.Result.Done -> vbmeta = vbmeta.copy(phase = VbmetaPhase.DONE, stage = null)
                is Flasher.Result.Failed -> {
                    vbmeta = vbmeta.copy(
                        phase = VbmetaPhase.FAILED, stage = null, failure = result.reason,
                        reply = result.reply, partlyWritten = result.mayBePartlyWritten
                    )
                    // The link may be out of step after a broken transfer; open it afresh.
                    scan()
                }
            }
        }
    }

    // ---- Temporary root: start once from the patched image ----

    /** Sends the patched image and starts the phone from it, without writing anything. The screen asks first. */
    fun startBootOnce() {
        val c = client ?: return
        if (console.running != null) return
        if (imagesInUse() || bootImage.phase != BootPhase.DONE || ui.status != ConnectStatus.CONNECTED) return
        val image = patch.output ?: return
        val partition = patch.partition ?: return
        val sha = patch.sha256 ?: return

        bootOnceSent = 0L
        verify = VerifyState()
        bootOnce = BootOnceState(phase = BootOncePhase.WORKING, stage = "Starting", total = image.length())
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                var sent = 0L
                BootOnce.run(
                    c, image, partition, sha,
                    onStage = { stage -> viewModelScope.launch {
                        if (bootOnce.phase == BootOncePhase.WORKING) bootOnce = bootOnce.copy(stage = stage)
                    } },
                    onBytes = { n -> sent += n; bootOnceSent = sent }
                )
            }
            DebugLog.add(
                "boot once $partition: " + when (result) {
                    is BootOnce.Result.Done -> "done"
                    is BootOnce.Result.Failed -> "failed: ${result.reason}"
                }
            )
            when (result) {
                is BootOnce.Result.Done ->
                    bootOnce = bootOnce.copy(phase = BootOncePhase.DONE, stage = null, note = result.note)
                is BootOnce.Result.Failed -> {
                    bootOnce = bootOnce.copy(
                        phase = BootOncePhase.FAILED, stage = null, failure = result.reason, reply = result.reply
                    )
                    // The link may be out of step after a broken transfer; open it afresh.
                    scan()
                }
            }
        }
    }

    fun resetBootOnce() {
        if (bootOnce.phase == BootOncePhase.WORKING) return
        bootOnceSent = 0L
        bootOnce = BootOnceState()
    }

    // ---- Reboot & verify step ----

    /** Looks for the booted phone over USB debugging and asks it whether root works. */
    fun verifyRoot() {
        if (verify.phase == VerifyPhase.WORKING || flash.phase == FlashPhase.WORKING ||
            console.running != null || manager.working
        ) return
        val device = usb.findAdbDevice()
        if (device == null) {
            verify = VerifyState(
                phase = VerifyPhase.FAILED,
                failure = "No phone with USB debugging was found. Check that it has started fully, " +
                    "USB debugging is on, and the cable is connected."
            )
            return
        }
        verify = VerifyState(phase = VerifyPhase.WORKING, line = "Connecting")
        if (usb.hasPermission(device)) {
            runRootCheck(device)
        } else {
            usb.requestPermission(device) { granted ->
                if (granted) runRootCheck(device)
                else verify = VerifyState(phase = VerifyPhase.FAILED, failure = "USB permission was not granted")
            }
        }
    }

    private fun runRootCheck(device: android.hardware.usb.UsbDevice) {
        val expected = lastSerial
        viewModelScope.launch {
            verify = withContext(Dispatchers.IO) {
                try {
                    withAdb(device, onApprovalNeeded = {
                        viewModelScope.launch {
                            if (verify.phase == VerifyPhase.WORKING) {
                                verify = verify.copy(line = "Allow USB debugging on the target phone's screen")
                            }
                        }
                    }) { adb ->
                        viewModelScope.launch {
                            if (verify.phase == VerifyPhase.WORKING) {
                                verify = verify.copy(line = "Checking root. Answer any prompt on the target phone.")
                            }
                        }
                        val report = RootCheck.run(adb)
                        val same = if (expected != null && report.serial != null) expected == report.serial else null
                        VerifyState(phase = VerifyPhase.DONE, report = report, samePhone = same)
                    }
                } catch (e: Exception) {
                    VerifyState(phase = VerifyPhase.FAILED, failure = e.message ?: e.javaClass.simpleName)
                }
            }
            DebugLog.add("root check: ${verify.report?.outcome ?: verify.failure}")
        }
    }

    /** Opens an authenticated debugging session, runs [block] and always releases the cable. Blocking. */
    private fun <T> withAdb(
        device: android.hardware.usb.UsbDevice,
        onApprovalNeeded: () -> Unit,
        block: (AdbClient) -> T
    ): T {
        val transport = usb.openAdb(device) ?: throw IOException("Could not open the debugging interface")
        try {
            val adb = AdbClient(transport, AdbKey.loadOrCreate(getApplication<Application>().filesDir))
            adb.connect(onApprovalNeeded)
            return block(adb)
        } finally {
            transport.close()
        }
    }

    // ---- Root manager app ----

    /** Installs this very app on the started target phone over USB debugging; it is the root manager there. */
    fun installManager() {
        if (manager.working || consoleBlocked() != null || console.running != null) return
        val device = usb.findAdbDevice()
        if (device == null) {
            manager = ManagerState(
                ok = false,
                message = "No phone with USB debugging was found. Check that it has started, USB debugging is on, " +
                    "and the cable is connected."
            )
            return
        }
        manager = ManagerState(working = true, line = "Connecting")
        if (usb.hasPermission(device)) {
            runInstall(device)
        } else {
            usb.requestPermission(device) { granted ->
                if (granted) runInstall(device)
                else manager = ManagerState(ok = false, message = "USB permission was not granted")
            }
        }
    }

    private fun runInstall(device: android.hardware.usb.UsbDevice) {
        viewModelScope.launch {
            fun progress(text: String) {
                viewModelScope.launch { if (manager.working) manager = manager.copy(line = text) }
            }
            manager = withContext(Dispatchers.IO) {
                val apk = File(getApplication<Application>().filesDir, "manager.apk")
                try {
                    // The patched boot image trusts this app's own package name and signing key, so the
                    // target phone gets the very same APK that is running here, not a different manager.
                    File(getApplication<Application>().applicationInfo.sourceDir).inputStream().use { input ->
                        apk.outputStream().use { input.copyTo(it) }
                    }
                    val total = apk.length()
                    var percent = -1L
                    val output = withAdb(device, { progress("Allow USB debugging on the target phone's screen") }) { adb ->
                        adb.install(apk) { sent ->
                            val now = sent * 100 / total
                            if (now != percent) {
                                percent = now
                                progress(if (now < 100) "Sending: $now%" else "Installing. Check the target phone for a prompt.")
                            }
                        }
                    }
                    DebugLog.add("manager install: " + output.trim().replace(PRODUCT_NAME, "manager"))
                    if (InstallResult.succeeded(output)) {
                        ManagerState(ok = true, message = "Installed. Open HermesSU on the target phone, go to Settings, then Superuser, and switch on Shell.")
                    } else {
                        ManagerState(ok = false, message = InstallResult.explain(output) + " The Console log has the phone's reply.")
                    }
                } catch (e: Exception) {
                    val reason = e.message ?: e.javaClass.simpleName
                    DebugLog.add("manager install failed: $reason")
                    ManagerState(ok = false, message = reason)
                } finally {
                    apk.delete()
                }
            }
        }
    }

    // ---- On-device root (no cable, no second phone) ----

    private fun localDir(): File = File(getApplication<Application>().filesDir, "local").apply { mkdirs() }

    /** Asks `su` for root on this phone, then looks for the partition to patch. */
    fun checkLocalRoot() {
        if (local.phase == LocalPhase.CHECKING) return
        local = LocalRootState(phase = LocalPhase.CHECKING, line = "Asking for root access")
        viewModelScope.launch {
            val rooted = withContext(Dispatchers.IO) {
                try {
                    LocalRoot.hasRoot()
                } catch (_: Exception) {
                    false
                }
            }
            if (!rooted) {
                local = LocalRootState(
                    phase = LocalPhase.NO_ROOT,
                    failure = "This phone did not grant root to the app. Check the root manager's prompt or its " +
                        "app list, allow HermesSU, and try again."
                )
                return@launch
            }
            val target = withContext(Dispatchers.IO) {
                try {
                    LocalRoot.detectTarget()
                } catch (_: Exception) {
                    null
                }
            }
            local = if (target?.size == null) {
                LocalRootState(
                    phase = LocalPhase.FAILED,
                    failure = "Root works, but this phone's boot partition could not be found or sized."
                )
            } else {
                LocalRootState(phase = LocalPhase.READY, target = target)
            }
        }
    }

    private sealed interface BackupOutcome {
        data class Ready(val file: File, val sha256: String, val note: String?) : BackupOutcome
        data class Failed(val reason: String, val detail: String?) : BackupOutcome
    }

    private fun LocalRoot.Target.fetcherTarget() = BootImageFetcher.Target(partition, kind, size, null)

    private fun stockCopyOf(target: LocalRoot.Target) = File(localDir(), "stock_${target.partition}.img")

    /** Moves [from] over [to]; falls back to copy and delete when the plain move is refused. */
    private fun replaceFile(from: File, to: File) {
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            from.copyTo(to, overwrite = true)
            from.delete()
        }
    }

    /**
     * Reads the live partition and decides what the stock copy is. The saved stock copy is only ever
     * replaced by an image that is itself stock: reading a partition that already holds root must not
     * destroy the one copy that can undo it.
     */
    private fun readStockBackup(target: LocalRoot.Target): BackupOutcome {
        val saved = stockCopyOf(target)
        val fresh = File(localDir(), "stock_${target.partition}.img.new")
        val read = LocalRoot.backup(target, fresh)
        if (read is LocalRoot.ReadResult.Failed) return BackupOutcome.Failed(read.reason, read.detail)
        val done = read as LocalRoot.ReadResult.Done

        val kind = BootState.classify(getApplication<Application>(), fresh)
        val earlier = saved.takeIf {
            it.isFile && it.length() > 0 && BootImageCheck.inspect(it, target.fetcherTarget()).usable
        }
        return when {
            kind == BootImageKind.STOCK -> {
                replaceFile(fresh, saved)
                BackupOutcome.Ready(saved, done.sha256, null)
            }
            earlier != null -> {
                fresh.delete()
                BackupOutcome.Ready(
                    earlier, LocalRoot.sha256(earlier),
                    if (kind == BootImageKind.PATCHED) {
                        "${target.partition} already holds root. The stock copy saved earlier is used and kept."
                    } else {
                        "Could not tell whether ${target.partition} holds root. The stock copy saved earlier is used and kept."
                    }
                )
            }
            kind == BootImageKind.PATCHED -> {
                fresh.delete()
                BackupOutcome.Failed(
                    "${target.partition} on this phone already holds root, and no stock copy was saved before. " +
                        "Patching it again would put root on top of root and leave no way back. " +
                        "Write this phone's stock ${target.partition}.img for its current system version first.",
                    null
                )
            }
            else -> {
                replaceFile(fresh, saved)
                BackupOutcome.Ready(
                    saved, done.sha256,
                    "Could not check whether ${target.partition} already holds root. It is saved as the stock copy anyway."
                )
            }
        }
    }

    /** Reads the live partition into the app's own storage. Required before patching: there is no other backup. */
    fun backupLocalBoot() {
        val target = local.target ?: return
        if (local.phase != LocalPhase.READY && local.phase != LocalPhase.FAILED) return
        local = local.copy(
            phase = LocalPhase.BACKING_UP, line = "Reading ${target.partition} from this phone",
            failure = null, detail = null, note = null
        )
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    readStockBackup(target)
                } catch (e: Exception) {
                    BackupOutcome.Failed("Reading the partition failed: ${e.message ?: e.javaClass.simpleName}", null)
                }
            }
            local = when (outcome) {
                is BackupOutcome.Ready -> local.copy(
                    phase = LocalPhase.BACKED_UP, line = null,
                    backupFile = outcome.file, backupSha256 = outcome.sha256, note = outcome.note
                )
                is BackupOutcome.Failed -> local.copy(
                    phase = LocalPhase.FAILED, line = null, failure = outcome.reason, detail = outcome.detail
                )
            }
        }
    }

    /** Writes a copy of the backup to a place the person chose, same as the cable flow's own backup button. */
    fun saveLocalBackupCopy(uri: Uri) {
        val file = local.backupFile ?: return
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
            local = local.copy(saveMessage = message)
        }
    }

    fun setLocalPatchOptions(keepVerity: Boolean, keepForceEncrypt: Boolean) {
        if (local.phase == LocalPhase.PATCHING) return
        local = local.copy(keepVerity = keepVerity, keepForceEncrypt = keepForceEncrypt)
    }

    /** Patches the checked backup, the same tool and script the cable flow uses, run on this same phone. */
    fun startLocalPatch() {
        val target = local.target ?: return
        val stock = local.backupFile ?: return
        val stockSha = local.backupSha256 ?: return
        if (local.phase != LocalPhase.BACKED_UP && local.phase != LocalPhase.FAILED) return

        val options = local.copy(phase = LocalPhase.PATCHING, line = "Checking the backup", failure = null, detail = null, log = null)
        local = options
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    if (!stock.isFile) return@withContext options.localFailed("The backup is no longer there.")
                    if (LocalRoot.sha256(stock) != stockSha) {
                        return@withContext options.localFailed("The backup changed after it was read. Read it again.")
                    }
                    val hasVbmeta = LocalRoot.hasVbmeta()
                    val out = File(localDir(), "patched_${target.partition}.img")
                    val result = patcher.patch(
                        stock,
                        BootPatcher.Options(options.keepVerity, options.keepForceEncrypt, !hasVbmeta),
                        out
                    ) { line ->
                        if (line.isNotBlank()) viewModelScope.launch {
                            if (local.phase == LocalPhase.PATCHING) local = local.copy(line = line)
                        }
                    }
                    when (result) {
                        is BootPatcher.Result.Failed -> options.localFailed(result.reason, result.log)
                        is BootPatcher.Result.Done -> {
                            val size = result.output.length()
                            if (target.size != null && size > target.size) {
                                result.output.delete()
                                options.localFailed("The patched image is larger than the ${target.partition} partition.", result.log)
                            } else {
                                options.copy(
                                    phase = LocalPhase.PATCHED, line = null,
                                    patchedFile = result.output,
                                    patchedSha256 = LocalRoot.sha256(result.output),
                                    log = result.log
                                )
                            }
                        }
                    }
                } catch (e: Exception) {
                    options.localFailed("Patching failed: ${e.message ?: e.javaClass.simpleName}")
                }
            }
            local = outcome
        }
    }

    private fun LocalRootState.localFailed(reason: String, log: String? = null) =
        copy(phase = LocalPhase.FAILED, line = null, failure = reason, log = log)

    fun saveLocalPatchedCopy(uri: Uri) {
        val file = local.patchedFile ?: return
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
            local = local.copy(saveMessage = message)
        }
    }

    /**
     * Writes the patched image to the live partition, then reads it back to confirm. Nothing here can
     * fall back to a cable: a bad write on a locked bootloader may not be recoverable, which is why a
     * checked backup is required before this can be called (see [backupLocalBoot]).
     */
    fun startLocalFlash() {
        val target = local.target ?: return
        val patched = local.patchedFile ?: return
        val sha = local.patchedSha256 ?: return
        if (local.phase != LocalPhase.PATCHED && local.phase != LocalPhase.FAILED) return
        local = local.copy(phase = LocalPhase.FLASHING, line = "Writing ${target.partition}", failure = null, detail = null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    LocalRoot.write(target, patched, sha)
                } catch (e: Exception) {
                    LocalRoot.WriteResult.Failed("Writing failed: ${e.message ?: e.javaClass.simpleName}", null)
                }
            }
            local = when (result) {
                LocalRoot.WriteResult.Done -> local.copy(phase = LocalPhase.DONE, line = null)
                is LocalRoot.WriteResult.Failed -> local.copy(
                    phase = LocalPhase.FAILED, line = null, failure = result.reason, detail = result.detail
                )
            }
        }
    }

    fun rebootLocalDevice() {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    LocalRoot.reboot()
                } catch (_: Exception) {
                    false
                }
            }
            local = local.copy(
                rebootMessage = if (ok) {
                    "The phone is restarting. Reopen the app afterwards to check that root works."
                } else {
                    "The phone did not confirm the restart. Restart it by hand."
                }
            )
        }
    }

    fun resetLocalRoot() {
        if (local.phase in setOf(LocalPhase.CHECKING, LocalPhase.BACKING_UP, LocalPhase.PATCHING, LocalPhase.FLASHING)) return
        local = LocalRootState()
    }

    // ---- Restore stock on this phone (no cable, no second phone) ----

    /** Asks `su` for root, finds the partition and looks for the stock copy saved earlier. */
    fun checkRestore() {
        if (restore.phase == RestorePhase.CHECKING || restore.phase == RestorePhase.WORKING) return
        restore = RestoreState(phase = RestorePhase.CHECKING, line = "Asking for root access")
        viewModelScope.launch {
            val rooted = withContext(Dispatchers.IO) {
                try {
                    LocalRoot.hasRoot()
                } catch (_: Exception) {
                    false
                }
            }
            if (!rooted) {
                restore = RestoreState(
                    phase = RestorePhase.NO_ROOT,
                    failure = "This phone did not grant root to the app. Check the root manager's prompt or its " +
                        "app list, allow HermesSU, and try again."
                )
                return@launch
            }
            val found: Pair<LocalRoot.Target?, File?> = withContext(Dispatchers.IO) {
                try {
                    val target = LocalRoot.detectTarget()
                    val saved = target?.let { stockCopyOf(it) }?.takeIf { it.isFile && it.length() > 0 }
                    target to saved
                } catch (_: Exception) {
                    null to null
                }
            }
            val target = found.first
            restore = if (target == null || target.size == null) {
                RestoreState(
                    phase = RestorePhase.FAILED,
                    failure = "Root works, but this phone's boot partition could not be found or sized."
                )
            } else {
                RestoreState(phase = RestorePhase.READY, target = target, saved = found.second)
            }
        }
    }

    /** Uses the stock copy this app saved earlier on this phone. */
    fun useSavedStock() {
        val target = restore.target ?: return
        val saved = restore.saved ?: return
        if (restore.phase != RestorePhase.READY) return
        prepareRestoreImage(target, saved)
    }

    /** Copies a file the person picked into the app's storage and checks it. */
    fun pickRestoreImage(uri: Uri) {
        val target = restore.target ?: return
        if (restore.phase != RestorePhase.READY) return
        restore = restore.copy(
            phase = RestorePhase.CHECKING, line = "Reading the file",
            image = null, report = null, failure = null, detail = null, note = null
        )
        viewModelScope.launch {
            val copied = withContext(Dispatchers.IO) {
                val file = File(localDir(), "restore_picked.img")
                try {
                    val input = getApplication<Application>().contentResolver.openInputStream(uri)
                        ?: throw IOException("The file could not be opened")
                    input.use { source ->
                        file.outputStream().use { sink ->
                            val buffer = ByteArray(64 * 1024)
                            var total = 0L
                            while (true) {
                                val n = source.read(buffer)
                                if (n < 0) break
                                total += n
                                // A boot image can never be larger than its own partition.
                                if (total > (target.size ?: MAX_PICKED_BYTES)) {
                                    throw IOException("That file is larger than the ${target.partition} partition")
                                }
                                sink.write(buffer, 0, n)
                            }
                        }
                    }
                    PickOutcome(file, null, null)
                } catch (e: Exception) {
                    file.delete()
                    PickOutcome(null, null, e.message ?: e.javaClass.simpleName)
                }
            }
            val file = copied.file
            if (file == null) {
                restore = restore.copy(
                    phase = RestorePhase.READY, line = null,
                    failure = "Could not read that file: ${copied.error ?: "unknown error"}"
                )
            } else {
                prepareRestoreImage(target, file)
            }
        }
    }

    /**
     * Checks [file] against the partition and refuses it when it already holds root. A file that cannot be
     * unpacked is allowed through with a note, because an image this app cannot read is still a valid
     * way back; the person confirms before anything is written.
     */
    private fun prepareRestoreImage(target: LocalRoot.Target, file: File) {
        restore = restore.copy(
            phase = RestorePhase.CHECKING, line = "Checking the image",
            image = null, report = null, failure = null, detail = null, note = null
        )
        viewModelScope.launch {
            val checked: Pair<BootImageCheck.Report?, BootImageKind?> = withContext(Dispatchers.IO) {
                try {
                    val report = BootImageCheck.inspect(file, target.fetcherTarget())
                    val kind = if (report.usable) BootState.classify(getApplication<Application>(), file) else null
                    report to kind
                } catch (_: Exception) {
                    null to null
                }
            }
            val report = checked.first
            val kind = checked.second
            val isSaved = file == restore.saved
            restore = when {
                report == null -> restore.copy(
                    phase = RestorePhase.READY, line = null,
                    failure = "The image could not be checked."
                )
                !report.usable -> restore.copy(
                    phase = RestorePhase.READY, line = null,
                    failure = report.problems.joinToString(" ")
                )
                kind == BootImageKind.PATCHED -> restore.copy(
                    phase = RestorePhase.READY, line = null,
                    saved = if (isSaved) null else restore.saved,
                    failure = "This image already contains root, so writing it would not remove root. " +
                        "Use the original ${target.partition} image from this phone's firmware."
                )
                else -> restore.copy(
                    phase = RestorePhase.READY, line = null,
                    image = file, report = report,
                    note = if (kind == BootImageKind.UNKNOWN) {
                        "Could not check whether this image contains root. Make sure it is the original one."
                    } else {
                        null
                    }
                )
            }
            // A rejected pick is not kept around.
            if (restore.image == null && !isSaved) file.delete()
        }
    }

    /** Writes the checked stock image to the live partition, then reads it back. The screen asks first. */
    fun startRestore() {
        val target = restore.target ?: return
        val image = restore.image ?: return
        val report = restore.report ?: return
        if (restore.phase != RestorePhase.READY && restore.phase != RestorePhase.FAILED) return
        restore = restore.copy(
            phase = RestorePhase.WORKING, line = "Writing ${target.partition}",
            failure = null, detail = null, rebootMessage = null
        )
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    LocalRoot.write(target, image, report.sha256)
                } catch (e: Exception) {
                    LocalRoot.WriteResult.Failed("Writing failed: ${e.message ?: e.javaClass.simpleName}", null)
                }
            }
            restore = when (result) {
                LocalRoot.WriteResult.Done -> restore.copy(phase = RestorePhase.DONE, line = null)
                is LocalRoot.WriteResult.Failed -> restore.copy(
                    phase = RestorePhase.FAILED, line = null, failure = result.reason, detail = result.detail
                )
            }
        }
    }

    fun rebootAfterRestore() {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    LocalRoot.reboot()
                } catch (_: Exception) {
                    false
                }
            }
            restore = restore.copy(
                rebootMessage = if (ok) {
                    "The phone is restarting."
                } else {
                    "The phone did not confirm the restart. Restart it by hand."
                }
            )
        }
    }

    fun resetRestore() {
        if (restore.phase == RestorePhase.CHECKING || restore.phase == RestorePhase.WORKING) return
        File(localDir(), "restore_picked.img").delete()
        restore = RestoreState()
    }

    // ---- Console ----

    /** Why commands cannot run right now, or null when they can. */
    fun consoleBlocked(): String? = when {
        flash.phase == FlashPhase.WORKING -> "Flashing is running. Commands are paused until it ends."
        bootOnce.phase == BootOncePhase.WORKING -> "The phone is being started. Commands are paused until it ends."
        patch.phase == PatchPhase.WORKING -> "Patching is running. Commands are paused until it ends."
        bootImage.phase == BootPhase.WORKING -> "The boot image step is busy. Commands are paused until it ends."
        unlock.phase == UnlockPhase.WAITING -> "Unlock is waiting for the phone. Commands are paused."
        verify.phase == VerifyPhase.WORKING -> "The root check is running. Commands are paused until it ends."
        manager.working -> "An app is being installed. Commands are paused until it ends."
        else -> null
    }

    fun runConsole(command: ConsoleCommand) {
        if (console.running != null || consoleBlocked() != null) return
        when (command.link) {
            ConsoleCommand.Link.FASTBOOT -> runFastbootCommand(command)
            ConsoleCommand.Link.ADB -> runAdbCommand(command)
        }
    }

    private fun runFastbootCommand(command: ConsoleCommand) {
        val c = client ?: return
        console = ConsoleState(running = command.title)
        viewModelScope.launch {
            console = withContext(Dispatchers.IO) {
                try {
                    // "All variables" answers with one line per variable, far more than other commands.
                    val reply = c.sendCommand(command.command, CONSOLE_TIMEOUT_MS, CONSOLE_MAX_PACKETS)
                    val text = (reply.info + reply.message).filter { it.isNotBlank() }
                        .joinToString("\n")
                    finished(command, text.ifBlank { if (reply.okay) "OKAY" else "FAIL" }, reply.okay)
                } catch (e: Exception) {
                    finished(command, "USB error: ${e.message ?: e.javaClass.simpleName}", false)
                }
            }
        }
    }

    private fun runAdbCommand(command: ConsoleCommand) {
        val device = usb.findAdbDevice()
        if (device == null) {
            console = finished(command, "No phone with USB debugging was found.", false)
            return
        }
        console = ConsoleState(running = command.title)
        val start = {
            viewModelScope.launch {
                console = withContext(Dispatchers.IO) { adbResult(device, command) }
            }
            Unit
        }
        if (usb.hasPermission(device)) {
            start()
        } else {
            usb.requestPermission(device) { granted ->
                if (granted) start() else console = finished(command, "USB permission was not granted", false)
            }
        }
    }

    private fun adbResult(device: android.hardware.usb.UsbDevice, command: ConsoleCommand): ConsoleState {
        var connected = false
        return try {
            withAdb(device, onApprovalNeeded = {
                viewModelScope.launch {
                    if (console.running != null) {
                        console = console.copy(note = "Allow USB debugging on the target phone's screen")
                    }
                }
            }) { adb ->
                connected = true
                DebugLog.add("adb > ${command.command}")
                val output = adb.shell(command.command).trim()
                DebugLog.add("adb < $output")
                finished(command, output, true)
            }
        } catch (e: Exception) {
            if (connected && command.restarts) {
                // A restarting phone often drops the link before it can close the shell.
                DebugLog.add("adb: connection closed after restart request")
                finished(command, "Restart requested. The connection closed before a reply, which can happen on restart.", true)
            } else {
                val reason = e.message ?: e.javaClass.simpleName
                DebugLog.add("adb error: $reason")
                finished(command, reason, false)
            }
        }
    }

    private fun finished(command: ConsoleCommand, output: String, ok: Boolean) =
        ConsoleState(resultTitle = command.title, output = output, ok = ok)

    // ---- Terminal ----

    /** True while a phone in fastboot mode is connected and nothing else is using the cable. */
    val fastbootReady: Boolean
        get() = client != null && ui.status == ConnectStatus.CONNECTED

    /** Sends one already-translated fastboot command and returns (ok, text). Blocking work runs off the main thread. */
    suspend fun terminalFastboot(wire: String): Pair<Boolean, String> {
        val c = client
        if (c == null || ui.status != ConnectStatus.CONNECTED) {
            return false to "No phone in fastboot mode. Put it in fastboot and connect the cable."
        }
        consoleBlocked()?.let { return false to it }
        return withContext(Dispatchers.IO) {
            try {
                val reply = c.sendCommand(wire, CONSOLE_TIMEOUT_MS, CONSOLE_MAX_PACKETS)
                val text = (reply.info + reply.message).filter { it.isNotBlank() }.joinToString("\n")
                reply.okay to text.ifBlank { if (reply.okay) "OKAY" else "FAIL" }
            } catch (e: Exception) {
                false to "USB error: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    /** Runs one shell command on a started phone over USB debugging and returns (ok, text). */
    suspend fun terminalAdb(command: String): Pair<Boolean, String> {
        consoleBlocked()?.let { return false to it }
        val device = usb.findAdbDevice() ?: return false to "No phone with USB debugging was found."
        val granted = if (usb.hasPermission(device)) {
            true
        } else {
            suspendCancellableCoroutine<Boolean> { cont ->
                usb.requestPermission(device) { ok -> if (cont.isActive) cont.resume(ok) }
            }
        }
        if (!granted) return false to "USB permission was not granted."
        val restarts = command.trim().startsWith("reboot")
        return withContext(Dispatchers.IO) {
            var connected = false
            try {
                withAdb(device, onApprovalNeeded = { DebugLog.add("adb: waiting for approval on the target phone") }) { adb ->
                    connected = true
                    DebugLog.add("adb > $command")
                    val output = adb.shell(command).trim()
                    DebugLog.add("adb < ${output.lineSequence().firstOrNull().orEmpty()}")
                    true to output
                }
            } catch (e: Exception) {
                if (connected && restarts) {
                    true to "Restart requested. The link closed before a reply, which is normal on restart."
                } else {
                    false to (e.message ?: e.javaClass.simpleName)
                }
            }
        }
    }

    private fun disconnectClient() {
        client?.close()
        client = null
    }

    override fun onCleared() {
        super.onCleared()
        AppBusy.unregister(busyProbe)
        disconnectClient()
        attachReceiver?.let { usb.unregister(it) }
    }
}
