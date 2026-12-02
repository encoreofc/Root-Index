package com.hermessu.app.data.extract

import com.hermessu.app.data.extract.PartitionCatalog.Group
import com.hermessu.app.data.extract.PartitionCatalog.Origin
import com.hermessu.app.data.extract.PartitionCatalog.Partition
import com.hermessu.app.data.extract.PartitionExtractor.Item
import com.hermessu.app.data.extract.PartitionExtractor.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PartitionExtractorTest {

    private val sha = "4251b6ef0f1b82ff" + "a".repeat(40) + "937109b2"

    private fun part(node: String, size: Long? = 4096L) =
        Partition(node, node, "", Group.BOOT, size, Origin.BLOCK, "/dev/block/by-name/$node")

    @Test
    fun parsesScanLines() {
        val out = """
            P|B|boot_a|100663296|/dev/block/by-name/boot_a
            P|M|system_a|2147483648|/dev/block/mapper/system_a
            P|B|odd||/dev/block/by-name/odd
            some su noise
            P|X|bad|1|/x
            P|B||1|/x
        """.trimIndent()
        val rows = PartitionExtractor.parseScan(out)

        assertEquals(3, rows.size)
        assertEquals("boot_a", rows[0].node)
        assertEquals(100663296L, rows[0].size)
        assertEquals(Origin.BLOCK, rows[0].origin)
        assertEquals(Origin.MAPPER, rows[1].origin)
        assertNull(rows[2].size)
        assertEquals("/dev/block/by-name/odd", rows[2].path)
    }

    @Test
    fun readsTheFirstHashOnALine() {
        assertEquals(sha, PartitionExtractor.parseSha("$sha  /sdcard/boot.img\n"))
        assertEquals(sha, PartitionExtractor.parseSha("warning\n${sha.uppercase()}  x\n"))
        assertNull(PartitionExtractor.parseSha("sha256sum: not found"))
        assertNull(PartitionExtractor.parseSha(""))
    }

    @Test
    fun picksTheLineThatSaysWhatWentWrong() {
        val out = "dd: error writing '/x': No space left on device\n12+0 records in\n11+0 records out\n"
        assertEquals("dd: error writing '/x': No space left on device", PartitionExtractor.lastLine(out))
        assertEquals("only line", PartitionExtractor.lastLine("only line\n"))
        assertNull(PartitionExtractor.lastLine("  \n"))
        assertEquals(160, PartitionExtractor.lastLine("x".repeat(400))!!.length)
    }

    @Test
    fun checksumFileListsOnlySavedPartitions() {
        val items = listOf(
            Item(part("boot_a"), Outcome.OK, sha, null),
            Item(part("vbmeta_a"), Outcome.FAILED, null, "no"),
            Item(part("dtbo_a"), Outcome.NOT_CONFIRMED, null, "no hash")
        )
        assertEquals("$sha  boot_a.img\n", PartitionExtractor.sumsText(items))
        assertEquals("", PartitionExtractor.sumsText(emptyList()))
    }

    @Test
    fun manifestNamesEveryItem() {
        val info = PartitionExtractor.Info("Pixel 8", "google/shiba/x", "_a", 0L)
        val items = listOf(
            Item(part("boot_a", 96L * 1024 * 1024), Outcome.OK, sha, null),
            Item(part("userdata", null), Outcome.MISMATCH, sha, "Changed while it was copied.")
        )
        val text = PartitionExtractor.manifestText(info, items, verify = true, folder = "/sdcard/x")

        assertTrue(text.contains("Device:  Pixel 8"))
        assertTrue(text.contains("Slot:    _a"))
        assertTrue(text.contains("compared with the partition"))
        assertTrue(text.contains("boot_a  96.0 MB  OK  $sha"))
        assertTrue(text.contains("userdata  unknown  MISMATCH"))
        assertTrue(text.contains("# Changed while it was copied."))
    }

    @Test
    fun longCommandsKeepTheirPidForCancel() {
        val script = PartitionExtractor.longScript("sha256sum '/x'", "/data/local/tmp/p.pid")
        val lines = script.lines()

        assertEquals("sha256sum '/x' &", lines[0])
        assertEquals("echo \$! > '/data/local/tmp/p.pid'", lines[1])
        assertEquals("wait \$!", lines[2])
    }

    @Test
    fun quotesPathsForTheShell() {
        assertEquals("'/a b/c'", PartitionExtractor.sh("/a b/c"))
        assertEquals("'it'\\''s'", PartitionExtractor.sh("it's"))
    }

    @Test
    fun folderNameIsSafeAndStamped() {
        val folder = PartitionExtractor.defaultFolder("Pixel 8/Pro", 0L, base = "/b")
        assertTrue(folder.startsWith("/b/RootIndex/Pixel_8_Pro-"))
        assertFalse(folder.contains(' '))
        assertTrue(Regex("-\\d{8}-\\d{6}$").containsMatchIn(folder))
    }

    @Test
    fun savedMeansSomethingIsOnDisk() {
        assertTrue(Item(part("a"), Outcome.OK, sha, null).saved)
        assertTrue(Item(part("a"), Outcome.MISMATCH, sha, "x").saved)
        assertFalse(Item(part("a"), Outcome.FAILED, null, "x").saved)
        assertFalse(Item(part("a"), Outcome.CANCELLED, null, null).saved)
    }
}
