package com.hermessu.app.data.server

import com.hermessu.app.data.device.DeviceIdentity
import com.hermessu.app.data.extract.PartitionCatalog
import com.hermessu.app.data.extract.PartitionCatalog.Origin
import com.hermessu.app.data.extract.PartitionCatalog.Partition
import com.hermessu.app.data.extract.PartitionExtractor.Item
import com.hermessu.app.data.extract.PartitionExtractor.Outcome
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadRulesTest {

    private val sha = "a".repeat(64)

    private fun part(node: String, size: Long? = 4096L): Partition {
        val slot = when {
            node.endsWith("_a") -> "_a"
            node.endsWith("_b") -> "_b"
            else -> ""
        }
        val name = if (slot.isEmpty()) node else node.dropLast(2)
        return Partition(node, name, slot, PartitionCatalog.classify(name), size, Origin.BLOCK, "/dev/block/by-name/$node")
    }

    private fun item(node: String, outcome: Outcome = Outcome.OK, hash: String? = sha, size: Long? = 4096L) =
        Item(part(node, size), outcome, hash, null)

    private fun ascii(s: String, total: Int = 64): ByteArray = s.toByteArray(Charsets.US_ASCII).copyOf(total)

    @Test
    fun partNameLosesItsSlotLikeOnTheServer() {
        assertEquals("boot", UploadRules.partOf("boot_a"))
        assertEquals("boot", UploadRules.partOf("boot_b"))
        assertEquals("boot", UploadRules.partOf("boot"))
        assertEquals("boot", UploadRules.partOf(" BOOT_A "))
        assertEquals("vbmeta_system", UploadRules.partOf("vbmeta_system_b"))
        assertEquals("init_boot", UploadRules.partOf("init_boot_a"))
    }

    @Test
    fun onlyTheBootChainIsOnTheList() {
        for (ok in listOf("boot", "init_boot", "recovery", "vendor_boot", "vendor_kernel_boot", "dtbo", "vbmeta", "vbmeta_system", "vbmeta_vendor")) {
            assertTrue(ok, UploadRules.allowed(ok))
        }
        for (no in listOf("userdata", "efs", "persist", "modem", "super", "system", "kernel", "boot_x", "vbmeta_a_b_c_d", "")) {
            assertFalse(no, UploadRules.allowed(no))
        }
    }

    @Test
    fun headerBytesMustMatchThePartition() {
        assertTrue(UploadRules.magicMatches("boot", ascii("ANDROID!")))
        assertTrue(UploadRules.magicMatches("init_boot", ascii("ANDROID!")))
        assertFalse(UploadRules.magicMatches("boot", ascii("ANDROID?")))
        assertFalse(UploadRules.magicMatches("boot", ascii("ANDR")))
        assertTrue(UploadRules.magicMatches("vendor_boot", ascii("VNDRBOOT")))
        assertFalse(UploadRules.magicMatches("vendor_boot", ascii("ANDROID!")))
        assertTrue(UploadRules.magicMatches("vbmeta", ascii("AVB0")))
        assertTrue(UploadRules.magicMatches("vbmeta_system", ascii("AVB0")))
        val dtbo = ByteArray(16)
        dtbo[0] = 0xd7.toByte()
        dtbo[1] = 0xb7.toByte()
        dtbo[2] = 0xab.toByte()
        dtbo[3] = 0x1e
        assertTrue(UploadRules.magicMatches("dtbo", dtbo))
        assertFalse(UploadRules.magicMatches("dtbo", ByteArray(16)))
        assertFalse(UploadRules.magicMatches("userdata", ascii("ANDROID!")))
    }

    @Test
    fun aVbmetaWithItsFlagsSetIsNotTheManufacturersFile() {
        val stock = ascii("AVB0", 256)
        assertTrue(UploadRules.vbmetaFlagsClear(stock))

        val off = stock.copyOf()
        off[123] = 3
        assertFalse(UploadRules.vbmetaFlagsClear(off))

        val high = stock.copyOf()
        high[120] = 1
        assertFalse(UploadRules.vbmetaFlagsClear(high))

        assertFalse(UploadRules.vbmetaFlagsClear(ByteArray(100)))
    }

    @Test
    fun onlyRamdiskImagesGetThePatchedCheck() {
        assertTrue(UploadRules.isRootPatchable("boot"))
        assertTrue(UploadRules.isRootPatchable("init_boot"))
        assertTrue(UploadRules.isRootPatchable("recovery"))
        assertFalse(UploadRules.isRootPatchable("vendor_boot"))
        assertFalse(UploadRules.isRootPatchable("vbmeta"))
        assertTrue(UploadRules.isVbmeta("vbmeta_system"))
        assertFalse(UploadRules.isVbmeta("boot"))
    }

    @Test
    fun pickKeepsTheRunningSlotsBootChainAndSaysWhyTheRestIsOut() {
        val items = listOf(
            item("boot_a"),
            item("boot_b"),
            item("vbmeta_a"),
            item("kernel"),
            item("init_boot_a", outcome = Outcome.NOT_CONFIRMED),
            item("dtbo_a", size = null),
            item("userdata", hash = sha),
            item("modem_a")
        )
        val sel = UploadRules.pick(items, "_a")
        assertEquals(listOf("boot", "vbmeta"), sel.picked.map { it.part })
        assertEquals(listOf("boot_a", "vbmeta_a"), sel.picked.map { it.node })
        assertEquals(4096L, sel.picked[0].size)
        assertEquals(sha, sel.picked[0].sha256)
        // userdata and modem are not boot chain: not mentioned. The rest are named with a reason.
        assertEquals(setOf("boot_b", "kernel", "init_boot_a", "dtbo_a"), sel.skipped.map { it.node }.toSet())
        assertTrue(sel.skipped.all { it.reason.isNotBlank() })
    }

    @Test
    fun aPhoneWithoutSlotsSharesItsPartitionsAsTheyAre() {
        val sel = UploadRules.pick(listOf(item("boot"), item("recovery"), item("dtbo")), "")
        assertEquals(listOf("boot", "recovery", "dtbo"), sel.picked.map { it.part })
        assertTrue(sel.skipped.isEmpty())
    }

    @Test
    fun aSlottedPartitionIsLeftOutWhenTheRunningSlotIsUnknown() {
        val sel = UploadRules.pick(listOf(item("boot_a")), "")
        assertTrue(sel.picked.isEmpty())
        assertEquals(1, sel.skipped.size)
    }

    @Test
    fun aBadHashIsNeverOffered() {
        val sel = UploadRules.pick(listOf(item("boot_a", hash = "xyz"), item("vbmeta_a", hash = null)), "_a")
        assertTrue(sel.picked.isEmpty())
        assertEquals(2, sel.skipped.size)
    }

    @Test
    fun theReportBodyIsTheJsonTheServerReads() {
        val identity = DeviceIdentity.fromProps(
            mapOf(
                "ro.build.fingerprint" to "test/testdevice/testdevice:14/TEST.000/1:user/release-keys",
                "ro.product.model" to "Test \"Phone\""
            )
        )
        val body = UploadRules.reportJson(identity, listOf(UploadRules.Declared("boot", sha, 4096L), UploadRules.Declared("vbmeta", sha, 8192L)), ShareGate.Proof(true, "green"))
        val root = JSONObject(body)
        assertEquals("Test \"Phone\"", root.getJSONObject("identity").getString("model"))
        val images = root.getJSONArray("images")
        assertEquals(2, images.length())
        assertEquals("boot", images.getJSONObject(0).getString("part"))
        assertEquals(sha, images.getJSONObject(0).getString("sha256"))
        assertEquals(4096L, images.getJSONObject(0).getLong("size"))
        assertEquals(8192L, images.getJSONObject(1).getLong("size"))
    }

    @Test
    fun readsWhatTheServerAsksFor() {
        val reply = """
            {"build_key":"k","images":[
              {"part":"boot","sha256":"$sha","status":"upload","max_gzip_bytes":100663296,
               "upload_url":"/v1/blob/$sha?build=k&part=boot&ticket=1.2"},
              {"part":"vbmeta","sha256":"$sha","status":"have"},
              {"part":"dtbo","sha256":"$sha","status":"upload","upload_url":"https://elsewhere.example/x"}
            ]}
        """.trimIndent()
        val answers = UploadRules.parseReport(reply)!!
        assertEquals(3, answers.size)
        assertEquals("upload", answers[0].status)
        assertEquals("/v1/blob/$sha?build=k&part=boot&ticket=1.2", answers[0].uploadPath)
        assertEquals("have", answers[1].status)
        assertNull(answers[1].uploadPath)
        // An address that is not one of the server's own paths is dropped.
        assertNull(answers[2].uploadPath)
    }

    @Test
    fun refusesAReplyThatIsNotAReport() {
        assertNull(UploadRules.parseReport("not json"))
        assertNull(UploadRules.parseReport("{}"))
        assertNull(UploadRules.parseReport("""{"error":"rate_limited"}"""))
    }

    @Test
    fun readsTheUploadAcknowledgement() {
        val ack = UploadRules.parseAck("""{"ok":true,"tier":"unverified","installs":1,"networks":1}""")
        assertNotNull(ack)
        assertEquals("unverified", ack!!.tier)
        assertEquals(1, ack.installs)
        assertEquals(1, ack.networks)
        assertNull(UploadRules.parseAck("""{"error":"hash_mismatch"}"""))
        assertNull(UploadRules.parseAck("<html>"))
    }

    @Test
    fun errorCodesBecomeSentences() {
        assertTrue(UploadRules.errorText("rate_limited").contains("Too many"))
        assertTrue(UploadRules.errorText("hash_mismatch").contains("SHA-256"))
        assertTrue(UploadRules.errorText("http_503").contains("free plan"))
        assertTrue(UploadRules.errorText("partition_not_allowed", "userdata").contains("userdata"))
        assertTrue(UploadRules.errorText("something_new").contains("something_new"))
    }

    // ───────────────────────────── live sharing ─────────────────────────────

    @Test
    fun livePickTakesTheRunningSlotsBootChainOnly() {
        val list = listOf(
            part("boot_a"), part("boot_b"), part("init_boot_a"), part("vbmeta_a"),
            part("userdata"), part("persist"), part("modem_a")
        )
        val sel = UploadRules.pickLive(list, "_a")
        assertEquals(listOf("boot_a", "init_boot_a", "vbmeta_a"), sel.picked.map { it.node })
        assertEquals(listOf("boot", "init_boot", "vbmeta"), sel.picked.map { it.part })
        // The other slot is named with a reason; partitions outside the boot chain are not mentioned.
        assertEquals(listOf("boot_b"), sel.skipped.map { it.node })
    }

    @Test
    fun livePickOnAPhoneWithoutSlots() {
        val sel = UploadRules.pickLive(listOf(part("boot"), part("recovery"), part("dtbo")), "")
        assertEquals(listOf("boot", "recovery", "dtbo"), sel.picked.map { it.node })
    }

    @Test
    fun livePickWithAnUnknownSlotSharesNoSlottedPartition() {
        val sel = UploadRules.pickLive(listOf(part("boot_a"), part("boot_b")), "")
        assertTrue(sel.picked.isEmpty())
        assertEquals(2, sel.skipped.size)
    }

    @Test
    fun livePickRefusesWhatIsNotABlockDeviceOrHasNoUsableSize() {
        val odd = part("boot_a").copy(path = "/data/local/tmp/boot_a")
        val up = part("init_boot_a").copy(path = "/dev/block/../../etc/passwd")
        val unknown = part("vendor_boot_a", size = null)
        val huge = part("dtbo_a", size = UploadRules.MAX_RAW + 1)
        val sel = UploadRules.pickLive(listOf(odd, up, unknown, huge), "_a")
        assertTrue(sel.picked.isEmpty())
        assertEquals(4, sel.skipped.size)
    }

    @Test
    fun livePickKeepsOnlyOneCopyOfAPartition() {
        val sel = UploadRules.pickLive(listOf(part("boot_a"), part("boot_a")), "_a")
        assertEquals(1, sel.picked.size)
        assertEquals(1, sel.skipped.size)
    }
}
