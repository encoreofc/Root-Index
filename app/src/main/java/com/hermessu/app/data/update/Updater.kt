package com.hermessu.app.data.update

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hermessu.app.AppBusy
import com.hermessu.app.BuildConfig
import com.hermessu.app.data.log.DebugLog
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/**
 * What the update card on Home shows. Moves forward as:
 * Idle -> Checking -> (UpToDate | Downloading -> Ready) -> Installing -> (app restarts) -> Installed.
 */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class Disabled(val reason: String) : UpdateState
    data class UpToDate(val versionName: String) : UpdateState
    data class Downloading(val manifest: UpdateManifest, val done: Long) : UpdateState
    /** Downloaded and verified; waiting for the person (or the background job) to install it. */
    data class Ready(val manifest: UpdateManifest, val note: String? = null) : UpdateState
    /** Verified, but a flash/patch/restore is running, so the install waits. */
    data class Waiting(val manifest: UpdateManifest, val reason: String) : UpdateState
    /** Android has to be told once that this app may install apps. */
    data class NeedsPermission(val manifest: UpdateManifest) : UpdateState
    data class Installing(val manifest: UpdateManifest) : UpdateState
    data class Installed(val versionName: String) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * The in-app updater: finds the newest GitHub release, downloads it (resuming), verifies it and installs it.
 * One instance per process; the screen and the background job both go through it, one run at a time.
 */
object Updater {
    private const val PREFS = "hermessu_update"
    private const val KEY_LAST_CODE = "last_code"

    var state: UpdateState by mutableStateOf(UpdateState.Idle)
        private set

    /** Set by MainActivity: true while the app is on screen. Needed to know whether a system dialog may be shown. */
    @Volatile
    var appVisible: Boolean = false

    private val lock = Mutex()

    // Elapsed-realtime of the last check; the automatic checks (app open, rotation) do not repeat within 5 minutes.
    @Volatile
    private var lastCheckAt = 0L

    // The manifest that is being installed, so the receiver can put the right Ready state back.
    @Volatile
    private var installing: UpdateManifest? = null

    private fun dir(context: Context): File = File(context.filesDir, "update").apply { mkdirs() }
    private fun apkFile(context: Context, code: Int) = File(dir(context), "update-$code.apk")

    /** Call once when the app starts: notices that an update has just been installed, and tidies old files. */
    fun noteLaunch(context: Context) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getInt(KEY_LAST_CODE, 0)
        if (last in 1 until BuildConfig.VERSION_CODE) {
            state = UpdateState.Installed(BuildConfig.VERSION_NAME)
            DebugLog.add("Updated from build $last to ${BuildConfig.VERSION_CODE}")
        }
        prefs.edit().putInt(KEY_LAST_CODE, BuildConfig.VERSION_CODE).apply()
        dir(app).listFiles()?.forEach { f ->
            val code = f.name.removePrefix("update-").substringBefore('.').toIntOrNull()
            if (code == null || code <= BuildConfig.VERSION_CODE) f.delete()
        }
    }

    /** Hides the "updated" or error card. */
    fun dismiss() {
        val s = state
        if (s is UpdateState.Installed || s is UpdateState.Failed || s is UpdateState.UpToDate) state = UpdateState.Idle
    }

    /**
     * Looks for a newer release, downloads it and verifies it. Does not install.
     * [manual] is true for the person's own tap: then problems are shown; in the background they stay quiet.
     */
    suspend fun checkAndDownload(context: Context, manual: Boolean) {
        val app = context.applicationContext
        if (!lock.tryLock()) return            // a check or download is already running
        val before = state
        try {
            if (before is UpdateState.Installing) return
            val now = SystemClock.elapsedRealtime()
            if (!manual && lastCheckAt != 0L && now - lastCheckAt < 5 * 60_000L) return
            lastCheckAt = now
            if (BuildConfig.DEV_KEY) {
                state = UpdateState.Disabled("This is a DEV build (public key). Updates are off.")
                return
            }
            val prefix = UpdateManifest.releasePrefix(BuildConfig.UPDATE_URL)
            if (prefix == null) {
                state = UpdateState.Disabled("This build has no update address (it was not built by CI).")
                return
            }
            state = UpdateState.Checking
            val manifest = UpdateManifest.parse(
                UpdateDownloader.fetchText(BuildConfig.UPDATE_URL, UpdateManifest.MAX_JSON_BYTES),
                prefix
            )
            if (manifest.versionCode <= BuildConfig.VERSION_CODE) {
                state = UpdateState.UpToDate(BuildConfig.VERSION_NAME)
                return
            }

            // Drop files of other versions, keep this one's partial download.
            dir(app).listFiles()?.forEach { f ->
                if (!f.name.startsWith("update-${manifest.versionCode}.apk")) f.delete()
            }

            val apk = apkFile(app, manifest.versionCode)
            if (UpdateVerifier.problem(app, apk, manifest) != null) {
                state = UpdateState.Downloading(manifest, 0L)
                UpdateDownloader.download(manifest.apkUrl, apk, manifest.size) { done ->
                    state = UpdateState.Downloading(manifest, done)
                }
                val problem = UpdateVerifier.problem(app, apk, manifest)
                if (problem != null) {
                    apk.delete()
                    throw UpdateException(problem)
                }
            }
            DebugLog.add("Update ${manifest.versionName} (build ${manifest.versionCode}) downloaded and verified")
            state = UpdateState.Ready(manifest)
        } catch (e: CancellationException) {
            state = if (before is UpdateState.Checking || before is UpdateState.Downloading) UpdateState.Idle else before
            throw e
        } catch (e: UpdateException) {
            fail(before, manual, e.message ?: "Update failed")
        } catch (e: Exception) {
            fail(before, manual, "Update failed: ${e.javaClass.simpleName}")
        } finally {
            lock.unlock()
        }
    }

    private fun fail(before: UpdateState, manual: Boolean, message: String) {
        DebugLog.add("Update: $message")
        state = when {
            manual -> UpdateState.Failed(message)
            before is UpdateState.Checking || before is UpdateState.Downloading -> UpdateState.Idle
            else -> before
        }
    }

    /**
     * Installs the verified APK. Waits (state Waiting) while the app is busy with something that must not be
     * interrupted, asks for the one-time "install apps" permission, and checks the file once more first.
     */
    suspend fun install(context: Context) {
        val app = context.applicationContext
        val manifest = when (val s = state) {
            is UpdateState.Ready -> s.manifest
            is UpdateState.Waiting -> s.manifest
            is UpdateState.NeedsPermission -> s.manifest
            else -> return
        }
        val busy = AppBusy.reason()
        if (busy != null) {
            state = UpdateState.Waiting(manifest, busy)
            return
        }
        if (!app.packageManager.canRequestPackageInstalls()) {
            state = UpdateState.NeedsPermission(manifest)
            return
        }
        withContext(Dispatchers.IO) {
            val apk = apkFile(app, manifest.versionCode)
            val problem = UpdateVerifier.problem(app, apk, manifest)
            if (problem != null) {
                apk.delete()
                state = UpdateState.Failed(problem)
                return@withContext
            }
            // Re-read the busy state: the check above took a moment.
            val busyNow = AppBusy.reason()
            if (busyNow != null) {
                state = UpdateState.Waiting(manifest, busyNow)
                return@withContext
            }
            installing = manifest
            state = UpdateState.Installing(manifest)
            try {
                UpdateInstaller.commit(app, apk)
                DebugLog.add("Update ${manifest.versionName} handed to the installer")
            } catch (e: UpdateException) {
                installing = null
                state = UpdateState.Failed(e.message ?: "Install failed")
            }
        }
    }

    // ---- answers from the PackageInstaller (see UpdateResultReceiver) ----

    /** Android wants a tap. That is only possible while the app is on screen; otherwise the update stays ready. */
    fun onNeedsConfirmation(context: Context, confirm: Intent?) {
        val manifest = installing
        if (confirm != null && appVisible) {
            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(confirm)
                return
            } catch (e: Exception) {
            }
        }
        UpdateInstaller.abandonAll(context)
        installing = null
        if (manifest != null) {
            state = UpdateState.Ready(manifest, "Open the app and tap Install to finish the update.")
        }
    }

    fun onInstallSucceeded() {
        installing = null
        state = UpdateState.Installed(BuildConfig.VERSION_NAME)
    }

    fun onInstallFailed(status: Int, message: String?) {
        val manifest = installing
        installing = null
        DebugLog.add("Update install failed, status $status: ${message ?: "-"}")
        state = if (status == android.content.pm.PackageInstaller.STATUS_FAILURE_ABORTED && manifest != null)
            UpdateState.Ready(manifest, "The install was cancelled.")
        else
            UpdateState.Failed("The install failed (code $status)${if (message.isNullOrBlank()) "" else ": $message"}")
    }
}
