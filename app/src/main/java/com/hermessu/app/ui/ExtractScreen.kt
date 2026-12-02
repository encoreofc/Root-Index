package com.hermessu.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermessu.app.ExtractViewModel
import com.hermessu.app.data.extract.PartitionCatalog
import com.hermessu.app.data.extract.PartitionCatalog.Group
import com.hermessu.app.data.extract.PartitionCatalog.Partition
import com.hermessu.app.data.extract.PartitionCatalog.Preset
import com.hermessu.app.data.extract.PartitionExtractor.Item
import com.hermessu.app.data.extract.PartitionExtractor.Outcome
import com.hermessu.app.data.extract.PartitionExtractor.Phase
import com.hermessu.app.data.server.Contribute
import com.hermessu.app.data.server.MatchResult

/**
 * Extract: read partitions of this phone out to files, through root.
 *
 * Top to bottom while choosing: a readout of the partition table (how many, which slot, how much room),
 * a selection card (what is ticked, how much it needs against the free space, quick presets, slot choice,
 * the compare switch), then one collapsible group per kind of partition, then the one action. While it
 * runs the screen shows only the progress and a stop button; afterwards it shows what was saved and its
 * checksums. The work itself lives in [ExtractViewModel], so it carries on when another tab is open.
 */
@Composable
fun ExtractScreen(vm: ExtractViewModel) {
    // A download is saved where the person chooses, through the system "save as" dialog: no storage permission.
    var pendingImage by remember { mutableStateOf<MatchResult.Image?>(null) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val image = pendingImage
        pendingImage = null
        if (uri != null && image != null) vm.downloadFile(image, uri)
    }
    val onDownload: (MatchResult.Image) -> Unit = { image ->
        pendingImage = image
        saver.launch(image.part + ".img")
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        ScreenTitle("Extract", "Read partitions from this phone")
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (val session = vm.session) {
                is ExtractViewModel.Session.Working -> WorkingView(vm, session)
                is ExtractViewModel.Session.Finished -> FinishedView(vm, session)
                ExtractViewModel.Session.Idle -> when (val s = vm.scan) {
                    ExtractViewModel.ScanState.Loading -> Column(
                        Modifier.fillMaxWidth().padding(top = 40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(color = C.ink)
                        Text("Reading the partition table", style = T.body)
                    }
                    is ExtractViewModel.ScanState.NoRoot -> Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Unavailable(
                            title = "Root is not available here",
                            detail = "Extract reads partitions through su. Temporary root is enough. " +
                                "Without root you can still download files from the database below.",
                            extra = s.detail,
                            onRetry = { vm.refresh() }
                        )
                        ServerCard(vm.server, vm.download, onCheck = { vm.checkServer() }, onDownload = onDownload)
                    }
                    is ExtractViewModel.ScanState.Failed -> Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Unavailable(
                            title = "The partition table could not be read",
                            detail = s.reason,
                            extra = null,
                            onRetry = { vm.refresh() }
                        )
                        ServerCard(vm.server, vm.download, onCheck = { vm.checkServer() }, onDownload = onDownload)
                    }
                    is ExtractViewModel.ScanState.Ready -> PickerView(vm, s.scan, onDownload)
                }
            }
        }
    }
}

// ───────────────────────────── states without a list ─────────────────────────────

@Composable
private fun Unavailable(title: String, detail: String, extra: String?, onRetry: () -> Unit) {
    Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Panel(tint = C.mixed) {
            Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IconBadge(I.Info, tint = C.mixed)
                Text(title, style = T.h2)
                Text(detail, style = T.small)
                if (!extra.isNullOrBlank()) Text(extra, style = T.mono)
            }
        }
        GhostButton("Try again", onClick = onRetry)
    }
}

// ───────────────────────────── choosing ─────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PickerView(vm: ExtractViewModel, scan: PartitionCatalog.Scan, onDownload: (MatchResult.Image) -> Unit) {
    val list = vm.visible()
    val selected = vm.selected
    val count = list.count { it.node in selected }
    val bytes = vm.selectedBytes()
    val free = scan.freeBytes
    val over = free != null && bytes + MARGIN > free
    val haptics = LocalHaptics.current
    val liveCount = vm.liveShareableCount()
    val blocked = vm.shareBlockedReason()
    val showLive = liveCount > 0 || blocked != null || vm.contribute !is Contribute.State.Idle

    // User data is huge and personal: ask once before anything puts it on the list.
    var dataAck by rememberSaveable { mutableStateOf(false) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun guarded(includesData: Boolean, action: () -> Unit) {
        if (includesData && !dataAck) pending = action else action()
    }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(top = 10.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "readout") { Readout(scan, list, onRefresh = { vm.refresh() }) }

            item(key = "server") {
                ServerCard(vm.server, vm.download, onCheck = { vm.checkServer() }, onDownload = onDownload)
            }

            if (showLive) {
                item(key = "live") {
                    ContributeCard(
                        vm.contribute,
                        liveCount,
                        onShare = { vm.shareLive() },
                        live = true,
                        onClose = { vm.clearShare() },
                        blockedReason = blocked
                    )
                }
            }

            item(key = "selection") {
                SelectionCard(
                    count = count,
                    bytes = bytes,
                    free = free,
                    over = over,
                    isActive = { PartitionCatalog.pick(it, list) == selected },
                    onPreset = { preset ->
                        guarded(preset == Preset.EVERYTHING) { vm.applyPreset(preset) }
                    },
                    slotted = scan.slotted && scan.activeSlot.isNotEmpty(),
                    slotName = scan.activeSlot.removePrefix("_").uppercase(),
                    bothSlots = vm.bothSlots,
                    onBothSlots = { vm.changeBothSlots(it) },
                    verify = vm.verify,
                    onVerify = {
                        haptics.toggle(it)
                        vm.changeVerify(it)
                    }
                )
            }

            for (group in Group.entries) {
                val members = list.filter { it.group == group }
                if (members.isEmpty()) continue
                val open = group in vm.expanded
                val ticked = members.count { it.node in selected }

                item(key = "head-${group.name}") {
                    GroupHeader(
                        group = group,
                        members = members,
                        ticked = ticked,
                        open = open,
                        onOpen = { vm.toggleExpanded(group) },
                        onAll = {
                            val on = ticked < members.size
                            guarded(on && group == Group.DATA) { vm.setGroup(group, on) }
                        }
                    )
                }
                if (open) {
                    item(key = "body-${group.name}") {
                        Panel {
                            Text(
                                groupNote(group),
                                style = T.small,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp)
                            )
                            members.forEach { p ->
                                Hairline()
                                PartitionRow(
                                    p = p,
                                    scan = scan,
                                    checked = p.node in selected,
                                    onToggle = {
                                        val turningOn = p.node !in selected
                                        guarded(turningOn && p.group == Group.DATA) { vm.toggle(p.node) }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val notice = vm.notice
            if (notice != null) {
                Panel(tint = C.bad) { Text(notice, style = T.small, modifier = Modifier.padding(14.dp)) }
            }
            PrimaryButton(
                text = when {
                    count == 0 -> "Choose partitions"
                    over -> "Not enough free space"
                    else -> "Extract $count · ${PartitionCatalog.formatSize(bytes)}"
                },
                icon = I.Extract,
                enabled = count > 0 && !over
            ) { vm.start() }
        }
    }

    val action = pending
    if (action != null) {
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Include user data?") },
            text = {
                Text(
                    "User data holds your apps and files and is often tens of GiB. It is copied as raw blocks, " +
                        "normally still encrypted, and will fill the free space quickly."
                )
            },
            confirmButton = {
                SoftTextButton(onClick = {
                    dataAck = true
                    pending = null
                    action()
                }) { Text("Include") }
            },
            dismissButton = { SoftTextButton(onClick = { pending = null }) { Text("Cancel") } }
        )
    }
}

private const val MARGIN = 64L * 1024 * 1024

private fun groupNote(group: Group): String = when (group) {
    Group.IDENTITY -> group.blurb + " Keep these files private."
    Group.DATA -> group.blurb + " Raw copy, usually encrypted."
    else -> group.blurb
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Readout(scan: PartitionCatalog.Scan, list: List<Partition>, onRefresh: () -> Unit) {
    Panel {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("PARTITION TABLE", style = T.section, modifier = Modifier.weight(1f))
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .softClick(onClickLabel = "Read the table again", role = Role.Button, onClick = onRefresh),
                    contentAlignment = Alignment.Center
                ) { Ico(I.Refresh, C.ink, 20.dp) }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Cell("Found", list.size.toString(), if (scan.partitions.size > list.size) "of ${scan.partitions.size}" else "partitions", Modifier.weight(1f))
                CellDivider()
                Cell(
                    "Slot",
                    if (!scan.slotted) "—" else scan.activeSlot.removePrefix("_").uppercase().ifEmpty { "?" },
                    if (!scan.slotted) "single" else "active",
                    Modifier.weight(1f)
                )
                CellDivider()
                Cell(
                    "Free",
                    scan.freeBytes?.let { PartitionCatalog.formatSize(it).substringBefore(' ') } ?: "—",
                    scan.freeBytes?.let { PartitionCatalog.formatSize(it).substringAfter(' ') } ?: "unknown",
                    Modifier.weight(1f)
                )
            }

            val counts = Group.entries.map { g -> g to list.count { it.group == g } }.filter { it.second > 0 }
            GroupStrip(counts.map { (g, n) -> g.tint() to n })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                counts.forEach { (g, n) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(g.tint()))
                        Spacer(Modifier.width(6.dp))
                        Text("${g.label} $n", style = TextStyle(fontSize = 12.sp, color = C.muted, lineHeight = 16.sp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Cell(label: String, value: String, sub: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label.uppercase(), style = T.section)
        Text(
            value,
            style = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, color = C.text, lineHeight = 30.sp),
            maxLines = 1
        )
        Text(sub, style = TextStyle(fontSize = 12.sp, color = C.muted, lineHeight = 16.sp))
    }
}

@Composable
private fun CellDivider() {
    Box(Modifier.width(0.5.dp).height(44.dp).background(C.line))
}

/** One bar, one coloured segment per kind of partition, wide in proportion to how many there are. */
@Composable
private fun GroupStrip(parts: List<Pair<Color, Int>>) {
    val total = parts.sumOf { it.second }.coerceAtLeast(1)
    Canvas(Modifier.fillMaxWidth().height(10.dp)) {
        val gap = 3.dp.toPx()
        val usable = size.width - gap * (parts.size - 1).coerceAtLeast(0)
        var x = 0f
        parts.forEach { (color, n) ->
            val w = usable * n / total
            drawRoundRect(color, Offset(x, 0f), Size(w, size.height), CornerRadius(size.height / 2f))
            x += w + gap
        }
    }
}

@Composable
private fun SelectionCard(
    count: Int,
    bytes: Long,
    free: Long?,
    over: Boolean,
    isActive: (Preset) -> Boolean,
    onPreset: (Preset) -> Unit,
    slotted: Boolean,
    slotName: String,
    bothSlots: Boolean,
    onBothSlots: (Boolean) -> Unit,
    verify: Boolean,
    onVerify: (Boolean) -> Unit
) {
    Panel(tint = if (over) C.bad else null) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text("SELECTED", style = T.section)
                    Text("$count partition${if (count == 1) "" else "s"}", style = T.h2)
                }
                Text(
                    PartitionCatalog.formatSize(bytes),
                    style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, color = if (over) C.bad else C.text)
                )
            }

            if (free != null) {
                Meter((bytes.toDouble() / free.coerceAtLeast(1)).toFloat(), if (over) C.bad else C.ink)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (over) {
                        Ico(I.Warning, C.bad, 16.dp)
                        Spacer(Modifier.width(6.dp))
                        Text("More than the free space", style = T.small.copy(color = C.bad), modifier = Modifier.weight(1f))
                    } else {
                        Text("of ${PartitionCatalog.formatSize(free)} free", style = T.small, modifier = Modifier.weight(1f))
                    }
                }
            }

            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Preset.entries.forEach { preset ->
                    PresetChip(preset.label, active = preset != Preset.NONE && isActive(preset)) { onPreset(preset) }
                }
            }

            if (slotted) {
                Segmented(
                    options = listOf("Active slot ($slotName)", "Both slots"),
                    selected = if (bothSlots) 1 else 0,
                    onSelect = { onBothSlots(it == 1) }
                )
            }

            Hairline()
            Row(
                Modifier
                    .fillMaxWidth()
                    .softToggleable(verify, Role.Switch) { onVerify(it) }
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Compare with the partition", style = T.body)
                    Text("Reads each partition twice to prove the file is identical. Slower.", style = T.small)
                }
                Spacer(Modifier.width(12.dp))
                SoftSwitch(checked = verify, onCheckedChange = null)
            }
        }
    }
}

@Composable
private fun PresetChip(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .background(if (active) C.inkSoft else C.chip)
            .border(1.dp, if (active) C.ink.copy(alpha = 0.4f) else Color.Transparent, CircleShape)
            .softClick(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = T.tag.copy(color = if (active) C.ink else C.text), maxLines = 1)
    }
}

@Composable
private fun GroupHeader(
    group: Group,
    members: List<Partition>,
    ticked: Int,
    open: Boolean,
    onOpen: () -> Unit,
    onAll: () -> Unit
) {
    val turn by animateFloatAsState(if (open) 180f else 0f, tween(220), label = "group-chevron")
    val size = members.sumOf { it.size ?: 0L }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .softClick(onClickLabel = if (open) "Collapse ${group.label}" else "Expand ${group.label}", role = Role.Button, onClick = onOpen),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GroupBadge(group)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(group.label, style = T.h2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${members.size} · ${PartitionCatalog.formatSize(size)}" + if (ticked > 0) " · $ticked ticked" else "",
                    style = T.small
                )
            }
            Ico(I.Expand, C.muted, 20.dp, Modifier.graphicsLayer { rotationZ = turn })
            Spacer(Modifier.width(6.dp))
        }
        Box(
            Modifier
                .heightIn(min = 40.dp)
                .clip(CircleShape)
                .background(C.inkSoft)
                .softClick(role = Role.Button, onClick = onAll)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(if (ticked < members.size) "All" else "None", style = T.tag.copy(color = C.ink))
        }
    }
}

@Composable
private fun GroupBadge(group: Group, size: Dp = 36.dp) {
    val tint = group.tint()
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(11.dp))
            .background(tint.copy(alpha = 0.16f))
            .border(1.dp, tint.copy(alpha = 0.32f), RoundedCornerShape(11.dp)),
        contentAlignment = Alignment.Center
    ) { Ico(group.icon(), tint, 20.dp) }
}

@Composable
private fun PartitionRow(p: Partition, scan: PartitionCatalog.Scan, checked: Boolean, onToggle: () -> Unit) {
    val detail = rowDetail(p, scan)
    Row(
        Modifier
            .fillMaxWidth()
            .softToggleable(checked, Role.Checkbox) { onToggle() }
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CheckBox(checked)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                p.node,
                style = TextStyle(fontSize = 16.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, color = C.text, lineHeight = 21.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (detail.isNotEmpty()) Text(detail, style = TextStyle(fontSize = 12.sp, color = C.muted, lineHeight = 16.sp))
        }
        Spacer(Modifier.width(10.dp))
        Text(
            PartitionCatalog.formatSize(p.size),
            style = TextStyle(fontSize = 13.sp, fontFamily = FontFamily.Monospace, color = C.muted, lineHeight = 18.sp),
            textAlign = TextAlign.End,
            maxLines = 1
        )
    }
}

private fun rowDetail(p: Partition, scan: PartitionCatalog.Scan): String {
    val parts = ArrayList<String>()
    if (p.slot.isNotEmpty()) {
        val letter = p.slot.removePrefix("_").uppercase()
        parts += if (p.slot == scan.activeSlot) "slot $letter, active" else "slot $letter"
    }
    if (p.origin == PartitionCatalog.Origin.MAPPER) parts += "inside super"
    return parts.joinToString(" · ")
}

@Composable
private fun CheckBox(on: Boolean) {
    val fill by animateColorAsState(if (on) C.ink else Color.Transparent, tween(140), label = "check-fill")
    val rim = if (on) C.ink else C.muted.copy(alpha = 0.55f)
    Box(
        Modifier
            .size(24.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(fill)
            .border(1.5.dp, rim, RoundedCornerShape(7.dp)),
        contentAlignment = Alignment.Center
    ) { if (on) Ico(I.Check, C.onInk, 15.dp) }
}

// ───────────────────────────── running ─────────────────────────────

@Composable
private fun WorkingView(vm: ExtractViewModel, s: ExtractViewModel.Session.Working) {
    // The screen must not turn off halfway through a multi-minute copy.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val p = s.progress
    val size = p.partition.size
    val copyFraction = when {
        p.phase != Phase.COPY -> if (p.phase == Phase.HASH || p.phase == Phase.VERIFY) null else 1f
        size != null && size > 0 -> (p.copied.toDouble() / size).toFloat()
        else -> null
    }
    val doneNow = p.doneBytes + if (size != null) p.copied.coerceAtMost(size) else p.copied
    val overall = if (p.totalBytes > 0) (doneNow.toDouble() / p.totalBytes).toFloat() else null

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 10.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Panel(tint = C.ink) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("EXTRACTING ${p.index + 1} OF ${p.total}", style = T.section)
                Text(
                    p.partition.node,
                    style = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = C.text, lineHeight = 34.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(p.phase.label, style = T.small)
                Meter(copyFraction, C.ink)
                Row {
                    Text(
                        if (p.phase == Phase.COPY) "${PartitionCatalog.formatSize(p.copied)} of ${PartitionCatalog.formatSize(size)}" else PartitionCatalog.formatSize(size),
                        style = T.mono,
                        modifier = Modifier.weight(1f)
                    )
                    if (p.phase == Phase.COPY && copyFraction != null) Text("${(copyFraction * 100).toInt().coerceIn(0, 100)}%", style = T.mono)
                }
                Hairline()
                Text("OVERALL", style = T.section)
                Meter(overall, C.ok)
                Row {
                    Text("${PartitionCatalog.formatSize(doneNow)} of ${PartitionCatalog.formatSize(p.totalBytes)}", style = T.mono, modifier = Modifier.weight(1f))
                    if (overall != null) Text("${(overall * 100).toInt().coerceIn(0, 100)}%", style = T.mono)
                }
            }
        }

        if (s.finished.isNotEmpty()) {
            Section("Done so far")
            Panel {
                s.finished.forEachIndexed { i, item ->
                    if (i > 0) Hairline()
                    ResultRow(item, verified = vm.verify)
                }
            }
        }

        Text("Keep the app open. Large partitions take a few minutes.", style = T.small, modifier = Modifier.padding(horizontal = 4.dp))
        DangerButton(if (s.cancelling) "Stopping" else "Stop", enabled = !s.cancelling) { vm.cancel() }
    }
}

@Composable
private fun Meter(fraction: Float?, tint: Color) {
    val shape = RoundedCornerShape(50)
    if (fraction == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth().height(8.dp).clip(shape), color = tint, trackColor = C.track)
    } else {
        val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(400), label = "meter")
        Box(Modifier.fillMaxWidth().height(8.dp).clip(shape).background(C.track)) {
            Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(shape).background(tint))
        }
    }
}

@Composable
private fun DangerButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .softClick(enabled = enabled, role = Role.Button, pressedScale = 0.98f, onClick = onClick)
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (enabled) C.bad.copy(alpha = 0.12f) else C.chip)
            .border(1.dp, if (enabled) C.bad.copy(alpha = 0.3f) else Color.Transparent, RoundedCornerShape(14.dp))
            .padding(horizontal = 20.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ico(I.Stop, if (enabled) C.bad else C.muted, 18.dp)
            Spacer(Modifier.width(8.dp))
            Text(text, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium, color = if (enabled) C.bad else C.muted))
        }
    }
}

// ───────────────────────────── result ─────────────────────────────

@Composable
private fun FinishedView(vm: ExtractViewModel, s: ExtractViewModel.Session.Finished) {
    val clipboard = LocalClipboardManager.current
    val items = s.items
    val savedCount = items.count { it.saved }
    val okCount = items.count { it.outcome == Outcome.OK }
    val problems = items.count { it.outcome == Outcome.MISMATCH || it.outcome == Outcome.FAILED }
    val mark = when {
        items.isEmpty() || s.cancelled -> Mark.UNKNOWN
        problems == 0 && !s.cancelled && okCount == items.size -> Mark.YES
        savedCount == 0 -> Mark.NO
        else -> Mark.UNKNOWN
    }
    val tone = when (mark) {
        Mark.YES -> C.ok
        Mark.NO -> C.bad
        Mark.UNKNOWN -> C.mixed
    }
    val headline = when {
        s.cancelled -> "Stopped"
        mark == Mark.YES -> "$savedCount saved"
        savedCount == 0 -> "Nothing was saved"
        else -> "$savedCount of ${items.size} saved"
    }
    val sub = when {
        s.cancelled -> "$savedCount finished before you stopped."
        mark == Mark.YES && vm.verify -> "Every file matches its partition."
        mark == Mark.YES -> "Every file has its SHA-256 recorded."
        problems > 0 -> "$problems need attention. See below."
        else -> "Some could not be fully checked."
    }
    val sums = items.filter { it.saved && it.sha256 != null }
        .joinToString("\n") { "${it.sha256}  ${PartitionCatalog.safeName(it.partition.node)}.img" }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 10.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Panel(tint = tone) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusMark(mark, 44.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(headline, style = T.hero)
                        Text(sub, style = T.small)
                    }
                }
                if (savedCount > 0) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(C.chip)
                            .padding(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Ico(I.Folder, C.muted, 18.dp, Modifier.padding(top = 2.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(s.folder, style = T.mono.copy(color = C.text), modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) { GhostButton("Copy path") { clipboard.setText(AnnotatedString(s.folder)) } }
                        if (sums.isNotEmpty()) {
                            Box(Modifier.weight(1f)) { GhostButton("Copy checksums") { clipboard.setText(AnnotatedString(sums)) } }
                        }
                    }
                    if (!s.manifestSaved) {
                        Text("The checksum list and manifest could not be written next to the files.", style = T.small.copy(color = C.mixed))
                    }
                }
            }
        }

        if (items.isNotEmpty()) {
            Section("Files")
            Panel {
                items.forEachIndexed { i, item ->
                    if (i > 0) Hairline()
                    ResultRow(item, verified = vm.verify, onCopy = item.sha256?.let { sha -> { clipboard.setText(AnnotatedString(sha)) } })
                }
            }
        }
        val shareable = vm.shareableCount()
        val blockedNow = vm.shareBlockedReason()
        if (shareable > 0 || blockedNow != null || vm.contribute !is Contribute.State.Idle) {
            Section("Share")
            ContributeCard(vm.contribute, shareable, onShare = { vm.shareBootFiles() }, blockedReason = blockedNow)
        }
        PrimaryButton("Done", I.Check) { vm.dismissResult() }
    }
}

@Composable
private fun ResultRow(item: Item, verified: Boolean, onCopy: (() -> Unit)? = null) {
    val (mark, word) = when (item.outcome) {
        Outcome.OK -> Mark.YES to if (verified) "Verified" else "Saved"
        Outcome.NOT_CONFIRMED -> Mark.UNKNOWN to "Unchecked"
        Outcome.MISMATCH -> Mark.NO to "Mismatch"
        Outcome.FAILED -> Mark.NO to "Failed"
        Outcome.CANCELLED -> Mark.UNKNOWN to "Stopped"
    }
    val line = when {
        item.detail != null -> item.detail
        item.sha256 != null -> item.sha256.take(8) + "…" + item.sha256.takeLast(8)
        else -> null
    }
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onCopy != null) Modifier.softClick(onClickLabel = "Copy SHA-256", role = Role.Button, onClick = onCopy) else Modifier)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StatusMark(mark, 28.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.partition.node,
                style = TextStyle(fontSize = 16.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, color = C.text, lineHeight = 21.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (line != null) {
                Text(
                    line,
                    style = TextStyle(
                        fontSize = 12.sp,
                        fontFamily = if (item.detail == null) FontFamily.Monospace else FontFamily.Default,
                        color = if (item.detail == null) C.muted else C.bad,
                        lineHeight = 16.sp
                    )
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Tag(word, mark.color())
            val size = item.partition.size
            if (size != null && size > 0) {
                Text(PartitionCatalog.formatSize(size), style = TextStyle(fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = C.muted, lineHeight = 18.sp))
            }
        }
    }
}

// ───────────────────────────── group look ─────────────────────────────

private fun Group.tint(): Color = when (this) {
    Group.BOOT -> C.ink
    Group.BOOTLOADER -> if (C.dark) Color(0xFFBF5AF2) else Color(0xFF8E3FC4)
    Group.FIRMWARE -> if (C.dark) Color(0xFF40C8E0) else Color(0xFF0A7C93)
    Group.IDENTITY -> C.mixed
    Group.SYSTEM -> C.ok
    Group.OTHER -> C.muted
    Group.DATA -> C.bad
}

private fun Group.icon() = when (this) {
    Group.BOOT -> I.Bolt
    Group.BOOTLOADER -> I.Chip
    Group.FIRMWARE -> I.Signal
    Group.IDENTITY -> I.Key
    Group.SYSTEM -> I.Layers
    Group.OTHER -> I.Storage
    Group.DATA -> I.Database
}
