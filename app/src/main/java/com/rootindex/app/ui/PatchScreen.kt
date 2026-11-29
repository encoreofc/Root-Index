package com.rootindex.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rootindex.app.BootPhase
import com.rootindex.app.ConnectStatus
import com.rootindex.app.MainViewModel
import com.rootindex.app.PatchPhase
import com.rootindex.app.PatchState
import com.rootindex.app.WizardStep

@Composable
fun PatchScreen(vm: MainViewModel, onBack: () -> Unit, onNext: () -> Unit) {
    val patch = vm.patch
    val boot = vm.bootImage
    val connected = vm.ui.status == ConnectStatus.CONNECTED
    val ready = boot.phase == BootPhase.DONE && boot.report?.usable == true
    val hostProblem = remember { vm.patchHostProblem() }

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.savePatchedCopy(uri)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        BackButton(onBack)
        StepIndicator(WizardStep.PATCH)
        ScreenTitle("Patch", subtitleFor(patch.phase))

        when (patch.phase) {
            PatchPhase.IDLE, PatchPhase.FAILED -> {
                if (patch.phase == PatchPhase.FAILED) {
                    ProblemCard("Patching did not finish", listOfNotNull(patch.failure), null)
                    LogToggle(patch.log)
                }
                if (hostProblem != null) ProblemCard("This phone cannot patch", listOf(hostProblem), null)

                Panel {
                    InfoLine(I.Info, "For 64-bit ARM (arm64) target phones only. Check your target phone before you continue.")
                    Hairline()
                    InfoLine(I.Chip, "The image is patched on this phone. Nothing is written to the target phone yet.")
                }

                Section("Target phone settings")
                Panel {
                    Option(
                        "Keep verified boot", "Leave on for Android 10 and newer.", patch.keepVerity
                    ) { vm.setPatchOptions(it, patch.keepForceEncrypt) }
                    Hairline()
                    Option(
                        "Keep forced encryption", "Leave on if the target phone's data is encrypted, as most are.",
                        patch.keepForceEncrypt
                    ) { vm.setPatchOptions(patch.keepVerity, it) }
                }

                PrimaryButton(
                    if (patch.phase == PatchPhase.FAILED) "Try again" else "Patch the image",
                    I.Chip,
                    enabled = ready && connected && hostProblem == null
                ) { vm.startPatch() }

                val hint = when {
                    !ready -> "Get a checked boot image first."
                    !connected -> "Connect the target phone in fastboot mode to continue."
                    else -> null
                }
                if (hint != null) Centered(hint)
                // Recovery must stay reachable even when nothing has been patched in this session.
                if (ready) GhostButton("Put the stock image back") { onNext() }
            }

            PatchPhase.WORKING -> Panel {
                Column(
                    Modifier.fillMaxWidth().padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator(color = C.ink)
                    Text("Patching…", style = T.h2)
                    Text(patch.line.orEmpty(), style = T.mono, textAlign = TextAlign.Center)
                    Centered("Keep the app open and the cable connected.")
                }
            }

            PatchPhase.DONE -> {
                DoneCard()
                if (patch.warning != null) Panel(tint = C.mixed) { InfoLine(I.Info, patch.warning) }
                Panel {
                    InfoRow(I.Chip, "Made for", patch.partition.orEmpty())
                    Hairline()
                    InfoRow(I.Tag, "SHA-256", patch.sha256.orEmpty().take(16) + "…")
                }
                PrimaryButton("Continue to flash", I.Upload) { onNext() }
                GhostButton("Save a copy of the patched image") {
                    saver.launch("patched_${patch.partition ?: "boot"}.img")
                }
                if (patch.saveMessage != null) Centered(patch.saveMessage)
                LogToggle(patch.log)
                GhostButton("Patch again", enabled = ready && connected) { vm.startPatch() }
            }
        }
    }
}

private fun subtitleFor(phase: PatchPhase): String = when (phase) {
    PatchPhase.IDLE -> "Prepare the image for root"
    PatchPhase.WORKING -> "Working"
    PatchPhase.DONE -> "Patched"
    PatchPhase.FAILED -> "It did not work"
}

@Composable
private fun Option(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = T.body)
            Text(detail, style = T.small)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun DoneCard() {
    Panel(tint = C.ok) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            IconBadge(I.Check, tint = C.ok)
            Text("Image patched", style = T.h2)
            Text("The target phone has not been changed yet. Flashing is the next stage.", style = T.small)
        }
    }
}

@Composable
private fun LogToggle(log: String?) {
    if (log.isNullOrBlank()) return
    var open by remember(log) { mutableStateOf(false) }
    GhostButton(if (open) "Hide details" else "Show details") { open = !open }
    if (open) Panel { Text(log, style = T.mono, modifier = Modifier.padding(18.dp)) }
}

@Composable
internal fun Centered(text: String) {
    Text(text, style = T.small, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
}
