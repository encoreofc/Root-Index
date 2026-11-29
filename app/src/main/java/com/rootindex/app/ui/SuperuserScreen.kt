package com.rootindex.app.ui

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rootindex.app.data.local.LocalRoot
import com.rootindex.app.data.su.MagiskSetup
import com.rootindex.app.data.su.SuPolicies
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Chooses which apps may use root on THIS phone.
 *
 * This only does anything on a phone that was patched with Root Index's own root and then started: there
 * the root daemon treats Root Index as its manager and answers it without a prompt. Since Magisk v31.1 no
 * app is asked "allow root?" at the moment it wants root, so an app that is not switched on here simply
 * gets none. On any other phone this screen says root is not available instead of showing a list.
 */
@Composable
fun SuperuserScreen(onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var state by remember { mutableStateOf<SuState>(SuState.Loading) }
    var query by remember { mutableStateOf("") }
    var showSystem by remember { mutableStateOf(false) }
    var busyUid by remember { mutableStateOf<Int?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<AppEntry?>(null) }
    var setupBusy by remember { mutableStateOf(false) }
    var setupMessage by remember { mutableStateOf<String?>(null) }
    var confirmRestart by remember { mutableStateOf(false) }

    fun reload() {
        scope.launch { state = loadState(context) }
    }

    fun change(row: AppEntry, allow: Boolean) {
        if (busyUid != null) return
        busyUid = row.uid
        message = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { SuPolicies.set(row.uid, allow) }
            if (result is SuPolicies.WriteResult.Failed) message = result.reason
            state = loadState(context)
            busyUid = null
        }
    }

    fun finishSetup() {
        if (setupBusy) return
        setupBusy = true
        setupMessage = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { installSetup(context) }
            if (result is MagiskSetup.Result.Failed) setupMessage = result.reason
            state = loadState(context)
            setupBusy = false
        }
    }

    fun restart() {
        scope.launch {
            val accepted = withContext(Dispatchers.IO) { LocalRoot.reboot() }
            if (!accepted) setupMessage = "The phone did not accept the restart. Restart it by hand."
        }
    }

    LaunchedEffect(Unit) { state = loadState(context) }

    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        if (onBack != null) BackButton(onBack)
        ScreenTitle("Superuser", "Choose which apps may use root")

        when (val s = state) {
            SuState.Loading -> Column(
                Modifier.fillMaxWidth().padding(top = 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(color = C.ink)
                Text("Asking the root service", style = T.body)
            }

            is SuState.Unavailable -> Column(
                Modifier.padding(top = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Panel(tint = C.mixed) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconBadge(I.Info, tint = C.mixed)
                        Text("Root is not available here", style = T.h2)
                        Text(
                            "This list works on a phone that was rooted with Root Index and has started up " +
                                "again. This phone did not give Root Index root, so there is nothing to manage.",
                            style = T.small
                        )
                        if (s.detail != null) Text(s.detail, style = T.mono)
                    }
                }
                GhostButton("Try again") {
                    state = SuState.Loading
                    reload()
                }
            }

            is SuState.Ready -> {
                SetupPanel(
                    status = s.setup,
                    busy = setupBusy,
                    message = setupMessage,
                    onFinish = { finishSetup() },
                    onRestart = { confirmRestart = true },
                    onRetry = { reload() }
                )
                SearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "Search apps",
                    modifier = Modifier.padding(top = 8.dp)
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .softToggleable(value = showSystem, role = Role.Switch, onValueChange = { showSystem = it })
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Show system apps", style = T.body, modifier = Modifier.weight(1f))
                    SoftSwitch(checked = showSystem, onCheckedChange = null)
                }
                if (message != null) {
                    Panel(tint = C.bad) {
                        Text(message ?: "", style = T.small, modifier = Modifier.padding(16.dp))
                    }
                    Spacer(Modifier.padding(top = 8.dp))
                }

                val needle = query.trim().lowercase()
                val rows = s.rows.filter { row ->
                    (showSystem || !row.system || row.allowed) &&
                        (needle.isEmpty() ||
                            row.title.lowercase().contains(needle) ||
                            row.subtitle.lowercase().contains(needle))
                }

                if (rows.isEmpty()) {
                    Text("No apps match.", style = T.small, modifier = Modifier.padding(top = 16.dp))
                }

                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(rows, key = { it.uid }) { row ->
                        AppRow(
                            row = row,
                            busy = busyUid == row.uid,
                            onToggle = { wantsRoot ->
                                if (wantsRoot) confirm = row else change(row, false)
                            }
                        )
                    }
                }
            }
        }
    }

    if (confirmRestart) {
        AlertDialog(
            onDismissRequest = { confirmRestart = false },
            title = { Text("Restart this phone now?") },
            text = { Text("Save anything open in other apps first.") },
            confirmButton = {
                SoftTextButton(onClick = {
                    confirmRestart = false
                    restart()
                }) { Text("Restart") }
            },
            dismissButton = { SoftTextButton(onClick = { confirmRestart = false }) { Text("Cancel") } }
        )
    }

    val pending = confirm
    if (pending != null) {
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Give root to ${pending.title}?") },
            text = {
                Text(
                    "This app will be able to run any command as root on this phone, including reading " +
                        "other apps' data and changing the system. Only continue if you trust it."
                )
            },
            confirmButton = {
                SoftTextButton(onClick = {
                    confirm = null
                    change(pending, true)
                }) { Text("Allow root") }
            },
            dismissButton = { SoftTextButton(onClick = { confirm = null }) { Text("Cancel") } }
        )
    }
}

/** What is still missing before other apps can use root. Draws nothing once everything is in place. */
@Composable
private fun SetupPanel(
    status: MagiskSetup.Status,
    busy: Boolean,
    message: String?,
    onFinish: () -> Unit,
    onRestart: () -> Unit,
    onRetry: () -> Unit
) {
    if (status == MagiskSetup.Status.READY) return
    val (title, body) = when (status) {
        MagiskSetup.Status.NEEDED ->
            "Setup is not finished" to "Other apps cannot use root until a few helper files are added. Finish setup, then restart."
        MagiskSetup.Status.RESTART_NEEDED ->
            "Restart to finish" to "The files are in place. They take effect after a restart. If you already restarted and still see this, root started in safe mode or could not add su."
        MagiskSetup.Status.UNSUPPORTED ->
            "Setup is not offered" to "The root on this phone was not made by this build of Root Index, so its files are left alone."
        else -> "Could not check setup" to "The root service did not answer."
    }
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Panel(tint = C.mixed) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = T.h2)
                Text(body, style = T.small)
                if (message != null) Text(message, style = T.mono)
            }
        }
        when (status) {
            MagiskSetup.Status.NEEDED -> PrimaryButton("Finish setup", I.Check, busy = busy) { onFinish() }
            MagiskSetup.Status.RESTART_NEEDED -> GhostButton("Restart phone") { onRestart() }
            MagiskSetup.Status.UNKNOWN -> GhostButton("Check again") { onRetry() }
            else -> Unit
        }
    }
}

private fun installSetup(context: Context): MagiskSetup.Result =
    MagiskSetup.install(File(context.cacheDir, "magisk-setup")) { name ->
        // magiskboot is the one file packaged as a native library (see BootPatcher.kt).
        if (name == "magiskboot") File(context.applicationInfo.nativeLibraryDir, "libbootimg.so").inputStream()
        else context.assets.open("patch/$name")
    }

@Composable
private fun AppRow(row: AppEntry, busy: Boolean, onToggle: (Boolean) -> Unit) {
    Panel {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(row.title, style = T.body.copy(fontWeight = FontWeight.Medium))
                Text(row.subtitle, style = T.small)
            }
            Spacer(Modifier.width(12.dp))
            if (busy) {
                CircularProgressIndicator(Modifier.padding(4.dp), color = C.ink, strokeWidth = 2.5.dp)
            } else {
                SoftSwitch(checked = row.allowed, onCheckedChange = onToggle)
            }
        }
    }
}

private data class AppEntry(
    val uid: Int,
    val title: String,
    val subtitle: String,
    val allowed: Boolean,
    val system: Boolean
)

private sealed interface SuState {
    data object Loading : SuState
    data class Unavailable(val detail: String?) : SuState
    data class Ready(val rows: List<AppEntry>, val setup: MagiskSetup.Status) : SuState
}

private suspend fun loadState(context: Context): SuState = withContext(Dispatchers.IO) {
    try {
        if (!SuPolicies.hasRoot()) {
            return@withContext SuState.Unavailable(null)
        }
        when (val result = SuPolicies.list()) {
            is SuPolicies.ListResult.Failed -> SuState.Unavailable(result.reason)
            is SuPolicies.ListResult.Ok ->
                SuState.Ready(buildRows(context, result.policies), MagiskSetup.status())
        }
    } catch (e: Exception) {
        SuState.Unavailable(e.message ?: e.javaClass.simpleName)
    }
}

/**
 * One row per uid. Apps that share a uid share root, so they are shown together as one row. The shell
 * (`adb shell`) always gets a row, because the root check over the cable runs as it.
 */
private fun buildRows(context: Context, policies: List<SuPolicies.Policy>): List<AppEntry> {
    val pm = context.packageManager
    val allowedUids = policies.filter { it.allowed }.map { it.uid }.toSet()

    val byUid = pm.getInstalledApplications(0)
        .filter { it.packageName != context.packageName }
        .groupBy { it.uid }

    val rows = mutableListOf<AppEntry>()
    for ((uid, apps) in byUid) {
        val first = apps.first()
        val extra = if (apps.size > 1) " and ${apps.size - 1} more" else ""
        val isSystem = apps.all {
            (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (it.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
        }
        rows += AppEntry(
            uid = uid,
            title = pm.getApplicationLabel(first).toString(),
            subtitle = first.packageName + extra,
            allowed = uid in allowedUids,
            system = isSystem
        )
    }

    if (rows.none { it.uid == SuPolicies.SHELL_UID }) {
        rows += AppEntry(
            uid = SuPolicies.SHELL_UID,
            title = "Shell (adb)",
            subtitle = "Lets the cable check run a root command",
            allowed = SuPolicies.SHELL_UID in allowedUids,
            system = false
        )
    }

    // A uid that has a saved choice but no installed app (for example an app removed since).
    for (policy in policies) {
        if (rows.none { it.uid == policy.uid }) {
            rows += AppEntry(
                uid = policy.uid,
                title = "Unknown app",
                subtitle = "id ${policy.uid}",
                allowed = policy.allowed,
                system = false
            )
        }
    }

    return rows.sortedWith(compareByDescending<AppEntry> { it.allowed }.thenBy { it.title.lowercase() })
}
