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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.rootindex.app.BuildConfig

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

        Section("What it does")
        Panel {
            TextBlock(
                I.Phone,
                "Two phones, one cable",
                "This phone is the host. The phone you want to root is connected to it in fastboot mode, and Root Index walks through each stage in order."
            )
        }

        Section("How it connects")
        Panel {
            TextBlock(
                I.Usb,
                "Cable all the way",
                "A bootloader has no network stack, so the whole flow runs over USB from start to finish. There is no wireless step in the middle."
            )
            Hairline()
            TextBlock(
                I.Terminal,
                "Plain fastboot",
                "The app speaks the standard fastboot protocol directly over the cable. It does not need a PC or a terminal."
            )
        }

        Section("Before you start")
        Panel {
            TextBlock(
                I.Unlock,
                "Unlocking erases the phone",
                "Unlocking a bootloader wipes all data on the target phone. Back up anything you want to keep first."
            )
            Hairline()
            TextBlock(
                I.Shield,
                "Your data stays here",
                "Everything runs on this phone. There is no account and no analytics."
            )
        }
    }
}
