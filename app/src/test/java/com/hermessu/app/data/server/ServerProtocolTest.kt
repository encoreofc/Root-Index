package com.hermessu.app.data.server

import com.hermessu.app.data.device.DeviceIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerProtocolTest {

    private val id32 = "b17efd22c2f145788bdee260f285cbb9"
    private val sig32 = "e695e547344adbbb98491c84c3f01fb8"

    @Test
    fun recognisesWellFormedTokensOnly() {
        assertTrue(ServerProtocol.isToken("$id32.$sig32"))
        assertFalse(ServerProtocol.isToken(null))
        assertFalse(ServerProtocol.isToken(""))
        assertFalse(ServerProtocol.isToken(id32))
        assertFalse(ServerProtocol.isToken("$id32.${sig32.uppercase()}"))
        assertFalse(ServerProtocol.isToken("$id32.$sig32 "))
        assertFalse(ServerProtocol.isToken("$id32.${sig32}00"))
    }

    @Test
    fun readsTheTokenFromARegisterReply() {
        val reply = """{"install_id":"$id32","token":"$id32.$sig32"}"""
        assertEquals("$id32.$sig32", ServerProtocol.parseRegister(reply))
        assertEquals("$id32.$sig32", ServerProtocol.parseRegister("""{ "token" : "$id32.$sig32" }"""))
    }

    @Test
    fun refusesARegisterReplyWithoutAGoodToken() {
        assertNull(ServerProtocol.parseRegister("""{"error":"rate_limited"}"""))
        assertNull(ServerProtocol.parseRegister("""{"token":"abc"}"""))
        assertNull(ServerProtocol.parseRegister("not json"))
        assertNull(ServerProtocol.parseRegister(""))
    }

    @Test
    fun readsErrorCodeAndDetail() {
        val body = """{"error":"partition_not_allowed","detail":"userdata"}"""
        assertEquals("partition_not_allowed", ServerProtocol.errorCode(body))
        assertEquals("userdata", ServerProtocol.errorDetail(body))
        assertEquals("rate_limited", ServerProtocol.errorCode("""{"error":"rate_limited"}"""))
        assertNull(ServerProtocol.errorDetail("""{"error":"rate_limited"}"""))
        assertNull(ServerProtocol.errorCode("<html>502</html>"))
    }

    private fun identity(vararg extra: Pair<String, String>) = DeviceIdentity.fromProps(
        mapOf(
            "ro.build.fingerprint" to "google/husky/husky:14/UQ1A.240205.002/11224170:user/release-keys",
            "ro.boot.vbmeta.digest" to "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            "ro.product.brand" to "google",
            "ro.product.model" to "Pixel 8 Pro"
        ) + extra
    )

    @Test
    fun matchPathEncodesEveryValue() {
        val path = ServerProtocol.matchPath(identity())
        assertEquals(
            "/v1/match?fingerprint=google%2Fhusky%2Fhusky%3A14%2FUQ1A.240205.002%2F11224170%3Auser%2Frelease-keys" +
                "&vbmeta_digest=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef" +
                "&brand=google&model=Pixel+8+Pro",
            path
        )
    }

    @Test
    fun matchPathLeavesOutWhatIsUnknown() {
        val path = ServerProtocol.matchPath(identity("ro.boot.vbmeta.digest" to "", "ro.product.brand" to ""))
        assertFalse(path.contains("vbmeta_digest"))
        assertFalse(path.contains("brand"))
        assertTrue(path.startsWith("/v1/match?fingerprint="))
        assertTrue(path.endsWith("&model=Pixel+8+Pro"))
    }
}
