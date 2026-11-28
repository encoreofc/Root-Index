package com.rootindex.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rootindex.app.MainViewModel
import com.rootindex.app.data.device.BootState
import com.rootindex.app.data.device.Verdict
import com.rootindex.app.data.model.RootType

@Composable
fun HomeScreen(vm: MainViewModel, onBrowse: () -> Unit) {
    val s = vm.ui
    val fp = s.fp
    val persistent = s.buckets.firstOrNull { it.rootType == RootType.PERSISTENT.key }
    val tempHere = s.buckets.firstOrNull { it.rootType == RootType.TEMP.key && it.patch == fp.securityPatch }
    val tempOther = s.buckets.filter { it.rootType == RootType.TEMP.key && it.patch != fp.securityPatch }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Root Index", style = MaterialTheme.typography.headlineMedium)

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${fp.brandName} ${fp.model}", style = MaterialTheme.typography.titleMedium)
                KeyValue("Codename", fp.device)
                KeyValue("Chipset / hardware", fp.hardware)
                KeyValue("Android SDK", fp.sdkInt.toString())
                KeyValue("Security patch", fp.securityPatch)
                KeyValue(
                    "Bootloader",
                    when (s.boot?.state) {
                        BootState.LOCKED -> "Locked"
                        BootState.UNLOCKED -> "Unlocked"
                        BootState.UNKNOWN -> "Unknown"
                        null -> "Reading..."
                    }
                )
                if (s.passive.any) {
                    Text(
                        "Hints (not proof): " + listOfNotNull(
                            s.passive.managerApps.takeIf { it.isNotEmpty() }?.joinToString(", "),
                            "su binary".takeIf { s.passive.suBinaries.isNotEmpty() },
                            "test-keys build".takeIf { s.passive.testKeys }
                        ).joinToString("; "),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        Text("Community data for this model", style = MaterialTheme.typography.titleSmall)
        if (s.loading) Text("Loading...", style = MaterialTheme.typography.bodySmall)
        s.communityError?.let {
            Text("Database error: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = vm::refreshCommunity) { Text("Retry") }
        }
        BucketCard("Persistent root", "Bootloader unlock + flash. Survives reboot.", persistent)
        BucketCard("Temp root", "Exploit based. Patch ${fp.securityPatch.ifBlank { "unknown" }}", tempHere)
        if (tempOther.isNotEmpty()) {
            Text("Temp root on other patches", style = MaterialTheme.typography.titleSmall)
            tempOther.sortedByDescending { it.patch }.forEach { BucketCard("Patch ${it.patch}", null, it) }
        }

        Text("Check this phone", style = MaterialTheme.typography.titleSmall)
        Button(onClick = vm::verify, enabled = !s.verifying, modifier = Modifier.fillMaxWidth()) {
            Text(if (s.verifying) "Waiting for root manager..." else "Verify root (su)")
        }

        s.decision?.let { d ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        when (d.verdict) {
                            Verdict.NO_ROOT -> "No root access"
                            Verdict.PERSISTENT -> "Persistent root confirmed"
                            Verdict.TEMP -> "Temp root confirmed"
                            Verdict.AMBIGUOUS -> "Rooted, type not proven"
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (d.note.isNotBlank()) Text(d.note, style = MaterialTheme.typography.bodyMedium)
                    if (d.evidence.isNotBlank()) Text("Evidence: ${d.evidence}", style = MaterialTheme.typography.bodySmall)

                    if ((d.verdict == Verdict.PERSISTENT || d.verdict == Verdict.TEMP) && !s.submitted) {
                        Button(onClick = vm::submitProof, enabled = !s.submitting, modifier = Modifier.fillMaxWidth()) {
                            Text("Submit proof to Root Index")
                        }
                    }
                    if (d.verdict == Verdict.NO_ROOT && !s.submitted) {
                        Text("Tried rooting this phone and it did not work? Report it, failures count too.", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = { vm.reportFailure(RootType.PERSISTENT) }, enabled = !s.submitting, modifier = Modifier.fillMaxWidth()) {
                            Text("Persistent root failed")
                        }
                        OutlinedButton(onClick = { vm.reportFailure(RootType.TEMP) }, enabled = !s.submitting, modifier = Modifier.fillMaxWidth()) {
                            Text("Temp root failed")
                        }
                    }
                }
            }
        }
        s.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

        OutlinedButton(onClick = onBrowse, modifier = Modifier.fillMaxWidth()) { Text("Browse all phones") }
    }
}
