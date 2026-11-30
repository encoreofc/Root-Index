package com.hermessu.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.hermessu.app.BuildConfig
import com.hermessu.app.HomeViewModel
import com.hermessu.app.data.device.HostDevice
import java.util.Locale

/**
 * Home: what this phone is and whether it has root, then the two ways to get root. No steps here;
 * a step-by-step flow opens only after one of the two choices is tapped.
 */
@Composable
fun HomeScreen(
    home: HomeViewModel,
    onTemporary: () -> Unit,
    onPermanentCable: () -> Unit,
    onPermanentLocal: () -> Unit
) {
    var sheet by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenTitle("HermesSU")
        if (BuildConfig.DEV_KEY) {
            // Signed with the public debug key: the root daemon built into this APK trusts anyone with that key.
            Panel(tint = C.bad) {
                Text(
                    "Test build, signed with a public key. Use it only on a spare phone, never on one you rely on.",
                    style = T.body,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }
        StatusCard(home.root, onRecheck = { home.checkRoot() })
        DeviceCard(home.device)

        Section("Get root")
        RootOption(
            icon = I.Clock,
            tint = C.mixed,
            title = "Temporary",
            detail = "Starts the phone once with root. A restart brings the normal system back.",
            onClick = onTemporary
        )
        RootOption(
            icon = I.Anchor,
            tint = C.ink,
            title = "Permanent",
            detail = "Root stays after every restart.",
            onClick = { sheet = true }
        )
        Spacer(Modifier.height(12.dp))
    }

    if (sheet) {
        PermanentSheet(
            onDismiss = { sheet = false },
            onCable = { sheet = false; onPermanentCable() },
            onLocal = { sheet = false; onPermanentLocal() }
        )
    }
}

private class Look(val mark: Mark?, val title: String, val detail: String, val tint: Color?)

@Composable
private fun StatusCard(state: HomeViewModel.RootState, onRecheck: () -> Unit) {
    val look = when (state) {
        HomeViewModel.RootState.Checking ->
            Look(null, "Checking", "Asking this phone for root\u2026", null)
        is HomeViewModel.RootState.Rooted ->
            Look(Mark.YES, "Rooted", listOfNotNull(state.kind.label, state.version).joinToString(" "), C.ok)
        is HomeViewModel.RootState.Denied ->
            Look(
                Mark.NO, "Not rooted",
                "A root program answered, but HermesSU was not allowed. Allow it there, then check again.",
                C.mixed
            )
        HomeViewModel.RootState.Missing ->
            Look(Mark.NO, "Not rooted", "No root access on this phone.", null)
    }
    Panel(tint = look.tint) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (look.mark == null) {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(28.dp), color = C.ink, strokeWidth = 3.dp)
                }
            } else {
                StatusMark(look.mark, 44.dp)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(look.title, style = T.hero)
                Text(look.detail, style = T.small)
            }
            val checking = state == HomeViewModel.RootState.Checking
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .softClick(enabled = !checking, onClickLabel = "Check again", role = Role.Button, onClick = onRecheck),
                contentAlignment = Alignment.Center
            ) { Ico(I.Refresh, if (checking) C.track else C.ink, 22.dp) }
        }
    }
}

@Composable
private fun DeviceCard(device: HostDevice?) {
    val clipboard = LocalClipboardManager.current
    Section("This phone")
    Panel {
        if (device == null) {
            Text("Reading this phone\u2026", style = T.small, modifier = Modifier.padding(16.dp))
            return@Panel
        }
        val rows = buildList {
            add("Device" to device.name + if (device.codename.isNotBlank() && !device.name.contains(device.codename, true)) " (${device.codename})" else "")
            add("Android" to device.android)
            device.securityPatch?.let { add("Security patch" to it) }
            add("Kernel" to device.kernel)
            add("Architecture" to device.abi)
            add(
                "Bootloader" to when (device.bootloader) {
                    HostDevice.Bootloader.LOCKED -> "Locked"
                    HostDevice.Bootloader.UNLOCKED -> "Unlocked"
                    HostDevice.Bootloader.UNKNOWN -> "Unknown"
                }
            )
            add("Verified boot" to (device.verifiedBoot?.replaceFirstChar { it.titlecase(Locale.ROOT) } ?: "Unknown"))
            add("Boot slot" to (device.slot ?: "Not A/B"))
            add("SELinux" to (device.selinux ?: "Unknown"))
            if (device.build.isNotBlank()) add("Build" to device.build)
        }
        rows.forEachIndexed { index, (label, value) ->
            if (index > 0) Hairline()
            Box(
                Modifier.softClick(onClickLabel = "Copy $label", pressedScale = 1f) {
                    clipboard.setText(AnnotatedString(value))
                }
            ) { InfoRow(I.Info, label, value) }
        }
    }
}

@Composable
private fun RootOption(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, title: String, detail: String, onClick: () -> Unit) {
    Panel(onClick = onClick) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, tint)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = T.h2)
                Text(detail, style = T.small)
            }
            Ico(I.Chevron, C.muted, 20.dp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PermanentSheet(onDismiss: () -> Unit, onCable: () -> Unit, onLocal: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = C.bg,
        contentColor = C.text
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Permanent root", style = T.hero, modifier = Modifier.padding(start = 4.dp))
            SettingsRow(I.Usb, "Another phone", "Unlock, patch and write it over a USB cable.") { onCable() }
            SettingsRow(I.Phone, "This phone", "Patch and write its own boot partition. Needs root it already has.") { onLocal() }
        }
    }
}
