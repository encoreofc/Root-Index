package com.rootindex.app.data.console

/**
 * The commands the Console offers as buttons. Locking the bootloader and erasing or formatting partitions
 * are left out on purpose: one wrong tap there can leave a phone unable to start.
 */
data class ConsoleCommand(
    val link: Link,
    val title: String,
    /** A fastboot command, or a shell command on a started phone. */
    val command: String,
    /** Shown in a confirmation dialog; null means the command only reads. */
    val confirm: String? = null
) {
    enum class Link { FASTBOOT, ADB }

    val restarts: Boolean get() = command.startsWith("reboot")

    companion object {
        private const val RESTART = "The phone will restart and this connection will close."

        val ALL = listOf(
            ConsoleCommand(Link.FASTBOOT, "All variables", "getvar:all"),
            ConsoleCommand(Link.FASTBOOT, "Product", "getvar:product"),
            ConsoleCommand(Link.FASTBOOT, "Lock state", "getvar:unlocked"),
            ConsoleCommand(Link.FASTBOOT, "Active slot", "getvar:current-slot"),
            ConsoleCommand(Link.FASTBOOT, "Unlock ability", "flashing get_unlock_ability"),
            ConsoleCommand(Link.FASTBOOT, "Restart phone", "reboot", RESTART),
            ConsoleCommand(Link.FASTBOOT, "Restart into bootloader", "reboot-bootloader", RESTART),
            ConsoleCommand(Link.FASTBOOT, "Restart into fastbootd", "reboot-fastboot", RESTART),

            ConsoleCommand(Link.ADB, "Model", "getprop ro.product.model"),
            ConsoleCommand(Link.ADB, "CPU type", "getprop ro.product.cpu.abi"),
            ConsoleCommand(Link.ADB, "Android version", "getprop ro.build.version.release"),
            ConsoleCommand(Link.ADB, "Build number", "getprop ro.build.display.id"),
            ConsoleCommand(Link.ADB, "Build fingerprint", "getprop ro.build.fingerprint"),
            ConsoleCommand(Link.ADB, "Active slot", "getprop ro.boot.slot_suffix"),
            ConsoleCommand(Link.ADB, "Verified boot state", "getprop ro.boot.verifiedbootstate"),
            ConsoleCommand(Link.ADB, "OEM unlocking allowed", "getprop sys.oem_unlock_allowed"),
            ConsoleCommand(Link.ADB, "Battery", "dumpsys battery"),
            ConsoleCommand(Link.ADB, "Restart phone", "reboot", RESTART),
            ConsoleCommand(Link.ADB, "Restart into bootloader", "reboot bootloader", RESTART)
        )
    }
}
