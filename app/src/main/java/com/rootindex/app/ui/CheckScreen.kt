package com.rootindex.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.rootindex.app.MainViewModel
import com.rootindex.app.UiState
import com.rootindex.app.data.device.BootState
import com.rootindex.app.data.device.Decision
import com.rootindex.app.data.device.Verdict
import com.rootindex.app.data.model.RootType

private data class Confirm(val title: String, val failureOf: RootType?)

private data class Check(val mark: Mark, val title: String, val detail: String)

/** Anything not proven by the scan stays UNKNOWN (yellow). */
private fun checks(s: UiState): List<Check> {
    val probe = if (s.verifying) null else s.probe
    val verdict = if (s.verifying) null else s.decision?.verdict

    val root = when {
        probe == null -> Check(Mark.UNKNOWN, "Root access", "Not checked yet")
        probe.granted -> Check(Mark.YES, "Root access", "su returned uid=0")
        else -> Check(Mark.NO, "Root access", "Not granted to this app")
    }
    val boot = when (s.boot?.state) {
        BootState.UNLOCKED -> Check(Mark.YES, "Bootloader unlocked", "System reports unlocked")
        BootState.LOCKED -> Check(Mark.NO, "Bootloader unlocked", "System reports locked")
        BootState.UNKNOWN -> Check(Mark.UNKNOWN, "Bootloader unlocked", "Missing or conflicting data")
        null -> Check(Mark.UNKNOWN, "Bootloader unlocked", "Reading")
    }
    val files = when {
        probe == null || !probe.granted -> Check(Mark.UNKNOWN, "Root manager files", "Needs root access to read")
        probe.footprint.isNotEmpty() -> Check(Mark.YES, "Root manager files", "Magisk, KernelSU or APatch traces found")
        else -> Check(Mark.NO, "Root manager files", "No traces found")
    }
    fun type(title: String, wanted: Verdict) = when (verdict) {
        wanted -> Check(Mark.YES, title, "Active on this phone")
        Verdict.PERSISTENT, Verdict.TEMP -> Check(Mark.NO, title, "A different root type was detected")
        Verdict.AMBIGUOUS -> Check(Mark.UNKNOWN, title, "Not proven, reboot test needed")
        else -> Check(Mark.UNKNOWN, title, "Cannot tell without root access")
    }
    return listOf(root, boot, files, type("Persistent root", Verdict.PERSISTENT), type("Temp root", Verdict.TEMP))
}

@Composable
private fun StatusCard(verifying: Boolean, decision: Decision?) {
    val d = if (verifying) null else decision
    val color: Color
    val mark: Mark
    val title: String
    val text: String
    when (d?.verdict) {
        null -> {
            color = C.heroIdle; mark = Mark.UNKNOWN
            title = if (verifying) "Checking..." else "Not checked"
            text = if (verifying) "Allow the request in your root manager" else "Tap CHECK to test this phone"
        }
        Verdict.PERSISTENT -> {
            color = C.heroOk; mark = Mark.YES; title = "Persistent root"; text = "Survives a reboot"
        }
        Verdict.TEMP -> {
            color = C.heroOk; mark = Mark.YES; title = "Temp root"; text = "Gone after a reboot"
        }
        Verdict.AMBIGUOUS -> {
            color = C.heroWarn; mark = Mark.UNKNOWN; title = "Root found"; text = "Type not proven"
        }
        Verdict.NO_ROOT -> {
            color = C.heroBad; mark = Mark.NO; title = "No root access"; text = "This app did not receive root"
        }
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(color).padding(22.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StatusMark(mark, 56.dp)
        Spacer(Modifier.width(18.dp))
        Column {
            Text(title, style = T.hero)
            Text(text, style = T.small.copy(color = C.text.copy(alpha = 0.82f)))
        }
    }
}

@Composable
fun CheckScreen(vm: MainViewModel, onOpenDevice: () -> Unit) {
    val s = vm.ui
    val fp = s.fp
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    var showRaw by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenTitle("Root Index", "Community root compatibility")
        StatusCard(s.verifying, s.decision)

        Panel {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onOpenDevice).padding(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(I.DeviceArt, contentDescription = null, modifier = Modifier.size(width = 60.dp, height = 93.dp))
                Spacer(Modifier.width(20.dp))
                Column(Modifier.weight(1f)) {
                    Text("${fp.brandName} ${fp.model}", style = T.hero)
                    Text(fp.device, style = T.mono)
                    Spacer(Modifier.height(8.dp))
                    Text("Android SDK ${fp.sdkInt}", style = T.small)
                    Text("Patch ${fp.securityPatch.ifBlank { "unknown" }}", style = T.small)
                }
                Ico(I.Chevron, C.muted, 22.dp)
            }
        }

        Section("ROOT CHECK")
        checks(s).forEach { CheckRow(it.mark, it.title, it.detail) }

        PrimaryButton("CHECK", I.Shield, busy = s.verifying) { showRaw = false; vm.verify() }

        val d = s.decision
        if (d != null && !s.verifying) {
            Panel {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (d.note.isNotBlank()) Text(d.note, style = T.body)
                    if (d.evidence.isNotBlank()) Text("Evidence: ${d.evidence}", style = T.small)
                    if (d.verdict == Verdict.NO_ROOT) {
                        Text(
                            "If this phone is already rooted, give Root Index access in your root manager " +
                                "(KernelSU: Superuser tab, Magisk: allow the prompt) and check again. " +
                                "Only report a failure if you tried to root this phone and it did not work.",
                            style = T.small
                        )
                    }
                    Text(
                        if (showRaw) "Hide raw output" else "Show raw output",
                        style = T.body.copy(color = C.accent),
                        modifier = Modifier.clickable { showRaw = !showRaw }.padding(vertical = 4.dp)
                    )
                    if (showRaw) SelectionContainer { Text(vm.rawReport(), style = T.mono) }

                    if ((d.verdict == Verdict.PERSISTENT || d.verdict == Verdict.TEMP) && !s.submitted) {
                        val label = if (d.verdict == Verdict.PERSISTENT) "persistent" else "temp"
                        PrimaryButton("Share $label result", I.Upload, busy = s.submitting) {
                            confirm = Confirm("Send this result?", null)
                        }
                    }
                    if (d.verdict == Verdict.NO_ROOT && !s.submitted) {
                        GhostButton("Report: persistent root failed", enabled = !s.submitting) {
                            confirm = Confirm("Report a failed persistent root?", RootType.PERSISTENT)
                        }
                        GhostButton("Report: temp root failed", enabled = !s.submitting) {
                            confirm = Confirm("Report a failed temp root?", RootType.TEMP)
                        }
                    }
                }
            }
        }
        s.message?.let { Text(it, style = T.body) }

        Section("COMMUNITY RESULTS FOR THIS MODEL")
        if (s.loading) Text("Loading...", style = T.small)
        s.communityError?.let {
            Text("Database error: $it", style = T.small.copy(color = C.bad))
            GhostButton("Retry", onClick = vm::refreshCommunity)
        }
        if (!s.loading && s.communityError == null) ModelPanels(s.buckets, fp.securityPatch)
        Spacer(Modifier.height(8.dp))
    }

    confirm?.let { c ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            containerColor = C.surfaceSolid,
            title = { Text(c.title, style = T.h2) },
            text = {
                Text(
                    "This is sent to the community database: model, codename, Android version, security patch, " +
                        "a hashed device ID and the raw check output including bootloader properties " +
                        "(see Show raw output). Reports are kept permanently.",
                    style = T.body
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    if (c.failureOf != null) vm.reportFailure(c.failureOf) else vm.submitProof()
                }) { Text("Send", style = T.body.copy(color = C.accent)) }
            },
            dismissButton = {
                TextButton(onClick = { confirm = null }) { Text("Cancel", style = T.body.copy(color = C.muted)) }
            }
        )
    }
}
