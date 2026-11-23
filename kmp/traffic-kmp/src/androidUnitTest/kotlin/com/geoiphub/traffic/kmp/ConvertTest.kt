package com.geoiphub.traffic.kmp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import com.geoiphub.traffic.Action as NAction
import com.geoiphub.traffic.CheckResult as NCheckResult
import com.geoiphub.traffic.Collection as NCollection
import com.geoiphub.traffic.Decision as NDecision
import com.geoiphub.traffic.DecisionState as NDecisionState
import com.geoiphub.traffic.ErrorCode as NErrorCode
import com.geoiphub.traffic.LogLevel as NLogLevel
import com.geoiphub.traffic.Mode as NMode
import com.geoiphub.traffic.Module as NModule
import com.geoiphub.traffic.MotionOnCheck as NMotionOnCheck
import com.geoiphub.traffic.ScamRisk as NScamRisk
import com.geoiphub.traffic.SdkError as NSdkError
import com.geoiphub.traffic.Verdict as NVerdict

class ConvertTest {
    @Test
    fun optionsToNative() {
        val n = Convert.toNative(
            GeoIPHubOptions(
                collection = Collection.STRICT, consentRequired = true, childDirected = true, monitorOnly = true,
                blockScreen = true, blockScreenText = BlockScreenText("T", "M"),
                modules = Modules(scam = false, touchBehaviour = true, remoteAccessQuery = true),
                inline = InlineOptions(listOf("api.example.com")), checkTimeoutMs = 4000, motionOnCheck = MotionOnCheck.ALWAYS, logLevel = LogLevel.DEBUG,
                playCloudProjectNumber = 123456789012, endpoint = "wss://staging.example.com",
            ),
        )
        assertEquals(NCollection.STRICT, n.collection)
        assertEquals(true, n.consentRequired)
        assertEquals(true, n.childDirected)
        assertEquals(true, n.monitorOnly)
        assertEquals(true, n.blockScreen)
        assertEquals("T", n.blockScreenText?.title)
        assertEquals(false, n.modules.scam)
        assertEquals(true, n.modules.touchBehaviour)
        assertEquals(true, n.modules.remoteAccessQuery)
        assertEquals(listOf("api.example.com"), n.inline?.hosts)
        assertEquals(4000L, n.checkTimeoutMs)
        assertEquals(NLogLevel.DEBUG, n.logLevel)
        assertEquals(NMotionOnCheck.ALWAYS, n.motionOnCheck)
        assertEquals(123456789012L, n.playCloudProjectNumber)
        assertEquals("wss://staging.example.com", n.endpoint)
        assertNull(n.callbackExecutor)
    }

    @Test
    fun defaultOptionsEqualNativeDefaults() {
        assertEquals(com.geoiphub.traffic.GeoIPHubOptions(), Convert.toNative(GeoIPHubOptions()))
    }

    @Test
    fun everyModuleMaps() {
        assertEquals(NModule.entries.map { it.name }, Module.entries.map { Convert.toNative(it).name })
    }

    @Test
    fun resultsToCommon() {
        val err = NSdkError(NErrorCode.RATE_LIMITED, "slow", true)
        val r = Convert.toCommon(
            NCheckResult(NAction.BLOCK, NAction.BLOCK, NVerdict.CHALLENGE, NMode.ENFORCE, 55, NScamRisk.ELEVATED,
                "declared:bot", listOf("r1"), "tok", 99L, "sid", false, err),
        )
        assertEquals(
            CheckResult(Action.BLOCK, Action.BLOCK, Verdict.CHALLENGE, Mode.ENFORCE, 55, ScamRisk.ELEVATED,
                "declared:bot", listOf("r1"), "tok", 99L, "sid", false, SdkError(ErrorCode.RATE_LIMITED, "slow", true)),
            r,
        )
        val d = Convert.toCommon(NDecision(NDecisionState.PENDING, false, null, NMode.MONITOR, null, false, null))
        assertEquals(Decision(DecisionState.PENDING, false, null, Mode.MONITOR, null, false, null), d)
        NErrorCode.entries.forEach { assertEquals(it.name, Convert.toCommon(NSdkError(it, "", false)).code.name) }
    }

    @Test
    fun listenerToNative() {
        val seen = mutableListOf<String>()
        val n = Convert.toNative(object : GeoIPHubListener {
            override fun onBlocked(decision: Decision) { seen += "blocked:${decision.enforced}" }
            override fun onError(error: SdkError) { seen += "error:${error.code.wire}" }
        })
        n.onBlocked(NDecision(NDecisionState.BLOCK, true, NAction.BLOCK, NMode.ENFORCE, NVerdict.BLOCK, false, null))
        n.onError(NSdkError(NErrorCode.OFFLINE, "", true))
        n.onSessionStarted("x")
        assertEquals(listOf("blocked:true", "error:offline"), seen)
    }
}
