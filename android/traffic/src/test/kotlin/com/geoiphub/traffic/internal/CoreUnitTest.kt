package com.geoiphub.traffic.internal

import com.geoiphub.traffic.internal.collect.input.InputTracker
import com.geoiphub.traffic.internal.collect.motion.MotionSampler
import com.geoiphub.traffic.internal.collect.network.NetworkFacts
import com.geoiphub.traffic.internal.collect.scam.ScamMonitor
import com.geoiphub.traffic.internal.config.RemoteConfig
import com.geoiphub.traffic.internal.inline.Inline
import com.geoiphub.traffic.internal.integrity.IntegrityBridge
import com.geoiphub.traffic.internal.netprobe.NetProbes
import com.geoiphub.traffic.internal.netprobe.Stun
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.net.InetAddress
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec

class CoreUnitTest {
    private val key = "ak_Q2hhbmdlTWVJblRlc3RzMDEx"

    @Test
    fun accountHashMatchesReference() {
        assertEquals("Rm6ejp7qh38NM_NgL3D2dDUzmCORvMxmHbmlnl2IxNs", Crypto.accountHash(key, "user-42"))
    }

    @Test
    fun checkBindingMatchesReference() {
        val b = Crypto.checkBinding("6f1c2a4e-9b3d-4c5e-8a7f-0123456789ab", "c1", "login", "n1", "q3Xb9LmT2vRk8sPz0aYc1w")
        assertEquals("8a27de23730f4336808907c7f6d2f76628f6b2a0d2a730ab660f7679d13925b7", Crypto.hex(b))
    }

    @Test
    fun keyedHashMatchesReference() {
        assertEquals("NmjzEQxa1u13SuSd_cblFZ7LsCzgKtFN-xZqpf2aceg", Crypto.keyedHash(key, "abcdef0123456789"))
    }

    @Test
    fun thumbprintMatchesTokenVector() {
        assertEquals(
            "KLoiuHVeq57oGDth7buOsPcqnu7Ut0_CSh9rm0kkEbU",
            Crypto.jwkThumbprint("f4O3FggEYRaBsJp8JYxyRfZLUMiSCfUz1HuZbHIIO_A", "89i81Kv0nxIVPIm0beinLayOWGITY-jlH1IohHKahyY"),
        )
    }

    @Test
    fun base64RoundTrips() {
        for (n in 0..40) {
            val b = Crypto.randomBytes(n)
            assertArrayEquals(b, Crypto.b64decode(Crypto.b64(b)))
            assertArrayEquals(b, Crypto.b64decode(Crypto.b64url(b)))
            assertEquals(java.util.Base64.getEncoder().encodeToString(b), Crypto.b64(b))
            assertEquals(java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b), Crypto.b64url(b))
        }
    }

    @Test
    fun jsonRoundTrips() {
        val text = """{"a":1,"b":[true,false,null,"x\"y\n\u00e9"],"c":{"d":-2.5,"e":1795000000123}}"""
        val v = Json.parse(text)
        assertEquals(Json.parse(Json.write(v)), v)
        assertEquals(1795000000123L, (v as Map<*, *>).let { (it["c"] as Map<*, *>)["e"] })
        assertNull(Json.parseObject("{bad"))
        assertNull(Json.parseObject("[1]"))
        assertEquals("\"\\u0001\"", Json.write("\u0001"))
    }

    @Test
    fun everyServerSampleParsesAndForwardSamplesAreAccepted() {
        var n = 0
        for (g in listOf("welcome", "ping", "cfg", "decision", "verdict", "link", "inline", "err", "batch")) {
            for (kind in listOf("valid", "forward")) {
                for (f in Protocol.samples("server/$g", kind)) {
                    val m = Json.parseObject(f.readText())
                    assertNotNull(f.name, m)
                    if (g == "cfg") assertNotNull(f.name, RemoteConfig.parse(m!!, 1795000000000L, true))
                    n++
                }
            }
        }
        assertTrue(n >= 15)
    }

    @Test
    fun cfgParseNarrowsAndRoundTripsThroughCache() {
        val f = Protocol.samples("server/cfg", "valid").first { it.name == "full.json" }
        val c = RemoteConfig.parse(Json.parseObject(f.readText())!!, 1000L, true)!!
        assertEquals(7L, c.ver)
        assertEquals(setOf("ra_q"), c.off)
        assertEquals("a1", c.probeSet)
        assertEquals("d.geoiphub.com", c.dnsZone)
        assertEquals(1, c.pins.size)
        val back = RemoteConfig.fromCache(c.toJson())!!
        assertEquals(c.copy(), back)
        val unpinned = RemoteConfig.parse(Json.parseObject(f.readText())!!, 1000L, false)!!
        assertTrue(unpinned.pins.isEmpty())
        assertTrue(c.expired(1000L + 86_400_001L))
        val code = Protocol.samples("server/cfg", "invalid").first { it.name == "code-in-probe-params.json" }
        assertTrue(RemoteConfig.parse(Json.parseObject(code.readText())!!, 0, true)!!.probeParams.isEmpty())
    }

    @Test
    fun stunRequestAndXorMappedResponse() {
        val txn = Crypto.randomBytes(12)
        val req = Stun.request(txn)
        assertEquals(20, req.size)
        assertEquals(0x01, req[1].toInt())
        val addr = InetAddress.getByName("203.0.113.7").address
        val port = 40211
        val resp = ByteArray(32)
        resp[0] = 0x01
        resp[1] = 0x01
        resp[3] = 12
        System.arraycopy(req, 4, resp, 4, 16)
        resp[20] = 0x00
        resp[21] = 0x20
        resp[23] = 8
        resp[25] = 0x01
        val xp = port xor (Stun.MAGIC ushr 16)
        resp[26] = (xp shr 8).toByte()
        resp[27] = xp.toByte()
        val cookie = byteArrayOf(0x21, 0x12, 0xA4.toByte(), 0x42)
        for (i in 0 until 4) resp[28 + i] = (addr[i].toInt() xor cookie[i].toInt()).toByte()
        val m = Stun.parse(resp, resp.size, txn)!!
        assertEquals("203.0.113.7", m.address.hostAddress)
        assertEquals(port, m.port)
        assertNull(Stun.parse(resp, resp.size, Crypto.randomBytes(12)))
    }

    @Test
    fun dnsNameFromNonce() {
        val nonce = Crypto.b64decode("q3Xb9LmT2vRk8sPz0aYc1w")!!
        val name = NetProbes.dnsName(nonce, "d.geoiphub.com")
        assertTrue(Regex("^n[0-9a-f]{20}\\.d\\.geoiphub\\.com$").matches(name))
    }

    @Test
    fun proxyClassesAndHash() {
        assertEquals("loopback", NetworkFacts.classify("127.0.0.1"))
        assertEquals("loopback", NetworkFacts.classify("localhost"))
        assertEquals("private", NetworkFacts.classify("192.168.1.10"))
        assertEquals("private", NetworkFacts.classify("172.20.0.1"))
        assertEquals("private", NetworkFacts.classify("fd00::1"))
        assertEquals("public", NetworkFacts.classify("8.8.8.8"))
        assertEquals("public", NetworkFacts.classify("2001:db8::1"))
        assertEquals("name", NetworkFacts.classify("proxy.example.com"))
        val p = NetworkFacts.describeProxy(key, "http", "Proxy.Example.com", 8080)
        assertEquals(Crypto.keyedHash(key, "proxy.example.com:8080"), p["h"])
        assertFalse(Json.write(p).contains("example"))
        assertEquals("de", NetworkFacts.iso("DE"))
        assertNull(NetworkFacts.mccmnc("26"))
    }

    @Test
    fun inlineHostMatchingAndProof() {
        val hosts = listOf("api.example.com", "*.pay.example.com")
        assertTrue(Inline.hostAllowed("API.example.com", hosts))
        assertTrue(Inline.hostAllowed("eu.pay.example.com", hosts))
        assertFalse(Inline.hostAllowed("pay.example.com", hosts))
        assertFalse(Inline.hostAllowed("evil-api.example.com", hosts))
        val k = SoftwareProofKey()
        assertTrue(Inline.headers("http://api.example.com/x", "GET", hosts, "t.o.k", k, 1795000058).isEmpty())
        assertTrue(Inline.headers("https://other.com/x", "GET", hosts, "t.o.k", k, 1795000058).isEmpty())
        val token = "eyJhbGciOiJFZERTQSJ9.e30.sig"
        val h = Inline.headers("https://api.example.com/v1/orders?id=42#f", "post", hosts, token, k, 1795000058)
        assertEquals(token, h[Inline.TOKEN_HEADER])
        val parts = h[Inline.PROOF_HEADER]!!.split('.')
        assertEquals(3, parts.size)
        val header = Json.parseObject(String(Crypto.b64decode(parts[0])!!))!!
        val claims = Json.parseObject(String(Crypto.b64decode(parts[1])!!))!!
        assertEquals("https://api.example.com/v1/orders", claims["htu"])
        assertEquals("POST", claims["htm"])
        assertEquals(Crypto.b64url(Crypto.sha256(token)), claims["ath"])
        @Suppress("UNCHECKED_CAST")
        val jwk = header["jwk"] as Map<String, Any?>
        assertEquals(k.jkt, Crypto.jwkThumbprint(jwk["x"] as String, jwk["y"] as String))
        val raw = Crypto.b64decode(parts[2])!!
        assertEquals(64, raw.size)
        val der = derFromJose(raw)
        val pub = KeyFactory.getInstance("EC").generatePublic(
            ECPublicKeySpec(ECPoint(BigInteger(1, Crypto.b64decode(jwk["x"] as String)), BigInteger(1, Crypto.b64decode(jwk["y"] as String))), k.public.params),
        )
        val v = Signature.getInstance("SHA256withECDSA")
        v.initVerify(pub)
        v.update((parts[0] + "." + parts[1]).toByteArray())
        assertTrue(v.verify(der))
        Protocol.write("token/proof-header", "android-proof-header", Json.write(header))
        Protocol.write("token/proof-claims", "android-proof-claims", Json.write(claims))
        assertEquals("https://api.example.com:8443/a", Inline.htu("https://API.example.com:8443/a?b".toHttpUrl()))
    }

    private fun derFromJose(raw: ByteArray): ByteArray {
        fun int(b: ByteArray): ByteArray {
            var x = b.dropWhile { it == 0.toByte() }.toByteArray()
            if (x.isEmpty()) x = byteArrayOf(0)
            if (x[0] < 0) x = byteArrayOf(0) + x
            return byteArrayOf(0x02, x.size.toByte()) + x
        }
        val body = int(raw.copyOfRange(0, 32)) + int(raw.copyOfRange(32, 64))
        return byteArrayOf(0x30, body.size.toByte()) + body
    }

    @Test
    fun integrityOutputIsSanitisedToTheSchema() {
        val raw = Json.parseObject(
            """{"v":"0.9.0","set":"a1","ms":99999,"emu":{"n":2,"m":["e01","BAD","e02","e01"]},"root":{"n":0},"hook":{"n":1,"m":["h07"]},"debugger":true,"extra":"x","jb":{"m":["j1"]}}""",
        )!!
        val s = IntegrityBridge.sanitize(raw, "0.9.0", "a1")
        assertEquals(60000L, s["ms"])
        assertEquals(listOf("e01", "e02"), (s["emu"] as Map<*, *>)["m"])
        assertNull(s["extra"])
        assertNull(s["jb"])
        assertTrue(IntegrityBridge.compatible("0.9.3", "0.9.0"))
        assertFalse(IntegrityBridge.compatible("0.10.0", "0.9.0"))
        assertNull(IntegrityBridge("0.9.0", "com.example.Missing").version)
        assertEquals("0.9.4", IntegrityBridge("0.9.0", FakeIntegrity::class.java.name).version)
        assertNull(IntegrityBridge("0.9.0", OldIntegrity::class.java.name).version)
        val fp = Json.obj("t" to "fp", "d" to Json.obj("app" to Json.obj(
            "seq" to 1,
            "mods" to Json.obj("scam" to true, "input" to true, "touch" to false, "motion" to true, "net_probe" to true, "attest" to true, "a11y" to false, "ra_q" to false, "loc" to false, "integrity" to true),
            "integrity_local" to s,
        )))
        Protocol.write("client/fp", "android-integrity-sanitised", Json.write(fp))
    }

    @Test
    fun bucketsAndMotionResult() {
        assertEquals(0, InputTracker.tapBucket(10))
        assertEquals(5, InputTracker.tapBucket(1000))
        assertEquals(3, InputTracker.keyBucket(150))
        assertEquals("lt1m", ScamMonitor.bucket(10_000))
        assertEquals("gt15m", ScamMonitor.bucket(3_600_000))
        val a = MotionSampler.Stats()
        repeat(50) { a.add(floatArrayOf(0f, 0f, 9.81f)) }
        val r = MotionSampler.result(a, MotionSampler.Stats(), hasAcc = true, hasGyr = true, ms = 2000)
        assertEquals(true, r["const"])
        assertEquals(0, r["acc"])
        assertNull(r["gyr"])
        val b = MotionSampler.Stats()
        repeat(50) { i -> b.add(floatArrayOf((i % 7).toFloat(), 0f, 9.81f)) }
        assertTrue((MotionSampler.result(b, MotionSampler.Stats(), true, false, 2000)["acc"] as Int) >= 5)
        Protocol.write("client/check", "android-motion", Json.write(Json.obj("t" to "check", "id" to "c1", "action" to "login", "motion" to r)))
    }

    @Test
    fun otherClientShapes() {
        Protocol.write("client/udp", "android-udp-timeout", Json.write(Json.obj("t" to "udp", "via" to "own", "ok" to false, "err" to "timeout", "srv" to "stun.geoiphub.com")))
        Protocol.write("client/ev", "android-ev-net-change", Json.write(Json.obj("t" to "ev", "k" to "net_change", "at" to 1795000005123L, "d" to Json.obj("transport" to listOf("wifi", "vpn")))))
        Protocol.write("client/account", "android-sign-out", Json.write(Json.obj("t" to "account", "h" to null)))
        Protocol.write("client/pong", "android-pong", Json.write(Json.obj("t" to "pong", "n" to 4, "ct" to 1795000000200L)))
        Protocol.write(
            "client/check", "android-att-errors",
            Json.write(Json.obj("t" to "check", "id" to "c3", "action" to "payment", "att" to Json.obj("pi_err" to "not_configured", "ka_err" to "unsupported"))),
        )
        Protocol.write("client/link", "android-link", Json.write(Json.obj("t" to "link", "id" to "l2")))
        Protocol.write(
            "client/batch", "android-resume-batch",
            Json.write(Json.obj("sid" to "6f1c2a4e-9b3d-4c5e-8a7f-0123456789ab", "msgs" to listOf(Json.obj("t" to "ev", "k" to "fg", "at" to 1795000060123L)))),
        )
    }
}

object FakeIntegrity {
    @JvmStatic
    fun moduleVersion(): String = "0.9.4"

    @JvmStatic
    fun run(context: android.content.Context, set: String, paramsJson: String): String = "{}"
}

object OldIntegrity {
    @JvmStatic
    fun version(): String = "0.9.0"

    @JvmStatic
    fun run(context: android.content.Context, set: String, paramsJson: String): String = "{}"
}
