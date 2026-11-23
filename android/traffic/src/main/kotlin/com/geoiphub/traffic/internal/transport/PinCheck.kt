package com.geoiphub.traffic.internal.transport

import com.geoiphub.traffic.internal.Crypto
import okhttp3.Handshake
import java.security.KeyStore
import java.security.cert.X509Certificate
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

internal class PinCheck(
    private val builtIn: List<String>,
    private val extra: () -> List<String>,
) {

    fun evaluate(handshake: Handshake?, host: String): String {
        return try {
            val chain = handshake.peerChain()
            if (chain.isEmpty()) return "error"
            val verified = verifiedChain(chain, host)
            if (verified != null && verified.second) return "mismatch"
            val pins = builtIn + extra()
            if (pins.isEmpty()) return "skipped"
            val all = chain + (verified?.first ?: emptyList())
            if (all.any { spki(it) in pins }) "ok" else "mismatch"
        } catch (t: Throwable) {
            "error"
        }
    }

    private fun verifiedChain(chain: List<X509Certificate>, host: String): Pair<List<X509Certificate>, Boolean>? =
        try {
            val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            tmf.init(null as KeyStore?)
            val tm = tmf.trustManagers.firstOrNull { it is X509TrustManager } as? X509TrustManager
            if (tm == null) {
                null
            } else {
                val ext = android.net.http.X509TrustManagerExtensions(tm)
                val v = ext.checkServerTrusted(chain.toTypedArray(), "GENERIC", host)
                v to v.any { ext.isUserAddedCertificate(it) }
            }
        } catch (t: Throwable) {
            null
        }

    companion object {
        val BUILT_IN = listOf(
            "hxqRlPTu1bMS/0DITB1SSu0vd4u/8l8TjPgfaAp63Gc=",
            "Vfd95BwDeSQo+NUYxVEEIlvkOlWY2SalKK1lPhzOx78=",
            "QXnt2YHvdHR3tJYmQIr0Paosp6t/nggsEGD4QJZ3Q0g=",
            "mEflZT5enoR1FuXLgYYGqnVEoZvmf9c2bVBpiOjYQ0c=",
            "K87oWBWM9UZfyddvDfoxL+8lpNyoUB2ptGtn0fv6G2Q=",
            "C5+lpZ7tcVwmwQIMcRtPbsQtWLABXhQzejna0wHFr8M=",
            "diGVwiVYbubAI3RW4hB9xU8e/CH2GnkuvVFZE8zmgzI=",
            "0cRTd+vc1hjNFlHcLgLCHXUeWqn80bNDH/bs9qMTSPo=",
            "oyD01TTXvpfBro3QSZc1vIlcMjrdLTiL/M9mLCPX+Zo=",
        )

        fun spki(c: X509Certificate): String = Crypto.b64(Crypto.sha256(c.publicKey.encoded))
    }
}
