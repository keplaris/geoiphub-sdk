package com.geoiphub.traffic.kmp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WireTest {
    @Test
    fun defaultOptionsMatchBridgeDefaults() {
        val m = Wire.options(GeoIPHubOptions())
        assertEquals("full", m["collection"])
        assertEquals(false, m["consentRequired"])
        assertEquals(2500L, m["checkTimeoutMs"])
        assertEquals("warn", m["logLevel"])
        assertEquals("sensitive", m["motionOnCheck"])
        assertFalse(m.containsKey("inline"))
        assertFalse(m.containsKey("endpoint"))
        assertEquals(
            mapOf(
                "scam" to true, "input" to true, "motion" to true, "networkProbes" to true, "attestation" to true,
                "touchBehaviour" to false, "accessibilitySummary" to false, "remoteAccessQuery" to false,
                "hostLocation" to false,
            ),
            m["modules"],
        )
    }

    @Test
    fun fullOptionsMapping() {
        val m = Wire.options(
            GeoIPHubOptions(
                collection = Collection.STRICT, consentRequired = true, childDirected = true, monitorOnly = true,
                blockScreen = true, blockScreenText = BlockScreenText("T", "M"),
                modules = Modules(touchBehaviour = true, scam = false),
                inline = InlineOptions(listOf("api.example.com", "*.example.org")), checkTimeoutMs = 4000,
                motionOnCheck = MotionOnCheck.NEVER, logLevel = LogLevel.DEBUG, playCloudProjectNumber = 123456789012, endpoint = "wss://staging.example.com",
            ),
        )
        assertEquals("strict", m["collection"])
        assertEquals(mapOf("title" to "T", "message" to "M"), m["blockScreenText"])
        assertEquals(mapOf("hosts" to listOf("api.example.com", "*.example.org")), m["inline"])
        assertEquals(123456789012L, m["playCloudProjectNumber"])
        assertEquals("debug", m["logLevel"])
        assertEquals("never", m["motionOnCheck"])
        assertEquals("wss://staging.example.com", m["endpoint"])
        val modules = m["modules"] as Map<*, *>
        assertEquals(true, modules["touchBehaviour"])
        assertEquals(false, modules["scam"])
    }

    @Test
    fun checkResultFromBridgeShape() {
        val r = Wire.checkResult(
            mapOf(
                "action" to "allow", "decided" to "block", "verdict" to "block", "mode" to "monitor", "score" to 81L,
                "scamRisk" to "none", "agent" to "none", "reasons" to emptyList<String>(), "token" to "eyJ...",
                "tokenExpiresAtMs" to 1795000120000L, "sessionId" to "6f1c2a4e-9b3d-4c5e-8a7f-0123456789ab",
                "failOpen" to false, "error" to null,
            ),
        )
        assertEquals(Action.ALLOW, r.action)
        assertEquals(Action.BLOCK, r.decided)
        assertEquals(Verdict.BLOCK, r.verdict)
        assertEquals(81, r.score)
        assertEquals(1795000120000L, r.tokenExpiresAtMs)
        assertNull(r.error)
    }

    @Test
    fun decisionAndErrorFromBridgeShape() {
        val d = Wire.decision(
            mapOf(
                "state" to "pending", "enforced" to false, "decided" to null, "mode" to "monitor", "verdict" to null,
                "failOpen" to true, "error" to mapOf("code" to "timeout", "message" to "No verdict within 2500 ms.", "retryable" to true),
            ),
        )
        assertEquals(DecisionState.PENDING, d.state)
        assertEquals(SdkError(ErrorCode.TIMEOUT, "No verdict within 2500 ms.", true), d.error)
    }

    @Test
    fun malformedValuesFailOpen() {
        assertTrue(Wire.checkResult(null).failOpen)
        assertEquals(Action.ALLOW, Wire.checkResult("x").action)
        assertTrue(Wire.decision(42).failOpen)
        assertEquals(ErrorCode.INTERNAL, Wire.error(mapOf("code" to "nope"))?.code)
    }

    @Test
    fun eventDispatch() {
        val seen = mutableListOf<String>()
        val l = object : GeoIPHubListener {
            override fun onSessionStarted(sessionId: String) { seen += "s:$sessionId" }
            override fun onDecision(decision: Decision) { seen += "d:${decision.state.wire}" }
            override fun onBlocked(decision: Decision) { seen += "b:${decision.enforced}" }
            override fun onCheckCompleted(result: CheckResult) { seen += "c:${result.action.wire}" }
            override fun onError(error: SdkError) { seen += "e:${error.code.wire}" }
        }
        Wire.dispatch("sessionStarted", mapOf("sessionId" to "sid"), l)
        Wire.dispatch("decision", mapOf("state" to "allow"), l)
        Wire.dispatch("blocked", mapOf("state" to "block", "enforced" to true, "mode" to "enforce"), l)
        Wire.dispatch("checkCompleted", mapOf("action" to "block"), l)
        Wire.dispatch("error", mapOf("code" to "rate_limited", "message" to "m", "retryable" to true), l)
        Wire.dispatch("unknown", null, l)
        assertEquals(listOf("s:sid", "d:allow", "b:true", "c:block", "e:rate_limited"), seen)
    }

    @Test
    fun moduleWireNames() {
        assertEquals(
            listOf("scam", "input", "motion", "networkProbes", "attestation", "touchBehaviour",
                "accessibilitySummary", "remoteAccessQuery", "hostLocation"),
            Module.entries.map { it.wire },
        )
        assertEquals(14, ErrorCode.entries.size)
        assertEquals("unsupported_platform", ErrorCode.UNSUPPORTED_PLATFORM.wire)
    }

    @Test
    fun locationMapping() {
        assertNull(Wire.location(null))
        assertEquals(
            mapOf("latitude" to 52.37, "longitude" to 4.89, "accuracy" to 25.0, "timestampMs" to 1795000000000L, "mock" to true),
            Wire.location(HostLocation(52.37, 4.89, accuracy = 25.0, timestampMs = 1795000000000L, mock = true)),
        )
        assertEquals(
            mapOf("latitude" to 1.5, "longitude" to 2.5, "mock" to false),
            Wire.location(HostLocation(1.5, 2.5)),
        )
    }
}
