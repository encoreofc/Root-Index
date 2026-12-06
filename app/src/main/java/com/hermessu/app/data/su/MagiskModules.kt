package com.hermessu.app.data.su

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Lists, switches and installs Magisk modules on THIS phone, through `su`.
 *
 * Modules live in `/data/adb/modules/<id>/`. Magisk itself reads three empty marker files in each folder
 * at the next boot: `disable` (do not load it), `remove` (delete it) and `update` (a newer copy is
 * waiting). This object only creates and deletes those markers, and reads `module.prop`; the daemon does
 * the real work after a restart, exactly as it does for the official Magisk app.
 *
 * A module folder name is the only text that reaches a shell command here. It is checked against
 * [validId] first (letters, digits, `.`, `_`, `-`, never starting with a dot), so it cannot hold a space,
 * a quote, a slash or `..`.
 *
 * Installing runs Magisk's own `magisk --install-module ZIP`, which runs the module's installer.
 */
object MagiskModules {

    private const val ROOT = "/data/adb/modules"
    private const val QUICK_SECONDS = 20L
    private const val INSTALL_SECONDS = 180L

    private val ID = Regex("[A-Za-z0-9_][A-Za-z0-9._-]{0,127}")

    data class Module(
        val id: String,
        val name: String,
        val version: String,
        val author: String,
        val description: String,
        /** False when the `disable` marker exists. */
        val enabled: Boolean,
        /** True when the `remove` marker exists: the folder is deleted at the next restart. */
        val removing: Boolean,
        /** True when the `update` marker exists: a newer copy takes over at the next restart. */
        val updating: Boolean,
        /** `versionCode` from module.prop; 0 when the module has none. */
        val versionCode: Long = 0L,
        /** `updateJson` from module.prop: where the module publishes its newest version; empty when none. */
        val updateJson: String = ""
    )

    sealed interface ListResult {
        data class Ok(val modules: List<Module>) : ListResult
        data class Failed(val reason: String) : ListResult
    }

    sealed interface WriteResult {
        data object Done : WriteResult
        data class Failed(val reason: String) : WriteResult
    }

    sealed interface InstallResult {
        data class Done(val log: String) : InstallResult
        data class Failed(val log: String) : InstallResult
    }

    fun validId(id: String): Boolean = ID.matches(id)

    fun list(): ListResult {
        val script = listOf(
            "cd $ROOT 2>/dev/null || exit 0",
            "for d in *; do",
            "  [ -d \"\$d\" ] || continue",
            "  echo \"@@MODULE|\$d|\$([ -f \"\$d/disable\" ] && echo 1 || echo 0)" +
                "|\$([ -f \"\$d/remove\" ] && echo 1 || echo 0)|\$([ -f \"\$d/update\" ] && echo 1 || echo 0)\"",
            "  cat \"\$d/module.prop\" 2>/dev/null",
            "  echo",
            "done",
            "exit 0"
        ).joinToString("\n")
        val result = exec(script, QUICK_SECONDS)
        if (!result.ok) return ListResult.Failed(result.output.trim().ifBlank { "The root service did not answer." })
        return ListResult.Ok(parse(result.output))
    }

    /** Turns a module on or off by removing or creating its `disable` marker. Takes effect after a restart. */
    fun setEnabled(id: String, enabled: Boolean): WriteResult {
        if (!validId(id)) return WriteResult.Failed("Not a valid module id.")
        val command = if (enabled) "rm -f $ROOT/$id/disable" else "touch $ROOT/$id/disable"
        return write(command)
    }

    /** Marks a module for removal at the next restart, or takes the mark back. */
    fun setRemoved(id: String, removed: Boolean): WriteResult {
        if (!validId(id)) return WriteResult.Failed("Not a valid module id.")
        val command = if (removed) "touch $ROOT/$id/remove" else "rm -f $ROOT/$id/remove"
        return write(command)
    }

    /**
     * Installs the module zip at [zip] with Magisk's own installer and returns what it printed. [zip] must
     * be a plain path with no quote in it (the caller copies the picked file to a fixed name first).
     */
    fun install(zip: File): InstallResult {
        val path = zip.absolutePath
        if (path.contains('\'') || path.contains('\n')) return InstallResult.Failed("The file path is not usable.")
        val result = exec("magisk --install-module '$path'", INSTALL_SECONDS)
        val log = result.output.trim()
        return if (result.ok) InstallResult.Done(log) else InstallResult.Failed(log.ifBlank { "The installer did not run." })
    }

    /**
     * The list script prints one `@@MODULE|id|disabled|removing|updating` line per folder, followed by the
     * folder's `module.prop` (`key=value` lines). Anything before the first marker is ignored.
     */
    internal fun parse(output: String): List<Module> {
        val modules = mutableListOf<Module>()
        var id: String? = null
        var flags = Triple(false, false, false)
        var props = mutableMapOf<String, String>()

        fun flush() {
            val current = id ?: return
            modules += Module(
                id = current,
                name = props["name"]?.takeIf { it.isNotBlank() } ?: current,
                version = props["version"].orEmpty(),
                author = props["author"].orEmpty(),
                description = props["description"].orEmpty(),
                enabled = !flags.first,
                removing = flags.second,
                updating = flags.third,
                versionCode = props["versionCode"]?.toLongOrNull() ?: 0L,
                updateJson = props["updateJson"].orEmpty()
            )
        }

        for (raw in output.lineSequence()) {
            val line = raw.trimEnd('\r')
            if (line.startsWith("@@MODULE|")) {
                flush()
                val parts = line.split('|')
                val name = parts.getOrNull(1).orEmpty()
                id = name.takeIf { validId(it) }
                flags = Triple(parts.getOrNull(2) == "1", parts.getOrNull(3) == "1", parts.getOrNull(4) == "1")
                props = mutableMapOf()
            } else if (id != null) {
                val at = line.indexOf('=')
                if (at > 0) props.putIfAbsent(line.substring(0, at).trim(), line.substring(at + 1).trim())
            }
        }
        flush()
        return modules.sortedBy { it.name.lowercase() }
    }

    private fun write(command: String): WriteResult {
        val result = exec(command, QUICK_SECONDS)
        return if (result.ok) WriteResult.Done
        else WriteResult.Failed(result.output.trim().ifBlank { "The root service did not accept the change." })
    }

    private data class Exec(val ok: Boolean, val output: String)

    /** Runs one command through `su -c`, the same door any root app uses. Blocking. */
    private fun exec(command: String, seconds: Long): Exec = try {
        val process = RootShell.command(command).start()
        val output = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(seconds, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            Exec(false, output.ifBlank { "Timed out waiting for su." })
        } else {
            Exec(process.exitValue() == 0, output)
        }
    } catch (e: Exception) {
        Exec(false, e.message ?: e.javaClass.simpleName)
    }
}
