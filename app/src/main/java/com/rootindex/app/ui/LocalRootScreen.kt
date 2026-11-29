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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.rootindex.app.LocalPhase
import com.rootindex.app.MainViewModel

/**
 * Roots this same phone using root it already has (temporary root, KernelSU or Magisk), with no
 * cable, no second phone and no fastboot. Reached from the Home tab as an alternative to the cable
 * flow, for a phone that already answers a root request.
 */
@Composable
fun LocalRootScreen(vm: MainViewModel, onBack: () -> Unit) {
    val local = vm.local
    var confirmFlash by remember { mutableStateOf(false) }

    val backupSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.saveLocalBackupCopy(uri)
    }
    val patchedSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.saveLocalPatchedCopy(uri)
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
                    Text("This skips the bootloader check", style = T.h2)
                    Text(
                        "The cable flow only ever writes after this phone's own bootloader confirms it is " +
                            "unlocked. Here that cannot be checked: a locked bootloader can still grant root " +
                            "through a kernel issue, and Verified Boot judges the result on its own terms after " +
                            "a restart. A checked backup is required below for exactly this reason.",
                        style = T.small
                    )
                }
            }
        }

        when (local.phase) {
            LocalPhase.IDLE -> {
                Panel {
                    InfoLine(
                        I.Info,
                        "Uses root this phone already has (temporary root, KernelSU or Magisk). No cable or second phone needed."
                    )
                    Hairline()
                    InfoLine(I.Chip, "Reads the stock partition, patches it on this phone, then writes it back.")
                }
                PrimaryButton("Check for root", I.Terminal) { vm.checkLocalRoot() }
            }

            LocalPhase.CHECKING -> BusyCard(local.line ?: "Working")

            LocalPhase.NO_ROOT -> {
                ProblemCard("No root access", listOfNotNull(local.failure), null)
                PrimaryButton("Try again", I.Terminal) { vm.checkLocalRoot() }
            }

            LocalPhase.READY -> {
                local.target?.let { target ->
                    Panel {
                        InfoRow(I.Chip, "Partition", target.partition)
                        Hairline()
                        InfoRow(I.Database, "Size", target.size?.let { "${it / 1024 / 1024} MB" } ?: "Unknown")
                    }
                }
                PrimaryButton("Back up this partition", I.Shield) { vm.backupLocalBoot() }
                Centered("Required before patching. It is the way back if a write goes wrong.")
            }

            LocalPhase.BACKING_UP -> BusyCard(local.line ?: "Reading")

            LocalPhase.BACKED_UP -> {
                Panel(tint = C.ok) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconBadge(I.Check, tint = C.ok)
                        Text("Backup read and checked", style = T.h2)
                        Text("Keep a copy somewhere else too, in case this app's storage is ever cleared.", style = T.small)
                    }
                }
                GhostButton("Save a copy of the backup") {
                    backupSaver.launch("stock_${local.target?.partition ?: "boot"}.img")
                }
                if (local.saveMessage != null) Centered(local.saveMessage)

                Section("Patch settings")
                Panel {
                    LocalOption("Keep verified boot", "Leave on for Android 10 and newer.", local.keepVerity) {
                        vm.setLocalPatchOptions(it, local.keepForceEncrypt)
                    }
                    Hairline()
                    LocalOption(
                        "Keep forced encryption", "Leave on if this phone's data is encrypted, as most are.",
                        local.keepForceEncrypt
                    ) { vm.setLocalPatchOptions(local.keepVerity, it) }
                }
                PrimaryButton("Patch the backup", I.Chip) { vm.startLocalPatch() }
            }

            LocalPhase.PATCHING -> BusyCard(local.line ?: "Patching\u2026")

            LocalPhase.PATCHED -> {
                Panel(tint = C.ok) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconBadge(I.Check, tint = C.ok)
                        Text("Image patched", style = T.h2)
                        Text("Nothing on this phone has changed yet. Writing it is the next step.", style = T.small)
                    }
                }
                GhostButton("Save a copy of the patched image") {
                    patchedSaver.launch("patched_${local.target?.partition ?: "boot"}.img")
                }
                if (local.saveMessage != null) Centered(local.saveMessage)
                LogToggle(local.log)
                PrimaryButton("Write it to this phone", I.Upload) { confirmFlash = true }
                GhostButton("Patch again") { vm.startLocalPatch() }
            }

            LocalPhase.FLASHING -> BusyCard(local.line ?: "Writing\u2026", note = "Do not close the app or let the phone sleep.")

            LocalPhase.DONE -> {
                Panel(tint = C.ok) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconBadge(I.Check, tint = C.ok)
                        Text("Written and confirmed", style = T.h2)
                        Text("The partition was read back and matches what was patched. Restart to finish.", style = T.small)
                    }
                }
                PrimaryButton("Restart this phone", I.Usb) { vm.rebootLocalDevice() }
                if (local.rebootMessage != null) Centered(local.rebootMessage)
                Centered("After it starts, reopen the app and check for root again to confirm it worked.")
            }

            LocalPhase.FAILED -> {
                ProblemCard("It did not work", listOfNotNull(local.failure), local.detail)
                LogToggle(local.log)
                when {
                    local.target == null -> PrimaryButton("Check for root", I.Terminal) { vm.checkLocalRoot() }
                    local.patchedFile != null -> PrimaryButton("Try writing again", I.Upload) { vm.startLocalFlash() }
                    local.backupFile != null -> PrimaryButton("Try patching again", I.Chip) { vm.startLocalPatch() }
                    else -> PrimaryButton("Try the backup again", I.Shield) { vm.backupLocalBoot() }
                }
            }
        }

        if (local.phase in setOf(
                LocalPhase.NO_ROOT, LocalPhase.READY, LocalPhase.BACKED_UP,
                LocalPhase.PATCHED, LocalPhase.DONE, LocalPhase.FAILED
            )
        ) {
            GhostButton("Start over") { vm.resetLocalRoot() }
        }
    }

    if (confirmFlash) {
        AlertDialog(
            onDismissRequest = { confirmFlash = false },
            containerColor = C.solid,
            title = { Text("Write the patched image now?", style = T.h2) },
            text = {
                Text(
                    "This overwrites ${local.target?.partition ?: "the partition"} on this phone right now, with " +
                        "no bootloader-unlock safety net behind it. Make sure the backup above is saved somewhere safe.",
                    style = T.small
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmFlash = false
                    vm.startLocalFlash()
                }) {
                    Text("Write", style = T.body.copy(color = C.bad, fontWeight = FontWeight.SemiBold))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmFlash = false }) { Text("Cancel", style = T.body) }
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
private fun LogToggle(log: String?) {
    if (log.isNullOrBlank()) return
    var open by remember(log) { mutableStateOf(false) }
    GhostButton(if (open) "Hide details" else "Show details") { open = !open }
    if (open) Panel { Text(log, style = T.mono, modifier = Modifier.padding(18.dp)) }
}
