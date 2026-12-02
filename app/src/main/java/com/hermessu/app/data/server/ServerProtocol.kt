package com.hermessu.app.data.server

import com.hermessu.app.data.device.DeviceIdentity
import java.net.URLEncoder

/**
 * The RootIndex server's address and the plain-text parts of talking to it: what a token looks like, how
 * a reply is read, how a request path is written. No network and no Android here, so unit tests reach it.
 * The server is one Cloudflare Worker (worker.js); every path below is one of its endpoints.
 */
object ServerProtocol {

    /** Where the Worker lives. The only place the address is written. */
    const val BASE_URL = "https://hermessu.jahidhasanofficial397.workers.dev"

    /** `<install id>.<signature>`, both 32 lowercase hex characters, as the server's /v1/register hands out. */
    private val TOKEN = Regex("[0-9a-f]{32}\\.[0-9a-f]{32}")
    private val TOKEN_FIELD = Regex("\"token\"\\s*:\\s*\"([^\"]{1,100})\"")
    private val ERROR_FIELD = Regex("\"error\"\\s*:\\s*\"([A-Za-z0-9_]{1,60})\"")
    private val DETAIL_FIELD = Regex("\"detail\"\\s*:\\s*\"([^\"]{0,200})\"")

    fun isToken(value: String?): Boolean = value != null && TOKEN.matches(value)

    /** The token out of a /v1/register reply, or null when the reply does not hold a well-formed one. */
    fun parseRegister(body: String): String? =
        TOKEN_FIELD.find(body)?.groupValues?.get(1)?.takeIf { isToken(it) }

    /** The server's own error code ("rate_limited", "bad_ticket", ...) from an error reply, or null. */
    fun errorCode(body: String): String? = ERROR_FIELD.find(body)?.groupValues?.get(1)

    fun errorDetail(body: String): String? = DETAIL_FIELD.find(body)?.groupValues?.get(1)

    /**
     * `/v1/match?...` for this phone. Only what the server uses to match is sent: the fingerprint, the
     * vbmeta digest when known, and brand and model for the "other builds of this model" list.
     */
    fun matchPath(identity: DeviceIdentity): String {
        val parts = mutableListOf("fingerprint" to identity.fingerprint)
        if (identity.vbmetaDigest.isNotEmpty()) parts += "vbmeta_digest" to identity.vbmetaDigest
        if (identity.brand.isNotEmpty()) parts += "brand" to identity.brand
        if (identity.model.isNotEmpty()) parts += "model" to identity.model
        return "/v1/match?" + parts.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
    }
}
