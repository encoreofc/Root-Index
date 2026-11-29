package com.rootindex.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rootindex.app.ConnectStatus
import com.rootindex.app.DeviceInfo
import com.rootindex.app.MainViewModel
import com.rootindex.app.UnlockPhase
import com.rootindex.app.WizardStep

@Composable
fun UnlockScreen(vm: MainViewModel, onBack: () -> Unit, onNext: () -> Unit = {}) {
    val ui = vm.ui
    val unlock = vm.unlock
    var confirming by remember { mutableStateOf(false) }

    // Ask the phone whether OEM unlocking is on as soon as it is connected.
    LaunchedEffect(ui.status) {
        if (ui.status == ConnectStatus.CONNECTED) vm.checkUnlockReadiness()
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        BackButton(onBack)
        StepIndicator(WizardStep.UNLOCK)
        ScreenTitle("Unlock bootloader", subtitleFor(unlock.phase))

        when (unlock.phase) {
            UnlockPhase.IDLE, UnlockPhase.FAILED -> {
                if (unlock.phase == UnlockPhase.FAILED) {
                    FailureCard(unlock.failure ?: "The unlock did not go through.", unlock.reply)
                }
                if (ui.status == ConnectStatus.CONNECTED) {
                    ui.device?.let { TargetCard(it) }
                    CheckRow(
                        mark = when (unlock.oemUnlock) {
                            true -> Mark.YES
                            false -> Mark.NO
                            null -> Mark.UNKNOWN
                        },
                        title = "OEM unlocking",
                        detail = when (unlock.oemUnlock) {
                            true -> "The phone allows unlocking."
                            false -> "Turn it on in Settings > Developer options, then boot into fastboot again."
                            null -> "The phone did not say. The unlock may still work."
                        }
                    )
                }

                Section("Before you begin")
                Panel {
                    NoteRow(I.Shield, "Back up the target phone. Unlocking erases all of its data.")
                    Hairline()
                    NoteRow(I.Key, "Turn on OEM unlocking in Settings > Developer options on the target phone before booting it into fastboot.")
                    Hairline()
                    NoteRow(I.Bolt, "Some brands need approval or a code from the manufacturer before this works.")
                    Hairline()
                    NoteRow(I.Usb, "Keep the cable connected and the battery above half.")
                }

                PrimaryButton("Unlock bootloader", I.Unlock, enabled = ui.status == ConnectStatus.CONNECTED) {
                    confirming = true
                }
                if (ui.status != ConnectStatus.CONNECTED) {
                    Text(
                        "Connect the target phone in fastboot mode to continue.",
                        style = T.small,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            UnlockPhase.WAITING -> WaitingCard()

            UnlockPhase.AWAITING -> {
                AwaitingCard(unlock.note)
                GhostButton("Check lock state now") { vm.scan() }
                GhostButton("Start over") { vm.resetUnlock() }
            }

            UnlockPhase.UNLOCKED -> {
                UnlockedCard()
                PrimaryButton("Continue: boot image", I.Chip) { onNext() }
                GhostButton("Back to start") { onBack() }
            }
        }
    }

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            containerColor = C.solid,
            title = { Text("Erase all data and unlock?", style = T.h2) },
            text = {
                Text(
                    "This wipes everything on the target phone and cannot be undone. Make sure you have a backup.",
                    style = T.small
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    vm.startUnlock()
                }) {
                    Text("Unlock", style = T.body.copy(color = C.bad, fontWeight = FontWeight.SemiBold))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text("Cancel", style = T.body) }
            }
        )
    }
}

private fun subtitleFor(phase: UnlockPhase): String = when (phase) {
    UnlockPhase.IDLE -> "This erases the target phone"
    UnlockPhase.WAITING -> "Waiting for your confirmation"
    UnlockPhase.AWAITING -> "Waiting for the phone"
    UnlockPhase.UNLOCKED -> "Done"
    UnlockPhase.FAILED -> "It did not work"
}

@Composable
private fun TargetCard(device: DeviceInfo) {
    Panel {
        InfoRow(I.Phone, "Target phone", device.product ?: "Unknown")
        Hairline()
        InfoRow(
            if (device.isUnlocked == true) I.Unlock else I.Lock,
            "Bootloader lock",
            when (device.isUnlocked) {
                true -> "Unlocked"
                false -> "Locked"
                null -> "Unknown"
            }
        )
    }
}

@Composable
private fun NoteRow(icon: ImageVector, text: String) {
    Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon)
        Spacer(Modifier.width(16.dp))
        Text(text, style = T.small, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun FailureCard(reason: String, reply: String?) {
    Panel(tint = C.bad) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            IconBadge(I.Close, tint = C.bad)
            Text("Unlock failed", style = T.h2)
            Text(reason, style = T.small)
            if (!reply.isNullOrBlank()) Text(reply, style = T.mono)
        }
    }
}

@Composable
private fun WaitingCard() {
    Panel {
        Column(
            Modifier.fillMaxWidth().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            CircularProgressIndicator(color = C.ink)
            Text("Confirm on the target phone", style = T.h2, textAlign = TextAlign.Center)
            Text(
                "Follow the prompt on its screen. Usually the volume keys choose and the power button confirms. Keep the cable connected.",
                style = T.small,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun AwaitingCard(note: String?) {
    Panel {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            IconBadge(I.Usb)
            Text("Waiting for the phone", style = T.h2)
            Text(
                "After you confirm, the phone erases itself and restarts. If it starts into Android, power it off and boot it into fastboot again, then connect it. The lock state is checked as soon as it is back.",
                style = T.small
            )
            if (note != null) Text(note, style = T.small.copy(color = C.mixed))
        }
    }
}

@Composable
private fun UnlockedCard() {
    Panel(tint = C.ok) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            IconBadge(I.Unlock, tint = C.ok)
            Text("Bootloader unlocked", style = T.h2)
            Text("The target phone reports an unlocked bootloader. Next up is its boot image.", style = T.small)
        }
    }
}
