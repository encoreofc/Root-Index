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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rootindex.app.BootImageState
import com.rootindex.app.BootPhase
import com.rootindex.app.BootSource
import com.rootindex.app.ConnectStatus
import com.rootindex.app.MainViewModel
import com.rootindex.app.WizardStep
import com.rootindex.app.data.boot.BootImageCheck
import com.rootindex.app.data.usb.BootImageFetcher
import java.util.Locale

@Composable
fun BootImageScreen(vm: MainViewModel, onBack: () -> Unit, onNext: () -> Unit) {
    val ui = vm.ui
    val boot = vm.bootImage
    val connected = ui.status == ConnectStatus.CONNECTED

    // Ask the phone which partition it needs (boot or init_boot) as soon as it is connected.
    LaunchedEffect(ui.status) {
        if (ui.status == ConnectStatus.CONNECTED) vm.detectBootTarget()
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.pickBootImage(uri)
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.saveBootImageCopy(uri)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        BackButton(onBack)
        StepIndicator(WizardStep.BOOT_IMAGE)
        ScreenTitle("Boot image", subtitleFor(boot.phase))

        when (boot.phase) {
            BootPhase.IDLE, BootPhase.FAILED -> {
                if (boot.phase == BootPhase.FAILED) {
                    ProblemCard("Could not get the image", listOfNotNull(boot.failure), boot.reply)
                }
                if (boot.notice != null) NoticeCard(boot.notice, boot.reply)

                if (connected) boot.target?.let { TargetPanel(it) }

                Section("Where the image comes from")
                Panel {
                    InfoLine(I.Usb, "Read from the phone: copies the partition over the cable. Some phones do not allow this.")
                    Hairline()
                    InfoLine(I.Upload, "Choose a file: pick the stock boot image from this phone's storage, from the same firmware the target phone runs now.")
                }

                PrimaryButton("Read from the phone", I.Usb, enabled = connected) { vm.fetchBootImage() }
                GhostButton("Choose a file instead") { picker.launch(arrayOf("*/*")) }
                if (!connected) {
                    Text(
                        "Connect the target phone in fastboot mode to read from it.",
                        style = T.small,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            BootPhase.WORKING -> WorkingCard(boot, vm.bootProgress)

            BootPhase.DONE -> {
                val report = boot.report
                if (report != null) {
                    if (report.usable) ReadyCard() else ProblemCard("This image cannot be used", report.problems, null)
                    SummaryPanel(boot, report)
                    if (report.usable) {
                        PrimaryButton("Continue to patch", I.Chip) { onNext() }
                    }
                    if (report.warnings.isNotEmpty()) {
                        Panel {
                            report.warnings.forEachIndexed { i, w ->
                                if (i > 0) Hairline()
                                InfoLine(I.Info, w)
                            }
                        }
                    }
                    if (report.usable && boot.source == BootSource.PHONE) {
                        GhostButton("Save a copy of this stock image") {
                            saver.launch("stock_${boot.target?.partition ?: "boot"}.img")
                        }
                        if (boot.saveMessage != null) {
                            Text(boot.saveMessage, style = T.small, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
                GhostButton(if (report?.usable == true) "Use a different image" else "Choose another image") {
                    vm.resetBootImage()
                }
            }
        }
    }
}

private fun subtitleFor(phase: BootPhase): String = when (phase) {
    BootPhase.IDLE -> "The phone's current, untouched image"
    BootPhase.WORKING -> "Working"
    BootPhase.DONE -> "Checked"
    BootPhase.FAILED -> "It did not work"
}

private fun mb(bytes: Long): String = String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)

@Composable
private fun TargetPanel(target: BootImageFetcher.Target) {
    Panel {
        InfoRow(I.Chip, "Partition to patch", target.partition)
        if (target.size != null) {
            Hairline()
            InfoRow(I.Storage, "Partition size", mb(target.size))
        }
        if (target.kind == BootImageFetcher.Kind.INIT_BOOT) {
            Hairline()
            InfoLine(I.Info, "This phone keeps its ramdisk in init_boot, so that is the image that gets patched, not boot.")
        }
    }
}

@Composable
private fun SummaryPanel(boot: BootImageState, report: BootImageCheck.Report) {
    Panel {
        InfoRow(
            I.Storage, "Source",
            if (boot.source == BootSource.PHONE) "Read from the phone" else "File you chose"
        )
        Hairline()
        InfoRow(I.Chip, "Image for", boot.target?.partition ?: "Not compared with a phone")
        Hairline()
        InfoRow(I.Memory, "Size", mb(report.sizeBytes))
        if (report.android != null) {
            Hairline()
            InfoRow(
                I.Layers, "Inside the image",
                listOfNotNull(report.android, report.patchLevel?.let { "patch $it" }).joinToString(", ")
            )
        }
        Hairline()
        InfoRow(I.Tag, "SHA-256", report.sha256.take(16) + "\u2026")
    }
}

@Composable
private fun WorkingCard(boot: BootImageState, progress: Long) {
    val total = boot.target?.size
    Panel {
        Column(
            Modifier.fillMaxWidth().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (boot.source == BootSource.PHONE && total != null && total > 0) {
                Text(boot.working ?: "Working", style = T.h2, textAlign = TextAlign.Center)
                LinearProgressIndicator(
                    progress = { (progress.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = C.ink,
                    trackColor = C.track
                )
                Text("${mb(progress)} of ${mb(total)}", style = T.small)
            } else {
                CircularProgressIndicator(color = C.ink)
                Text(boot.working ?: "Working", style = T.h2, textAlign = TextAlign.Center)
            }
            if (boot.source == BootSource.PHONE) {
                Text("Keep the cable connected.", style = T.small, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun ReadyCard() {
    Panel(tint = C.ok) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            IconBadge(I.Check, tint = C.ok)
            Text("Boot image ready", style = T.h2)
            Text("The file passed the checks. Continue to patch it.", style = T.small)
        }
    }
}

@Composable
internal fun ProblemCard(title: String, problems: List<String>, reply: String?) {
    Panel(tint = C.bad) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            IconBadge(I.Close, tint = C.bad)
            Text(title, style = T.h2)
            problems.forEach { Text(it, style = T.small) }
            if (!reply.isNullOrBlank()) Text(reply, style = T.mono)
        }
    }
}

@Composable
private fun NoticeCard(reason: String, reply: String?) {
    Panel(tint = C.mixed) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            IconBadge(I.Info, tint = C.mixed)
            Text("The phone did not hand it over", style = T.h2)
            Text(reason, style = T.small)
            if (!reply.isNullOrBlank()) Text(reply, style = T.mono)
            Text("Choose the boot image file from this phone's storage instead.", style = T.small)
        }
    }
}

@Composable
internal fun InfoLine(icon: ImageVector, text: String) {
    Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon)
        Spacer(Modifier.width(16.dp))
        Text(text, style = T.small, modifier = Modifier.weight(1f))
    }
}
