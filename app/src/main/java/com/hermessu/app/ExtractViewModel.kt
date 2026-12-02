package com.hermessu.app

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hermessu.app.data.extract.PartitionCatalog
import com.hermessu.app.data.extract.PartitionCatalog.Group
import com.hermessu.app.data.extract.PartitionCatalog.Partition
import com.hermessu.app.data.extract.PartitionCatalog.Preset
import com.hermessu.app.data.device.DeviceIdentity
import com.hermessu.app.data.extract.PartitionExtractor
import com.hermessu.app.data.server.ApiClient
import com.hermessu.app.data.server.BlobDownload
import com.hermessu.app.data.server.Contribute
import com.hermessu.app.data.server.MatchResult
import com.hermessu.app.data.server.ShareGate
import com.hermessu.app.data.server.ServerCheck
import com.hermessu.app.data.server.UploadRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What the Extract tab shows and does. Lives with the activity, not with the screen, so a copy that is
 * running carries on while another tab is open, and the progress is still there when the tab comes back.
 *
 * Created the first time the tab is opened; it reads the partition table right away, which is the first
 * time `su` is asked for anything on behalf of this tab.
 */
class ExtractViewModel(app: Application) : AndroidViewModel(app) {

    sealed interface ScanState {
        data object Loading : ScanState
        data class NoRoot(val detail: String?) : ScanState
        data class Failed(val reason: String) : ScanState
        data class Ready(val scan: PartitionCatalog.Scan) : ScanState
    }

    sealed interface Session {
        data object Idle : Session
        data class Working(
            val progress: PartitionExtractor.Progress,
            val finished: List<PartitionExtractor.Item>,
            val cancelling: Boolean
        ) : Session

        data class Finished(
            val items: List<PartitionExtractor.Item>,
            val cancelled: Boolean,
            val folder: String,
            val manifestSaved: Boolean
        ) : Session
    }

    var scan by mutableStateOf<ScanState>(ScanState.Loading)
        private set

    var session by mutableStateOf<Session>(Session.Idle)
        private set

    /** Nodes ticked in the picker, e.g. "boot_a". */
    var selected by mutableStateOf<Set<String>>(emptySet())
        private set

    var expanded by mutableStateOf<Set<Group>>(setOf(Group.BOOT))
        private set

    /** Also list the slot that is not running. */
    var bothSlots by mutableStateOf(false)
        private set

    /** Compare every copy with its partition after saving it. */
    var verify by mutableStateOf(true)
        private set

    /** One line shown above the action button when it could not start. */
    var notice by mutableStateOf<String?>(null)
        private set

    /** What the server said about this phone's build; only asked when the person presses the button. */
    var server by mutableStateOf<ServerCheck.State>(ServerCheck.State.Idle)
        private set

    /** A file being saved from the server's list. Works on a phone without root. */
    var download by mutableStateOf<BlobDownload.State>(BlobDownload.State.Idle)
        private set

    /** Sharing the boot files that were just saved. Only starts when the person presses the button. */
    var contribute by mutableStateOf<Contribute.State>(Contribute.State.Idle)
        private set

    /** Whether this phone may share boot files at all (locked bootloader, green verified boot). Null until read. */
    var shareGate by mutableStateOf<ShareGate.Verdict?>(null)
        private set

    private val lock = Any()
    private var scanning = false
    private var firstScan = true
    private var cancelToken: PartitionExtractor.Cancel? = null

    // The three below are only touched under [lock]: the copy reports from a background thread.
    @Volatile
    private var running = false
    private var cancelling = false
    private var finishedItems: List<PartitionExtractor.Item> = emptyList()
    private var currentProgress: PartitionExtractor.Progress? = null

    private val busyProbe: () -> String? = {
        when {
            running -> "extracting partitions"
            contribute is Contribute.State.Working -> "sharing boot files"
            else -> null
        }
    }

    init {
        AppBusy.register(busyProbe)
        refresh()
    }

    // ───────────────────────────── the list ─────────────────────────────

    /** What the picker shows right now. Empty until the partition table has been read. */
    fun visible(): List<Partition> {
        val ready = scan as? ScanState.Ready ?: return emptyList()
        return PartitionCatalog.visible(ready.scan, bothSlots)
    }

    fun selectedBytes(): Long = visible().filter { it.node in selected }.sumOf { it.size ?: 0L }

    fun toggle(node: String) {
        notice = null
        selected = if (node in selected) selected - node else selected + node
    }

    fun setGroup(group: Group, on: Boolean) {
        notice = null
        val members = visible().filter { it.group == group }.map { it.node }
        selected = if (on) selected + members else selected - members.toSet()
    }

    fun applyPreset(preset: Preset) {
        notice = null
        selected = PartitionCatalog.pick(preset, visible())
    }

    fun toggleExpanded(group: Group) {
        expanded = if (group in expanded) expanded - group else expanded + group
    }

    fun changeBothSlots(on: Boolean) {
        bothSlots = on
        keepSelectionVisible()
    }

    fun changeVerify(on: Boolean) {
        verify = on
    }

    private fun keepSelectionVisible() {
        val nodes = visible().map { it.node }.toSet()
        selected = selected.filter { it in nodes }.toSet()
    }

    // ───────────────────────────── reading the table ─────────────────────────────

    /** Reads the partition table again. Ignored while a copy runs or a read is already going. */
    fun refresh() {
        if (session is Session.Working || scanning) return
        scanning = true
        scan = ScanState.Loading
        notice = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { PartitionExtractor.scan() }
            shareGate = withContext(Dispatchers.IO) { ShareGate.readThisPhone() }
            scan = when (result) {
                is PartitionExtractor.ScanResult.Ready -> ScanState.Ready(result.scan)
                is PartitionExtractor.ScanResult.NoRoot -> ScanState.NoRoot(result.detail)
                is PartitionExtractor.ScanResult.Failed -> ScanState.Failed(result.reason)
            }
            if (result is PartitionExtractor.ScanResult.Ready) {
                // The first time: start from the boot chain, which is what most people came for.
                if (firstScan) selected = PartitionCatalog.pick(Preset.BOOT_CHAIN, visible()) else keepSelectionVisible()
                firstScan = false
            }
            scanning = false
        }
    }

    // ───────────────────────────── the server ─────────────────────────────

    /** Reads this phone's build details and asks the server what it holds for them. Sends no files. */
    fun checkServer() {
        if (server is ServerCheck.State.Checking) return
        server = ServerCheck.State.Checking
        viewModelScope.launch {
            server = withContext(Dispatchers.IO) {
                val prefs = getApplication<Application>().getSharedPreferences("hermessu_server", Context.MODE_PRIVATE)
                val api = ApiClient(prefs)
                ServerCheck.run(DeviceIdentity.readThisPhone()) { path -> api.get(path) }
            }
        }
    }

    /** Saves [image] from the server into the document [target] the person created; checked against its SHA-256. */
    fun downloadFile(image: MatchResult.Image, target: Uri) {
        if (download is BlobDownload.State.Working) return
        download = BlobDownload.State.Working(image.part, "Downloading ${image.part}.img")
        viewModelScope.launch {
            download = withContext(Dispatchers.IO) {
                var reported = 0L
                BlobDownload.run(getApplication<Application>(), image, target) { bytes ->
                    if (bytes - reported >= REPORT_EVERY) {
                        reported = bytes
                        download = BlobDownload.State.Working(
                            image.part,
                            "Downloading ${image.part}.img: ${PartitionCatalog.formatSize(bytes)} of ${PartitionCatalog.formatSize(image.size)}"
                        )
                    }
                }
            }
        }
    }

    private fun activeSlotNow(): String = (scan as? ScanState.Ready)?.scan?.activeSlot.orEmpty()

    /** How many of the files just saved could be shared. 0 hides the share card. */
    fun shareableCount(): Int {
        if (shareBlockedReason() != null) return 0
        val finished = session as? Session.Finished ?: return 0
        return UploadRules.pick(finished.items, activeSlotNow()).picked.size
    }

    /**
     * Checks the boot-chain files that were just saved (stock only, running slot only) and sends the ones
     * the server asks for. Needs the build details of this phone, including its vbmeta digest.
     */
    fun shareBootFiles() {
        val finished = session as? Session.Finished ?: return
        if (contribute is Contribute.State.Working) return
        val slot = activeSlotNow()
        contribute = Contribute.State.Working("Preparing")
        viewModelScope.launch {
            contribute = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                val prefs = app.getSharedPreferences("hermessu_server", Context.MODE_PRIVATE)
                Contribute.run(
                    context = app,
                    api = ApiClient(prefs),
                    identity = DeviceIdentity.readThisPhone(),
                    folder = finished.folder,
                    items = finished.items,
                    activeSlot = slot,
                    onStep = { text -> contribute = Contribute.State.Working(text) }
                )
            }
        }
    }

    /** Why this phone may not share, or null when it may (or when that has not been read yet). */
    fun shareBlockedReason(): String? = (shareGate as? ShareGate.Verdict.Refused)?.why

    /** How many boot-chain partitions of the running slot could be shared live. 0 hides the live card. */
    fun liveShareableCount(): Int {
        if (shareBlockedReason() != null) return 0
        val ready = scan as? ScanState.Ready ?: return 0
        return UploadRules.pickLive(ready.scan.partitions, ready.scan.activeSlot).picked.size
    }

    /**
     * Shares the boot chain of the running slot straight from the partitions, without saving anything to the
     * phone's storage first. Only starts when the person presses the button.
     */
    fun shareLive() {
        val ready = scan as? ScanState.Ready ?: return
        if (session is Session.Working || contribute is Contribute.State.Working) return
        val partitions = ready.scan.partitions
        val slot = ready.scan.activeSlot
        contribute = Contribute.State.Working("Preparing")
        viewModelScope.launch {
            contribute = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                val prefs = app.getSharedPreferences("hermessu_server", Context.MODE_PRIVATE)
                Contribute.runLive(
                    context = app,
                    api = ApiClient(prefs),
                    identity = DeviceIdentity.readThisPhone(),
                    partitions = partitions,
                    activeSlot = slot,
                    onStep = { text -> contribute = Contribute.State.Working(text) }
                )
            }
        }
    }

    /** Hides the result of a live share. Ignored while one is running. */
    fun clearShare() {
        if (contribute !is Contribute.State.Working) contribute = Contribute.State.Idle
    }

    // ───────────────────────────── running ─────────────────────────────

    fun start() {
        if (session is Session.Working) return
        val ready = scan as? ScanState.Ready ?: return
        val chosen = visible().filter { it.node in selected }
        if (chosen.isEmpty()) {
            notice = "Choose at least one partition."
            return
        }
        val bytes = chosen.sumOf { it.size ?: 0L }
        val free = PartitionExtractor.freeBytes(PartitionExtractor.DEFAULT_BASE)
        if (free != null && bytes + MARGIN > free) {
            notice = "Not enough free space: ${PartitionCatalog.formatSize(bytes)} needed, " +
                "${PartitionCatalog.formatSize(free)} free."
            return
        }
        notice = null
        contribute = Contribute.State.Idle

        val now = System.currentTimeMillis()
        val model = Build.MODEL.orEmpty()
        val folder = PartitionExtractor.defaultFolder(model, now)
        val info = PartitionExtractor.Info(model, Build.FINGERPRINT.orEmpty(), ready.scan.activeSlot, now)
        val doVerify = verify
        val token = PartitionExtractor.Cancel()
        cancelToken = token

        synchronized(lock) {
            running = true
            cancelling = false
            finishedItems = emptyList()
            currentProgress = PartitionExtractor.Progress(
                chosen.first(), PartitionExtractor.Phase.COPY, 0L, 0L, bytes, 0, chosen.size
            )
            publish()
        }

        viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    PartitionExtractor.run(
                        list = chosen,
                        outDir = folder,
                        verify = doVerify,
                        info = info,
                        cancel = token,
                        onProgress = { p -> synchronized(lock) { currentProgress = p; publish() } },
                        onItem = { item -> synchronized(lock) { finishedItems = finishedItems + item; publish() } }
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            synchronized(lock) {
                running = false
                currentProgress = null
            }
            cancelToken = null
            if (result == null) {
                session = Session.Idle
                notice = "The extraction stopped unexpectedly."
                refresh()
            } else {
                session = Session.Finished(result.items, result.cancelled, folder, result.manifestSaved)
            }
        }
    }

    /** Stops the copy that is running; what was finished stays saved. */
    fun cancel() {
        if (session !is Session.Working) return
        synchronized(lock) {
            cancelling = true
            publish()
        }
        cancelToken?.cancel()
    }

    /** Leaves the result screen and reads the table again, since free space has changed. */
    fun dismissResult() {
        session = Session.Idle
        if (contribute !is Contribute.State.Working) contribute = Contribute.State.Idle
        refresh()
    }

    /** Builds the running state from the pieces. Call with [lock] held. */
    private fun publish() {
        val p = currentProgress ?: return
        if (!running) return
        session = Session.Working(p, finishedItems, cancelling)
    }

    override fun onCleared() {
        super.onCleared()
        cancelToken?.cancel()
        AppBusy.unregister(busyProbe)
    }

    private companion object {
        /** Room left over after the files, same as the screen's own free-space check. */
        const val MARGIN = 64L * 1024 * 1024

        /** How many bytes pass between two progress updates of a download. */
        const val REPORT_EVERY = 1024L * 1024
    }
}
