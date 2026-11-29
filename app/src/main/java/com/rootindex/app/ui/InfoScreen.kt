package com.rootindex.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.rootindex.app.BuildConfig
import com.rootindex.app.data.model.Status

@Composable
private fun TextBlock(icon: ImageVector, title: String, body: String) {
    Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.Top) {
        IconBadge(icon)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = T.h2)
            Text(body, style = T.small)
        }
    }
}

@Composable
private fun StatusLine(status: Status, rule: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) {
        Text(status.label, style = T.h2.copy(color = status.color()))
        Text(rule, style = T.small)
    }
}

@Composable
fun InfoScreen(onBack: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        BackButton(onBack)
        ScreenTitle("About", "Root Index ${BuildConfig.VERSION_NAME}")

        Section("Two kinds of root")
        Panel {
            TextBlock(
                I.Anchor,
                "Persistent",
                "The bootloader is unlocked and a patched boot image is flashed (Magisk, KernelSU, APatch). It survives a reboot."
            )
            Hairline()
            TextBlock(
                I.Bolt,
                "Temp",
                "An exploit gives root on a locked bootloader. It is gone after a reboot and depends on the security patch, so it is tracked per patch."
            )
        }

        Section("How the check decides")
        Panel {
            TextBlock(I.Key, "Root manager files found", "Persistent. This wins even if the bootloader reports locked, because hide modules can fake that.")
            Hairline()
            TextBlock(I.Lock, "No files, bootloader locked", "Temp. A locked bootloader cannot be flashed, so the root came from an exploit.")
            Hairline()
            TextBlock(I.Unlock, "No files, bootloader unlocked or unknown", "Not proven. A reboot test is needed, so nothing is submitted.")
        }

        Section("Database results")
        Panel {
            StatusLine(Status.PROVEN, "Real root verified by the app, with no failed reports")
            Hairline()
            StatusLine(Status.MIXED, "Some devices rooted, others reported failure")
            Hairline()
            StatusLine(Status.FAILED, "Only failure reports so far")
            Hairline()
            StatusLine(Status.UNVERIFIED, "No reports yet")
        }

        Section("Home estimate")
        Panel {
            TextBlock(I.Info, "A guess, not proof", "OEM unlock 40, community 35, GKI kernel 15, unlocked bootloader 10. At most 95% until persistent root is verified on this phone.")
        }

        Section("What gets sent")
        Panel {
            TextBlock(
                I.Upload,
                "Only with your permission",
                "Model, codename, Android version, security patch, bootloader state, a hashed device ID and the raw check output. " +
                    "Each phone has one vote per root type and patch, always its latest result. Failed reports are kept."
            )
        }
    }
}
