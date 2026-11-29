package com.rootindex.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rootindex.app.MainViewModel
import com.rootindex.app.UiState
import com.rootindex.app.data.device.BootState
import com.rootindex.app.data.device.Decision
import com.rootindex.app.data.device.Verdict
import com.rootindex.app.data.model.RootType

private data class Check(val mark: Mark, val title: String, val detail: String)

/** Anything not proven by the scan stays Unknown. */
private fun checks(s: UiState): List<Check> {
    val probe = if (s.verifying) null else s.probe
    val verdict = if (s.verifying) null else s.decision?.verdict

    val root = when {
        probe == null -> Check(Mark.UNKNOWN, "Root access", "Not checked yet")
        probe.granted -> Check(Mark.YES, "Root access", "Granted to Root Index")
        else -> Check(Mark.NO, "Root access", "Not granted to this app")
    }
    val boot = when (s.boot?.state) {
        BootState.UNLOCKED -> Check(Mark.YES, "Bootloader unlocked", "Reported by system")
        BootState.LOCKED -> Check(Mark.NO, "Bootloader unlocked", "System reports locked")
        BootState.UNKNOWN -> Check(Mark.UNKNOWN, "Bootloader unlocked", "Missing or conflicting data")
        null -> Check(Mark.UNKNOWN, "Bootloader unlocked", "Reading")
    }
    val files = when {
        probe == null || !probe.granted -> Check(Mark.UNKNOWN, "Root manager", "Needs root access to read")
        probe.footprint.isNotEmpty() -> Check(Mark.YES, "Root manager", "Magisk, KernelSU or APatch found")
        else -> Check(Mark.NO, "Root manager", "No files found")
    }
    val temp = when (verdict) {
        Verdict.TEMP -> Check(Mark.YES, "Temp root", "Active, gone after reboot")
        Verdict.PERSISTENT -> Check(Mark.NO, "Temp root", "Not this type")
        Verdict.AMBIGUOUS -> Check(Mark.UNKNOWN, "Temp root", "Reboot test needed")
        else -> Check(Mark.UNKNOWN, "Temp root", "Cannot tell without root")
    }
    return listOf(root, boot, files, temp)
}

@Composable
private fun StatusCard(verifying: Boolean, decision: Decision?) {
    val d = if (verifying) null else decision
    val (mark, title, text) = when (d?.verdict) {
        null ->
            if (verifying) Triple(Mark.UNKNOWN, "Checking", "Allow the request in your root manager")
            else Triple(Mark.UNKNOWN, "Not checked", "Tap CHECK to test this phone")
        Verdict.PERSISTENT -> Triple(Mark.YES, "Persistent root", "Survives a reboot")
        Verdict.TEMP -> Triple(Mark.YES, "Temp root", "Gone after a reboot")
        Verdict.AMBIGUOUS -> Triple(Mark.UNKNOWN, "Root found", "Type not proven")
        Verdict.NO_ROOT -> Triple(Mark.NO, "No root access", "This app did not receive root")
    }
    Panel(tint = mark.color()) {
        Row(Modifier.fillMaxWidth().padding(22.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusMark(mark, 60.dp)
            Spacer(Modifier.width(18.dp))
            Column {
                Text(title, style = T.hero)
                Text(text, style = T.small)
            }
        }
    }
}

@Composable
fun CheckScreen(vm: MainViewModel) {
    val s = vm.ui
    var failure by remember { mutableStateOf<RootType?>(null) }
    var showRaw by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenTitle("Root Check")
        StatusCard(s.verifying, s.decision)
        checks(s).forEach { CheckRow(it.mark, it.title, it.detail) }

        PrimaryButton(if (s.decision == null) "CHECK" else "CHECK AGAIN", I.Shield, busy = s.verifying) {
            showRaw = false
            vm.verify()
        }

        val d = s.decision
        if (d != null && !s.verifying) {
            val proven = d.verdict == Verdict.PERSISTENT || d.verdict == Verdict.TEMP
            if (proven) {
                if (s.submitted) {
                    Panel { InfoRow(I.Database, "Saved to database", "This phone counts as one vote for its model") }
                } else {
                    PrimaryButton("Share this result", I.Upload, busy = s.submitting) { vm.shareNow() }
                }
            }
            if (d.verdict == Verdict.NO_ROOT) {
                Panel {
                    Text(
                        "If this phone is already rooted, give Root Index access in your root manager " +
                            "(KernelSU: Superuser tab, Magisk: allow the prompt) and check again. " +
                            "Only report a failure if you tried to root this phone and it did not work.",
                        style = T.small,
                        modifier = Modifier.padding(20.dp)
                    )
                }
                if (!s.submitted) {
                    GhostButton("Report: persistent root failed", enabled = !s.submitting) { failure = RootType.PERSISTENT }
                    GhostButton("Report: temp root failed", enabled = !s.submitting) { failure = RootType.TEMP }
                }
            }
            Panel {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (d.note.isNotBlank()) Text(d.note, style = T.body)
                    Text(
                        if (showRaw) "Hide raw output" else "Show raw output",
                        style = T.body.copy(color = C.ok),
                        modifier = Modifier.fillMaxWidth().clickable { showRaw = !showRaw }.padding(vertical = 6.dp)
                    )
                    if (showRaw) SelectionContainer { Text(vm.rawReport(), style = T.mono) }
                }
            }
        }
        s.message?.let { Text(it, style = T.body) }
        Spacer(Modifier.height(8.dp))
    }

    failure?.let { type ->
        ConfirmDialog(
            title = "Report a failed ${type.key} root?",
            text = SENT_TEXT + " Reports are kept permanently.",
            confirm = "Send",
            dismiss = "Cancel",
            onConfirm = { failure = null; vm.reportFailure(type) },
            onDismiss = { failure = null },
            onClose = { failure = null }
        )
    }

    if (s.askShare) {
        ConfirmDialog(
            title = "Share root results automatically?",
            text = "$SENT_TEXT When a check proves root, it is saved without asking again. You can turn this off on the Device page.",
            confirm = "Allow",
            dismiss = "Not now",
            onConfirm = { vm.setSharing(true) },
            onDismiss = { vm.setSharing(false) },
            onClose = vm::closeShareDialog // tapping outside does not save a choice
        )
    }
}

const val SENT_TEXT = "The community database receives model, codename, Android version, security patch, " +
    "a hashed device ID and the raw check output including bootloader properties."

@Composable
private fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    dismiss: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onClose: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = C.solid,
        title = { Text(title, style = T.h2) },
        text = { Text(text, style = T.small) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, style = T.body.copy(color = C.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismiss, style = T.body.copy(color = C.muted)) } }
    )
}
