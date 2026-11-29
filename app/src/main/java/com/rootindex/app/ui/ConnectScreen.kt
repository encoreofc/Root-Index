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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rootindex.app.ConnectStatus
import com.rootindex.app.DeviceInfo
import com.rootindex.app.MainViewModel

@Composable
fun ConnectScreen(
    vm: MainViewModel,
    onUnlock: () -> Unit = {},
    onBootImage: () -> Unit = {},
    onLocalRoot: () -> Unit = {}
) {
    val ui = vm.ui
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        StepIndicator(vm.currentStep)
        ScreenTitle("Root Index", subtitleFor(ui.status))

        when (ui.status) {
            ConnectStatus.WAITING_FOR_CABLE -> WaitingCard()
            ConnectStatus.NEEDS_PERMISSION -> MessageCard(I.Usb, "Waiting for permission", "Allow USB access on the system prompt to continue.")
            ConnectStatus.CONNECTING -> BusyCard()
            ConnectStatus.CONNECTED -> ui.device?.let { DeviceCard(it) }
            ConnectStatus.ERROR -> MessageCard(I.Close, "Couldn't connect", ui.error ?: "Unknown error", isError = true)
        }

        if (ui.status == ConnectStatus.CONNECTED) {
            ui.device?.let { UnlockEntry(it, onUnlock, onBootImage) }
        }

        Section("How to put a phone in fastboot mode")
        Panel {
            TextRow(I.Phone, "Power off the target phone")
            Hairline()
            TextRow(I.Bolt, "Hold Volume Down + Power until the bootloader screen appears (combo varies by brand)")
            Hairline()
            TextRow(I.Usb, "Connect it to this phone with a USB-C cable")
            Hairline()
            TextRow(I.Usb, "Not detected? Put a USB OTG adapter on this phone and plug the cable into that")
        }

        GhostButton("Scan again") { vm.scan() }

        Section("Already have root on this phone?")
        Panel {
            TextRow(I.Shield, "If this phone already answers a root request (temporary root, KernelSU or Magisk), it can patch and write its own boot partition directly, with no cable or second phone.")
        }
        GhostButton("Root this phone without a cable") { onLocalRoot() }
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
            Modifier.fillMaxWidth().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            IconBadge(I.Usb)
            Text("Connect your phone", style = T.h2, textAlign = TextAlign.Center)
            Text(
                "Plug in the phone you want to root with a cable. It must already be in fastboot (bootloader) mode.",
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
            Modifier.fillMaxWidth().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            CircularProgressIndicator(color = C.ink)
            Text("Connecting\u2026", style = T.h2)
        }
    }
}

@Composable
private fun MessageCard(icon: ImageVector, title: String, body: String, isError: Boolean = false) {
    Panel(tint = if (isError) C.bad else null) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
            Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IconBadge(I.Unlock, tint = C.ok)
                Text("Bootloader unlocked", style = T.h2)
                Text("This phone is ready for the next step: its boot image.", style = T.small)
            }
        }
        PrimaryButton("Get the boot image", I.Chip) { onBootImage() }
    } else {
        PrimaryButton("Unlock bootloader", I.Unlock) { onUnlock() }
    }
}

@Composable
private fun TextRow(icon: ImageVector, text: String) {
    Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon)
        Spacer(Modifier.width(16.dp))
        Text(text, style = T.small, modifier = Modifier.weight(1f))
    }
}
