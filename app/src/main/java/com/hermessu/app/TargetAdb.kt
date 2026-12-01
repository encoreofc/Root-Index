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
 * Everything the app does with the started target phone over USB debugging: the root check, putting
 * HermesSU on it as the root manager, and the Terminal's ADB mode. Moved out of MainViewModel.kt without
 * changing any logic; the ViewModel keeps `verify`, `manager`, `verifyRoot()`, `installManager()` and
 * `terminalAdb()` as thin forwards, so the screens are untouched.
 */
class TargetAdb(
    private val app: Application,
    private val scope: CoroutineScope,
    private val usb: UsbFastbootManager,
    /** Serial of the phone the cable flow worked on; the root check compares the booted phone with it. */
    private val expectedSerial: () -> String?,
    /** True while a flash is being written. */
    private val flashing: () -> Boolean,
    /** Why commands cannot run right now, or null. */
    private val commandsBlocked: () -> String?
) {

    var verify by mutableStateOf(VerifyState())
        private set

    var manager by mutableStateOf(ManagerState())
        private set

    fun resetVerify() {
        verify = VerifyState()
    }

    fun resetManager() {
        manager = ManagerState()
    }

    // ---- Reboot & verify step ----

    /** Looks for the booted phone over USB debugging and asks it whether root works. */
    fun verifyRoot() {
        if (verify.phase == VerifyPhase.WORKING || flashing() ||
            manager.working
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
        val expected = expectedSerial()
        scope.launch {
            verify = withContext(Dispatchers.IO) {
                try {
                    withAdb(device, onApprovalNeeded = {
                        scope.launch {
                            if (verify.phase == VerifyPhase.WORKING) {
                                verify = verify.copy(line = "Allow USB debugging on the target phone's screen")
                            }
                        }
                    }) { adb ->
                        scope.launch {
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
            val adb = AdbClient(transport, AdbKey.loadOrCreate(app.filesDir))
            adb.connect(onApprovalNeeded)
            return block(adb)
        } finally {
            transport.close()
        }
    }

    // ---- Root manager app ----

    /** Installs this very app on the started target phone over USB debugging; it is the root manager there. */
    fun installManager() {
        if (manager.working || commandsBlocked() != null) return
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
        scope.launch {
            fun progress(text: String) {
                scope.launch { if (manager.working) manager = manager.copy(line = text) }
            }
            manager = withContext(Dispatchers.IO) {
                val apk = File(app.filesDir, "manager.apk")
                try {
                    // The patched boot image trusts this app's own package name and signing key, so the
                    // target phone gets the very same APK that is running here, not a different manager.
                    File(app.applicationInfo.sourceDir).inputStream().use { input ->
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
                        ManagerState(ok = false, message = InstallResult.explain(output) + " Type log in Terminal to see the phone's reply.")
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

    /** Runs one shell command on a started phone over USB debugging and returns (ok, text). */
    suspend fun terminalAdb(command: String): Pair<Boolean, String> {
        commandsBlocked()?.let { return false to it }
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

    private companion object {
        /** Keeps third-party product names, which the installer may print, out of what the app shows. */
        val PRODUCT_NAME = Regex("[\\w.]*magisk[\\w.]*", RegexOption.IGNORE_CASE)
    }
}
