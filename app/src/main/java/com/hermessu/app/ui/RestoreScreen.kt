package com.hermessu.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hermessu.app.MainViewModel
import com.hermessu.app.RestorePhase

/**
 * Puts the phone's original boot image back, on THIS phone, through root it already has. This is the way
 * out of root that needs no cable and no second phone. The image comes from the stock copy this app saved
 * when it was used on this phone, or from a file the person chooses; either way it is checked against the
 * partition and refused when it already contains root.
 */
@Composable
fun RestoreScreen(vm: MainViewModel, onBack: () -> Unit) {
    val state = vm.onDevice.restore
    val working = state.phase == RestorePhase.WORKING
    var confirming by remember { mutableStateOf(false) }

    // Looks for root and the partition as soon as the screen opens.
    LaunchedEffect(Unit) {
        if (vm.onDevice.restore.phase == RestorePhase.IDLE) vm.onDevice.checkRestore()
    }

    // Letting the screen sleep in the middle of a write is asking for trouble.
    val view = LocalView.current
    DisposableEffect(working) {
        view.keepScreenOn = working
        onDispose { view.keepScreenOn = false }
    }
    BackHandler(enabled = working) { }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.onDevice.pickRestoreImage(uri)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!working) BackButton(onBack)
        ScreenTitle("Restore stock", restoreSubtitle(state.phase))

        when (state.phase) {
            RestorePhase.IDLE, RestorePhase.CHECKING -> RestoreBusy(state.line ?: "Working")

            RestorePhase.NO_ROOT -> {
                ProblemCard("No root access", listOfNotNull(state.failure), null)
                PrimaryButton("Try again", I.Terminal) { vm.onDevice.checkRestore() }
            }

            RestorePhase.READY -> {
                state.target?.let { target ->
                    Panel { InfoRow(I.Chip, "Partition", target.partition) }
                }
                if (state.failure != null) {
                    ProblemCard("This image cannot be used", listOf(state.failure), null)
                }
                val report = state.report
                if (state.image != null && report != null) {
                    Panel {
                        InfoRow(I.Database, "Size", "${report.sizeBytes / 1024 / 1024} MB")
                        if (report.android != null) {
                            Hairline()
                            InfoRow(I.Info, "Android", report.android)
                        }
                        if (report.patchLevel != null) {
                            Hairline()
                            InfoRow(I.Calendar, "Patch level", report.patchLevel)
                        }
                    }
                    if (state.note != null) Centered(state.note)
                    PrimaryButton("Put the stock image back", I.Refresh) { confirming = true }
                    GhostButton("Choose a different image") { picker.launch(arrayOf("*/*")) }
                } else {
                    if (state.saved != null) {
                        PrimaryButton("Use the saved stock copy", I.Shield) { vm.onDevice.useSavedStock() }
                        GhostButton("Choose an image file instead") { picker.launch(arrayOf("*/*")) }
                    } else {
                        Centered("No saved stock copy for this partition.")
                        PrimaryButton("Choose a stock image file", I.Upload) { picker.launch(arrayOf("*/*")) }
                    }
                }
            }

            RestorePhase.WORKING -> RestoreBusy(state.line ?: "Writing", note = "Keep the app open")

            RestorePhase.DONE -> {
                Panel(tint = C.ok) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconBadge(I.Check, tint = C.ok)
                        Text("Stock image written", style = T.h2)
                        Text("Restart the phone to finish.", style = T.small)
                    }
                }
                PrimaryButton("Restart this phone", I.Usb) { vm.onDevice.rebootAfterRestore() }
                if (state.rebootMessage != null) Centered(state.rebootMessage)
            }

            RestorePhase.FAILED -> {
                ProblemCard("It did not work", listOfNotNull(state.failure), state.detail)
                if (state.image != null && state.target != null) {
                    PrimaryButton("Try writing again", I.Refresh) { confirming = true }
                } else {
                    PrimaryButton("Check again", I.Terminal) { vm.onDevice.checkRestore() }
                }
            }
        }

        if (state.phase == RestorePhase.READY || state.phase == RestorePhase.FAILED || state.phase == RestorePhase.NO_ROOT) {
            GhostButton("Start over") {
                vm.onDevice.resetRestore()
                vm.onDevice.checkRestore()
            }
        }
    }

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            containerColor = C.solid,
            title = { Text("Put the stock image back?", style = T.h2) },
            text = {
                Text(
                    "Overwrites ${state.target?.partition ?: "the partition"} on this phone and removes root " +
                        "after the next restart. Use the image from this phone's current system version; " +
                        "one from another version may stop it from starting.",
                    style = T.small
                )
            },
            confirmButton = {
                SoftTextButton(onClick = {
                    confirming = false
                    vm.onDevice.startRestore()
                }) {
                    Text("Restore", style = T.body.copy(color = C.bad, fontWeight = FontWeight.SemiBold))
                }
            },
            dismissButton = {
                SoftTextButton(onClick = { confirming = false }) { Text("Cancel", style = T.body) }
            }
        )
    }
}

private fun restoreSubtitle(phase: RestorePhase): String = when (phase) {
    RestorePhase.IDLE, RestorePhase.CHECKING -> "Checking"
    RestorePhase.NO_ROOT -> "No root access"
    RestorePhase.READY -> "Choose the original image"
    RestorePhase.WORKING -> "Writing"
    RestorePhase.DONE -> "Done"
    RestorePhase.FAILED -> "It did not work"
}

@Composable
private fun RestoreBusy(line: String, note: String? = null) {
    Panel {
        Column(
            Modifier.fillMaxWidth().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            CircularProgressIndicator(color = C.ink)
            Text(line, style = T.h2, textAlign = TextAlign.Center)
            if (note != null) Centered(note)
        }
    }
}
