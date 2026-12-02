package com.hermessu.app.data.extract

import com.hermessu.app.data.extract.PartitionCatalog.Entry
import com.hermessu.app.data.extract.PartitionCatalog.Group
import com.hermessu.app.data.extract.PartitionCatalog.Origin
import com.hermessu.app.data.extract.PartitionCatalog.Preset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PartitionCatalogTest {

    private fun e(node: String, size: Long? = 4096, origin: Origin = Origin.BLOCK) =
        Entry(node, size, origin, "/dev/block/by-name/$node")

    @Test
    fun classifiesCommonNames() {
        assertEquals(Group.BOOT, PartitionCatalog.classify("boot"))
        assertEquals(Group.BOOT, PartitionCatalog.classify("init_boot"))
        assertEquals(Group.BOOT, PartitionCatalog.classify("vbmeta_system"))
        assertEquals(Group.BOOTLOADER, PartitionCatalog.classify("xbl_config"))
        assertEquals(Group.FIRMWARE, PartitionCatalog.classify("modem"))
        assertEquals(Group.IDENTITY, PartitionCatalog.classify("modemst1"))
        assertEquals(Group.IDENTITY, PartitionCatalog.classify("persist"))
        assertEquals(Group.SYSTEM, PartitionCatalog.classify("vendor_dlkm"))
        assertEquals(Group.SYSTEM, PartitionCatalog.classify("my_product"))
        assertEquals(Group.DATA, PartitionCatalog.classify("userdata"))
        assertEquals(Group.OTHER, PartitionCatalog.classify("misc"))
    }

    @Test
    fun vendorBootIsNotSystem() {
        assertEquals(Group.BOOT, PartitionCatalog.classify("vendor_boot"))
    }

    @Test
    fun slottedPhoneKeepsActiveSlotOnly() {
        val scan = PartitionCatalog.build(
            listOf(e("boot_a"), e("boot_b"), e("modem_a"), e("modem_b"), e("misc")),
            slotSuffix = "_a", freeBytes = null
        )
        assertTrue(scan.slotted)
        assertEquals(5, scan.partitions.size)
        val seen = PartitionCatalog.visible(scan, bothSlots = false).map { it.node }
        assertEquals(setOf("boot_a", "modem_a", "misc"), seen.toSet())
        assertEquals(5, PartitionCatalog.visible(scan, bothSlots = true).size)
    }

    @Test
    fun slotlessPhoneIsNotSlotted() {
        val scan = PartitionCatalog.build(listOf(e("boot"), e("recovery")), slotSuffix = "", freeBytes = 1L)
        assertFalse(scan.slotted)
        assertEquals("", scan.partitions[0].slot)
        assertEquals("boot", scan.partitions[0].name)
    }

    @Test
    fun dropsHelperNodesAndDuplicates() {
        val scan = PartitionCatalog.build(
            listOf(
                e("control", origin = Origin.MAPPER),
                e("system_a-cow", origin = Origin.MAPPER),
                e("dm-0"),
                e("system_a", 100, Origin.MAPPER),
                e("system_a", 200, Origin.BLOCK),
                e("system_b", 100, Origin.MAPPER)
            ),
            slotSuffix = "_a", freeBytes = null
        )
        assertEquals(listOf("system_a", "system_b"), scan.partitions.map { it.node })
        assertEquals(Origin.BLOCK, scan.partitions[0].origin)
    }

    @Test
    fun groupsComeInScreenOrder() {
        val scan = PartitionCatalog.build(
            listOf(e("userdata"), e("system"), e("boot"), e("xbl"), e("efs")),
            slotSuffix = "", freeBytes = null
        )
        assertEquals(listOf("boot", "xbl", "efs", "system", "userdata"), scan.partitions.map { it.node })
    }

    @Test
    fun presetsPickTheRightGroups() {
        val scan = PartitionCatalog.build(
            listOf(e("boot"), e("xbl"), e("modem"), e("efs"), e("system"), e("userdata")),
            slotSuffix = "", freeBytes = null
        )
        val list = scan.partitions
        assertEquals(setOf("boot"), PartitionCatalog.pick(Preset.BOOT_CHAIN, list))
        assertEquals(setOf("boot", "xbl", "modem"), PartitionCatalog.pick(Preset.BOOT_AND_FIRMWARE, list))
        assertFalse("userdata" in PartitionCatalog.pick(Preset.ALL_BUT_DATA, list))
        assertEquals(6, PartitionCatalog.pick(Preset.EVERYTHING, list).size)
        assertTrue(PartitionCatalog.pick(Preset.NONE, list).isEmpty())
    }

    @Test
    fun formatsSizes() {
        assertEquals("512 B", PartitionCatalog.formatSize(512))
        assertEquals("96.0 MB", PartitionCatalog.formatSize(96L * 1024 * 1024))
        assertEquals("1.5 GB", PartitionCatalog.formatSize(1536L * 1024 * 1024))
        assertEquals("unknown", PartitionCatalog.formatSize(null))
    }

    @Test
    fun safeNameKeepsNothingOdd() {
        assertEquals("boot_a", PartitionCatalog.safeName("boot_a"))
        assertEquals("a_b_c", PartitionCatalog.safeName("a/b c"))
    }
}
