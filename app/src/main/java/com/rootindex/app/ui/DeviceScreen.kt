package com.rootindex.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rootindex.app.MainViewModel
import com.rootindex.app.data.device.SpecIcon

private fun SpecIcon.image(): ImageVector = when (this) {
    SpecIcon.PHONE -> I.Phone
    SpecIcon.TAG -> I.Tag
    SpecIcon.CHIP -> I.Chip
    SpecIcon.MEMORY -> I.Memory
    SpecIcon.STORAGE -> I.Storage
    SpecIcon.DISPLAY -> I.Display
    SpecIcon.BATTERY -> I.Battery
    SpecIcon.SYSTEM -> I.Layers
    SpecIcon.CALENDAR -> I.Calendar
    SpecIcon.TERMINAL -> I.Terminal
    SpecIcon.LOCK -> I.Lock
    SpecIcon.SHIELD -> I.Shield
    SpecIcon.KEY -> I.Key
}

@Composable
fun DeviceScreen(vm: MainViewModel, onBack: () -> Unit, onAbout: () -> Unit) {
    val s = vm.ui
    val fp = s.fp
    // Re-read on every visit so battery and free storage are current.
    LaunchedEffect(Unit) { vm.loadSpecs() }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        BackButton(onBack)
        ScreenTitle("Device", "Everything this phone reports")
        Panel {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(I.DeviceArt, contentDescription = null, modifier = Modifier.size(width = 108.dp, height = 168.dp))
                Spacer(Modifier.height(18.dp))
                Text("${fp.brandName} ${fp.model}", style = T.hero, textAlign = TextAlign.Center)
                Text(fp.device, style = T.mono)
            }
        }
        if (s.specs.isEmpty()) Text("Reading device information...", style = T.small)
        s.specs.forEach { section ->
            Section(section.title)
            Panel {
                SelectionContainer {
                    Column {
                        section.items.forEachIndexed { i, item ->
                            if (i > 0) Hairline()
                            InfoRow(
                                item.icon.image(),
                                item.label,
                                item.value ?: "Not available",
                                if (item.value == null) C.muted else C.text
                            )
                        }
                    }
                }
            }
        }
        Section("Settings")
        Panel {
            Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Share root results", style = T.h2)
                    Text("Save automatically when a check proves root", style = T.small)
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = s.sharing == true, onCheckedChange = vm::setSharing)
            }
        }
        GhostButton("About Root Index", onClick = onAbout)
        Spacer(Modifier.height(8.dp))
    }
}
