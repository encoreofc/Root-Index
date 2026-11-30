package com.hermessu.app.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hermessu.app.BootPhase
import com.hermessu.app.ConnectStatus
import com.hermessu.app.FlashKind
import com.hermessu.app.FlashPhase
import com.hermessu.app.MainViewModel
import com.hermessu.app.PatchPhase
import com.hermessu.app.VbmetaKind
import com.hermessu.app.VbmetaPhase
import com.hermessu.app.WizardStep
import java.util.Locale

@Composable
fun FlashScreen(vm: MainViewModel, onBack: () -> Unit, onNext: () -> Unit) {
    val flash = vm.flash
    val patch = vm.patch
    val boot = vm.bootImage
    val connected = vm.ui.status == ConnectStatus.CONNECTED
    val working = flash.phase == FlashPhase.WORKING || vm.vbmeta.phase == VbmetaPhase.WORKING
    val stockReady = boot.phase == BootPhase.DONE && boot.report?.usable == true && boot.target != null
    val patchedReady = stockReady && patch.phase == PatchPhase.DONE

    var haveBackup by rememberSaveable(boot.report?.sha256) { mutableStateOf(false) }
    var confirming by remember { mutableStateOf<FlashKind?>(null) }

    // Leaving the app or letting the screen sleep in the middle of a write is asking for trouble.
    val view = LocalView.current
    DisposableEffect(working) {
        view.keepScreenOn = working
        onDispose { view.keepScreenOn = false }
    }
    BackHandler(enabled = working) { }

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.saveBootImageCopy(uri)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!working) BackButton(onBack)
        StepIndicator(WizardStep.FLASH)
        ScreenTitle("Flash", subtitleFor(flash.phase))

        when (flash.phase) {
            FlashPhase.IDLE, FlashPhase.FAILED -> {
                if (flash.phase == FlashPhase.FAILED) {
                    val lines = listOfNotNull(
                        flash.failure,
                        if (flash.partlyWritten) {
                            "Do not restart. Flash again or restore the stock image."
                        } else null
                    )
                    ProblemCard("Flashing did not finish", lines, flash.reply)
                }
                Panel {
                    if (boot.target != null) {
                        InfoRow(I.Chip, "Partition", boot.target.partition)
                    }
                }

                if (stockReady) {
                    Section("Before you flash")
                    GhostButton("Save a copy of the stock image") {
                        saver.launch("stock_${boot.target?.partition ?: "boot"}.img")
                    }
                    if (boot.saveMessage != null) Centered(boot.saveMessage)
                    Panel {
                        Row(
                            Modifier.fillMaxWidth()
                                .softToggleable(value = haveBackup, role = Role.Checkbox, onValueChange = { haveBackup = it })
                                .padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = haveBackup, onCheckedChange = null)
                            Spacer(Modifier.width(14.dp))
                            Text(
                                "I have the stock image saved",
                                style = T.small, modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                if (patchedReady) {
                    PrimaryButton("Flash the patched image", I.Upload, enabled = connected && haveBackup) {
                        confirming = FlashKind.PATCHED
                    }
                }
                if (stockReady) {
                    GhostButton("Put the stock image back", enabled = connected) { confirming = FlashKind.STOCK }
                }
                val hint = when {
                    !stockReady -> "Get a checked boot image first."
                    !connected -> "Connect in fastboot mode"
                    !patchedReady -> "Patch the image to flash a patched one."
                    else -> null
                }
                if (hint != null) Centered(hint)
            }

            FlashPhase.WORKING -> Panel {
                Column(
                    Modifier.fillMaxWidth().padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(flash.stage ?: "Working", style = T.h2, textAlign = TextAlign.Center)
                    LinearProgressIndicator(
                        progress = {
                            if (flash.total > 0) (vm.flashSent.toFloat() / flash.total).coerceIn(0f, 1f) else 0f
                        },
                        modifier = Modifier.fillMaxWidth(),
                        color = C.ink,
                        trackColor = C.track
                    )
                    Text("${mb(vm.flashSent)} of ${mb(flash.total)} sent", style = T.small)
                    Centered("Do not unplug")
                }
            }

            FlashPhase.DONE -> {
                Panel(tint = C.ok) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconBadge(I.Check, tint = C.ok)
                        Text(
                            if (flash.kind == FlashKind.PATCHED) "Patched image written" else "Stock image restored",
                            style = T.h2
                        )
                        Text("The phone confirmed the write.", style = T.small)
                    }
                }
                PrimaryButton("Restart the phone", I.Usb, enabled = connected) { vm.rebootTarget() }
                if (flash.rebootMessage != null) Centered(flash.rebootMessage)
                if (flash.kind == FlashKind.PATCHED) GhostButton("Continue: verify root") { onNext() }
                GhostButton("Flash again") { vm.resetFlash() }
            }
        }

        if (!working) VbmetaSection(vm, connected)
    }

    confirming?.let { kind ->
        AlertDialog(
            onDismissRequest = { confirming = null },
            containerColor = C.solid,
            title = {
                Text(if (kind == FlashKind.PATCHED) "Flash the patched image?" else "Put the stock image back?", style = T.h2)
            },
            text = {
                Text(
                    "This overwrites ${(if (kind == FlashKind.PATCHED) patch.partition else boot.target?.partition) ?: "the partition"} " +
                        "on the target phone. A wrong image can stop it from starting.",
                    style = T.small
                )
            },
            confirmButton = {
                SoftTextButton(onClick = {
                    confirming = null
                    vm.startFlash(kind)
                }) {
                    Text("Flash", style = T.body.copy(color = C.bad, fontWeight = FontWeight.SemiBold))
                }
            },
            dismissButton = {
                SoftTextButton(onClick = { confirming = null }) { Text("Cancel", style = T.body) }
            }
        )
    }
}

/**
 * Optional: some phones only start with a modified boot image once verified boot is switched off in their
 * vbmeta partition. The person picks the vbmeta.img of the phone's own firmware; the stock file can be written
 * back from here too.
 */
@Composable
private fun VbmetaSection(vm: MainViewModel, connected: Boolean) {
    val state = vm.vbmeta
    val busy = state.phase == VbmetaPhase.WORKING
    val ready = state.stock != null && state.off != null
    var confirming by remember { mutableStateOf<VbmetaKind?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.pickVbmeta(uri)
    }

    Section("Verified boot (optional)")
    Panel {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Only if the phone does not start with the patched image. Choose vbmeta.img from the phone's own " +
                    "firmware. The phone may erase its data on the next start.",
                style = T.small
            )
            if (state.note != null) Text(state.note, style = T.small)
        }
    }

    when (state.phase) {
        VbmetaPhase.WORKING -> Panel {
            Column(
                Modifier.fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(state.stage ?: "Working", style = T.h2, textAlign = TextAlign.Center)
                Centered("Do not unplug")
            }
        }
        VbmetaPhase.DONE -> Panel(tint = C.ok) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IconBadge(I.Check, tint = C.ok)
                Text(
                    if (state.kind == VbmetaKind.DISABLE) "Verification switched off" else "Stock vbmeta written",
                    style = T.h2
                )
                Text("The phone confirmed the write.", style = T.small)
            }
        }
        VbmetaPhase.FAILED -> ProblemCard(
            "vbmeta was not written",
            listOfNotNull(
                state.failure,
                if (state.partlyWritten) "Do not restart. Write it again or put the stock vbmeta back." else null
            ),
            state.reply
        )
        else -> Unit
    }

    if (!busy) GhostButton("Choose vbmeta.img") { picker.launch(arrayOf("*/*")) }
    if (ready && !busy) {
        PrimaryButton("Turn verification off", I.Upload, enabled = connected) { confirming = VbmetaKind.DISABLE }
        GhostButton("Put the stock vbmeta back", enabled = connected) { confirming = VbmetaKind.STOCK }
    }

    confirming?.let { kind ->
        AlertDialog(
            onDismissRequest = { confirming = null },
            containerColor = C.solid,
            title = {
                Text(
                    if (kind == VbmetaKind.DISABLE) "Turn verification off?" else "Put the stock vbmeta back?",
                    style = T.h2
                )
            },
            text = {
                Text(
                    if (kind == VbmetaKind.DISABLE) {
                        "This overwrites vbmeta on the target phone. The phone may erase its data on the next start."
                    } else {
                        "This overwrites vbmeta on the target phone with the file you chose."
                    },
                    style = T.small
                )
            },
            confirmButton = {
                SoftTextButton(onClick = {
                    confirming = null
                    vm.startVbmeta(kind)
                }) {
                    Text("Flash", style = T.body.copy(color = C.bad, fontWeight = FontWeight.SemiBold))
                }
            },
            dismissButton = {
                SoftTextButton(onClick = { confirming = null }) { Text("Cancel", style = T.body) }
            }
        )
    }
}

private fun subtitleFor(phase: FlashPhase): String = when (phase) {
    FlashPhase.IDLE -> "Write the image to the target phone"
    FlashPhase.WORKING -> "Writing"
    FlashPhase.DONE -> "Done"
    FlashPhase.FAILED -> "It did not work"
}

private fun mb(bytes: Long): String = String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
