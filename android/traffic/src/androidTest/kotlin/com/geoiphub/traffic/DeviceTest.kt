package com.geoiphub.traffic

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.geoiphub.traffic.internal.Crypto
import com.geoiphub.traffic.internal.attest.KeyAttestation
import com.geoiphub.traffic.internal.inline.KeystoreProofKey
import com.geoiphub.traffic.internal.store.MemoryStore
import com.geoiphub.traffic.internal.collect.device.DeviceFacts
import com.geoiphub.traffic.internal.collect.network.NetworkFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun startAndCheckNeverThrowAndReturnInTime() {
        GeoIPHub.start(ctx, "ak_test_DeviceTestKey0000000000x", GeoIPHubOptions(endpoint = "wss://127.0.0.1:9", checkTimeoutMs = 1000))
        val latch = CountDownLatch(1)
        var result: CheckResult? = null
        val t0 = System.currentTimeMillis()
        GeoIPHub.check("login", "n1") {
            result = it
            latch.countDown()
        }
        assertTrue(latch.await(3, TimeUnit.SECONDS))
        assertTrue(System.currentTimeMillis() - t0 < 2000)
        assertEquals(Action.ALLOW, result!!.action)
        assertTrue(result!!.failOpen)
        GeoIPHub.stop()
    }

    @Test
    fun invalidKeyStaysDormant() {
        GeoIPHub.start(ctx, "not-a-key")
        assertEquals(ErrorCode.INVALID_ARGUMENT, GeoIPHub.decision.error?.code)
        GeoIPHub.stop()
    }

    @Test
    fun proofKeyLivesInKeystore() {
        val k = KeystoreProofKey.loadOrCreate()
        assertNotNull(k)
        assertEquals(64, k!!.sign("x".toByteArray())!!.size)
        assertEquals(k.jkt, KeystoreProofKey.loadOrCreate()!!.jkt)
    }

    @Test
    fun keyAttestationChainCarriesTheChallenge() {
        val (chain, err) = KeyAttestation.chain(Crypto.sha256("binding"))
        if (Build.VERSION.SDK_INT >= 24) {
            assertTrue("err=$err", chain != null && chain.size >= 2)
        }
    }

    @Test
    fun factsCollectWithoutPermissions() {
        val d = DeviceFacts(ctx, "ak_test_DeviceTestKey0000000000x", MemoryStore()) { System.currentTimeMillis() }
        val info = d.appInfo()
        assertEquals(ctx.packageName, info.id)
        assertNotNull(info.cert)
        assertTrue(d.hw(false).containsKey("model"))
        assertTrue(d.ids().containsKey("iid"))
        val n = NetworkFacts(ctx, "ak_test_DeviceTestKey0000000000x", MemoryStore())
        assertTrue(n.net().containsKey("proxy"))
    }
}
