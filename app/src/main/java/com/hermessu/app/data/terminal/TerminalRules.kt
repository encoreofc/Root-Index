package com.hermessu.app.data.terminal

/** How a line typed in fastboot mode becomes the text that goes over the cable. */
object FastbootLine {

    sealed interface Parsed {
        data class Send(val wire: String) : Parsed
        data class Refuse(val why: String) : Parsed
    }

    private val WITH_FILE = setOf("flash", "boot", "download", "upload", "fetch", "update", "flashall", "stage", "get_staged")

    /**
     * Accepts what a person would type on a computer (`fastboot getvar all`, `getvar product`, `reboot bootloader`)
     * and the raw protocol form (`getvar:all`). The protocol uses a colon after a few verbs and a plain space
     * after `oem` and `flashing`.
     */
    fun parse(input: String): Parsed {
        var words = input.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.firstOrNull() == "fastboot") words = words.drop(1)
        if (words.isEmpty()) return Parsed.Refuse("Type a fastboot command, for example: getvar all")

        val head = words[0]
        val rest = words.drop(1)
        return when {
            head in WITH_FILE || head.substringBefore(':') in WITH_FILE ->
                Parsed.Refuse("This terminal sends text commands only. Use Temporary or Permanent root from Home to send an image.")
            head == "getvar" ->
                if (rest.isEmpty()) Parsed.Refuse("getvar needs a name, for example: getvar product") else Parsed.Send("getvar:${rest[0]}")
            head == "reboot" -> when (rest.firstOrNull()) {
                null -> Parsed.Send("reboot")
                "bootloader" -> Parsed.Send("reboot-bootloader")
                "fastboot" -> Parsed.Send("reboot-fastboot")
                "recovery" -> Parsed.Send("reboot-recovery")
                else -> Parsed.Refuse("reboot takes bootloader, fastboot or recovery.")
            }
            head == "set_active" ->
                if (rest.isEmpty()) Parsed.Refuse("set_active needs a slot, for example: set_active a") else Parsed.Send("set_active:${rest[0]}")
            head == "erase" ->
                if (rest.isEmpty()) Parsed.Refuse("erase needs a partition name.") else Parsed.Send("erase:${rest[0]}")
            head == "format" ->
                if (rest.isEmpty()) Parsed.Refuse("format needs a partition name.") else Parsed.Send("format:${rest.joinToString(":")}")
            head == "oem" || head == "flashing" -> Parsed.Send(words.joinToString(" "))
            else -> Parsed.Send(words.joinToString(if (head.contains(':')) "" else " "))
        }
    }
}

/**
 * Commands that can leave a phone unable to start or erase its data. The terminal still runs them,
 * as a computer's would, but asks first and says what is at stake.
 */
object Danger {

    private val SHELL = listOf(
        Regex("""\brm\s+(-\S*\s+)*(/|/\*|/system\S*|/vendor\S*|/data\S*|/boot\S*|/product\S*)(\s|$)""") to
            "This deletes system or user files and can stop the phone from starting.",
        Regex("""\bdd\b[^|;&]*\bof=/dev/""") to "This writes straight to a storage device and can destroy a partition.",
        Regex(""">\s*/dev/block/""") to "This writes straight to a storage device and can destroy a partition.",
        Regex("""\bmkfs(\.\w+)?\b|\bmke2fs\b|\bwipefs\b|\bblkdiscard\b""") to "This erases a partition.",
        Regex("""\b(recovery\s+--wipe_data|wipe\s+data|factory_?reset)\b""") to "This erases all data on the phone.",
        Regex("""\bsetenforce\s+0\b""") to "This turns off a core security protection until the next restart."
    )

    /** A warning for [line] in the given kind of session, or null when it looks routine. */
    fun check(fastboot: Boolean, line: String): String? {
        val text = line.trim()
        if (fastboot) {
            val wire = (FastbootLine.parse(text) as? FastbootLine.Parsed.Send)?.wire ?: return null
            return when {
                wire.startsWith("erase") || wire.startsWith("format") -> "This erases a partition on the phone."
                wire.startsWith("flashing lock") -> "Locking the bootloader with a modified system can stop the phone from starting."
                wire.startsWith("flashing unlock") -> "Unlocking the bootloader erases all data on the phone."
                wire.startsWith("oem") && Regex("lock|unlock|wipe|erase|format").containsMatchIn(wire) ->
                    "This vendor command can erase data or change the lock state."
                (wire.startsWith("bbk") || wire.startsWith("vivo_bsp")) && wire.contains("lock") ->
                    "This Vivo command changes the lock state. Unlocking erases all data; locking a modified phone can stop it from starting."
                wire.startsWith("set_active") ->
                    "Switching the active slot can leave the phone unable to start if the other slot has no working system."
                else -> null
            }
        }
        return SHELL.firstOrNull { it.first.containsMatchIn(text) }?.second
    }
}
