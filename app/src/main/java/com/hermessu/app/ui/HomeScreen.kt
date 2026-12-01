package com.hermessu.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermessu.app.BuildConfig
import com.hermessu.app.HomeViewModel
import com.hermessu.app.data.device.HostDevice
import com.hermessu.app.data.device.RootHold
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Home, in glass. Top to bottom:
 *  1. the answer, one wide glass card: state word, which root, how long it lasts, and the drawn
 *     phone-in-a-ring mark inside a ring of dial ticks;
 *  2. up to two tiles (apps with root, modules). A tile with nothing to say is not drawn; one tile
 *     alone widens to the full row; none at all and the row is simply gone, so the answer card stands
 *     alone and nothing looks missing;
 *  3. "This phone", one glass card with a header and a stacked label-over-value row per fact;
 *  4. the two ways to get root, unchanged in content.
 *
 * Tiles only exist while root works, because both numbers are read through su.
 */
@Composable
fun HomeScreen(
    home: HomeViewModel,
    onTemporary: () -> Unit,
    onPermanentCable: () -> Unit,
    onPermanentLocal: () -> Unit,
    onRestore: () -> Unit,
    onOpenSuperuser: () -> Unit,
    onOpenModules: () -> Unit
) {
    var sheet by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val tone by animateColorAsState(toneOf(home.root), tween(450), label = "home-tone")

    Box(Modifier.fillMaxSize()) {
        GlassBackdrop(tone)
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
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

            StatusHero(
                state = home.root,
                hold = home.hold,
                tone = tone,
                onRecheck = { home.checkRoot() },
                onGetRoot = { scope.launch { scroll.animateScrollTo(scroll.maxValue) } }
            )

            val stats = home.stats
            val rooted = home.root is HomeViewModel.RootState.Rooted || home.root == HomeViewModel.RootState.Checking
            val apps = stats?.superusers?.takeIf { it > 0 }
            val modules = stats?.modules?.takeIf { it > 0 }
            if (rooted && (apps != null || modules != null)) {
                // Created fresh each time the row enters, so it eases in; a row that is not there takes no
                // space, and the column's gap is not paid twice.
                val enter = remember { MutableTransitionState(false).apply { targetState = true } }
                AnimatedVisibility(
                    visibleState = enter,
                    enter = fadeIn(tween(350)) + expandVertically(tween(350))
                ) {
                    val single = apps == null || modules == null
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (apps != null) {
                            StatTile(
                                icon = I.ShieldKey,
                                count = apps,
                                label = "Superuser",
                                detail = "Apps allowed root",
                                flag = null,
                                wide = single,
                                modifier = Modifier.weight(1f),
                                onClick = onOpenSuperuser
                            )
                        }
                        if (modules != null) {
                            val pending = stats?.rebootPending == true
                            StatTile(
                                icon = I.Puzzle,
                                count = modules,
                                label = "Modules",
                                detail = if (pending) "Restart to apply" else "Installed",
                                flag = if (pending) "Restart" else null,
                                wide = single,
                                modifier = Modifier.weight(1f),
                                onClick = onOpenModules
                            )
                        }
                    }
                }
            }

            PhoneCard(home.device)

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
    }

    if (sheet) {
        PermanentSheet(
            onDismiss = { sheet = false },
            onCable = { sheet = false; onPermanentCable() },
            onLocal = { sheet = false; onPermanentLocal() }
        )
    }
}

private fun toneOf(state: HomeViewModel.RootState): Color = when (state) {
    HomeViewModel.RootState.Checking -> C.ink
    is HomeViewModel.RootState.Rooted -> C.ok
    is HomeViewModel.RootState.Denied -> C.mixed
    HomeViewModel.RootState.Missing -> C.muted
}

// ───────────────────────────── answer ─────────────────────────────

private val VERSION_NUMBER = Regex("""\d+(\.\d+)+""")

/** "KernelSU 3.3.0": the engine and its plain version. The full string (git hash and all) is one tap away. */
private fun engineLine(state: HomeViewModel.RootState.Rooted): String =
    listOfNotNull(state.kind.label, state.version?.let { VERSION_NUMBER.find(it)?.value }).joinToString(" ")

private fun engineFull(state: HomeViewModel.RootState.Rooted): String =
    listOfNotNull(state.kind.label, state.version).joinToString(" ")

/**
 * The answer as one wide glass card, 184 dp tall at least. Left: the word (30 sp), the engine, then the
 * one thing to do or know (how long root lasts, or a button). Right: the drawn mark, 92 dp, inside a
 * 124 dp ring of dial ticks. The refresh control floats in the top-right corner.
 */
@Composable
private fun StatusHero(
    state: HomeViewModel.RootState,
    hold: RootHold?,
    tone: Color,
    onRecheck: () -> Unit,
    onGetRoot: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val checking = state == HomeViewModel.RootState.Checking
    val title = when (state) {
        HomeViewModel.RootState.Checking -> "Checking"
        is HomeViewModel.RootState.Rooted -> "Rooted"
        is HomeViewModel.RootState.Denied -> "No root access"
        HomeViewModel.RootState.Missing -> "Not rooted"
    }
    val detail = when (state) {
        HomeViewModel.RootState.Checking -> ""
        is HomeViewModel.RootState.Rooted -> engineLine(state)
        is HomeViewModel.RootState.Denied -> "HermesSU isn't allowed"
        HomeViewModel.RootState.Missing -> "No root on this phone yet"
    }

    Box(Modifier.fillMaxWidth().glass(corner = 28.dp, tint = tone, wash = 0.20f, dashed = state == HomeViewModel.RootState.Missing)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 184.dp).padding(start = 20.dp, top = 20.dp, bottom = 20.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    title,
                    style = T.hero.copy(fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.3).sp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (detail.isNotBlank()) {
                    val tap = if (state is HomeViewModel.RootState.Rooted) {
                        Modifier.softClick(onClickLabel = "Copy version", role = Role.Button, pressedScale = 1f) {
                            clipboard.setText(AnnotatedString(engineFull(state)))
                        }
                    } else Modifier
                    Text(detail, style = T.small, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = tap)
                }
                Spacer(Modifier.height(10.dp))
                when (state) {
                    is HomeViewModel.RootState.Rooted -> HoldPill(hold)
                    is HomeViewModel.RootState.Denied -> HeroButton("Check again", filled = false, onClick = onRecheck)
                    HomeViewModel.RootState.Missing -> HeroButton("Get root", filled = true, onClick = onGetRoot)
                    HomeViewModel.RootState.Checking -> Unit
                }
            }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(124.dp), contentAlignment = Alignment.Center) {
                DialTicks(tone)
                RootHero(state, boxSize = 92.dp)
            }
        }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
                .size(36.dp)
                .clip(CircleShape)
                .softClick(enabled = !checking, onClickLabel = "Check again", role = Role.Button, onClick = onRecheck),
            contentAlignment = Alignment.Center
        ) { Ico(I.Refresh, if (checking) C.track else C.muted, 19.dp) }
    }
}

/** 60 fine ticks around the mark, every fifth one longer and in the state colour, like an instrument dial. */
@Composable
private fun DialTicks(tone: Color) {
    val minor = C.text.copy(alpha = if (C.dark) 0.16f else 0.14f)
    val major = tone.copy(alpha = 0.6f)
    Canvas(Modifier.size(124.dp)) {
        val outer = size.minDimension / 2f - 1.dp.toPx()
        for (i in 0 until 60) {
            val isMajor = i % 5 == 0
            val len = (if (isMajor) 7.dp else 4.dp).toPx()
            val angle = Math.toRadians(i * 6.0 - 90.0)
            val dx = cos(angle).toFloat()
            val dy = sin(angle).toFloat()
            drawLine(
                color = if (isMajor) major else minor,
                start = Offset(center.x + dx * (outer - len), center.y + dy * (outer - len)),
                end = Offset(center.x + dx * outer, center.y + dy * outer),
                strokeWidth = 1.2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

/** How long root lasts, as one glass pill: a drawn icon and words. Colour only backs the words up. */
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
        Modifier
            .clip(CircleShape)
            .background(tone.copy(alpha = 0.16f))
            .border(1.dp, tone.copy(alpha = 0.38f), CircleShape)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Ico(icon, tone, 17.dp)
        Spacer(Modifier.width(7.dp))
        Text(text, style = T.tag.copy(color = C.text, fontSize = 14.sp), maxLines = 1)
    }
}

/** The one action a non-rooted answer offers. 40 dp tall, a full pill. */
@Composable
private fun HeroButton(text: String, filled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .softClick(role = Role.Button, feel = Feel.CLICK, pressedScale = 0.97f, onClick = onClick)
            .height(40.dp)
            .clip(CircleShape)
            .background(if (filled) C.ink else C.inkSoft)
            .border(1.dp, if (filled) Color.White.copy(alpha = 0.20f) else C.ink.copy(alpha = 0.32f), CircleShape)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = T.tag.copy(color = if (filled) C.onInk else C.ink, fontSize = 15.sp), maxLines = 1)
    }
}

// ───────────────────────────── tiles ─────────────────────────────

/** A 40 dp rounded square in the accent, holding a 22 dp line icon. The same badge on both tiles. */
@Composable
private fun TileBadge(icon: ImageVector) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .size(40.dp)
            .clip(shape)
            .background(C.ink.copy(alpha = 0.16f))
            .border(1.dp, C.ink.copy(alpha = 0.30f), shape),
        contentAlignment = Alignment.Center
    ) { Ico(icon, C.ink, 22.dp) }
}

/**
 * One count. Two tiles share a row as squares (badge top, number and word at the bottom, 124 dp tall).
 * Alone it becomes a wide row (80 dp) so a single tile never looks like half a pair. Tap opens its tab.
 */
@Composable
private fun StatTile(
    icon: ImageVector,
    count: Int,
    label: String,
    detail: String,
    flag: String?,
    wide: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val base = modifier
        .softClick(onClickLabel = "Open $label", role = Role.Button, onClick = onClick)
        .glass(corner = 24.dp)
    if (wide) {
        Row(base.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            TileBadge(icon)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(label, style = T.h2)
                Text(detail, style = T.small, maxLines = 1)
            }
            if (flag != null) {
                FlagPill(flag)
                Spacer(Modifier.width(10.dp))
            }
            Text(count.toString(), style = T.hero.copy(fontSize = 28.sp, lineHeight = 32.sp))
            Spacer(Modifier.width(8.dp))
            Ico(I.Chevron, C.muted, 18.dp)
        }
    } else {
        Column(
            base.heightIn(min = 124.dp).padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                TileBadge(icon)
                if (flag != null) FlagPill(flag)
            }
            Column {
                Text(
                    count.toString(),
                    style = T.hero.copy(fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-0.5).sp)
                )
                Text(label, style = T.small, maxLines = 1)
            }
        }
    }
}

/** A short amber note on a tile: a dot and one word. */
@Composable
private fun FlagPill(text: String) {
    Row(
        Modifier.clip(CircleShape).background(C.mixed.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(C.mixed))
        Spacer(Modifier.width(6.dp))
        Text(text, style = T.tag.copy(color = C.text, fontSize = 12.sp), maxLines = 1)
    }
}

// ───────────────────────────── this phone ─────────────────────────────

private class Fact(
    val icon: ImageVector,
    val label: String,
    val value: String,
    val sub: String? = null,
    /** An unusual value worth a second look (unlocked bootloader, permissive SELinux): a small amber dot. */
    val flag: Boolean = false
)

private fun factsOf(d: HostDevice): List<Fact> = buildList {
    val codename = d.codename.takeIf { it.isNotBlank() && !d.name.contains(it, true) }
    add(Fact(I.Phone, "Device", d.name, codename))
    add(Fact(I.Android, "Android", d.android))
    d.securityPatch?.let { add(Fact(I.Tag, "Security patch", it)) }
    add(Fact(I.Tux, "Kernel", d.kernel))
    add(Fact(I.Chip, "Architecture", d.abi))
    add(Fact(I.Database, "Boot slot", d.slot ?: "Not A/B"))
    val unlocked = d.bootloader == HostDevice.Bootloader.UNLOCKED
    add(
        Fact(
            if (unlocked) I.Unlock else I.Lock,
            "Bootloader",
            when (d.bootloader) {
                HostDevice.Bootloader.LOCKED -> "Locked"
                HostDevice.Bootloader.UNLOCKED -> "Unlocked"
                HostDevice.Bootloader.UNKNOWN -> "Unknown"
            },
            flag = unlocked
        )
    )
    add(Fact(I.Shield, "Verified boot", d.verifiedBoot?.replaceFirstChar { it.titlecase(Locale.ROOT) } ?: "Unknown"))
    add(
        Fact(
            I.ShieldOn,
            "SELinux",
            d.selinux ?: "Unknown",
            flag = d.selinux?.equals("Permissive", ignoreCase = true) == true
        )
    )
    if (d.build.isNotBlank()) add(Fact(I.Info, "Build", d.build))
}

/**
 * One glass card: a header (info icon, "This phone") over a hairline, then one row per fact. Every row
 * has the same shape, a 22 dp icon, the caption small and muted, the value below it at body size; long
 * values (kernel, build) wrap. Tap copies the value.
 */
@Composable
private fun PhoneCard(device: HostDevice?) {
    if (device == null) {
        Box(Modifier.fillMaxWidth().height(160.dp))
        return
    }
    val facts = remember(device) { factsOf(device) }
    Column(Modifier.fillMaxWidth().glass(corner = 28.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Ico(I.Info, C.ink, 22.dp)
            Spacer(Modifier.width(10.dp))
            Text("This phone", style = T.h2.copy(fontSize = 19.sp))
        }
        Divider(start = 0.dp)
        facts.forEachIndexed { index, fact ->
            FactRow(fact)
            if (index != facts.lastIndex) Divider(start = 58.dp)
        }
    }
}

@Composable
private fun Divider(start: androidx.compose.ui.unit.Dp) {
    Box(Modifier.fillMaxWidth().padding(start = start).height(0.5.dp).background(C.line))
}

@Composable
private fun FactRow(fact: Fact) {
    val clipboard = LocalClipboardManager.current
    Row(
        Modifier
            .fillMaxWidth()
            .softClick(onClickLabel = "Copy", role = Role.Button, pressedScale = 1f) {
                clipboard.setText(AnnotatedString(fact.value))
            }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(Modifier.width(38.dp).padding(top = 2.dp)) { Ico(fact.icon, C.muted, 22.dp) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(fact.label, style = T.section.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (fact.flag) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(C.mixed))
                    Spacer(Modifier.width(8.dp))
                }
                Text(fact.value, style = T.body)
            }
            if (fact.sub != null) Text(fact.sub, style = T.small)
        }
    }
}

// ───────────────────────────── get root ─────────────────────────────

@Composable
private fun RootOption(icon: ImageVector, tint: Color, title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .softClick(onClickLabel = title, role = Role.Button, onClick = onClick)
            .glass(corner = 24.dp, tint = tint, wash = 0.08f)
            .padding(16.dp),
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
