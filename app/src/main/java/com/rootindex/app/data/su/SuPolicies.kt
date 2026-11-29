package com.rootindex.app.data.su

import java.util.concurrent.TimeUnit

/**
 * Reads and writes the list of apps allowed to use root.
 *
 * The list lives in the root daemon's own database (`/data/adb/magisk.db`, table `policies`). Root Index
 * does not open that file itself; it asks the daemon's own `magisk --sqlite` command to run each statement,
 * through `su`. On a phone patched by Root Index the daemon treats Root Index as its manager app, so this
 * `su` call is answered without any prompt. On any other phone it is simply refused, and callers get a
 * plain failure instead.
 *
 * Since Magisk v31.1 there is no pop-up asking "allow this app?" any more. Access is decided ahead of time,
 * here, by writing a row for the app's uid. An app with no row gets no root.
 *
 * Every statement below is built from integers only, never from text typed by a person or taken from an
 * app name, so nothing here can be turned into a different SQL statement.
 */
object SuPolicies {

    const val POLICY_DENY = 1
    const val POLICY_ALLOW = 2

    /** The uid of `adb shell`. Root checks over USB debugging run as this uid. */
    const val SHELL_UID = 2000

    private const val TIMEOUT_SECONDS = 20L

    data class Policy(
        val uid: Int,
        val policy: Int,
        val until: Long,
        val logging: Boolean,
        val notification: Boolean
    ) {
        val allowed: Boolean get() = policy == POLICY_ALLOW
    }

    sealed interface ListResult {
        data class Ok(val policies: List<Policy>) : ListResult
        data class Failed(val reason: String) : ListResult
    }

    sealed interface WriteResult {
        data object Done : WriteResult
        data class Failed(val reason: String) : WriteResult
    }

    /** True only once a command has really run as uid 0 for this app. */
    fun hasRoot(): Boolean {
        val result = exec("id")
        return result.ok && Regex("""(^|\n)uid=0\(""").containsMatchIn(result.output)
    }

    fun list(): ListResult {
        val result = exec("magisk --sqlite \"SELECT uid,policy,until,logging,notification FROM policies;\"")
        if (!result.ok) return ListResult.Failed(result.output.trim().ifBlank { "The root daemon did not answer." })
        return ListResult.Ok(parse(result.output))
    }

    /**
     * Allows or denies root for [uid]. An existing row for the same uid is replaced. Logging and
     * notifications stay off: the daemon would send them to a provider this app does not have.
     */
    fun set(uid: Int, allow: Boolean): WriteResult {
        if (uid < 0) return WriteResult.Failed("Not a valid app id.")
        val policy = if (allow) POLICY_ALLOW else POLICY_DENY
        val result = exec(
            "magisk --sqlite \"REPLACE INTO policies (uid,policy,until,logging,notification) " +
                "VALUES ($uid,$policy,0,0,0);\""
        )
        return if (result.ok) WriteResult.Done
        else WriteResult.Failed(result.output.trim().ifBlank { "The root daemon did not accept the change." })
    }

    /** Forgets [uid] completely, which leaves it without root, the same as a new app. */
    fun remove(uid: Int): WriteResult {
        if (uid < 0) return WriteResult.Failed("Not a valid app id.")
        val result = exec("magisk --sqlite \"DELETE FROM policies WHERE uid=$uid;\"")
        return if (result.ok) WriteResult.Done
        else WriteResult.Failed(result.output.trim().ifBlank { "The root daemon did not accept the change." })
    }

    /**
     * `magisk --sqlite` prints one row per line as `column=value` pairs joined by `|`, and the order of
     * the pairs is not promised, so each pair is read by its name.
     */
    internal fun parse(output: String): List<Policy> = output.lineSequence().mapNotNull { line ->
        val fields = line.trim().split('|').mapNotNull { part ->
            val at = part.indexOf('=')
            if (at <= 0) null else part.substring(0, at).trim() to part.substring(at + 1).trim()
        }.toMap()
        val uid = fields["uid"]?.toIntOrNull() ?: return@mapNotNull null
        val policy = fields["policy"]?.toIntOrNull() ?: return@mapNotNull null
        Policy(
            uid = uid,
            policy = policy,
            until = fields["until"]?.toLongOrNull() ?: 0L,
            logging = fields["logging"] != "0",
            notification = fields["notification"] != "0"
        )
    }.toList()

    private data class Exec(val ok: Boolean, val output: String)

    /** Runs one command through `su -c`, the same door any root app uses. Blocking. */
    private fun exec(command: String): Exec = try {
        val process = RootShell.command(command).start()
        val output = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            Exec(false, output.ifBlank { "Timed out waiting for su." })
        } else {
            Exec(process.exitValue() == 0, output)
        }
    } catch (e: Exception) {
        Exec(false, e.message ?: e.javaClass.simpleName)
    }
}
