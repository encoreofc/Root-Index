package com.hermessu.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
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
import com.hermessu.app.BuildConfig

/** Everything that is not part of getting root, grouped and one row per item. */
@Composable
fun SettingsScreen(
    onAbout: () -> Unit
) {
    val haptics = LocalHaptics.current
    val context = LocalContext.current
    val prefs = remember { context.applicationContext.getSharedPreferences("hermessu_ui", Context.MODE_PRIVATE) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenTitle("Settings", "HermesSU v${BuildConfig.VERSION_NAME}")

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
            checked = haptics.enabled,
            onChange = { haptics.update(it) }
        )

        Section("Updates")
        UpdateCard(compact = false)

        Section("Community")
        SettingsRow(
            I.Telegram,
            "Join HermesSU on Telegram",
            "Updates, help and news. t.me/HermesSUApp"
        ) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/HermesSUApp")))
            } catch (e: Exception) {
                // No app or browser can open the link: nothing to do.
            }
        }

        Section("About")
        SettingsRow(I.Info, "About") { onAbout() }
        Spacer(Modifier.height(12.dp))
    }
}
