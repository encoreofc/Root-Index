package com.rootindex.app.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.rootindex.app.BuildConfig

/** Everything that is not part of getting root, grouped and one row per item. */
@Composable
fun SettingsScreen(
    onAbout: () -> Unit,
    onBrands: () -> Unit
) {
    val haptics = LocalHaptics.current
    val context = LocalContext.current
    val prefs = remember { context.applicationContext.getSharedPreferences("rootindex_ui", Context.MODE_PRIVATE) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenTitle("Settings", "Root Index v${BuildConfig.VERSION_NAME}")

        Section("Appearance")
        Panel {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Theme", style = T.body)
                Segmented(
                    options = listOf("System", "Light", "Dark"),
                    selected = ThemeState.mode,
                    onSelect = { ThemeState.update(prefs, it) }
                )
            }
        }

        Section("Feel")
        ToggleRow(
            icon = I.Vibrate,
            title = "Haptic feedback",
            subtitle = "A short vibration when you tap a button, tab or switch",
            checked = haptics.enabled,
            onChange = { haptics.update(it) }
        )

        Section("Help")
        SettingsRow(I.Shield, "Before you unlock", "Notes by phone brand") { onBrands() }

        Section("About")
        SettingsRow(I.Info, "About Root Index", "Version, licence and credits") { onAbout() }
        Spacer(Modifier.height(12.dp))
    }
}
