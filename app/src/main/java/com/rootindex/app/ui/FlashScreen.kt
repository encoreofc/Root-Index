package com.rootindex.app.ui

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
import androidx.compose.material3.TextButton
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
import com.rootindex.app.BootPhase
import com.rootindex.app.ConnectStatus
import com.rootindex.app.FlashKind
import com.rootindex.app.FlashPhase
import com.rootindex.app.MainViewModel
import com.rootindex.app.PatchPhase
import com.rootindex.app.WizardStep
import java.util.Locale

@Composable
fun FlashScreen(vm: MainViewModel, onBack: () -> Unit, onNext: () -> Unit) {
    val flash = vm.flash
    val patch = vm.patch
    val boot = vm.bootImage
    val connected = vm.ui.status == ConnectStatus.CONNECTED
    val working = flash.phase == FlashPhase.WORKING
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
                            "Do not restart the phone. Keep it in fastboot and flash again, or put the stock image back."
                        } else null
                    )
                    ProblemCard("Flashing did not finish", lines, flash.reply)
                }
                Panel {
                    InfoLine(I.Info, "This changes the target phone. Keep its battery well charged, and do not touch the cable while writing.")
                    if (boot.target != null) {
                        Hairline()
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
                                .toggleable(value = haveBackup, role = Role.Checkbox, onValueChange = { haveBackup = it })
                                .padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = haveBackup, onCheckedChange = null)
                            Spacer(Modifier.width(14.dp))
                            Text(
                                "I have an untouched stock image saved. It is the way back if the phone does not start.",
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
                    !connected -> "Connect the target phone in fastboot mode."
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
                        trackColor = C.line
                    )
                    Text("${mb(vm.flashSent)} of ${mb(flash.total)} sent", style = T.small)
                    Centered("Do not unplug the cable or close the app.")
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
                TextButton(onClick = {
                    confirming = null
                    vm.startFlash(kind)
                }) {
                    Text("Flash", style = T.body.copy(color = C.bad, fontWeight = FontWeight.SemiBold))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirming = null }) { Text("Cancel", style = T.body) }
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
