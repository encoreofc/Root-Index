package com.rootindex.app.data.su

import java.io.File

/**
 * Finds `su` and prepares a command to run through it.
 *
 * A freshly patched phone has `su` and `magisk` only in the root daemon's own temporary folder, which is
 * not on an app's PATH. The daemon adds them to the system PATH only after its extra files have been set
 * up in `/data/adb/magisk`, so that folder is searched here as well.
 */
object RootShell {

    private val DAEMON_DIRS = listOf("/debug_ramdisk", "/sbin")

    /** The first `su` on [path], then in the daemon's folders. Plain "su" when none is found. */
    fun findSu(path: String?, exists: (String) -> Boolean = { File(it).exists() }): String =
        dirs(path).map { "$it/su" }.firstOrNull(exists) ?: "su"

    /** [path] with the daemon's folders at the end, so `magisk` is found inside the root shell too. */
    fun extendedPath(path: String?): String = dirs(path).joinToString(":")

    /** `su -c command`, with errors mixed into the normal output. */
    fun command(command: String): ProcessBuilder {
        val builder = ProcessBuilder(findSu(System.getenv("PATH")), "-c", command).redirectErrorStream(true)
        builder.environment()["PATH"] = extendedPath(builder.environment()["PATH"])
        return builder
    }

    private fun dirs(path: String?): List<String> =
        (path.orEmpty().split(':').filter { it.isNotEmpty() } + DAEMON_DIRS).distinct()
}
