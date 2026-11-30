package com.hermessu.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hermessu.app.ConnectStatus
import com.hermessu.app.DeviceInfo
import com.hermessu.app.MainViewModel
import com.hermessu.app.RootMode
import com.hermessu.app.data.usb.BootImageFetcher

/**
 * First stage of both flows: find the other phone over the cable and read it. Opened from Home after
 * Temporary, or Permanent with "Another phone", has been chosen.
 */
@Composable
fun ConnectScreen(
    vm: MainViewModel,
    onBack: () -> Unit,
    onUnlock: () -> Unit,
    onBootImage: () -> Unit
) {
    val ui = vm.ui
    val temp = vm.mode == RootMode.TEMPORARY

    // Temporary root can only start a `boot` image, so find out early which partition this phone needs.
    LaunchedEffect(ui.status, temp) {
        if (temp && ui.status == ConnectStatus.CONNECTED) vm.detectBootTarget()
    }
    val blocked = temp && vm.bootImage.target?.kind == BootImageFetcher.Kind.INIT_BOOT

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        BackButton(onBack)
        StepIndicator(vm.currentStep)
        ScreenTitle(if (temp) "Temporary root" else "Permanent root", subtitleFor(ui.status))

        when (ui.status) {
            ConnectStatus.WAITING_FOR_CABLE -> WaitingCard()
            ConnectStatus.NEEDS_PERMISSION -> MessageCard(I.Usb, "Waiting for permission", "Allow USB access")
            ConnectStatus.CONNECTING -> BusyCard()
            ConnectStatus.CONNECTED -> ui.device?.let { DeviceCard(it) }
            ConnectStatus.ERROR -> MessageCard(I.Close, "Couldn't connect", ui.error ?: "Unknown error", isError = true)
        }

        if (ui.status == ConnectStatus.CONNECTED) {
            ui.device?.let {
                if (blocked) TempBlocked(vm) else UnlockEntry(it, onUnlock, onBootImage)
            }
        }

        Section("Enter fastboot on the other phone")
        IconStepStrip(
            listOf(
                I.Power to "Power off",
                I.VolumePower to "Vol− + Power",
                I.Usb to "USB‑C cable"
            )
        )
        GhostButton("Scan again") { vm.scan() }
    }
}

private fun subtitleFor(status: ConnectStatus): String = when (status) {
    ConnectStatus.WAITING_FOR_CABLE -> "Not connected"
    ConnectStatus.NEEDS_PERMISSION -> "Waiting for permission"
    ConnectStatus.CONNECTING -> "Connecting\u2026"
    ConnectStatus.CONNECTED -> "Connected"
    ConnectStatus.ERROR -> "Connection error"
}

@Composable
private fun WaitingCard() {
    Panel {
        Column(
            Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconBadge(I.Usb)
            Text("Connect the other phone", style = T.h2, textAlign = TextAlign.Center)
            Text(
                "Fastboot mode",
                style = T.small,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun BusyCard() {
    Panel {
        Column(
            Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(color = C.ink)
            Text("Connecting\u2026", style = T.h2)
        }
    }
}

@Composable
private fun MessageCard(icon: ImageVector, title: String, body: String, isError: Boolean = false) {
    Panel(tint = if (isError) C.bad else null) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            IconBadge(icon, tint = if (isError) C.bad else C.ink)
            Text(title, style = T.h2)
            Text(body, style = T.small)
        }
    }
}

@Composable
private fun DeviceCard(device: DeviceInfo) {
    Panel {
        InfoRow(I.Phone, "Product", device.product ?: "Unknown")
        Hairline()
        InfoRow(I.Tag, "Serial", device.serial ?: "Unknown")
        Hairline()
        InfoRow(I.Terminal, "Bootloader version", device.bootloaderVersion ?: "Unknown")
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

/** Under the device card: the way into the Unlock step, or a note that it is already done. */
@Composable
private fun UnlockEntry(device: DeviceInfo, onUnlock: () -> Unit, onBootImage: () -> Unit) {
    if (device.isUnlocked == true) {
        Panel(tint = C.ok) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IconBadge(I.Unlock, tint = C.ok)
                Text("Bootloader unlocked", style = T.h2)
            }
        }
        PrimaryButton("Get the boot image", I.Chip) { onBootImage() }
    } else {
        PrimaryButton("Unlock bootloader", I.Unlock) { onUnlock() }
    }
}

/** This phone keeps its ramdisk in init_boot, so a patched image cannot be started once. */
@Composable
private fun TempBlocked(vm: MainViewModel) {
    Panel(tint = C.mixed) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            IconBadge(I.Info, tint = C.mixed)
            Text("Temporary root unavailable", style = T.h2)
            Text(
                "This phone supports permanent root only.",
                style = T.small
            )
        }
    }
    PrimaryButton("Use permanent root instead", I.Anchor) { vm.chooseMode(RootMode.PERMANENT) }
}
