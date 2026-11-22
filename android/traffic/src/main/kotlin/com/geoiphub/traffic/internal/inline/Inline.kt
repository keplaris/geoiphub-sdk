package com.geoiphub.traffic.internal.inline

import com.geoiphub.traffic.internal.Crypto
import com.geoiphub.traffic.internal.Json
import com.geoiphub.traffic.internal.session.ProofKey
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.util.Locale

internal object Inline {
    const val TOKEN_HEADER = "GeoIPHub-Token"
    const val PROOF_HEADER = "GeoIPHub-Proof"

    fun hostAllowed(host: String, patterns: List<String>): Boolean {
        val h = host.lowercase(Locale.ROOT).trimEnd('.')
        for (raw in patterns) {
            val p = raw.trim().lowercase(Locale.ROOT).trimEnd('.')
            if (p.isEmpty()) continue
            if (p.startsWith("*.")) {
                val base = p.substring(2)
                if (base.isNotEmpty() && h.endsWith(".$base") && h.length > base.length + 1) return true
            } else if (h == p) {
                return true
            }
        }
        return false
    }

    fun htu(url: HttpUrl): String {
        val sb = StringBuilder()
        sb.append(url.scheme.lowercase(Locale.ROOT)).append("://").append(url.host.lowercase(Locale.ROOT))
        if (url.port != HttpUrl.defaultPort(url.scheme)) sb.append(':').append(url.port)
        sb.append(url.encodedPath)
        return sb.toString()
    }

    fun proof(key: ProofKey, token: String, method: String, url: HttpUrl, nowS: Long): String? {
        val header = Json.obj("alg" to "ES256", "typ" to "gh-proof+jwt", "jwk" to key.publicJwk)
        val claims = Json.obj(
            "htm" to method.uppercase(Locale.ROOT),
            "htu" to htu(url),
            "iat" to nowS,
            "jti" to Crypto.b64url(Crypto.randomBytes(16)),
            "ath" to Crypto.b64url(Crypto.sha256(token.toByteArray(Charsets.US_ASCII))),
        )
        val input = Crypto.b64url(Json.write(header).toByteArray(Charsets.UTF_8)) + "." +
            Crypto.b64url(Json.write(claims).toByteArray(Charsets.UTF_8))
        val sig = key.sign(input.toByteArray(Charsets.US_ASCII)) ?: return null
        return input + "." + Crypto.b64url(sig)
    }

    fun headers(
        url: String,
        method: String,
        hosts: List<String>?,
        token: String?,
        key: ProofKey?,
        nowS: Long,
    ): Map<String, String> {
        if (hosts == null || token == null || key == null) return emptyMap()
        val u = url.toHttpUrlOrNull() ?: return emptyMap()
        if (!u.isHttps) return emptyMap()
        if (!hostAllowed(u.host, hosts)) return emptyMap()
        if (!Regex("^[A-Za-z]{3,7}$").matches(method)) return emptyMap()
        val p = proof(key, token, method, u, nowS) ?: return emptyMap()
        return linkedMapOf(TOKEN_HEADER to token, PROOF_HEADER to p)
    }

    class GeoIPHubInterceptor(private val headers: (String, String) -> Map<String, String>) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val req = chain.request()
            val h = try {
                if (req.header(TOKEN_HEADER) != null) emptyMap() else headers(req.url.toString(), req.method)
            } catch (t: Throwable) {
                emptyMap()
            }
            if (h.isEmpty()) return chain.proceed(req)
            val b = req.newBuilder()
            h.forEach { (k, v) -> b.header(k, v) }
            return chain.proceed(b.build())
        }
    }
}
