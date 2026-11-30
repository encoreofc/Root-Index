package com.hermessu.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermessu.app.BuildConfig
import com.hermessu.app.HomeViewModel
import com.hermessu.app.data.device.HostDevice
import com.hermessu.app.data.device.RootHold
import java.util.Locale

/**
 * Home: a large drawn answer to "is this phone rooted, and for how long", the phone's own details as a
 * roomy spec sheet, then the two ways to get root. No steps here; a flow opens only after a choice.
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
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        ScreenTitle("HermesSU")
        if (BuildConfig.DEV_KEY) {
            // Signed with the public debug key: the root daemon built into this APK trusts anyone with that key.
            Panel(tint = C.bad) {
                Text(
                    "Test build. Public signing key. Spare phone only.",
                    style = T.body,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        StatusHero(home.root, home.hold, onRecheck = { home.checkRoot() })
        DeviceSheet(home.device)

        Section("Get root")
        RootOption(
            icon = I.Clock,
            tint = C.mixed,
            title = "Temporary",
            detail = "Until the next restart",
            onClick = onTemporary
        )
        RootOption(
            icon = I.Anchor,
            tint = C.ink,
            title = "Permanent",
            detail = "Survives restarts",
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

// ───────────────────────────── answer ─────────────────────────────

@Composable
private fun StatusHero(state: HomeViewModel.RootState, hold: RootHold?, onRecheck: () -> Unit) {
    val (title, detail) = when (state) {
        HomeViewModel.RootState.Checking -> "Checking" to ""
        is HomeViewModel.RootState.Rooted ->
            "Rooted" to listOfNotNull(state.kind.label, state.version).joinToString(" ")
        is HomeViewModel.RootState.Denied -> "Not allowed" to "HermesSU has no root access"
        HomeViewModel.RootState.Missing -> "Not rooted" to ""
    }
    val checking = state == HomeViewModel.RootState.Checking

    Column(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        RootHero(state)
        Text(title, style = T.title, textAlign = TextAlign.Center)
        if (detail.isNotBlank()) Text(detail, style = T.small, textAlign = TextAlign.Center)
        if (state is HomeViewModel.RootState.Rooted) {
            Spacer(Modifier.height(4.dp))
            HoldPill(hold)
        }
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .softClick(enabled = !checking, onClickLabel = "Check again", role = Role.Button, onClick = onRecheck),
            contentAlignment = Alignment.Center
        ) { Ico(I.Refresh, if (checking) C.track else C.ink, 22.dp) }
    }
}

/** How long root lasts, as one pill: a drawn icon and words. Colour only backs the words up. */
@Composable
private fun HoldPill(hold: RootHold?) {
    val (icon, text, tone) = when (hold) {
        RootHold.PERMANENT -> Triple(I.Anchor, "Permanent", C.ok)
        RootHold.TEMPORARY -> Triple(I.Clock, "Temporary \u00B7 until restart", C.mixed)
        RootHold.JAILBREAK -> Triple(I.Unlock, "Jailbreak \u00B7 until restart", C.mixed)
        RootHold.UNKNOWN -> Triple(I.Info, "Mode unknown", C.muted)
        null -> Triple(I.Clock, "Detecting\u2026", C.muted)
    }
    Row(
        Modifier.clip(CircleShape).background(tone.copy(alpha = 0.14f)).padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Ico(icon, tone, 18.dp)
        Spacer(Modifier.width(8.dp))
        Text(text, style = T.tag.copy(color = C.text, fontSize = 14.sp))
    }
}

// ───────────────────────────── this phone ─────────────────────────────

private class Fact(
    val icon: ImageVector,
    val label: String,
    val value: String,
    val sub: String? = null,
    val wide: Boolean = false
)

private fun factsOf(d: HostDevice): List<Fact> = buildList {
    val codename = d.codename.takeIf { it.isNotBlank() && !d.name.contains(it, true) }
    add(Fact(I.Phone, "Device", d.name, codename, wide = true))
    add(Fact(I.Layers, "Android", d.android))
    d.securityPatch?.let { add(Fact(I.Tag, "Security patch", it)) }
    add(Fact(I.Terminal, "Kernel", d.kernel, wide = true))
    add(Fact(I.Chip, "Architecture", d.abi))
    add(Fact(I.Database, "Boot slot", d.slot ?: "Not A/B"))
    add(
        Fact(
            if (d.bootloader == HostDevice.Bootloader.UNLOCKED) I.Unlock else I.Lock,
            "Bootloader",
            when (d.bootloader) {
                HostDevice.Bootloader.LOCKED -> "Locked"
                HostDevice.Bootloader.UNLOCKED -> "Unlocked"
                HostDevice.Bootloader.UNKNOWN -> "Unknown"
            }
        )
    )
    add(Fact(I.Shield, "Verified boot", d.verifiedBoot?.replaceFirstChar { it.titlecase(Locale.ROOT) } ?: "Unknown"))
    add(Fact(I.ShieldOn, "SELinux", d.selinux ?: "Unknown"))
    if (d.build.isNotBlank()) add(Fact(I.Info, "Build", d.build, wide = true))
}

@Composable
private fun DeviceSheet(device: HostDevice?) {
    Section("This phone")
    if (device == null) {
        Box(Modifier.fillMaxWidth().height(160.dp))
        return
    }
    val facts = remember(device) { factsOf(device) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        var half: Fact? = null
        facts.forEach { fact ->
            val waiting = half
            if (fact.wide) {
                if (waiting != null) Tile(waiting, Modifier)
                half = null
                Tile(fact, Modifier)
            } else if (waiting == null) {
                half = fact
            } else {
                half = null
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Tile(waiting, Modifier.weight(1f).fillMaxHeight())
                    Tile(fact, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
        val last = half
        if (last != null) Tile(last, Modifier)
    }
}

/** One fact: a drawn glyph, a small caption, the value large. Tap copies the value. */
@Composable
private fun Tile(fact: Fact, modifier: Modifier) {
    val clipboard = LocalClipboardManager.current
    Panel(modifier = modifier, onClick = { clipboard.setText(AnnotatedString(fact.value)) }) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Ico(fact.icon, C.muted, 22.dp)
            Spacer(Modifier.height(8.dp))
            Text(fact.label.uppercase(), style = T.section)
            Text(fact.value, style = T.h2.copy(fontSize = 19.sp, lineHeight = 26.sp))
            if (fact.sub != null) Text(fact.sub, style = T.small)
        }
    }
}

// ───────────────────────────── get root ─────────────────────────────

@Composable
private fun RootOption(icon: ImageVector, tint: Color, title: String, detail: String, onClick: () -> Unit) {
    Panel(onClick = onClick) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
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
            SettingsRow(I.Usb, "Another phone", "USB cable") { onCable() }
            SettingsRow(I.Phone, "This phone", "Needs existing root") { onLocal() }
        }
    }
}
