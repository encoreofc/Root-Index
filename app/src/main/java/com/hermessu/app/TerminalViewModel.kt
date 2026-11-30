package com.hermessu.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hermessu.app.data.log.DebugLog
import com.hermessu.app.data.terminal.FastbootLine
import com.hermessu.app.data.terminal.ShellSession
import kotlinx.coroutines.launch

/**
 * The Terminal tab. Four kinds of session, each with its own scrollback, prompt and history position:
 *
 *  - SHELL     a persistent `sh` on this phone, no root
 *  - ROOT      the same through `su`
 *  - FASTBOOT  text commands to a phone in fastboot mode, over the cable
 *  - ADB       shell commands on a started phone with USB debugging, over the cable
 */
class TerminalViewModel(app: Application) : AndroidViewModel(app) {

    enum class Mode(val label: String) { SHELL("Shell"), ROOT("Root"), FASTBOOT("Fastboot"), ADB("ADB") }

    enum class Kind { COMMAND, OUT, ERR, INFO }

    /** [prompt] is only set on COMMAND lines, so the prompt can be drawn in its own colour. */
    data class Line(val kind: Kind, val text: String, val prompt: String = "")

    var mode by mutableStateOf(Mode.SHELL)
        private set

    var input by mutableStateOf(TextFieldValue(""))

    /** True while a command is running in the current session. */
    var busy by mutableStateOf(false)
        private set

    private var buffers by mutableStateOf<Map<Mode, List<Line>>>(emptyMap())
    private var cwds by mutableStateOf<Map<Mode, String>>(emptyMap())
    private var lastExit by mutableIntStateOf(0)

    private val sessions = HashMap<Mode, ShellSession>()
    private val pending = HashMap<Mode, Int>()
    private val greeted = HashSet<Mode>()

    private val prefs = app.getSharedPreferences("hermessu_terminal", Context.MODE_PRIVATE)
    private val history = ArrayList<String>(prefs.getString(HISTORY_KEY, "").orEmpty().lines().filter { it.isNotBlank() })
    private var historyPos = history.size

    /** Set by the screen so fastboot and ADB commands can reach the cable. */
    var bridge: Bridge? = null

    interface Bridge {
        val fastbootReady: Boolean
        suspend fun fastboot(wire: String): Pair<Boolean, String>
        suspend fun adb(command: String): Pair<Boolean, String>
    }

    fun lines(m: Mode = mode): List<Line> = buffers[m].orEmpty()

    /** What to show in front of the cursor. */
    fun prompt(): String = when (mode) {
        Mode.SHELL -> "${shortDir(cwds[mode])} $"
        Mode.ROOT -> "${shortDir(cwds[mode])} #"
        Mode.FASTBOOT -> "fastboot >"
        Mode.ADB -> "adb >"
    }

    val lastFailed: Boolean get() = lastExit != 0

    fun ensureStarted() {
        greet(mode)
    }

    fun switchTo(next: Mode) {
        if (next == mode) return
        mode = next
        input = TextFieldValue("")
        historyPos = history.size
        busy = (pending[next] ?: 0) > 0
        greet(next)
    }

    // ───────────────────────────── input helpers ─────────────────────────────

    /** Types [text] at the cursor, replacing any selection. */
    fun insert(text: String) {
        val v = input
        val start = v.selection.min
        val end = v.selection.max
        val next = v.text.substring(0, start) + text + v.text.substring(end)
        input = TextFieldValue(next, TextRange(start + text.length))
    }

    /** Puts a ready-made command in the prompt, cursor at the end, without running it. */
    fun fill(text: String) {
        setInput(text)
    }

    fun historyUp() {
        if (history.isEmpty()) return
        historyPos = (historyPos - 1).coerceAtLeast(0)
        setInput(history[historyPos])
    }

    fun historyDown() {
        if (history.isEmpty()) return
        historyPos = (historyPos + 1).coerceAtMost(history.size)
        setInput(if (historyPos >= history.size) "" else history[historyPos])
    }

    private fun setInput(text: String) {
        input = TextFieldValue(text, TextRange(text.length))
    }

    // ───────────────────────────── running commands ─────────────────────────────

    /** Runs what is in the input field. The screen has already asked about anything dangerous. */
    fun submit() {
        val text = input.text.trim()
        input = TextFieldValue("")
        if (text.isEmpty()) {
            add(mode, Line(Kind.COMMAND, "", prompt()))
            return
        }
        remember(text)
        add(mode, Line(Kind.COMMAND, text, prompt()))
        if (builtin(text)) return
        when (mode) {
            Mode.SHELL, Mode.ROOT -> runShell(mode, text)
            Mode.FASTBOOT -> runFastboot(text)
            Mode.ADB -> runAdb(text)
        }
    }

    /** Ctrl-C: stops the running command and keeps the session. */
    fun interrupt() {
        val m = mode
        add(m, Line(Kind.INFO, "^C"))
        when (m) {
            Mode.SHELL, Mode.ROOT -> {
                val session = sessions[m] ?: return
                viewModelScope.launch {
                    val kept = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { session.interrupt() }
                    if (!kept) sessions.remove(m)
                }
            }
            else -> Unit // A fastboot or ADB command cannot be cut off once it is on the cable.
        }
    }

    fun clear() {
        buffers = buffers + (mode to emptyList())
    }

    /** Everything in the current scrollback as plain text, for the clipboard. */
    fun transcript(): String = lines().joinToString("\n") {
        if (it.kind == Kind.COMMAND) "${it.prompt} ${it.text}" else it.text
    }

    private fun builtin(text: String): Boolean {
        when (text) {
            "clear", "cls" -> clear()
            "help", "?" -> help()
            "history" -> history.takeLast(40).forEachIndexed { i, c -> add(mode, Line(Kind.OUT, "${i + 1}  $c")) }
            "log" -> {
                val log = DebugLog.lines.value
                if (log.isEmpty()) add(mode, Line(Kind.INFO, "The app log is empty."))
                else log.takeLast(120).forEach { add(mode, Line(Kind.OUT, it)) }
            }
            else -> return false
        }
        return true
    }

    private fun runShell(m: Mode, text: String) {
        var session = sessions[m]
        if (session == null || !session.isAlive) {
            session = ShellSession(
                root = m == Mode.ROOT,
                home = if (m == Mode.SHELL) getApplication<Application>().filesDir else null,
                onOutput = { out -> viewModelScope.launch { addAll(m, out.map { classify(it) }) } },
                onDone = { exit, cwd ->
                    viewModelScope.launch {
                        if (cwd != null) cwds = cwds + (m to cwd)
                        if (exit != null && m == mode) lastExit = exit
                        val left = ((pending[m] ?: 0) - 1).coerceAtLeast(0)
                        pending[m] = left
                        if (m == mode) busy = left > 0
                    }
                },
                onEnded = {
                    viewModelScope.launch {
                        sessions.remove(m)
                        pending[m] = 0
                        if (m == mode) busy = false
                        add(m, Line(Kind.INFO, "[session ended]"))
                    }
                }
            )
            val failure = session.start()
            if (failure != null) {
                val why = if (m == Mode.ROOT) "$failure. Root is not available here, or HermesSU was not allowed." else failure
                add(m, Line(Kind.ERR, why))
                return
            }
            sessions[m] = session
            pending[m] = 1 // the shell's own start-up marker
        }
        pending[m] = (pending[m] ?: 0) + 1
        if (m == mode) busy = true
        if (!session.send(text)) {
            pending[m] = ((pending[m] ?: 1) - 1).coerceAtLeast(0)
            if (m == mode) busy = (pending[m] ?: 0) > 0
            sessions.remove(m)
            add(m, Line(Kind.ERR, "The session is closed. Run the command again to start a new one."))
        }
    }

    private fun runFastboot(text: String) {
        val bridge = bridge
        if (bridge == null || !bridge.fastbootReady) {
            add(Mode.FASTBOOT, Line(Kind.ERR, "No phone in fastboot mode. Put it in fastboot, connect the cable and allow USB access."))
            return
        }
        when (val parsed = FastbootLine.parse(text)) {
            is FastbootLine.Parsed.Refuse -> add(Mode.FASTBOOT, Line(Kind.ERR, parsed.why))
            is FastbootLine.Parsed.Send -> {
                busy = true
                viewModelScope.launch {
                    val (ok, output) = bridge.fastboot(parsed.wire)
                    lastExit = if (ok) 0 else 1
                    addAll(Mode.FASTBOOT, output.lines().map { Line(if (ok) Kind.OUT else Kind.ERR, it) })
                    if (mode == Mode.FASTBOOT) busy = false
                }
            }
        }
    }

    private fun runAdb(text: String) {
        val bridge = bridge ?: return
        busy = true
        viewModelScope.launch {
            val (ok, output) = bridge.adb(text.removePrefix("adb shell ").removePrefix("adb "))
            lastExit = if (ok) 0 else 1
            val kind = if (ok) Kind.OUT else Kind.ERR
            addAll(Mode.ADB, output.lines().map { Line(kind, it) })
            if (mode == Mode.ADB) busy = false
        }
    }

    // ───────────────────────────── scrollback ─────────────────────────────

    private fun greet(m: Mode) {
        if (!greeted.add(m)) return
        val intro = when (m) {
            Mode.SHELL -> listOf(
                "Shell on this phone, as the app user. No root.",
                "cd and variables stay between commands. Programs that need a full screen (vi, top) do not run here."
            )
            Mode.ROOT -> listOf(
                "Root shell on this phone, through su.",
                "HermesSU must be allowed in your root manager, or nothing will run."
            )
            Mode.FASTBOOT -> listOf(
                "Fastboot over the cable, to a phone in fastboot mode.",
                "Try: getvar all    getvar product    reboot bootloader"
            )
            Mode.ADB -> listOf(
                "Shell on a started phone with USB debugging, over the cable.",
                "Try: getprop ro.build.version.release    dumpsys battery    pm list packages"
            )
        }
        addAll(m, intro.map { Line(Kind.INFO, it) } + Line(Kind.INFO, "Tap a command below to put it in the prompt, then press Send. Type help for more."))
    }

    private fun help() {
        val common = listOf("clear      empty the screen", "history    your last commands", "log        the app's own log (cable traffic)")
        val special = when (mode) {
            Mode.SHELL, Mode.ROOT -> listOf("Ctrl-C     stops the running command", "Up / Down   walk through your history")
            Mode.FASTBOOT -> listOf("getvar <name>   read a value (getvar all lists everything)", "reboot [bootloader|fastboot|recovery]", "flashing / oem ...   sent as typed")
            Mode.ADB -> listOf("Any shell command runs on the other phone, one at a time.", "The first one needs approval on that phone's screen.")
        }
        addAll(mode, (special + common).map { Line(Kind.INFO, it) })
    }

    private fun classify(line: String): Line {
        val clean = ANSI.replace(line, "")
        val bad = clean.contains(": not found") || clean.contains("Permission denied") ||
            clean.contains("No such file or directory") || clean.contains("inaccessible or not found") ||
            clean.contains("Operation not permitted")
        return Line(if (bad) Kind.ERR else Kind.OUT, clean)
    }

    private fun add(m: Mode, line: Line) = addAll(m, listOf(line))

    private fun addAll(m: Mode, new: List<Line>) {
        if (new.isEmpty()) return
        val joined = buffers[m].orEmpty() + new
        buffers = buffers + (m to if (joined.size > MAX_LINES) joined.takeLast(MAX_LINES) else joined)
    }

    private fun remember(text: String) {
        if (history.lastOrNull() != text) history += text
        while (history.size > 200) history.removeAt(0)
        historyPos = history.size
        prefs.edit().putString(HISTORY_KEY, history.joinToString("\n")).apply()
    }

    private fun shortDir(dir: String?): String {
        val d = dir ?: return "~"
        val home = getApplication<Application>().filesDir.absolutePath
        return when {
            d == home -> "~"
            d.startsWith("$home/") -> "~/" + d.removePrefix("$home/")
            d.length > 28 -> "\u2026/" + d.substringAfterLast('/')
            else -> d
        }
    }

    override fun onCleared() {
        super.onCleared()
        sessions.values.forEach { it.close() }
        sessions.clear()
    }

    private companion object {
        const val MAX_LINES = 4000
        const val HISTORY_KEY = "history"
        val ANSI = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]")
    }
}
