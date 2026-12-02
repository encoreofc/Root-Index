package com.hermessu.app.data.extract

import java.util.Locale

/**
 * What the partition table of a phone looks like and how it is sorted for the Extract tab.
 *
 * Pure logic, no Android and no shell: the scan script in [PartitionExtractor] produces [Entry] rows,
 * this turns them into a [Scan] (slot aware, de-duplicated, grouped) and the screen reads from that.
 */
object PartitionCatalog {

    /** Order here is the order the groups appear on screen. */
    enum class Group(val label: String, val blurb: String) {
        BOOT("Boot chain", "Kernel, ramdisk, recovery, device tree and verified-boot data."),
        BOOTLOADER("Bootloader", "The code that runs before Android: loaders, trust zone, hypervisor."),
        FIRMWARE("Modem & firmware", "Radio, DSP, Bluetooth and other chip firmware."),
        IDENTITY("Identity & calibration", "IMEI, serial, sensor and radio calibration."),
        SYSTEM("System", "Android itself: system, vendor, product and the super container."),
        OTHER("Other", "Everything not recognised above."),
        DATA("User data", "Apps, accounts and every file on the phone.")
    }

    enum class Preset(val label: String) {
        NONE("Clear"),
        BOOT_CHAIN("Boot chain"),
        BOOT_AND_FIRMWARE("Boot + firmware"),
        ALL_BUT_DATA("All but data"),
        EVERYTHING("Everything")
    }

    /** BLOCK: a node under /dev/block/by-name. MAPPER: a logical partition inside super. */
    enum class Origin { BLOCK, MAPPER }

    /** One line of the raw scan, before any sorting. [size] is null when the phone would not say. */
    data class Entry(val node: String, val size: Long?, val origin: Origin, val path: String)

    /**
     * [node] is the full name as the phone has it ("boot_a"), the key of every selection.
     * [name] is the same without the slot ("boot"). [slot] is "_a", "_b" or "" when not slotted.
     */
    data class Partition(
        val node: String,
        val name: String,
        val slot: String,
        val group: Group,
        val size: Long?,
        val origin: Origin,
        val path: String
    )

    data class Scan(
        val partitions: List<Partition>,
        val slotted: Boolean,
        val activeSlot: String,
        val freeBytes: Long?
    )

    // ───────────────────────────── building the scan ─────────────────────────────

    private val VALID_NODE = Regex("[A-Za-z0-9._+-]{1,64}")
    private val NOISE_PREFIXES = listOf("dm-", "loop", "ram", "zram")

    fun build(entries: List<Entry>, slotSuffix: String, freeBytes: Long?): Scan {
        val clean = entries
            .filter { isRealNode(it.node) }
            // by-name wins over mapper when both list the same node
            .sortedBy { if (it.origin == Origin.BLOCK) 0 else 1 }
            .distinctBy { it.node }

        val active = if (slotSuffix == "_a" || slotSuffix == "_b") slotSuffix else ""
        val nodes = clean.map { it.node }.toHashSet()
        val slotted = active.isNotEmpty() || nodes.any { it.endsWith("_a") && (it.dropLast(2) + "_b") in nodes }

        val list = clean.map { e ->
            val slot = if (slotted) slotOf(e.node) else ""
            val name = if (slot.isEmpty()) e.node else e.node.dropLast(slot.length)
            Partition(e.node, name, slot, classify(name), e.size, e.origin, e.path)
        }.sortedWith(ORDER)

        return Scan(list, slotted, active, freeBytes)
    }

    private fun isRealNode(node: String): Boolean {
        if (!VALID_NODE.matches(node)) return false
        if (node == "control" || node.endsWith("-cow")) return false
        return NOISE_PREFIXES.none { node.startsWith(it) }
    }

    private fun slotOf(node: String): String = when {
        node.endsWith("_a") -> "_a"
        node.endsWith("_b") -> "_b"
        else -> ""
    }

    private val ORDER = compareBy<Partition>({ it.group.ordinal }, { it.name }, { it.slot })

    /**
     * What the picker lists: on a slotted phone only the active slot unless [bothSlots] is on,
     * and slotless partitions always.
     */
    fun visible(scan: Scan, bothSlots: Boolean): List<Partition> =
        if (!scan.slotted || bothSlots || scan.activeSlot.isEmpty()) scan.partitions
        else scan.partitions.filter { it.slot.isEmpty() || it.slot == scan.activeSlot }

    /** The nodes a preset ticks among [list]. */
    fun pick(preset: Preset, list: List<Partition>): Set<String> {
        val chosen: (Partition) -> Boolean = when (preset) {
            Preset.NONE -> { _ -> false }
            Preset.BOOT_CHAIN -> { p -> p.group == Group.BOOT }
            Preset.BOOT_AND_FIRMWARE -> { p ->
                p.group == Group.BOOT || p.group == Group.BOOTLOADER || p.group == Group.FIRMWARE
            }
            Preset.ALL_BUT_DATA -> { p -> p.group != Group.DATA }
            Preset.EVERYTHING -> { _ -> true }
        }
        return list.filter(chosen).map { it.node }.toSet()
    }

    // ───────────────────────────── classification ─────────────────────────────

    private val DATA_NAMES = setOf("userdata")

    private val IDENTITY_NAMES = setOf(
        "efs", "persist", "persistent", "persistdata", "nvram", "nvdata", "nvcfg",
        "protect_f", "protect_s", "modemst1", "modemst2", "fsg", "fsc",
        "devinfo", "proinfo", "sec1", "secro"
    )
    private val IDENTITY_PREFIXES = listOf("efs", "persist", "nvram", "nvdata", "nvcfg", "modemst", "protect_", "proinfo", "devinfo")

    private val BOOT_NAMES = setOf(
        "boot", "init_boot", "vendor_boot", "vendor_kernel_boot", "recovery",
        "dtbo", "dtb", "kernel", "ramdisk", "pvmfw"
    )
    private val BOOT_PREFIXES = listOf("vbmeta")

    private val BOOTLOADER_NAMES = setOf(
        "xbl", "xbl_config", "xbl_ramdump", "abl", "aboot", "sbl1", "sbl2", "sbl3", "rpm", "tz", "hyp",
        "devcfg", "keymaster", "keystore", "cmnlib", "cmnlib64", "qupfw", "uefisecapp", "imagefv",
        "multiimgoem", "multiimgqti", "lk", "lk2", "preloader", "bootloader", "bl1", "bl2", "bl31",
        "sspm", "pi_img", "gz", "ddr", "aop", "aop_config", "shrm", "featenabler", "storsec",
        "toolsfv", "uefi", "uefivarstore", "seccfg"
    )
    private val BOOTLOADER_PREFIXES = listOf("xbl", "sbl", "tee")

    private val FIRMWARE_NAMES = setOf(
        "modem", "radio", "bluetooth", "dsp", "adsp", "cdsp", "slpi", "mdm", "apdp", "msadp",
        "splash", "logo", "non-hlos", "firmware", "scp", "apusys", "spmfw", "mcupm", "dpm"
    )
    private val FIRMWARE_PREFIXES = listOf("fw_", "modem", "md1", "md3", "cam_vpu")

    private val SYSTEM_NAMES = setOf(
        "system", "system_ext", "vendor", "product", "odm", "vendor_dlkm", "system_dlkm", "odm_dlkm",
        "super", "cache", "cust", "oem", "prism", "optics"
    )
    private val SYSTEM_PREFIXES = listOf("my_", "system_", "vendor_", "odm_", "product_")

    /** [name] is the partition name without its slot suffix. Order of the checks matters. */
    fun classify(name: String): Group {
        val n = name.lowercase(Locale.ROOT)
        return when {
            n in DATA_NAMES -> Group.DATA
            n in IDENTITY_NAMES || IDENTITY_PREFIXES.any { n.startsWith(it) } -> Group.IDENTITY
            n in BOOT_NAMES || BOOT_PREFIXES.any { n.startsWith(it) } -> Group.BOOT
            n in BOOTLOADER_NAMES || BOOTLOADER_PREFIXES.any { n.startsWith(it) } -> Group.BOOTLOADER
            n in FIRMWARE_NAMES || FIRMWARE_PREFIXES.any { n.startsWith(it) } -> Group.FIRMWARE
            n in SYSTEM_NAMES || SYSTEM_PREFIXES.any { n.startsWith(it) } -> Group.SYSTEM
            else -> Group.OTHER
        }
    }

    // ───────────────────────────── text helpers ─────────────────────────────

    /** "96.0 MB". The unit is always after one space, the screen splits on it. */
    fun formatSize(bytes: Long?): String {
        if (bytes == null) return "unknown"
        var v = bytes.coerceAtLeast(0L).toDouble()
        if (v < 1024) return "${v.toLong()} B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var i = -1
        while (v >= 1024 && i < units.lastIndex) {
            v /= 1024
            i++
        }
        return String.format(Locale.US, "%.1f %s", v, units[i])
    }

    /** A node as a file name: nothing but letters, digits, dot, dash and underscore. */
    fun safeName(node: String): String = node.replace(Regex("[^A-Za-z0-9._-]"), "_")
}
