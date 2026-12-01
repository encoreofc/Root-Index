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

// The state classes of the screens, moved out of MainViewModel.kt unchanged.
// (Same package, so nothing that uses them needs a new import. Some imports above may be unused; that is harmless.)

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

/** Real boot images are well under this; it only stops a wrong pick (a whole firmware zip) from filling storage. */
internal const val MAX_PICKED_BYTES = 256L * 1024 * 1024

/** The result of copying and checking a file the person picked; shared by the cable flow and OnDeviceRoot. */
internal class PickOutcome(val file: File?, val report: BootImageCheck.Report?, val error: String?)
