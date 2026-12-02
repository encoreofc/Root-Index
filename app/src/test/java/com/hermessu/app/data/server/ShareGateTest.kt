package com.hermessu.app.data.server

import com.hermessu.app.data.device.HostDevice.Bootloader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareGateTest {

    @Test
    fun lockedAndGreenMayShare() {
        val v = ShareGate.check(Bootloader.LOCKED, "green")
        assertTrue(v is ShareGate.Verdict.Allowed)
        val proof = (v as ShareGate.Verdict.Allowed).proof
        assertTrue(proof.locked)
        assertEquals("green", proof.verifiedBoot)
    }

    @Test
    fun greenIsReadWithoutCareForCaseOrSpaces() {
        assertTrue(ShareGate.check(Bootloader.LOCKED, " GREEN ") is ShareGate.Verdict.Allowed)
    }

    @Test
    fun anUnlockedBootloaderNeverShares() {
        for (state in listOf("green", "orange", "yellow", "red", null)) {
            assertTrue(state.toString(), ShareGate.check(Bootloader.UNLOCKED, state) is ShareGate.Verdict.Refused)
        }
    }

    @Test
    fun anUnknownBootloaderNeverShares() {
        assertTrue(ShareGate.check(Bootloader.UNKNOWN, "green") is ShareGate.Verdict.Refused)
    }

    @Test
    fun lockedButNotGreenNeverShares() {
        for (state in listOf("yellow", "orange", "red", "", null)) {
            assertTrue(state.toString(), ShareGate.check(Bootloader.LOCKED, state) is ShareGate.Verdict.Refused)
        }
    }

    @Test
    fun theReportCarriesTheBootloaderProof() {
        val json = org.json.JSONObject(
            UploadRules.reportJson(
                com.hermessu.app.data.device.DeviceIdentity.fromProps(
                    mapOf("ro.build.fingerprint" to "brand/device/device:14/ABC/123:user/release-keys", "ro.product.model" to "X")
                ),
                listOf(UploadRules.Declared("boot", "a".repeat(64), 4096L)),
                ShareGate.Proof(true, "green")
            )
        )
        val id = json.getJSONObject("identity")
        assertTrue(id.getBoolean("bootloader_locked"))
        assertEquals("green", id.getString("verified_boot"))
        assertEquals(1, json.getJSONArray("images").length())
    }
}
