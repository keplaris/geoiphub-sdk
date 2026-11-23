package com.geoiphub.traffic.kmp

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CoreTest {
    private val sample = CheckResult(
        action = Action.BLOCK, decided = Action.BLOCK, verdict = Verdict.BLOCK, mode = Mode.ENFORCE, score = 81,
        scamRisk = ScamRisk.HIGH, agent = "none", reasons = listOf("proxy"), token = "eyJ.x.y",
        tokenExpiresAtMs = 1795000120000, sessionId = "sid-1", failOpen = false, error = null,
    )

    @Test
    fun startCallsSetWrapperBeforeStartWithOptions() {
        val fake = FakeBridge()
        val core = GeoIPHubCore { fake }
        val options = GeoIPHubOptions(inline = InlineOptions(listOf("api.example.com")), monitorOnly = true)
        core.start("ak_abcdefghijklmnopqrstuvwx", options)
        assertEquals(listOf("setWrapper:kmp:0.9.0", "start:ak_abcdefghijklmnopqrstuvwx"), fake.calls)
        assertEquals(options, fake.startedOptions)
    }

    @Test
    fun checkForwardsArgumentsAndResult() = runTest {
        val fake = FakeBridge().apply { nextCheck = sample }
        val core = GeoIPHubCore { fake }
        val r = core.check("login", "n-1", 1500)
        assertEquals(sample, r)
        assertEquals(Triple("login", "n-1", 1500L), fake.checkArgs)
    }

    @Test
    fun checkFailsOpenWhenBridgeThrows() = runTest {
        val fake = FakeBridge().apply { fail = true }
        val r = GeoIPHubCore { fake }.check("login", null, 0)
        assertEquals(Action.ALLOW, r.action)
        assertTrue(r.failOpen)
        assertEquals(ErrorCode.INTERNAL, r.error?.code)
        assertNull(r.token)
    }

    @Test
    fun checkFailsOpenWithTimeoutWhenNativeNeverAnswers() = runTest {
        val fake = FakeBridge().apply { holdCheck = true }
        val r = GeoIPHubCore { fake }.check("login", null, 0)
        assertEquals(Action.ALLOW, r.action)
        assertEquals(ErrorCode.TIMEOUT, r.error?.code)
        assertTrue(r.error?.retryable == true)
    }

    @Test
    fun missingNativeSdkIsUnsupportedPlatform() = runTest {
        val core = GeoIPHubCore { null }
        core.start("ak_abcdefghijklmnopqrstuvwx", GeoIPHubOptions())
        assertEquals(ErrorCode.UNSUPPORTED_PLATFORM, core.check("login", null, 0).error?.code)
        assertEquals(ErrorCode.UNSUPPORTED_PLATFORM, core.decision.error?.code)
        assertEquals(DecisionState.ALLOW, core.decision.state)
        assertTrue(core.headers("https://api.example.com/x", "GET").isEmpty())
        assertNull(core.linkToken())
        assertNull(core.sessionId)
        core.addListener(object : GeoIPHubListener {}).remove()
    }

    @Test
    fun providerThatThrowsIsUnsupportedPlatform() {
        val core = GeoIPHubCore { throw IllegalStateException("no") }
        assertEquals(ErrorCode.UNSUPPORTED_PLATFORM, core.decision.error?.code)
    }

    @Test
    fun syncCallsForwardAndNeverThrow() {
        val fake = FakeBridge().apply { headers = mapOf("GeoIPHub-Token" to "t", "GeoIPHub-Proof" to "p") }
        val core = GeoIPHubCore { fake }
        core.identify("u-1")
        core.identify(null)
        core.setConsent(true)
        core.setModuleEnabled(Module.TOUCH_BEHAVIOUR, false)
        core.showBlockScreen()
        core.stop()
        assertEquals(2, core.headers("https://api.example.com/v1/pay", "POST").size)
        assertEquals("sid-1", core.sessionId)
        assertEquals(
            listOf("identify:u-1", "identify:null", "setConsent:true", "setModuleEnabled:touchBehaviour:false",
                "showBlockScreen", "stop", "headers:POST https://api.example.com/v1/pay", "sessionId"),
            fake.calls,
        )
        fake.fail = true
        core.identify("u-2")
        core.setConsent(false)
        core.stop()
        assertTrue(core.headers("https://api.example.com", "GET").isEmpty())
        assertNull(core.sessionId)
        assertTrue(core.decision.failOpen)
        assertEquals(ErrorCode.INTERNAL, core.decision.error?.code)
    }

    @Test
    fun linkTokenForwards() = runTest {
        val fake = FakeBridge()
        assertEquals("ghl_1", GeoIPHubCore { fake }.linkToken())
        fake.fail = true
        assertNull(GeoIPHubCore { fake }.linkToken())
    }

    @Test
    fun accountHashUsesNativeAndFallsBackToCommon() {
        val fake = FakeBridge()
        val core = GeoIPHubCore { fake }
        assertEquals("native-hash", core.accountHash("ak_test_abcdefghijklmnopqrstuvwx", "user-42"))
        fake.fail = true
        assertEquals("prAMwGxhbpMjlNWbpj_F0a-EmBLIpgVuWUz66aSjgZ8", core.accountHash("ak_test_abcdefghijklmnopqrstuvwx", "user-42"))
    }

    @Test
    fun listenerForwardingAndRemoval() {
        val fake = FakeBridge()
        val core = GeoIPHubCore { fake }
        val seen = mutableListOf<String>()
        val sub = core.addListener(object : GeoIPHubListener {
            override fun onSessionStarted(sessionId: String) { seen += "session:$sessionId" }
            override fun onCheckCompleted(result: CheckResult) { seen += "check:${result.action.wire}" }
        })
        fake.listeners.forEach { it.onSessionStarted("sid-9"); it.onCheckCompleted(sample) }
        assertEquals(listOf("session:sid-9", "check:block"), seen)
        sub.remove()
        assertTrue(fake.listeners.isEmpty())
    }
}
