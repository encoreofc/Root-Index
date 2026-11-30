package com.hermessu.app.ui

import androidx.compose.foundation.background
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
    onPermanentLocal: () -> Unit,
    onRestore: () -> Unit
) {
    var sheet by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        ScreenTitle("HermesSU", large = false)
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

        UpdateCard(compact = true)

        // TEMPORARY, only to see a self-update arrive: this card exists only in the newer build. Remove after testing.
        Panel(tint = C.ok) {
            Text(
                "Working. Update test, version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE}).",
                style = T.body,
                modifier = Modifier.padding(14.dp)
            )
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
            tint = C.ok,
            title = "Permanent",
            detail = "Survives restarts",
            onClick = { sheet = true }
        )
        // Taking root off needs root to write the partition, so the way out is offered once it works.
        if (home.root is HomeViewModel.RootState.Rooted) {
            RootOption(
                icon = I.Refresh,
                tint = C.bad,
                title = "Restore stock",
                detail = "Remove root from this phone",
                onClick = onRestore
            )
        }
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

/**
 * The answer as one filled card, not a floating icon on bare page: the state tint washes the card, the
 * drawn mark sits beside the words at a size that matches them, and a small refresh tap target is part of
 * the same card instead of hanging below it in its own empty row.
 */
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
    val tone = when (state) {
        HomeViewModel.RootState.Checking -> C.ink
        is HomeViewModel.RootState.Rooted -> C.ok
        is HomeViewModel.RootState.Denied -> C.mixed
        HomeViewModel.RootState.Missing -> C.muted
    }

    Panel(tint = tone) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = T.hero)
                    if (detail.isNotBlank()) Text(detail, style = T.small)
                }
                Spacer(Modifier.width(12.dp))
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .softClick(enabled = !checking, onClickLabel = "Check again", role = Role.Button, onClick = onRecheck),
                    contentAlignment = Alignment.Center
                ) { Ico(I.Refresh, if (checking) C.track else C.muted, 19.dp) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RootHero(state, boxSize = 68.dp)
                if (state is HomeViewModel.RootState.Rooted) HoldPill(hold)
            }
        }
    }
}

/** How long root lasts, as one pill: a drawn icon and words. Colour only backs the words up. */
@Composable
private fun HoldPill(hold: RootHold?) {
    val (icon, text, tone) = when (hold) {
        RootHold.PERMANENT -> Triple(I.Anchor, "Permanent", C.ok)
        RootHold.TEMPORARY -> Triple(I.Clock, "Temporary", C.mixed)
        RootHold.JAILBREAK -> Triple(I.Unlock, "Jailbreak", C.mixed)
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
    Panel {
        facts.forEachIndexed { index, fact ->
            FactRow(fact)
            if (index != facts.lastIndex) Hairline()
        }
    }
}

/**
 * One fact as a single compact row: an icon, the caption and the value — like an iOS settings row, not a
 * tile. A short value sits to the right of its caption; a long one (device name, kernel, build) wraps on
 * its own line below, under the icon. Tap copies the value.
 */
@Composable
private fun FactRow(fact: Fact) {
    val clipboard = LocalClipboardManager.current
    val row = Modifier
        .fillMaxWidth()
        .softClick(onClickLabel = "Copy", role = Role.Button) { clipboard.setText(AnnotatedString(fact.value)) }
        .padding(horizontal = 16.dp, vertical = 12.dp)

    if (fact.wide) {
        Column(row, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Ico(fact.icon, C.muted, 20.dp)
                Spacer(Modifier.width(10.dp))
                Text(fact.label.uppercase(), style = T.section)
            }
            Text(fact.value, style = T.body, modifier = Modifier.padding(start = 30.dp))
            if (fact.sub != null) Text(fact.sub, style = T.small, modifier = Modifier.padding(start = 30.dp))
        }
    } else {
        Row(row, verticalAlignment = Alignment.CenterVertically) {
            Ico(fact.icon, C.muted, 20.dp)
            Spacer(Modifier.width(10.dp))
            Text(fact.label, style = T.body, modifier = Modifier.weight(1f))
            Text(fact.value, style = T.body.copy(color = C.muted), textAlign = TextAlign.End)
        }
    }
}

// ───────────────────────────── get root ─────────────────────────────

@Composable
private fun RootOption(icon: ImageVector, tint: Color, title: String, detail: String, onClick: () -> Unit) {
    Panel(tint = tint, onClick = onClick) {
        Row(
            Modifier.fillMaxWidth().background(tint.copy(alpha = 0.06f)).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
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
