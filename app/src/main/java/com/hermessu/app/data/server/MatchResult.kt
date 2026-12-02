package com.hermessu.app.data.server

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The server's answer to "what do you have for this phone?" (`GET /v1/match`).
 *
 * [exact] is set only when the fingerprint AND the vbmeta digest both match a build the server knows:
 * the same signed firmware. [sameFingerprint] counts builds with the same fingerprint but another (or no)
 * digest, which is a warning and never a green light. [otherBuilds] counts other builds of the same model.
 */
data class MatchResult(
    val exact: Exact?,
    val sameFingerprint: Int,
    val otherBuilds: Int
) {
    class Image(
        val part: String,
        val sha256: String,
        val size: Long,
        val installs: Int,
        val networks: Int,
        val confirmed: Boolean,
        /** Another copy with different bytes exists for the same partition of this build. */
        val conflict: Boolean,
        /** The server's own pick among conflicting copies: the one most phones agree on. */
        val recommended: Boolean
    )

    class Exact(val buildKey: String, val displayId: String, val securityPatch: String, val images: List<Image>)

    enum class Verdict { EXACT_WITH_FILES, EXACT_NO_FILES, SAME_FINGERPRINT, OTHER_BUILDS, NOT_KNOWN }

    val verdict: Verdict
        get() = when {
            exact != null -> if (exact.images.isEmpty()) Verdict.EXACT_NO_FILES else Verdict.EXACT_WITH_FILES
            sameFingerprint > 0 -> Verdict.SAME_FINGERPRINT
            otherBuilds > 0 -> Verdict.OTHER_BUILDS
            else -> Verdict.NOT_KNOWN
        }

    companion object {

        /** Null when [text] is not a `/v1/match` reply (not JSON, or the three expected keys are missing). */
        fun parse(text: String): MatchResult? = try {
            val root = JSONObject(text)
            if (!root.has("same_fingerprint") || !root.has("other_builds") || !root.has("exact")) {
                null
            } else {
                MatchResult(
                    exact = root.optJSONObject("exact")?.let { parseExact(it) },
                    sameFingerprint = root.optJSONArray("same_fingerprint")?.length() ?: 0,
                    otherBuilds = root.optJSONArray("other_builds")?.length() ?: 0
                )
            }
        } catch (_: JSONException) {
            null
        }

        private fun parseExact(o: JSONObject): Exact {
            val build = o.optJSONObject("build")
            val list = o.optJSONArray("images") ?: JSONArray()
            val images = ArrayList<Image>()
            for (i in 0 until list.length()) {
                val im = list.optJSONObject(i) ?: continue
                val sha = im.optString("sha256", "")
                if (sha.length != 64) continue
                images += Image(
                    part = im.optString("part", ""),
                    sha256 = sha,
                    size = im.optLong("size", 0L),
                    installs = im.optInt("installs", 0),
                    networks = im.optInt("networks", 0),
                    confirmed = im.optString("tier", "") == "confirmed",
                    conflict = im.optBoolean("conflict", false),
                    recommended = im.optBoolean("recommended", false)
                )
            }
            return Exact(
                buildKey = build?.optString("build_key", "") ?: "",
                displayId = build?.optString("display_id", "") ?: "",
                securityPatch = build?.optString("security_patch", "") ?: "",
                images = images
            )
        }
    }
}
