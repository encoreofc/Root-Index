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
import com.hermessu.app.data.flash.BootOnce
import com.hermessu.app.data.flash.Flasher
import com.hermessu.app.data.local.LocalRoot
import com.hermessu.app.data.log.DebugLog
import com.hermessu.app.data.patch.BootPatcher
import com.hermessu.app.data.usb.BootImageFetcher
import com.hermessu.app.data.usb.BootloaderUnlock
import com.hermessu.app.data.usb.FastbootClient
import com.hermessu.app.data.usb.UsbFastbootManager
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * The two flows that need no cable and no second phone: rooting THIS phone with root it already has
 * (patch + write its own boot partition) and putting its stock boot image back. Moved out of
 * MainViewModel.kt without changing any logic; the screens reach it as `vm.onDevice`.
 */
class OnDeviceRoot(private val app: Application, private val scope: CoroutineScope) {

    private val patcher = BootPatcher(app)

    var local by mutableStateOf(LocalRootState())
        private set

    var restore by mutableStateOf(RestoreState())
        private set

    /** Why an app update must wait right now because of these flows, or null. */
    val busyReason: String?
        get() = when {
            local.phase == LocalPhase.BACKING_UP ||
                local.phase == LocalPhase.PATCHING ||
                local.phase == LocalPhase.FLASHING -> "rooting this phone"
            restore.phase == RestorePhase.WORKING -> "restoring the stock image"
            else -> null
        }

    // ---- On-device root (no cable, no second phone) ----

    private fun localDir(): File = File(app.filesDir, "local").apply { mkdirs() }

    /** Asks `su` for root on this phone, then looks for the partition to patch. */
    fun checkLocalRoot() {
        if (local.phase == LocalPhase.CHECKING) return
        local = LocalRootState(phase = LocalPhase.CHECKING, line = "Asking for root access")
        scope.launch {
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

        val kind = BootState.classify(app, fresh)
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
        scope.launch {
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
        scope.launch {
            val message = withContext(Dispatchers.IO) {
                try {
                    val sink = app.contentResolver.openOutputStream(uri)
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
        scope.launch {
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
                        if (line.isNotBlank()) scope.launch {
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
        scope.launch {
            val message = withContext(Dispatchers.IO) {
                try {
                    val sink = app.contentResolver.openOutputStream(uri)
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
        scope.launch {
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
        scope.launch {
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
        scope.launch {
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
        scope.launch {
            val copied = withContext(Dispatchers.IO) {
                val file = File(localDir(), "restore_picked.img")
                try {
                    val input = app.contentResolver.openInputStream(uri)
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
        scope.launch {
            val checked: Pair<BootImageCheck.Report?, BootImageKind?> = withContext(Dispatchers.IO) {
                try {
                    val report = BootImageCheck.inspect(file, target.fetcherTarget())
                    val kind = if (report.usable) BootState.classify(app, file) else null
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
        scope.launch {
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
        scope.launch {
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
}
