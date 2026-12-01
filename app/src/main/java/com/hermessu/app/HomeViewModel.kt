package com.hermessu.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hermessu.app.data.device.BootState
import com.hermessu.app.data.device.HostDevice
import com.hermessu.app.data.device.RootHold
import com.hermessu.app.data.device.RootProbe
import com.hermessu.app.data.su.MagiskModules
import com.hermessu.app.data.su.SuPolicies
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the Home screen shows: this phone's details, and whether root works on it right now. */
class HomeViewModel(app: Application) : AndroidViewModel(app) {

    sealed interface RootState {
        data object Checking : RootState
        data class Rooted(val kind: RootProbe.Kind, val version: String?) : RootState
        data class Denied(val detail: String?) : RootState
        data object Missing : RootState
    }

    /** What root is being used for: apps allowed root and modules installed. Zero means "show nothing". */
    data class Stats(val superusers: Int, val modules: Int, val rebootPending: Boolean)

    var device by mutableStateOf<HostDevice?>(null)
        private set

    /** Null until known, and again when there is no working root. Kept during a re-check so tiles don't flicker. */
    var stats by mutableStateOf<Stats?>(null)
        private set

    var root by mutableStateOf<RootState>(RootState.Checking)
        private set

    /** How long root lasts. Null while it is being worked out, or when there is no root to ask about. */
    var hold by mutableStateOf<RootHold?>(null)
        private set

    private var busy = false

    init {
        viewModelScope.launch {
            device = withContext(Dispatchers.IO) { HostDevice.read() }
        }
        checkRoot()
    }

    /** Asks `su` again. Safe to call often; a check that is already running is not started twice. */
    fun checkRoot() {
        if (busy) return
        busy = true
        root = RootState.Checking
        hold = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { RootProbe.probe() }
            when (result) {
                is RootProbe.Result.Granted -> {
                    root = RootState.Rooted(result.kind, result.version)
                    // With root the system answers SELinux questions that an app cannot ask without it.
                    val enforcing = result.selinux
                    if (enforcing != null) device = device?.copy(selinux = enforcing)
                    // Two quick reads through su, so the tiles appear before the slower boot image check below.
                    stats = withContext(Dispatchers.IO) { loadStats() }
                    // Reads the boot image on disk, which takes a moment, so it comes after the answer above.
                    hold = withContext(Dispatchers.IO) { BootState.hold(getApplication<Application>(), result.kind) }
                }
                is RootProbe.Result.Denied -> { root = RootState.Denied(result.detail); stats = null }
                RootProbe.Result.Missing -> { root = RootState.Missing; stats = null }
            }
            busy = false
        }
    }

    /**
     * Apps allowed root (the adb shell is not an app, so it is not counted) and modules in
     * /data/adb/modules. Any failure counts as zero: a tile with nothing true to say stays hidden.
     */
    private fun loadStats(): Stats = try {
        val apps = (SuPolicies.list() as? SuPolicies.ListResult.Ok)?.policies
            ?.count { it.allowed && it.uid != SuPolicies.SHELL_UID } ?: 0
        val modules = (MagiskModules.list() as? MagiskModules.ListResult.Ok)?.modules.orEmpty()
        Stats(apps, modules.size, modules.any { it.removing || it.updating })
    } catch (_: Exception) {
        Stats(0, 0, false)
    }
}
