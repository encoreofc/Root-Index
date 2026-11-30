package com.hermessu.app.data.terminal

import com.hermessu.app.TerminalViewModel.Mode

/**
 * Ready-made commands shown under the prompt. Tapping one only fills the prompt; nothing runs until the
 * person presses Send, so it can be edited first (a partition name, a slot).
 *
 * Only commands this terminal can actually carry are listed:
 *  - Fastboot sends text commands. flash, boot, fetch, download and friends are refused on purpose;
 *    images go through Temporary or Permanent root on Home.
 *  - ADB runs shell commands on the other phone, so there is no `adb` prefix: `reboot bootloader`,
 *    not `adb reboot bootloader`.
 *  - Shell and Root run on this phone. There is no full-screen support (vi, top).
 *
 * Vendor commands are phone-specific. A phone that does not know one answers with an error; that is
 * shown as it comes, nothing is guessed.
 */
object QuickCommands {

    /** [note] is one short line shown under the chips of this group. */
    data class Group(val label: String, val commands: List<String>, val note: String? = null)

    private val shellInfo = Group(
        "Info",
        listOf(
            "id",
            "uname -a",
            "getprop ro.product.model",
            "getprop ro.build.version.release",
            "getprop ro.build.version.security_patch",
            "getprop ro.board.platform",
            "getprop ro.product.cpu.abi",
            "getprop ro.boot.verifiedbootstate",
            "getprop ro.boot.flash.locked",
            "getprop ro.boot.vbmeta.device_state",
            "getprop ro.boot.slot_suffix",
            "getprop ro.build.ab_update",
            "getprop ro.oem_unlock_supported",
            "ls -l /dev/block/by-name",
            "df -h /data"
        )
    )

    private val vivoProps = listOf(
        "getprop ro.vivo.os.name",
        "getprop ro.vivo.os.version",
        "getprop ro.vivo.product.platform",
        "getprop | grep vivo"
    )

    private val vivoPropsNote = "Vivo system properties. Empty output means this phone does not set that one."

    private val shell = listOf(shellInfo, Group("Vivo", vivoProps, vivoPropsNote))

    private val root = listOf(
        Group(
            "Root",
            listOf(
                "id",
                "magisk -v",
                "magisk -V",
                "magisk --sqlite \"select * from policies\"",
                "ls -l /data/adb/magisk",
                "ls -l /data/adb/modules",
                "logcat -d | grep -i magisk"
            ),
            "These need the Magisk core from a patched boot image."
        ),
        shellInfo,
        Group("Vivo", vivoProps, vivoPropsNote)
    )

    private val fastboot = listOf(
        Group(
            "Info",
            listOf(
                "getvar all",
                "getvar product",
                "getvar unlocked",
                "getvar secure",
                "getvar version-bootloader",
                "getvar max-download-size",
                "getvar is-userspace",
                "oem device-info",
                "flashing get_unlock_ability"
            ),
            "A phone answers only the variables it knows. An error here is normal."
        ),
        Group(
            "Slot",
            listOf(
                "getvar current-slot",
                "getvar slot-count",
                "getvar partition-size:boot",
                "getvar partition-size:init_boot",
                "getvar partition-type:boot",
                "getvar has-slot:boot",
                "set_active a",
                "set_active b"
            ),
            "Change a name after the colon to ask about another partition."
        ),
        Group(
            "Reboot",
            listOf("reboot", "reboot bootloader", "reboot fastboot", "reboot recovery")
        ),
        Group(
            "Lock",
            listOf("flashing unlock", "oem unlock", "flashing unlock_critical", "flashing lock", "oem lock"),
            "Unlocking erases all data. Each one asks first."
        ),
        Group(
            "Vivo",
            listOf(
                "getvar unlocked",
                "flashing get_unlock_ability",
                "bbk unlock_vivo",
                "bbk vivo_bsp unlock_vivo",
                "vivo_bsp unlock_vivo",
                "bbk lock_vivo",
                "vivo_bsp lock_vivo"
            ),
            "Older Vivo: bbk unlock_vivo. Newer: bbk vivo_bsp unlock_vivo. Many new phones refuse both."
        )
    )

    private val adb = listOf(
        Group(
            "Info",
            listOf(
                "id",
                "getprop ro.product.model",
                "getprop ro.build.version.release",
                "getprop ro.build.version.sdk",
                "getprop ro.build.version.security_patch",
                "getprop ro.board.platform",
                "getprop ro.product.cpu.abi",
                "getprop ro.boot.verifiedbootstate",
                "getprop ro.boot.flash.locked",
                "getprop ro.boot.vbmeta.device_state",
                "getprop ro.boot.slot_suffix",
                "getprop ro.oem_unlock_supported",
                "dumpsys battery"
            ),
            "Runs on the other phone. Do not type adb in front."
        ),
        Group(
            "Reboot",
            listOf("reboot", "reboot bootloader", "reboot recovery", "reboot fastboot")
        ),
        Group(
            "Root",
            listOf("su -c id", "su -c \"magisk -v\"", "pm list packages -3", "pm list packages | grep -i hermessu"),
            "su -c id shows uid=0 when root works on the other phone."
        ),
        Group("Vivo", vivoProps, vivoPropsNote)
    )

    fun groups(mode: Mode): List<Group> = when (mode) {
        Mode.SHELL -> shell
        Mode.ROOT -> root
        Mode.FASTBOOT -> fastboot
        Mode.ADB -> adb
    }
}
