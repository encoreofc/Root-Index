package com.rootindex.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rootindex.app.BootOncePhase
import com.rootindex.app.ConnectStatus
import com.rootindex.app.MainViewModel
import com.rootindex.app.PatchPhase
import com.rootindex.app.WizardStep
import java.util.Locale

/**
 * Temporary root, last write stage: start the phone once from the patched image. Nothing is written to
 * the phone, so the next restart brings the normal system back.
 */
@Composable
fun BootOnceScreen(vm: MainViewModel, onBack: () -> Unit, onNext: () -> Unit) {
    val once = vm.bootOnce
    val connected = vm.ui.status == ConnectStatus.CONNECTED
    val patchedReady = vm.patch.phase == PatchPhase.DONE && vm.patch.output != null
    val working = once.phase == BootOncePhase.WORKING
    var confirming by remember { mutableStateOf(false) }

    // Letting the screen sleep in the middle of a transfer is asking for trouble.
    val view = LocalView.current
    DisposableEffect(working) {
        view.keepScreenOn = working
        onDispose { view.keepScreenOn = false }
    }
    BackHandler(enabled = working) { }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!working) BackButton(onBack)
        StepIndicator(WizardStep.FLASH)
        ScreenTitle(
            "Boot once",
            when (once.phase) {
                BootOncePhase.IDLE -> "Start the phone with root, once"
                BootOncePhase.WORKING -> "Working"
                BootOncePhase.DONE -> "Done"
                BootOncePhase.FAILED -> "It did not work"
            }
        )

        when (once.phase) {
            BootOncePhase.IDLE, BootOncePhase.FAILED -> {
                if (once.phase == BootOncePhase.FAILED) {
                    ProblemCard("The phone did not start", listOfNotNull(once.failure), once.reply)
                }
                Panel {
                    InfoLine(I.Clock, "Nothing is written. The phone starts once from the patched image, with root. A restart brings the normal system back.")
                    Hairline()
                    InfoLine(I.Info, "Many phones refuse this command. If this one does, use permanent root instead.")
                }
                PrimaryButton("Start with root", I.Bolt, enabled = connected && patchedReady) { confirming = true }
                val hint = when {
                    !patchedReady -> "Patch the image first."
                    !connected -> "Connect the other phone in fastboot mode."
                    else -> null
                }
                if (hint != null) Centered(hint)
            }

            BootOncePhase.WORKING -> Panel {
                Column(
                    Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(once.stage ?: "Working", style = T.h2, textAlign = TextAlign.Center)
                    LinearProgressIndicator(
                        progress = {
                            if (once.total > 0) (vm.bootOnceSent.toFloat() / once.total).coerceIn(0f, 1f) else 0f
                        },
                        modifier = Modifier.fillMaxWidth(),
                        color = C.ink,
                        trackColor = C.track
                    )
                    Text("${mb(vm.bootOnceSent)} of ${mb(once.total)} sent", style = T.small)
                    Centered("Do not unplug the cable or close the app.")
                }
            }

            BootOncePhase.DONE -> {
                Panel(tint = C.ok) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconBadge(I.Check, tint = C.ok)
                        Text("Started with the patched image", style = T.h2)
                        Text(once.note ?: "The phone accepted the image and is starting. The first start can take a minute.", style = T.small)
                    }
                }
                PrimaryButton("Continue: verify root", I.Shield) { onNext() }
                GhostButton("Start again") { vm.resetBootOnce() }
            }
        }
    }

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            containerColor = C.solid,
            title = { Text("Start the phone with root?", style = T.h2) },
            text = {
                Text(
                    "The other phone restarts from the patched image. Nothing is written to it, so a normal restart " +
                        "brings the old system back. Keep the cable connected until it has started.",
                    style = T.small
                )
            },
            confirmButton = {
                SoftTextButton(onClick = {
                    confirming = false
                    vm.startBootOnce()
                }) { Text("Start", style = T.body.copy(fontWeight = FontWeight.SemiBold)) }
            },
            dismissButton = {
                SoftTextButton(onClick = { confirming = false }) { Text("Cancel", style = T.body) }
            }
        )
    }
}

private fun mb(bytes: Long): String = String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
