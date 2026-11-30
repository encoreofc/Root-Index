package com.rootindex.app.data.terminal

import com.rootindex.app.data.su.RootShell
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * One long-lived `sh` on this phone, as the app user or, with [root], through `su`.
 *
 * It is a line shell, not a full terminal emulator: there is no pseudo-terminal, so full-screen programs
 * (vi, top, less) cannot run. What it does keep, like a real shell, is the working directory, variables
 * and functions between commands.
 *
 * Each command is run with `eval` and its input closed, so a program that waits for typing cannot swallow
 * the line that follows it. After every command the shell prints a marker line with the exit status and
 * the current directory; the reader strips that line and reports it separately.
 */
class ShellSession(
    private val root: Boolean,
    private val home: File?,
    private val onOutput: (List<String>) -> Unit,
    private val onDone: (exit: Int?, cwd: String?) -> Unit,
    private val onEnded: () -> Unit
) {
    private val mark = "__RI" + java.lang.Long.toHexString(System.nanoTime()) + "__"
    private var process: Process? = null
    private var writer: BufferedWriter? = null

    @Volatile
    private var pid: Int? = null

    val isAlive: Boolean get() = process?.isAlive == true

    /** Starts the shell. Returns null on success, or a short reason. */
    fun start(): String? {
        return try {
            val builder = if (root) {
                RootShell.command("sh")
            } else {
                ProcessBuilder("sh").redirectErrorStream(true).also { b ->
                    home?.let {
                        b.directory(it)
                        b.environment()["HOME"] = it.absolutePath
                        b.environment()["TMPDIR"] = it.absolutePath
                    }
                }
            }
            builder.environment()["TERM"] = "dumb"
            val p = builder.start()
            process = p
            writer = p.outputStream.bufferedWriter()
            thread(isDaemon = true, name = "terminal-reader") { read(p) }
            // Ask the shell for its own process id (used to stop the running command) and the first directory.
            write("printf '%s%s\\n' '${mark}P' \"\$\$\"\nprintf '%s0:%s\\n' '$mark' \"\$PWD\"\n")
            null
        } catch (e: Exception) {
            e.message ?: e.javaClass.simpleName
        }
    }

    /** Runs [command] in the session. Nothing is written when the session has ended. */
    fun send(command: String): Boolean {
        val quoted = "'" + command.replace("'", "'\\''") + "'"
        return write("eval $quoted </dev/null\nprintf '%s%d:%s\\n' '$mark' \"\$?\" \"\$PWD\"\n")
    }

    /**
     * Stops the command that is running, like Ctrl-C, and keeps the session. Falls back to closing the
     * session when the phone has no `pkill`. Returns true when the session itself is still usable.
     */
    fun interrupt(): Boolean {
        val id = pid
        if (id != null) {
            try {
                val builder = if (root) RootShell.command("pkill -P $id") else ProcessBuilder("pkill", "-P", id.toString())
                val p = builder.redirectErrorStream(true).start()
                p.waitFor(5, TimeUnit.SECONDS)
                return true
            } catch (_: Exception) {
                // No pkill: fall through and close the whole session.
            }
        }
        close()
        return false
    }

    fun close() {
        try {
            writer?.close()
        } catch (_: IOException) {
        }
        process?.destroyForcibly()
    }

    private fun write(text: String): Boolean = try {
        writer?.let {
            it.write(text)
            it.flush()
            true
        } ?: false
    } catch (_: IOException) {
        false
    }

    private fun read(p: Process) {
        val reader = p.inputStream.bufferedReader()
        val batch = ArrayList<String>()
        fun flush() {
            if (batch.isNotEmpty()) {
                onOutput(ArrayList(batch))
                batch.clear()
            }
        }
        try {
            while (true) {
                val line = reader.readLine() ?: break
                val at = line.indexOf(mark)
                if (at < 0) {
                    batch += line
                    if (batch.size >= 200 || !reader.ready()) flush()
                    continue
                }
                // Output that did not end in a newline sits in front of the marker on the same line.
                val before = line.substring(0, at)
                if (before.isNotEmpty()) batch += before
                flush()
                val rest = line.substring(at + mark.length)
                if (rest.startsWith("P")) {
                    pid = rest.removePrefix("P").trim().toIntOrNull()
                } else {
                    val colon = rest.indexOf(':')
                    if (colon > 0) onDone(rest.substring(0, colon).toIntOrNull(), rest.substring(colon + 1))
                }
            }
        } catch (_: IOException) {
        }
        flush()
        onEnded()
    }
}
