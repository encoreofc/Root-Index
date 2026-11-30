package com.hermessu.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hermessu.app.BuildConfig
import com.hermessu.app.data.update.UpdateManifest
import com.hermessu.app.data.update.UpdateState
import com.hermessu.app.data.update.Updater
import java.util.Locale
import kotlinx.coroutines.launch

private fun mb(bytes: Long): String = String.format(Locale.US, "%.1f", bytes / 1048576.0)

/** The first line of the release notes, which CI fills with the commit message. */
private fun UpdateManifest.noteLine(): String? =
    notes.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("Commit ") }.firstOrNull()

@Composable
private fun ProgressBar(fraction: Float) {
    Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(C.chip)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(8.dp).clip(CircleShape).background(C.ink))
    }
}

/**
 * The app-update card. On Home ([compact] true) it appears only while an update is on its way or needs
 * the person; in Settings ([compact] false) it is always there, with a "Check for update" button.
 */
@Composable
fun UpdateCard(compact: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = Updater.state

    if (compact && (state is UpdateState.Idle || state is UpdateState.Checking ||
            state is UpdateState.Disabled || state is UpdateState.UpToDate)
    ) return

    val tint = when (state) {
        is UpdateState.Failed -> C.bad
        is UpdateState.Installed -> C.ok
        is UpdateState.Waiting, is UpdateState.NeedsPermission -> C.mixed
        else -> null
    }

    Panel(tint = tint) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val title = TextStyleBold()
            when (state) {
                is UpdateState.Idle -> {
                    Text("App version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})", style = T.body)
                    GhostButton("Check for update") { scope.launch { Updater.checkAndDownload(context, manual = true) } }
                }
                is UpdateState.Checking -> {
                    Text("Checking for updates…", style = title)
                }
                is UpdateState.Disabled -> {
                    Text("Updates are off", style = title)
                    Text(state.reason, style = T.small)
                }
                is UpdateState.UpToDate -> {
                    Text("You have the latest version", style = title)
                    Text("Version ${state.versionName} (build ${BuildConfig.VERSION_CODE})", style = T.small)
                    GhostButton("Check again") { scope.launch { Updater.checkAndDownload(context, manual = true) } }
                }
                is UpdateState.Downloading -> {
                    val total = state.manifest.size
                    val pct = if (total > 0) (state.done * 100 / total).toInt() else 0
                    Text("Downloading update ${state.manifest.versionName}", style = title)
                    ProgressBar(if (total > 0) state.done.toFloat() / total else 0f)
                    Text("$pct%  ·  ${mb(state.done)} of ${mb(total)} MB", style = T.small)
                }
                is UpdateState.Ready -> {
                    Text("Update ${state.manifest.versionName} is ready", style = title)
                    state.manifest.noteLine()?.let { Text(it, style = T.small) }
                    state.note?.let { Text(it, style = T.small) }
                    PrimaryButton("Install update", I.Check) { scope.launch { Updater.install(context) } }
                }
                is UpdateState.Waiting -> {
                    Text("Update ${state.manifest.versionName} is ready", style = title)
                    Text("Waiting until ${state.reason} is finished. The app restarts when it installs.", style = T.small)
                    GhostButton("Try again") { scope.launch { Updater.install(context) } }
                }
                is UpdateState.NeedsPermission -> {
                    Text("Allow installing updates", style = title)
                    Text("Android asks once. Turn on \"Allow from this source\" for HermesSU, then come back.", style = T.small)
                    PrimaryButton("Open settings", I.Info) {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                        )
                    }
                    GhostButton("I turned it on") { scope.launch { Updater.install(context) } }
                }
                is UpdateState.Installing -> {
                    Text("Installing ${state.manifest.versionName}…", style = title)
                    Text("The app closes and opens again when it is done.", style = T.small)
                }
                is UpdateState.Installed -> {
                    Text("Updated to ${state.versionName}", style = title)
                    Text("This is the latest version (build ${BuildConfig.VERSION_CODE}).", style = T.small)
                    GhostButton("OK") { Updater.dismiss() }
                }
                is UpdateState.Failed -> {
                    Text("Update problem", style = title)
                    Text(state.message, style = T.small)
                    GhostButton("Try again") { scope.launch { Updater.checkAndDownload(context, manual = true) } }
                    SoftDismiss()
                }
            }
        }
    }
}

@Composable
private fun TextStyleBold() = T.body.copy(fontWeight = FontWeight.SemiBold)

@Composable
private fun SoftDismiss() {
    GhostButton("Dismiss") { Updater.dismiss() }
}
