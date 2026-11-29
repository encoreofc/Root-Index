package com.rootindex.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rootindex.app.data.device.BootInfo
import com.rootindex.app.data.device.Decision
import com.rootindex.app.data.device.DeviceFingerprint
import com.rootindex.app.data.device.DeviceInfo
import com.rootindex.app.data.device.PassiveSignals
import com.rootindex.app.data.device.RootDetector
import com.rootindex.app.data.device.SignalReader
import com.rootindex.app.data.device.SpecSection
import com.rootindex.app.data.device.SuProbe
import com.rootindex.app.data.device.Verdict
import com.rootindex.app.data.model.Bucket
import com.rootindex.app.data.model.RootType
import com.rootindex.app.data.model.Signals
import com.rootindex.app.data.remote.ReportRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

data class UiState(
    val fp: DeviceFingerprint,
    val passive: PassiveSignals,
    val boot: BootInfo? = null,
    val specs: List<SpecSection> = emptyList(),
    val signals: Signals? = null,
    val sharing: Boolean? = null, // null = never asked
    val askShare: Boolean = false,
    val buckets: List<Bucket> = emptyList(),
    val loading: Boolean = true,
    val communityError: String? = null,
    val probe: SuProbe? = null,
    val decision: Decision? = null,
    val verifying: Boolean = false,
    val submitting: Boolean = false,
    val submitted: Boolean = false,
    val message: String? = null
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = ReportRepository()
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var ui by mutableStateOf(
        UiState(
            fp = DeviceFingerprint.read(app),
            passive = RootDetector.passiveScan(app),
            sharing = if (prefs.contains("share")) prefs.getBoolean("share", false) else null
        )
    )
        private set

    init {
        viewModelScope.launch {
            // Read first, copy afterwards: copying around a suspend call would overwrite newer state.
            val boot = RootDetector.readBoot()
            ui = ui.copy(boot = boot)
        }
        viewModelScope.launch {
            val signals = SignalReader.read()
            ui = ui.copy(signals = signals)
        }
        refreshCommunity()
    }

    fun loadSpecs() {
        viewModelScope.launch {
            val specs = DeviceInfo.read(getApplication<Application>())
            ui = ui.copy(specs = specs)
        }
    }

    fun refreshCommunity() {
        viewModelScope.launch {
            ui = ui.copy(loading = true, communityError = null)
            try {
                val fp = ui.fp
                val buckets = repo.modelBuckets(fp.brandName, fp.device, fp.model)
                ui = ui.copy(buckets = buckets, loading = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ui = ui.copy(loading = false, communityError = e.message ?: "Could not reach the database")
            }
        }
    }

    /** Active check. The root manager shows its own permission popup; we ask once per tap. */
    fun verify() {
        if (ui.verifying) return
        viewModelScope.launch {
            ui = ui.copy(verifying = true, message = null, submitted = false)
            val boot = RootDetector.readBoot()
            val probe = RootDetector.probeSu()
            ui = ui.copy(
                verifying = false,
                boot = boot,
                probe = probe,
                decision = RootDetector.decide(boot, probe)
            )
            if (isProven()) {
                when (ui.sharing) {
                    true -> submitProof()
                    null -> ui = ui.copy(askShare = true)
                    false -> Unit
                }
            }
        }
    }

    private fun isProven() =
        ui.decision?.verdict == Verdict.PERSISTENT || ui.decision?.verdict == Verdict.TEMP

    /** Remembers the choice; allowing it also saves the result that is on screen. */
    fun setSharing(on: Boolean) {
        prefs.edit().putBoolean("share", on).apply()
        ui = ui.copy(sharing = on, askShare = false)
        if (on && isProven() && !ui.submitted) submitProof()
    }

    fun closeShareDialog() {
        ui = ui.copy(askShare = false)
    }

    /** One-off share from the button, without changing the automatic setting. */
    fun shareNow() {
        if (ui.sharing == null) ui = ui.copy(askShare = true) else submitProof()
    }

    /** Success proof: only for PERSISTENT / TEMP verdicts that are backed by evidence. */
    private fun submitProof() {
        val d = ui.decision ?: return
        val probe = ui.probe ?: return
        val type = when (d.verdict) {
            Verdict.PERSISTENT -> RootType.PERSISTENT
            Verdict.TEMP -> RootType.TEMP
            else -> return
        }
        send(type, "success", d.evidence, "pre_existing", rawText(probe))
    }

    /** User says: I tried this method and it did not work. Raw scan output is attached. */
    fun reportFailure(type: RootType) {
        val probe = ui.probe ?: return
        send(type, "fail", "user_reported", "self_report", rawText(probe))
    }

    fun rawReport(): String = ui.probe?.let { rawText(it) }.orEmpty()

    private fun rawText(probe: SuProbe): String = buildString {
        appendLine("[su]")
        appendLine(probe.raw.ifBlank { probe.error.orEmpty() })
        appendLine("[boot]")
        appendLine(ui.boot?.details.orEmpty())
        appendLine("[passive]")
        appendLine("su=${ui.passive.suBinaries} managers=${ui.passive.managerApps} testKeys=${ui.passive.testKeys}")
    }

    private fun send(type: RootType, result: String, evidence: String, source: String, raw: String) {
        if (ui.submitting) return
        viewModelScope.launch {
            ui = ui.copy(submitting = true, message = null)
            try {
                repo.submit(ui.fp, type, result, evidence, source, raw)
                ui = ui.copy(submitting = false, submitted = true, message = "Report saved.")
                refreshCommunity()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ui = ui.copy(submitting = false, message = "Not saved: ${e.message}")
            }
        }
    }
}
