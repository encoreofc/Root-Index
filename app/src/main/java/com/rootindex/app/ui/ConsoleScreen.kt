package com.rootindex.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rootindex.app.ConnectStatus
import com.rootindex.app.MainViewModel
import com.rootindex.app.data.console.ConsoleCommand
import com.rootindex.app.data.log.DebugLog

@Composable
fun ConsoleScreen(vm: MainViewModel, onBack: () -> Unit) {
    val console = vm.console
    val lines by DebugLog.lines.collectAsState()
    val clipboard = LocalClipboardManager.current
    val blocked = vm.consoleBlocked()
    val inFastboot = vm.ui.status == ConnectStatus.CONNECTED
    var pending by remember { mutableStateOf<ConsoleCommand?>(null) }
    var copied by remember(lines.size) { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        BackButton(onBack)
        ScreenTitle("Console", "Run commands and read the raw log")

        if (blocked != null) Panel(tint = C.mixed) { InfoLine(I.Info, blocked) }

        console.running?.let { title ->
            Panel {
                Column(
                    Modifier.fillMaxWidth().padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(color = C.ink)
                    Text(console.note ?: title, style = T.body, textAlign = TextAlign.Center)
                }
            }
        }

        if (console.running == null && console.resultTitle != null) {
            Panel(tint = if (console.ok) C.ok else C.bad) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(console.resultTitle, style = T.h2)
                    SelectionContainer {
                        Text(
                            console.output.orEmpty().ifBlank { "(no output)" },
                            style = T.mono,
                            modifier = Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())
                        )
                    }
                }
            }
        }

        val idle = console.running == null && blocked == null

        Section("In fastboot mode")
        if (!inFastboot) Centered("Connect a phone in fastboot mode to use these.")
        ConsoleCommand.ALL.filter { it.link == ConsoleCommand.Link.FASTBOOT }.forEach { command ->
            GhostButton(command.title, enabled = idle && inFastboot) {
                if (command.confirm != null) pending = command else vm.runConsole(command)
            }
        }

        Section("In Android, with USB debugging")
        ConsoleCommand.ALL.filter { it.link == ConsoleCommand.Link.ADB }.forEach { command ->
            GhostButton(command.title, enabled = idle) {
                if (command.confirm != null) pending = command else vm.runConsole(command)
            }
        }

        Section("Raw log")
        val logScroll = rememberScrollState()
        // Keep the newest line in view as the log grows.
        LaunchedEffect(lines.size, logScroll.maxValue) { logScroll.scrollTo(logScroll.maxValue) }
        Panel {
            SelectionContainer {
                Text(
                    if (lines.isEmpty()) "Nothing logged yet." else lines.takeLast(300).joinToString("\n"),
                    style = T.mono,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp).verticalScroll(logScroll).padding(18.dp)
                )
            }
        }
        GhostButton(if (copied) "Log copied" else "Copy the whole log", enabled = lines.isNotEmpty()) {
            clipboard.setText(AnnotatedString(lines.joinToString("\n")))
            copied = true
        }
        GhostButton("Clear the log", enabled = lines.isNotEmpty()) { DebugLog.clear() }
        Centered("Serial numbers and unlock tokens are hidden in the log. Read it once before you share it.")
    }

    pending?.let { command ->
        AlertDialog(
            onDismissRequest = { pending = null },
            containerColor = C.solid,
            title = { Text("${command.title}?", style = T.h2) },
            text = { Text(command.confirm.orEmpty(), style = T.small) },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    vm.runConsole(command)
                }) { Text("Run", style = T.body.copy(fontWeight = FontWeight.SemiBold)) }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text("Cancel", style = T.body) }
            }
        )
    }
}
