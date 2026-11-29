package com.rootindex.app.data.adb

/** Asks a booted phone whether root works. */
object RootCheck {

    enum class Outcome {
        /** A command really ran as root. */
        WORKING,

        /** The `su` command is there, but this shell was not given root. */
        NOT_GRANTED,

        /** No `su` command at all. */
        NOT_FOUND
    }

    data class Report(val outcome: Outcome, val model: String?, val serial: String?)

    /** A freshly patched phone has `su` only in the root daemon's folder, not yet on the shell's PATH. */
    private const val WITH_DAEMON_PATH = "PATH=\$PATH:/debug_ramdisk:/sbin; "

    fun run(adb: AdbClient): Report {
        val model = adb.shell("getprop ro.product.model").trim().ifBlank { null }
        val serial = adb.shell("getprop ro.serialno").trim().ifBlank { null }
        val found = adb.shell("${WITH_DAEMON_PATH}command -v su >/dev/null 2>&1 && echo yes || echo no").trim() == "yes"
        if (!found) return Report(Outcome.NOT_FOUND, model, serial)
        return Report(judge(adb.shell("${WITH_DAEMON_PATH}su -c id 2>&1")), model, serial)
    }

    internal fun judge(idOutput: String): Outcome =
        if (Regex("""(^|\n)uid=0\(""").containsMatchIn(idOutput)) Outcome.WORKING else Outcome.NOT_GRANTED
}
