package com.rootindex.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.rootindex.app.MainViewModel
import com.rootindex.app.R
import com.rootindex.app.data.device.Verdict
import com.rootindex.app.data.model.RootType

private data class Confirm(val title: String, val failureOf: RootType?)

@Composable
fun CheckScreen(vm: MainViewModel) {
    val s = vm.ui
    val fp = s.fp
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    var showRaw by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Root Index", style = T.small)
        Column {
            Text("${fp.brandName} ${fp.model}", style = T.title)
            Text(fp.device, style = T.mono)
        }

        Section("This phone")
        Panel {
            KeyValue("Hardware", fp.hardware)
            Hairline()
            KeyValue("Android", "SDK ${fp.sdkInt}")
            Hairline()
            KeyValue("Security patch", fp.securityPatch)
            Hairline()
            BootRow(s.boot?.state)
            if (s.passive.any) {
                Hairline()
                KeyValue(
                    "Hints",
                    listOfNotNull(
                        s.passive.managerApps.takeIf { it.isNotEmpty() }?.joinToString(", "),
                        "su binary".takeIf { s.passive.suBinaries.isNotEmpty() },
                        "test-keys".takeIf { s.passive.testKeys }
                    ).joinToString(", ")
                )
            }
        }

        Section("Community results for this model")
        if (s.loading) Text("Loading...", style = T.small)
        s.communityError?.let {
            Text("Database error: $it", style = T.small.copy(color = C.bad))
            GhostButton("Retry", onClick = vm::refreshCommunity)
        }
        ModelPanel(s.buckets, fp.securityPatch)

        Section("Check this phone")
        PrimaryButton(
            if (s.verifying) "Waiting for root access..." else "Run root check",
            R.drawable.ic_terminal,
            enabled = !s.verifying,
            onClick = { showRaw = false; vm.verify() }
        )

        s.decision?.let { d ->
            val accent = when (d.verdict) {
                Verdict.PERSISTENT, Verdict.TEMP -> C.ok
                Verdict.AMBIGUOUS -> C.warn
                Verdict.NO_ROOT -> C.muted
            }
            val shape = RoundedCornerShape(14.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .clip(shape)
                    .background(C.surface)
                    .border(1.dp, C.outline, shape)
            ) {
                Box(Modifier.width(4.dp).fillMaxHeight().background(accent))
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        when (d.verdict) {
                            Verdict.NO_ROOT -> "No root access"
                            Verdict.PERSISTENT -> "Persistent root"
                            Verdict.TEMP -> "Temp root"
                            Verdict.AMBIGUOUS -> "Root found, type not proven"
                        },
                        style = T.h2
                    )
                    if (d.note.isNotBlank()) Text(d.note, style = T.body)
                    if (d.evidence.isNotBlank()) Text("Evidence: ${d.evidence}", style = T.small)

                    if (d.verdict == Verdict.NO_ROOT) {
                        Text(
                            "If this phone is already rooted, give Root Index access in your root manager " +
                                "(KernelSU: Superuser tab, Magisk: allow the prompt) and run the check again. " +
                                "Only report a failure if you tried to root this phone and it did not work.",
                            style = T.small
                        )
                    }

                    Text(
                        if (showRaw) "Hide raw output" else "Show raw output",
                        style = T.small.copy(color = C.accent),
                        modifier = Modifier.clickable { showRaw = !showRaw }
                    )
                    if (showRaw) {
                        SelectionContainer { Text(vm.rawReport(), style = T.mono) }
                    }

                    if ((d.verdict == Verdict.PERSISTENT || d.verdict == Verdict.TEMP) && !s.submitted) {
                        val label = if (d.verdict == Verdict.PERSISTENT) "persistent" else "temp"
                        PrimaryButton("Share $label result", R.drawable.ic_upload, enabled = !s.submitting) {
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
    }

    confirm?.let { c ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            containerColor = C.surface2,
            title = { Text(c.title, style = T.h2) },
            text = {
                Text(
                    "This is sent to the community database: model, codename, Android version, security patch, " +
                        "bootloader state, a hashed device ID and the raw check output (see Show raw output). " +
                        "Reports are kept permanently.",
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
