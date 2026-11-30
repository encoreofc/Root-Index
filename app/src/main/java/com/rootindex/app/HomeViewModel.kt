package com.rootindex.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rootindex.app.data.device.HostDevice
import com.rootindex.app.data.device.RootProbe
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

    var device by mutableStateOf<HostDevice?>(null)
        private set

    var root by mutableStateOf<RootState>(RootState.Checking)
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
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { RootProbe.probe() }
            when (result) {
                is RootProbe.Result.Granted -> {
                    root = RootState.Rooted(result.kind, result.version)
                    // With root the system answers SELinux questions that an app cannot ask without it.
                    val enforcing = result.selinux
                    if (enforcing != null) device = device?.copy(selinux = enforcing)
                }
                is RootProbe.Result.Denied -> root = RootState.Denied(result.detail)
                RootProbe.Result.Missing -> root = RootState.Missing
            }
            busy = false
        }
    }
}
