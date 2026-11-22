package com.geoiphub.traffic.kmp

import kotlin.test.Test
import kotlin.test.assertEquals

class AccountHashTest {
    @Test
    fun vectors() {
        assertEquals("prAMwGxhbpMjlNWbpj_F0a-EmBLIpgVuWUz66aSjgZ8", AccountHash.compute("ak_test_abcdefghijklmnopqrstuvwx", "user-42"))
        assertEquals(
            "XsnPTsMytjyrgPQs5UGenyYZjabFzdqf1ews_b8WUw4",
            AccountHash.compute("ak_ABCDEFGHIJKLMNOPQRSTUVWX", "8f14e45f-ceea-467f-a0e6-5a7d7e2f9c01"),
        )
    }

    @Test
    fun sha256KnownAnswers() {
        assertEquals("47DEQpj8HBSa-_TImW-5JCeuQeRkm5NMpJWZG3hSuFU", AccountHash.base64Url(Sha256.digest(ByteArray(0))))
        assertEquals("ungWv48Bz-pBQUDeXa4iI7ADYaOWF3qctBD_YfIAFa0", AccountHash.base64Url(Sha256.digest("abc".encodeToByteArray())))
        val long = ByteArray(1000) { (it % 251).toByte() }
        assertEquals("TkwpSzMfeiCZo3m-w0ufn8A9xGq0ZdmY9NaD2lNIfm0", AccountHash.base64Url(Sha256.digest(long)))
    }

    @Test
    fun base64UrlPadding() {
        assertEquals("", AccountHash.base64Url(ByteArray(0)))
        assertEquals("Zg", AccountHash.base64Url("f".encodeToByteArray()))
        assertEquals("Zm8", AccountHash.base64Url("fo".encodeToByteArray()))
        assertEquals("Zm9v", AccountHash.base64Url("foo".encodeToByteArray()))
        assertEquals("-_8", AccountHash.base64Url(byteArrayOf(0xfb.toByte(), 0xff.toByte())))
    }
}
