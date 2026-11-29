package com.rootindex.app.data.usb

/**
 * The fastboot commands behind the Unlock step, plus plain-language reading of what the phone answers.
 *
 * Unlocking is destructive and interactive: the phone shows a confirmation on its own screen and, once
 * the person confirms, erases itself and restarts. So a successful command is not proof of anything;
 * the lock state is always re-read after the phone comes back.
 */
object BootloaderUnlock {

    /** How long to wait for the phone while a person answers its on-screen prompt. */
    private const val CONFIRM_TIMEOUT_MS = 120_000

    /**
     * Sends the standard unlock command, and falls back to the older spelling only when the phone says
     * it does not know the standard one.
     */
    fun run(client: FastbootClient): FastbootClient.Response {
        var reply = client.sendCommand("flashing unlock", CONFIRM_TIMEOUT_MS)
        if (!reply.okay && isUnsupported(reply)) {
            reply = client.sendCommand("oem unlock", CONFIRM_TIMEOUT_MS)
        }
        return reply
    }

    /**
     * Reads the answer to `flashing get_unlock_ability`: true when the phone allows unlocking
     * (OEM unlocking switched on), false when it does not, null when it did not say.
     */
    fun parseAbility(reply: FastbootClient.Response): Boolean? {
        val match = Regex("""unlock_ability\D*(\d+)""").find(text(reply)) ?: return null
        val value = match.groupValues[1].toIntOrNull() ?: return null
        return (value and 1) == 1
    }

    /** True when the phone reports that the bootloader is already unlocked. */
    fun isAlreadyUnlocked(reply: FastbootClient.Response): Boolean {
        val t = text(reply)
        return !reply.okay && "already" in t && "unlock" in t
    }

    /** A short, human reason for a refused or failed unlock. */
    fun explain(reply: FastbootClient.Response): String {
        val t = text(reply)
        return when {
            "no response" in t ->
                "No confirmation arrived in time. Try again and answer the prompt on the phone's screen."
            "not allowed" in t || "unlock_ability" in t || "not permitted" in t ->
                "The phone refuses to unlock. Turn on OEM unlocking in Settings > Developer options on the phone, then boot it into fastboot again."
            "token" in t || "authoriz" in t || "approval" in t || "unlock code" in t ->
                "This phone needs approval or a code from its manufacturer before it can be unlocked."
            else ->
                "The phone rejected the unlock command."
        }
    }

    private fun isUnsupported(reply: FastbootClient.Response): Boolean {
        val t = text(reply)
        return "unknown command" in t || "invalid command" in t || "not supported" in t || "unsupported" in t
    }

    private fun text(reply: FastbootClient.Response): String =
        (reply.info + reply.message).joinToString(" ").lowercase()
}
