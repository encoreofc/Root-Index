package com.rootindex.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rootindex.app.BuildConfig
import com.rootindex.app.data.model.MIN_SAMPLE
import com.rootindex.app.data.model.Status

@Composable
private fun TextBlock(title: String, body: String) {
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = T.h2)
        Text(body, style = T.body)
    }
}

@Composable
private fun StatusLine(status: Status, rule: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(status.label, style = T.body.copy(color = status.color()), modifier = Modifier.padding(end = 4.dp))
        Text(rule, style = T.small, modifier = Modifier.weight(1f))
    }
}

@Composable
fun InfoScreen() {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("About", style = T.title)
        Text("Root Index ${BuildConfig.VERSION_NAME}", style = T.mono)

        Section("Two kinds of root")
        Panel {
            TextBlock(
                "Persistent",
                "The bootloader is unlocked and a patched boot image is flashed (Magisk, KernelSU, APatch). It survives a reboot."
            )
            Hairline()
            TextBlock(
                "Temp",
                "An exploit gives root on a locked bootloader. It is gone after a reboot and depends on the security patch, so it is tracked per patch."
            )
        }

        Section("How the check decides")
        Panel {
            TextBlock("Root manager files found", "Persistent. This wins even if the bootloader reports locked, because hide modules can fake that.")
            Hairline()
            TextBlock("No files, bootloader locked", "Temp. A locked bootloader cannot be flashed, so the root came from an exploit.")
            Hairline()
            TextBlock("No files, bootloader unlocked or unknown", "Not proven. A reboot test is needed, so nothing is submitted.")
        }

        Section("Community statuses")
        Panel {
            StatusLine(Status.CONFIRMED, "$MIN_SAMPLE or more devices, at least 80% worked")
            Hairline()
            StatusLine(Status.MIXED, "$MIN_SAMPLE or more devices, results differ")
            Hairline()
            StatusLine(Status.NOT_POSSIBLE, "$MIN_SAMPLE or more devices, at least 80% failed")
            Hairline()
            StatusLine(Status.LIKELY, "Fewer than $MIN_SAMPLE devices, only successes so far")
            Hairline()
            StatusLine(Status.UNVERIFIED, "No usable reports yet")
        }

        Section("What gets sent")
        Panel {
            TextBlock(
                "Only when you confirm",
                "Model, codename, Android version, security patch, bootloader state, a hashed device ID and the raw check output. " +
                    "Each phone has one vote per root type and patch, always its latest result. Failed reports are kept."
            )
        }
    }
}
