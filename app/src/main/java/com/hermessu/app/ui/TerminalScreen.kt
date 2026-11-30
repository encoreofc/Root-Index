package com.hermessu.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermessu.app.MainViewModel
import com.hermessu.app.TerminalViewModel
import com.hermessu.app.TerminalViewModel.Mode
import com.hermessu.app.data.terminal.Danger
import com.hermessu.app.data.terminal.QuickCommands

private val Mono = FontFamily.Monospace

/**
 * The Terminal tab. A dark terminal surface with a scrollback and a prompt, a bar of keys a phone keyboard
 * lacks, and four kinds of session: shell, root shell, fastboot and ADB. See [TerminalViewModel].
 */
@Composable
fun TerminalScreen(term: TerminalViewModel, vm: MainViewModel) {
    val clipboard = LocalClipboardManager.current
    var danger by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }

    LaunchedEffect(vm) {
        term.bridge = object : TerminalViewModel.Bridge {
            override val fastbootReady: Boolean get() = vm.fastbootReady
            override suspend fun fastboot(wire: String) = vm.terminalFastboot(wire)
            override suspend fun adb(command: String) = vm.terminalAdb(command)
        }
    }
    val mode = term.mode
    LaunchedEffect(mode) { term.ensureStarted() }

    val lines = term.lines(mode)
    val listState = rememberLazyListState()
    LaunchedEffect(lines.size, mode) {
        if (lines.isNotEmpty()) listState.scrollToItem(lines.size - 1)
    }

    fun run() {
        val text = term.input.text.trim()
        val warning = if (text.isEmpty()) null else Danger.check(fastboot = mode == Mode.FASTBOOT, line = text)
        if (warning != null) danger = warning else term.submit()
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Terminal", style = T.title, modifier = Modifier.weight(1f).semantics { heading() })
            BarAction(I.Copy, "Copy the screen") { clipboard.setText(AnnotatedString(term.transcript())) }
            BarAction(I.Trash, "Clear the screen") { term.clear() }
        }
        Segmented(Mode.entries.map { it.label }, mode.ordinal, { term.switchTo(Mode.entries[it]) })
        if (mode == Mode.FASTBOOT) {
            if (vm.fastbootReady) Tag("Phone connected", C.ok) else Tag("No phone in fastboot mode", C.mixed)
        }

        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(C.termBg)
        ) {
            // The Box owns the weight, so the prompt row below always keeps its own height.
            Box(Modifier.weight(1f).fillMaxWidth()) {
                SelectionContainer {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                focus.requestFocus()
                            },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        items(count = lines.size) { index -> TermLine(lines[index]) }
                    }
                }
            }
            PromptRow(term, focus, onRun = { run() })
        }

        QuickBar(term, mode)

        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            KeyCap("Ctrl-C") { term.interrupt() }
            KeyCap("\u2191") { term.historyUp() }
            KeyCap("\u2193") { term.historyDown() }
            listOf("/", "-", "|", "~", "$", ">", "*", "&", ";", "\"", "'", "\\").forEach { key ->
                KeyCap(key) { term.insert(key) }
            }
        }
    }

    danger?.let { warning ->
        AlertDialog(
            onDismissRequest = { danger = null },
            containerColor = C.solid,
            title = { Text("Run this command?", style = T.h2) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(warning, style = T.small)
                    Text(term.input.text.trim(), style = T.mono.copy(color = C.text))
                }
            },
            confirmButton = {
                SoftTextButton(onClick = {
                    danger = null
                    term.submit()
                }) { Text("Run", style = T.body.copy(color = C.bad, fontWeight = FontWeight.SemiBold)) }
            },
            dismissButton = {
                SoftTextButton(onClick = { danger = null }) { Text("Cancel", style = T.body) }
            }
        )
    }
}

@Composable
private fun PromptRow(term: TerminalViewModel, focus: FocusRequester, onRun: () -> Unit) {
    val promptColor = if (term.lastFailed) C.termRed else C.termGreen
    val field = TextStyle(fontFamily = Mono, fontSize = 14.sp, lineHeight = 20.sp, color = C.termText)
    Row(
        Modifier.fillMaxWidth().background(C.termKey).padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(term.prompt(), style = field.copy(color = promptColor, fontWeight = FontWeight.Bold))
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = term.input,
            onValueChange = { term.input = it },
            textStyle = field,
            singleLine = true,
            cursorBrush = SolidColor(C.termGreen),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Send
            ),
            keyboardActions = KeyboardActions(onSend = { onRun() }),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).focusRequester(focus),
            decorationBox = { inner ->
                Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) { inner() }
            }
        )
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .softClick(onClickLabel = "Run", role = Role.Button, feel = Feel.CLICK, onClick = onRun),
            contentAlignment = Alignment.Center
        ) {
            if (term.busy) CircularProgressIndicator(Modifier.size(20.dp), color = C.termGreen, strokeWidth = 2.dp)
            else Ico(I.Send, C.termGreen, 22.dp)
        }
    }
}

@Composable
private fun TermLine(line: TerminalViewModel.Line) {
    val base = TextStyle(fontFamily = Mono, fontSize = 13.sp, lineHeight = 18.sp, color = C.termText)
    when (line.kind) {
        TerminalViewModel.Kind.COMMAND -> Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = C.termGreen, fontWeight = FontWeight.Bold)) { append(line.prompt) }
                append(" ")
                withStyle(SpanStyle(color = C.termText, fontWeight = FontWeight.Medium)) { append(line.text) }
            },
            style = base
        )
        TerminalViewModel.Kind.OUT -> Text(line.text, style = base)
        TerminalViewModel.Kind.ERR -> Text(line.text, style = base.copy(color = C.termRed))
        TerminalViewModel.Kind.INFO -> Text(line.text, style = base.copy(color = C.termDim))
    }
}

/**
 * Ready-made commands for the current session: a row of groups (Info, Reboot, Vivo, ...) and under it the
 * commands of the chosen group. A tap fills the prompt; Send runs it.
 */
@Composable
private fun QuickBar(term: TerminalViewModel, mode: Mode) {
    val groups = QuickCommands.groups(mode)
    var picked by remember(mode) { mutableStateOf(0) }
    val group = groups[picked.coerceIn(0, groups.lastIndex)]
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            groups.forEachIndexed { i, g ->
                GroupPill(g.label, selected = g === group) { picked = i }
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            group.commands.forEach { command -> CommandChip(command) { term.fill(command) } }
        }
        group.note?.let { Text(it, style = T.small.copy(fontSize = 13.sp, lineHeight = 18.sp)) }
    }
}

@Composable
private fun GroupPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .softClick(role = Role.Button, pressedScale = 0.96f, onClick = onClick)
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) C.ink else C.termBg)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = TextStyle(
                fontSize = 14.sp,
                color = if (selected) C.termText else C.termDim,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            )
        )
    }
}

@Composable
private fun CommandChip(command: String, onClick: () -> Unit) {
    Box(
        Modifier
            .softClick(onClickLabel = "Put in the prompt", role = Role.Button, pressedScale = 0.96f, onClick = onClick)
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(C.termBg)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(command, style = TextStyle(fontFamily = Mono, fontSize = 13.sp, color = C.termText), maxLines = 1)
    }
}

@Composable
private fun KeyCap(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .softClick(role = Role.Button, pressedScale = 0.95f, onClick = onClick)
            .widthIn(min = 42.dp)
            .heightIn(min = 38.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(C.termBg)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = TextStyle(fontFamily = Mono, fontSize = 14.sp, color = C.termText, fontWeight = FontWeight.Medium))
    }
}

@Composable
private fun BarAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .softClick(onClickLabel = label, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Ico(icon, C.ink, 22.dp) }
}
