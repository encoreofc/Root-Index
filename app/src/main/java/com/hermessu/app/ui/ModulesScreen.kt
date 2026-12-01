package com.hermessu.app.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermessu.app.data.local.LocalRoot
import com.hermessu.app.data.su.MagiskModules
import com.hermessu.app.data.su.SuPolicies
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Magisk modules on THIS phone: see them, switch them on or off, remove them, or install a zip.
 *
 * Like the Superuser screen this only works where HermesSU's own root answers. Every change is just a
 * marker file in the module's folder; the root daemon applies it at the next restart, so after any change
 * the screen offers a restart.
 */
@Composable
fun ModulesScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var state by remember { mutableStateOf<ModState>(ModState.Loading) }
    var busyId by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var changed by remember { mutableStateOf(false) }
    var confirmRestart by remember { mutableStateOf(false) }
    var restartMessage by remember { mutableStateOf<String?>(null) }

    var picked by remember { mutableStateOf<Pair<Uri, String>?>(null) }
    var installing by remember { mutableStateOf(false) }
    var installLog by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    fun reload() {
        scope.launch { state = loadModules() }
    }

    fun change(id: String, action: () -> MagiskModules.WriteResult) {
        if (busyId != null) return
        busyId = id
        message = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { action() }
            if (result is MagiskModules.WriteResult.Failed) message = result.reason else changed = true
            state = loadModules()
            busyId = null
        }
    }

    fun runInstall(uri: Uri) {
        if (installing) return
        installing = true
        message = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { installFrom(context, uri) }
            installLog = when (result) {
                is MagiskModules.InstallResult.Done -> true to result.log
                is MagiskModules.InstallResult.Failed -> false to result.log
            }
            if (result is MagiskModules.InstallResult.Done) changed = true
            state = loadModules()
            installing = false
        }
    }

    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) picked = uri to displayName(context, uri)
    }

    fun restart() {
        scope.launch {
            val accepted = withContext(Dispatchers.IO) { LocalRoot.reboot() }
            if (!accepted) restartMessage = "The phone did not accept the restart. Restart it by hand."
        }
    }

    LaunchedEffect(Unit) { state = loadModules() }

    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        ScreenTitle("Modules", "Add-ons that change the system")

        when (val s = state) {
            ModState.Loading -> Column(
                Modifier.fillMaxWidth().padding(top = 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(color = C.ink)
                Text("Asking the root service", style = T.body)
            }

            is ModState.Unavailable -> Column(
                Modifier.padding(top = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Panel(tint = C.mixed) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconBadge(I.Info, tint = C.mixed)
                        Text("Root is not available here", style = T.h2)
                        if (s.detail != null) Text(s.detail, style = T.mono)
                    }
                }
                GhostButton("Try again") {
                    state = ModState.Loading
                    reload()
                }
            }

            is ModState.Ready -> {
                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Install from storage", I.Upload, busy = installing) {
                        if (!installing) chooser.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                    }
                    if (changed) {
                        Panel(tint = C.mixed) {
                            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Restart to apply", style = T.h2)
                                Text("Changes take effect after the phone restarts.", style = T.small)
                                if (restartMessage != null) Text(restartMessage ?: "", style = T.mono)
                            }
                        }
                        GhostButton("Restart phone") { confirmRestart = true }
                    }
                    if (message != null) {
                        Panel(tint = C.bad) {
                            Text(message ?: "", style = T.small, modifier = Modifier.padding(16.dp))
                        }
                    }
                }

                if (s.modules.isEmpty()) {
                    Text("No modules installed.", style = T.small, modifier = Modifier.padding(top = 16.dp))
                }

                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(s.modules, key = { it.id }) { module ->
                        ModuleRow(
                            module = module,
                            busy = busyId == module.id,
                            onToggle = { on -> change(module.id) { MagiskModules.setEnabled(module.id, on) } },
                            onRemove = { change(module.id) { MagiskModules.setRemoved(module.id, !module.removing) } }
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

    val file = picked
    if (file != null) {
        AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text("Install this module?") },
            text = { Text(file.second + "\n\nA module can change how the whole phone works. Only install ones you trust.") },
            confirmButton = {
                SoftTextButton(onClick = {
                    picked = null
                    runInstall(file.first)
                }) { Text("Install") }
            },
            dismissButton = { SoftTextButton(onClick = { picked = null }) { Text("Cancel") } }
        )
    }

    val log = installLog
    if (log != null) {
        AlertDialog(
            onDismissRequest = { installLog = null },
            title = { Text(if (log.first) "Module installed" else "Install failed") },
            text = {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    Text(log.second.ifBlank { "No output." }, style = T.mono)
                }
            },
            confirmButton = { SoftTextButton(onClick = { installLog = null }) { Text("Close") } }
        )
    }
}

@Composable
private fun ModuleRow(
    module: MagiskModules.Module,
    busy: Boolean,
    onToggle: (Boolean) -> Unit,
    onRemove: () -> Unit
) {
    Panel(Modifier.graphicsLayer { alpha = if (module.removing) 0.6f else 1f }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(module.name, style = T.body.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = listOf(module.version, module.author.takeIf { it.isNotBlank() }?.let { "by $it" })
                        .filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
                    if (sub.isNotEmpty()) Text(sub, style = T.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(12.dp))
                if (busy) {
                    CircularProgressIndicator(Modifier.padding(4.dp).size(24.dp), color = C.ink, strokeWidth = 2.5.dp)
                } else {
                    SoftSwitch(checked = module.enabled && !module.removing, onCheckedChange = onToggle, enabled = !module.removing)
                }
            }
            if (module.description.isNotBlank()) {
                Text(module.description, style = T.small, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (module.removing) Tag("Removed after restart", C.bad)
                    else if (module.updating) Tag("Updates after restart", C.mixed)
                    else if (!module.enabled) Tag("Off after restart", C.muted)
                }
                Row(
                    Modifier
                        .heightIn(min = 40.dp)
                        .clip(CircleShape)
                        .softClick(
                            onClickLabel = if (module.removing) "Undo remove" else "Remove",
                            role = Role.Button,
                            onClick = onRemove
                        )
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!module.removing) Ico(I.Trash, C.bad, 18.dp)
                    Text(
                        if (module.removing) "Undo" else "Remove",
                        style = T.tag.copy(color = if (module.removing) C.ink else C.bad)
                    )
                }
            }
        }
    }
}

private sealed interface ModState {
    data object Loading : ModState
    data class Unavailable(val detail: String?) : ModState
    data class Ready(val modules: List<MagiskModules.Module>) : ModState
}

private suspend fun loadModules(): ModState = withContext(Dispatchers.IO) {
    try {
        if (!SuPolicies.hasRoot()) return@withContext ModState.Unavailable(null)
        when (val result = MagiskModules.list()) {
            is MagiskModules.ListResult.Failed -> ModState.Unavailable(result.reason)
            is MagiskModules.ListResult.Ok -> ModState.Ready(result.modules)
        }
    } catch (e: Exception) {
        ModState.Unavailable(e.message ?: e.javaClass.simpleName)
    }
}

/** The picked file's own name, only for the confirm dialog. Falls back to a plain word. */
private fun displayName(context: Context, uri: Uri): String = try {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: "module.zip"
} catch (e: Exception) {
    "module.zip"
}

/**
 * Copies the picked zip into the app's cache under a fixed, plain name (the installer is given a path, and
 * the name chosen by the person could hold spaces or `&`), installs it, then deletes the copy.
 */
private fun installFrom(context: Context, uri: Uri): MagiskModules.InstallResult {
    val dir = File(context.cacheDir, "modules").apply { mkdirs() }
    val zip = File(dir, "module-install.zip")
    return try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            zip.outputStream().use { input.copyTo(it) }
        } ?: return MagiskModules.InstallResult.Failed("The file could not be opened.")
        MagiskModules.install(zip)
    } catch (e: Exception) {
        MagiskModules.InstallResult.Failed(e.message ?: e.javaClass.simpleName)
    } finally {
        zip.delete()
    }
}
