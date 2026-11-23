package com.geoiphub.traffic.internal.attest

import android.annotation.TargetApi
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.geoiphub.traffic.internal.Crypto
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.spec.ECGenParameterSpec

internal object KeyAttestation {

    fun chain(binding: ByteArray): Pair<List<String>?, String?> {
        if (Build.VERSION.SDK_INT < 24) return null to "unsupported"
        return Impl24.run(binding)
    }

    @TargetApi(24)
    private object Impl24 {
        fun run(binding: ByteArray): Pair<List<String>?, String?> {
            val alias = "geoiphub_ka_" + Crypto.hex(Crypto.randomBytes(6))
            val ks = try {
                KeyStore.getInstance("AndroidKeyStore").also { it.load(null) }
            } catch (t: Throwable) {
                return null to "unavailable"
            }
            return try {
                val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .setAttestationChallenge(binding)
                    .build()
                val g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
                g.initialize(spec)
                g.generateKeyPair()
                val certs = ks.getCertificateChain(alias)
                if (certs == null || certs.size < 2) {
                    null to "unsupported"
                } else {
                    certs.take(8).map { Crypto.b64(it.encoded) } to null
                }
            } catch (t: Throwable) {
                null to "other"
            } finally {
                try {
                    ks.deleteEntry(alias)
                } catch (t: Throwable) {
                }
            }
        }
    }
}
