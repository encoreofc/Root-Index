package com.rootindex.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rootindex.app.BuildConfig

/** Everything that is not part of the connect-and-root flow lives here, grouped and one row per item. */
@Composable
fun SettingsScreen(
    onAbout: () -> Unit,
    onConsole: () -> Unit,
    onBrands: () -> Unit
) {
    val haptics = LocalHaptics.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenTitle("Settings", "Root Index v${BuildConfig.VERSION_NAME}")

        Section("Feel")
        ToggleRow(
            icon = I.Vibrate,
            title = "Haptic feedback",
            subtitle = "A short vibration when you tap a button, tab or switch",
            checked = haptics.enabled,
            onChange = { haptics.setEnabled(it) }
        )

        Section("Tools")
        SettingsRow(I.Shield, "Before you unlock", "Notes by phone brand") { onBrands() }
        SettingsRow(I.Terminal, "Console and log", "Run ADB and fastboot commands by hand, read the raw log") { onConsole() }

        Section("About")
        SettingsRow(I.Info, "About Root Index", "Version, licence and credits") { onAbout() }
    }
}
