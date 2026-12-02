package com.hermessu.app.data.server

import com.hermessu.app.data.device.HostDevice

/**
 * Who may share boot files: only a phone with a LOCKED bootloader and verified boot in the GREEN state.
 *
 * Why this is the rule. Persistent root (Magisk, KernelSU and the like) needs an unlocked bootloader and a
 * changed boot or init_boot image, so what is on such a phone is not the manufacturer's file. A phone that
 * is rooted while its bootloader is locked got root some other way, temporarily, and the bootloader has
 * already checked the boot chain against the manufacturer's key at start-up (that is what "green" means).
 * Its files are the untouched originals, which is exactly what other people need to root their own phones.
 *
 * The phone reports these two values about itself, so the server cannot take them as proof on their own.
 * They are still sent with every report, and the server refuses a report that does not carry them; the
 * rest of the protection is the server's own checks (hash verified by the storage, header bytes, vbmeta
 * flags) and the rule that a file counts as confirmed only after several independent phones sent it.
 */
object ShareGate {

    /** What goes into the report next to the build details. */
    class Proof(val locked: Boolean, val verifiedBoot: String)

    sealed interface Verdict {
        data class Allowed(val proof: Proof) : Verdict
        data class Refused(val why: String) : Verdict
    }

    /** Pure: the decision from the two values the phone reports. */
    fun check(bootloader: HostDevice.Bootloader, verifiedBoot: String?): Verdict {
        val state = verifiedBoot?.trim()?.lowercase().orEmpty()
        return when {
            bootloader == HostDevice.Bootloader.UNLOCKED ->
                Verdict.Refused(
                    "This phone's bootloader is unlocked, so root here may be permanent and its boot files " +
                        "may have been changed. Nothing is shared from it. Downloading still works."
                )
            bootloader == HostDevice.Bootloader.UNKNOWN ->
                Verdict.Refused("This phone does not say whether its bootloader is locked, so nothing is shared from it.")
            state != "green" ->
                Verdict.Refused(
                    "Verified boot is not in the green state" + (if (state.isEmpty()) "" else " (it says $state)") +
                        ", so the boot files cannot be taken as the manufacturer's. Nothing is shared."
                )
            else -> Verdict.Allowed(Proof(locked = true, verifiedBoot = "green"))
        }
    }

    /** Reads this phone. Blocking, a few milliseconds; call from a background thread. */
    fun readThisPhone(): Verdict {
        val host = HostDevice.read()
        return check(host.bootloader, host.verifiedBoot)
    }
}
