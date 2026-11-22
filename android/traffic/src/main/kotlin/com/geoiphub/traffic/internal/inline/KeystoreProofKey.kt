package com.geoiphub.traffic.internal.inline

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.geoiphub.traffic.internal.Crypto
import com.geoiphub.traffic.internal.Json
import com.geoiphub.traffic.internal.session.ProofKey
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

internal class KeystoreProofKey private constructor(
    private val privateKey: PrivateKey,
    publicKey: ECPublicKey,
) : ProofKey {

    private val x = Crypto.b64url(Crypto.unsigned32(publicKey.w.affineX))
    private val y = Crypto.b64url(Crypto.unsigned32(publicKey.w.affineY))

    override val jkt: String = Crypto.jwkThumbprint(x, y)

    override val publicJwk: Map<String, Any?> = Json.obj("kty" to "EC", "crv" to "P-256", "x" to x, "y" to y)

    override fun sign(input: ByteArray): ByteArray? = try {
        val s = Signature.getInstance("SHA256withECDSA")
        s.initSign(privateKey)
        s.update(input)
        Crypto.derToJose(s.sign())
    } catch (t: Throwable) {
        null
    }

    companion object {
        const val ALIAS = "geoiphub_proof_v1"

        fun loadOrCreate(): KeystoreProofKey? = try {
            val ks = KeyStore.getInstance("AndroidKeyStore").also { it.load(null) }
            var entry = ks.getEntry(ALIAS, null) as? KeyStore.PrivateKeyEntry
            if (entry == null) {
                val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build()
                val g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
                g.initialize(spec)
                g.generateKeyPair()
                entry = ks.getEntry(ALIAS, null) as? KeyStore.PrivateKeyEntry
            }
            val pub = entry?.certificate?.publicKey as? ECPublicKey
            if (entry == null || pub == null) null else KeystoreProofKey(entry.privateKey, pub)
        } catch (t: Throwable) {
            null
        }
    }
}
