package com.hermessu.app.data.server

import com.hermessu.app.data.device.DeviceIdentity
import com.hermessu.app.data.server.ApiClient.Reply
import com.hermessu.app.data.server.MatchResult.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerCheckTest {

    private val sha = "031e7d315f726c3f1939cb257ddbf8db0d3d23443683f627d7b67716ff040f1a"

    private fun identity(model: String = "TestPhone") = DeviceIdentity.fromProps(
        mapOf(
            "ro.build.fingerprint" to "test/testdevice/testdevice:14/TEST.000/1:user/release-keys",
            "ro.product.model" to model
        )
    )

    /** What the Worker really returns for an exact match with one stored boot image. */
    private val exactReply = """
        {"exact":{"build":{"build_key":"06859c97","fingerprint":"x","display_id":"TEST.000","security_patch":"2025-01-01"},
          "images":[{"part":"boot","sha256":"$sha","size":4096,"installs":3,"networks":2,"tier":"confirmed",
                     "conflict":false,"recommended":true,"download":"/v1/blob/$sha"}]},
         "same_fingerprint":[],"other_builds":[]}
    """.trimIndent()

    @Test
    fun parsesAnExactMatchWithFiles() {
        val m = MatchResult.parse(exactReply)!!
        assertEquals(Verdict.EXACT_WITH_FILES, m.verdict)
        val exact = m.exact!!
        assertEquals("TEST.000", exact.displayId)
        assertEquals("2025-01-01", exact.securityPatch)
        assertEquals(1, exact.images.size)
        val im = exact.images[0]
        assertEquals("boot", im.part)
        assertEquals(sha, im.sha256)
        assertEquals(4096L, im.size)
        assertEquals(3, im.installs)
        assertTrue(im.confirmed)
        assertFalse(im.conflict)
        assertTrue(im.recommended)
    }

    @Test
    fun exactButNothingStoredYet() {
        val m = MatchResult.parse("""{"exact":{"build":{"build_key":"k"},"images":[]},"same_fingerprint":[],"other_builds":[]}""")!!
        assertEquals(Verdict.EXACT_NO_FILES, m.verdict)
    }

    @Test
    fun theOtherThreeAnswers() {
        val same = MatchResult.parse("""{"exact":null,"same_fingerprint":[{"build_key":"a"}],"other_builds":[{"build_key":"b"},{"build_key":"c"}]}""")!!
        assertEquals(Verdict.SAME_FINGERPRINT, same.verdict)
        assertNull(same.exact)
        assertEquals(1, same.sameFingerprint)
        assertEquals(2, same.otherBuilds)

        val other = MatchResult.parse("""{"exact":null,"same_fingerprint":[],"other_builds":[{"build_key":"b"}]}""")!!
        assertEquals(Verdict.OTHER_BUILDS, other.verdict)

        val none = MatchResult.parse("""{"exact":null,"same_fingerprint":[],"other_builds":[]}""")!!
        assertEquals(Verdict.NOT_KNOWN, none.verdict)
    }

    @Test
    fun unconfirmedAndConflictingCopiesAreShownAsSuch() {
        val m = MatchResult.parse(
            """{"exact":{"build":{},"images":[
                {"part":"boot","sha256":"$sha","size":10,"installs":1,"networks":1,"tier":"unverified","conflict":true,"recommended":true},
                {"part":"boot","sha256":"${"a".repeat(64)}","size":10,"installs":1,"networks":1,"tier":"unverified","conflict":true,"recommended":false}
            ]},"same_fingerprint":[],"other_builds":[]}"""
        )!!
        val images = m.exact!!.images
        assertEquals(2, images.size)
        assertFalse(images[0].confirmed)
        assertTrue(images[0].conflict)
        assertTrue(images[0].recommended)
        assertFalse(images[1].recommended)
    }

    @Test
    fun skipsImagesWithoutARealHash() {
        val m = MatchResult.parse(
            """{"exact":{"build":{},"images":[{"part":"boot","sha256":"short","size":1}]},"same_fingerprint":[],"other_builds":[]}"""
        )!!
        assertEquals(Verdict.EXACT_NO_FILES, m.verdict)
    }

    @Test
    fun rejectsRepliesThatAreNotAMatch() {
        assertNull(MatchResult.parse("not json"))
        assertNull(MatchResult.parse(""))
        assertNull(MatchResult.parse("""{"error":"not_found"}"""))
        assertNull(MatchResult.parse("""{"exact":null}"""))
    }

    @Test
    fun runAsksForTheMatchPathAndReturnsTheAnswer() {
        var asked: String? = null
        val state = ServerCheck.run(identity()) { path -> asked = path; Reply.Ok(200, exactReply) }
        assertTrue(asked!!.startsWith("/v1/match?fingerprint=test%2Ftestdevice"))
        assertTrue(state is ServerCheck.State.Done)
        assertEquals(Verdict.EXACT_WITH_FILES, (state as ServerCheck.State.Done).match.verdict)
    }

    @Test
    fun runTurnsEveryFailureIntoOneMessage() {
        val offline = ServerCheck.run(identity()) { Reply.Offline("timeout") }
        assertEquals("Could not reach the server: timeout", (offline as ServerCheck.State.Failed).message)

        val limited = ServerCheck.run(identity()) { Reply.Error(429, "rate_limited", null) }
        assertTrue((limited as ServerCheck.State.Failed).message.contains("too many requests"))

        val broken = ServerCheck.run(identity()) { Reply.Error(500, "internal", "x") }
        assertEquals("The server returned an error: internal.", (broken as ServerCheck.State.Failed).message)

        val garbage = ServerCheck.run(identity()) { Reply.Ok(200, "<html>") }
        assertEquals("The server's reply was not understood.", (garbage as ServerCheck.State.Failed).message)
    }

    @Test
    fun runDoesNotAskTheServerWhenThePhoneIsNotReadable() {
        var calls = 0
        val state = ServerCheck.run(DeviceIdentity.fromProps(emptyMap())) { calls++; Reply.Ok(200, "{}") }
        assertTrue(state is ServerCheck.State.Failed)
        assertEquals(0, calls)
    }
}
