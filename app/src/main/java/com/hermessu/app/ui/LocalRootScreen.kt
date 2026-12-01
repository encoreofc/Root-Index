package com.hermessu.app.ui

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hermessu.app.LocalPhase
import com.hermessu.app.MainViewModel

/**
 * Roots this same phone using root it already has (temporary root, KernelSU or Magisk), with no
 * cable, no second phone and no fastboot. Reached from the Home tab as an alternative to the cable
 * flow, for a phone that already answers a root request.
 */
@Composable
fun LocalRootScreen(vm: MainViewModel, onBack: () -> Unit) {
    val local = vm.onDevice.local
    var confirmFlash by remember { mutableStateOf(false) }

    val backupSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.onDevice.saveLocalBackupCopy(uri)
    }
    val patchedSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.onDevice.saveLocalPatchedCopy(uri)
    }

    val busy = local.phase == LocalPhase.CHECKING || local.phase == LocalPhase.BACKING_UP ||
        local.phase == LocalPhase.PATCHING || local.phase == LocalPhase.FLASHING

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        BackButton(onBack)
        ScreenTitle("Root this phone", subtitleFor(local.phase))

        if (!busy && local.phase != LocalPhase.DONE) {
            Panel(tint = C.mixed) {
                Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconBadge(I.Shield, tint = C.mixed)
                    Text("Bootloader not checked", style = T.h2)
                    Text("A backup is required first.", style = T.small)
                }
            }
        }

        when (local.phase) {
            LocalPhase.IDLE -> {
                PrimaryButton("Check for root", I.Terminal) { vm.onDevice.checkLocalRoot() }
            }

            LocalPhase.CHECKING -> BusyCard(local.line ?: "Working")

            LocalPhase.NO_ROOT -> {
                ProblemCard("No root access", listOfNotNull(local.failure), null)
                PrimaryButton("Try again", I.Terminal) { vm.onDevice.checkLocalRoot() }
            }

            LocalPhase.READY -> {
                local.target?.let { target ->
                    Panel {
                        InfoRow(I.Chip, "Partition", target.partition)
                        Hairline()
                        InfoRow(I.Database, "Size", target.size?.let { "${it / 1024 / 1024} MB" } ?: "Unknown")
                    }
                }
                PrimaryButton("Back up this partition", I.Shield) { vm.onDevice.backupLocalBoot() }
            }

            LocalPhase.BACKING_UP -> BusyCard(local.line ?: "Reading")

            LocalPhase.BACKED_UP -> {
                Panel(tint = C.ok) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconBadge(I.Check, tint = C.ok)
                        Text("Backup read and checked", style = T.h2)
                        if (local.note != null) Text(local.note, style = T.small)
                    }
                }
                GhostButton("Save a copy of the backup") {
                    backupSaver.launch("stock_${local.target?.partition ?: "boot"}.img")
                }
                if (local.saveMessage != null) Centered(local.saveMessage)

                Section("Patch settings")
                Panel {
                    LocalOption("Keep verified boot", "Android 10+", local.keepVerity) {
                        vm.onDevice.setLocalPatchOptions(it, local.keepForceEncrypt)
                    }
                    Hairline()
                    LocalOption(
                        "Keep forced encryption", "Encrypted phones",
                        local.keepForceEncrypt
                    ) { vm.onDevice.setLocalPatchOptions(local.keepVerity, it) }
                }
                PrimaryButton("Patch the backup", I.Chip) { vm.onDevice.startLocalPatch() }
            }

            LocalPhase.PATCHING -> BusyCard(local.line ?: "Patching\u2026")

            LocalPhase.PATCHED -> {
                Panel(tint = C.ok) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconBadge(I.Check, tint = C.ok)
                        Text("Image patched", style = T.h2)
                    }
                }
                GhostButton("Save a copy of the patched image") {
                    patchedSaver.launch("patched_${local.target?.partition ?: "boot"}.img")
                }
                if (local.saveMessage != null) Centered(local.saveMessage)
                LogToggle(local.log)
                PrimaryButton("Write it to this phone", I.Upload) { confirmFlash = true }
                GhostButton("Patch again") { vm.onDevice.startLocalPatch() }
            }

            LocalPhase.FLASHING -> BusyCard(local.line ?: "Writing\u2026", note = "Keep the app open")

            LocalPhase.DONE -> {
                Panel(tint = C.ok) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconBadge(I.Check, tint = C.ok)
                        Text("Written and confirmed", style = T.h2)
                    }
                }
                PrimaryButton("Restart this phone", I.Usb) { vm.onDevice.rebootLocalDevice() }
                if (local.rebootMessage != null) Centered(local.rebootMessage)
            }

            LocalPhase.FAILED -> {
                ProblemCard("It did not work", listOfNotNull(local.failure), local.detail)
                LogToggle(local.log)
                when {
                    local.target == null -> PrimaryButton("Check for root", I.Terminal) { vm.onDevice.checkLocalRoot() }
                    local.patchedFile != null -> PrimaryButton("Try writing again", I.Upload) { vm.onDevice.startLocalFlash() }
                    local.backupFile != null -> PrimaryButton("Try patching again", I.Chip) { vm.onDevice.startLocalPatch() }
                    else -> PrimaryButton("Try the backup again", I.Shield) { vm.onDevice.backupLocalBoot() }
                }
            }
        }

        if (local.phase in setOf(
                LocalPhase.NO_ROOT, LocalPhase.READY, LocalPhase.BACKED_UP,
                LocalPhase.PATCHED, LocalPhase.DONE, LocalPhase.FAILED
            )
        ) {
            GhostButton("Start over") { vm.onDevice.resetLocalRoot() }
        }
    }

    if (confirmFlash) {
        AlertDialog(
            onDismissRequest = { confirmFlash = false },
            containerColor = C.solid,
            title = { Text("Write the patched image now?", style = T.h2) },
            text = {
                Text(
                    "Overwrites ${local.target?.partition ?: "the partition"} on this phone.",
                    style = T.small
                )
            },
            confirmButton = {
                SoftTextButton(onClick = {
                    confirmFlash = false
                    vm.onDevice.startLocalFlash()
                }) {
                    Text("Write", style = T.body.copy(color = C.bad, fontWeight = FontWeight.SemiBold))
                }
            },
            dismissButton = {
                SoftTextButton(onClick = { confirmFlash = false }) { Text("Cancel", style = T.body) }
            }
        )
    }
}

private fun subtitleFor(phase: LocalPhase): String = when (phase) {
    LocalPhase.IDLE -> "Using root this phone already has"
    LocalPhase.CHECKING -> "Checking"
    LocalPhase.NO_ROOT -> "No root access"
    LocalPhase.READY -> "Root works"
    LocalPhase.BACKING_UP -> "Reading"
    LocalPhase.BACKED_UP -> "Backed up"
    LocalPhase.PATCHING -> "Patching"
    LocalPhase.PATCHED -> "Patched"
    LocalPhase.FLASHING -> "Writing"
    LocalPhase.DONE -> "Done"
    LocalPhase.FAILED -> "It did not work"
}

@Composable
private fun BusyCard(line: String, note: String? = null) {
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

@Composable
private fun LocalOption(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .softToggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = T.body)
            Text(detail, style = T.small)
        }
        Spacer(Modifier.width(12.dp))
        SoftSwitch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun LogToggle(log: String?) {
    if (log.isNullOrBlank()) return
    var open by remember(log) { mutableStateOf(false) }
    GhostButton(if (open) "Hide details" else "Show details") { open = !open }
    if (open) Panel { Text(log, style = T.mono, modifier = Modifier.padding(18.dp)) }
}
