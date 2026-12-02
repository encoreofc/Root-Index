package com.hermessu.app.data.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceIdentityTest {

    private val digest = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

    private val sample = mapOf(
        "ro.build.fingerprint" to "google/husky/husky:14/UQ1A.240205.002/11224170:user/release-keys",
        "ro.boot.vbmeta.digest" to digest,
        "ro.product.brand" to "google",
        "ro.product.manufacturer" to "Google",
        "ro.product.model" to "Pixel 8 Pro",
        "ro.product.device" to "husky",
        "ro.product.name" to "husky",
        "ro.product.board" to "husky",
        "ro.build.display.id" to "UQ1A.240205.002",
        "ro.build.version.incremental" to "11224170",
        "ro.build.version.release" to "14",
        "ro.build.version.sdk" to "34",
        "ro.build.version.security_patch" to "2024-02-05",
        "ro.boot.slot_suffix" to "_a"
    )

    @Test
    fun readsEveryFieldFromProperties() {
        val id = DeviceIdentity.fromProps(sample)
        assertEquals("google/husky/husky:14/UQ1A.240205.002/11224170:user/release-keys", id.fingerprint)
        assertEquals(digest, id.vbmetaDigest)
        assertEquals("google", id.brand)
        assertEquals("Google", id.manufacturer)
        assertEquals("Pixel 8 Pro", id.model)
        assertEquals("husky", id.device)
        assertEquals("husky", id.product)
        assertEquals("husky", id.board)
        assertEquals("UQ1A.240205.002", id.displayId)
        assertEquals("11224170", id.incremental)
        assertEquals("14", id.android)
        assertEquals(34, id.sdk)
        assertEquals("2024-02-05", id.securityPatch)
        assertEquals("a", id.slot)
        assertTrue(id.usable)
        assertTrue(id.hasDigest)
    }

    @Test
    fun parsesGetpropText() {
        val text = """
            [ro.product.model]: [Pixel 8 Pro]
            [ro.boot.slot_suffix]: [_b]
            [ro.empty]: []
            this line is not a property
            [broken]: no brackets
        """.trimIndent()
        val props = DeviceIdentity.parseGetprop(text)
        assertEquals("Pixel 8 Pro", props["ro.product.model"])
        assertEquals("_b", props["ro.boot.slot_suffix"])
        assertEquals("", props["ro.empty"])
        assertEquals(3, props.size)
    }

    @Test
    fun digestIsLowercasedAndBadOnesAreDropped() {
        val upper = DeviceIdentity.fromProps(sample + ("ro.boot.vbmeta.digest" to digest.uppercase()))
        assertEquals(digest, upper.vbmetaDigest)

        // The server rejects the whole report on a bad digest, so these must become "".
        for (bad in listOf("zz".repeat(32), "abcd", "0123 4567", "a".repeat(39))) {
            val id = DeviceIdentity.fromProps(sample + ("ro.boot.vbmeta.digest" to bad))
            assertEquals("digest '$bad'", "", id.vbmetaDigest)
            assertFalse(id.hasDigest)
        }
        assertFalse(DeviceIdentity.fromProps(sample - "ro.boot.vbmeta.digest").hasDigest)
    }

    @Test
    fun needsFingerprintAndModel() {
        assertFalse(DeviceIdentity.fromProps(sample - "ro.build.fingerprint").usable)
        assertFalse(DeviceIdentity.fromProps(sample - "ro.product.model").usable)
        assertFalse(DeviceIdentity.fromProps(sample + ("ro.build.fingerprint" to "short")).usable)
        assertFalse(DeviceIdentity.fromProps(emptyMap()).usable)
    }

    @Test
    fun fallsBackToSystemAndVendorProperties() {
        val id = DeviceIdentity.fromProps(
            mapOf(
                "ro.build.fingerprint" to sample.getValue("ro.build.fingerprint"),
                "ro.product.system.model" to "Fallback Model",
                "ro.product.vendor.brand" to "fallbackbrand",
                "ro.board.platform" to "zuma"
            )
        )
        assertEquals("Fallback Model", id.model)
        assertEquals("fallbackbrand", id.brand)
        assertEquals("zuma", id.board)
    }

    @Test
    fun slotLosesItsUnderscoreAndSdkMustBeSane() {
        assertEquals("b", DeviceIdentity.fromProps(sample + ("ro.boot.slot_suffix" to "_b")).slot)
        assertEquals("", DeviceIdentity.fromProps(sample - "ro.boot.slot_suffix").slot)
        assertNull(DeviceIdentity.fromProps(sample + ("ro.build.version.sdk" to "abc")).sdk)
        assertNull(DeviceIdentity.fromProps(sample + ("ro.build.version.sdk" to "0")).sdk)
        assertNull(DeviceIdentity.fromProps(sample + ("ro.build.version.sdk" to "250")).sdk)
    }

    @Test
    fun valuesAreCutToTheServersLimits() {
        val id = DeviceIdentity.fromProps(
            sample + ("ro.build.fingerprint" to "f".repeat(400)) + ("ro.product.model" to "m".repeat(200))
        )
        assertEquals(300, id.fingerprint.length)
        assertEquals(80, id.model.length)
    }

    @Test
    fun jsonHasTheServersKeysAndNothingElse() {
        val json = DeviceIdentity.fromProps(sample).toJson()
        val keys = Regex(""""([a-z_]+)":""").findAll(json).map { it.groupValues[1] }.toSet()
        assertEquals(
            setOf(
                "fingerprint", "vbmeta_digest", "brand", "manufacturer", "model", "device", "product",
                "board", "region", "display_id", "incremental", "android", "sdk", "security_patch", "slot"
            ),
            keys
        )
        assertTrue(json.startsWith("{\"fingerprint\":\"google/husky/husky:14/"))
        assertTrue(json.contains("\"sdk\":34,"))
        assertTrue(json.contains("\"vbmeta_digest\":\"$digest\""))
    }

    @Test
    fun jsonLeavesOutSdkWhenUnknownAndEscapesText() {
        val id = DeviceIdentity.fromProps(
            sample + ("ro.build.version.sdk" to "") + ("ro.product.model" to "A \"quoted\" \\ model\tx")
        )
        val json = id.toJson()
        assertFalse(json.contains("\"sdk\""))
        assertTrue(json.contains("\"model\":\"A \\\"quoted\\\" \\\\ model\\tx\""))
    }

    @Test
    fun escapeHandlesControlCharacters() {
        assertEquals("a\\nb\\u0001c", DeviceIdentity.escape("a\nb\u0001c"))
    }
}
