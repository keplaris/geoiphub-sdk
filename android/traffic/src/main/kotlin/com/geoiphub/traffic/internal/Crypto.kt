package com.geoiphub.traffic.internal

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal object Crypto {

    private val random = SecureRandom()
    private const val STD = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private const val URL = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    fun sha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)

    fun sha256(s: String): ByteArray = sha256(s.toByteArray(Charsets.UTF_8))

    fun hmac(key: String, msg: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(msg.toByteArray(Charsets.UTF_8))
    }

    fun keyedHash(appKey: String, msg: String): String = b64url(hmac(appKey, msg))

    fun accountHash(appKey: String, accountId: String): String =
        b64url(sha256("gh-acct-v1\n$appKey\n$accountId"))

    fun checkBinding(sid: String, id: String, action: String, nonce: String?, serverNonce: String): ByteArray =
        sha256("gh-check-v1\n$sid\n$id\n$action\n${nonce ?: ""}\n$serverNonce")

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { random.nextBytes(it) }

    fun hex(b: ByteArray): String {
        val sb = StringBuilder(b.size * 2)
        for (x in b) {
            val v = x.toInt() and 0xff
            sb.append("0123456789abcdef"[v ushr 4])
            sb.append("0123456789abcdef"[v and 0xf])
        }
        return sb.toString()
    }

    fun b64url(b: ByteArray): String = encode(b, URL, false)

    fun b64(b: ByteArray): String = encode(b, STD, true)

    private fun encode(b: ByteArray, alphabet: String, pad: Boolean): String {
        val sb = StringBuilder((b.size + 2) / 3 * 4)
        var i = 0
        while (i + 2 < b.size) {
            val n = ((b[i].toInt() and 0xff) shl 16) or ((b[i + 1].toInt() and 0xff) shl 8) or (b[i + 2].toInt() and 0xff)
            sb.append(alphabet[n ushr 18 and 63]).append(alphabet[n ushr 12 and 63])
                .append(alphabet[n ushr 6 and 63]).append(alphabet[n and 63])
            i += 3
        }
        val rem = b.size - i
        if (rem == 1) {
            val n = (b[i].toInt() and 0xff) shl 16
            sb.append(alphabet[n ushr 18 and 63]).append(alphabet[n ushr 12 and 63])
            if (pad) sb.append("==")
        } else if (rem == 2) {
            val n = ((b[i].toInt() and 0xff) shl 16) or ((b[i + 1].toInt() and 0xff) shl 8)
            sb.append(alphabet[n ushr 18 and 63]).append(alphabet[n ushr 12 and 63]).append(alphabet[n ushr 6 and 63])
            if (pad) sb.append('=')
        }
        return sb.toString()
    }

    fun b64decode(s: String): ByteArray? {
        val clean = s.trimEnd('=')
        val out = java.io.ByteArrayOutputStream(clean.length * 3 / 4)
        var buf = 0
        var bits = 0
        for (c in clean) {
            val v = when (c) {
                in 'A'..'Z' -> c - 'A'
                in 'a'..'z' -> c - 'a' + 26
                in '0'..'9' -> c - '0' + 52
                '+', '-' -> 62
                '/', '_' -> 63
                else -> return null
            }
            buf = (buf shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buf ushr bits) and 0xff)
            }
        }
        return out.toByteArray()
    }

    fun unsigned32(x: BigInteger): ByteArray {
        val raw = x.toByteArray()
        val out = ByteArray(32)
        if (raw.size >= 32) {
            System.arraycopy(raw, raw.size - 32, out, 0, 32)
        } else {
            System.arraycopy(raw, 0, out, 32 - raw.size, raw.size)
        }
        return out
    }

    fun jwkThumbprint(x: String, y: String): String =
        b64url(sha256("{\"crv\":\"P-256\",\"kty\":\"EC\",\"x\":\"$x\",\"y\":\"$y\"}"))

    fun derToJose(der: ByteArray): ByteArray? {
        try {
            var i = 0
            if (der[i++].toInt() != 0x30) return null
            var len = der[i++].toInt() and 0xff
            if (len and 0x80 != 0) {
                val n = len and 0x7f
                len = 0
                repeat(n) { len = (len shl 8) or (der[i++].toInt() and 0xff) }
            }
            if (der[i++].toInt() != 0x02) return null
            val rl = der[i++].toInt() and 0xff
            val r = BigInteger(1, der.copyOfRange(i, i + rl))
            i += rl
            if (der[i++].toInt() != 0x02) return null
            val sl = der[i++].toInt() and 0xff
            val s = BigInteger(1, der.copyOfRange(i, i + sl))
            return unsigned32(r) + unsigned32(s)
        } catch (e: Exception) {
            return null
        }
    }
}
