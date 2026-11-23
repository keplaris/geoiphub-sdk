package com.geoiphub.traffic.internal.session

import com.geoiphub.traffic.Action
import com.geoiphub.traffic.CheckResult
import com.geoiphub.traffic.Collection
import com.geoiphub.traffic.DecisionState
import com.geoiphub.traffic.ErrorCode
import com.geoiphub.traffic.GeoIPHubListener
import com.geoiphub.traffic.GeoIPHubOptions
import com.geoiphub.traffic.InlineOptions
import com.geoiphub.traffic.Mode
import com.geoiphub.traffic.ScamRisk
import com.geoiphub.traffic.internal.Crypto
import com.geoiphub.traffic.internal.FakeLink
import com.geoiphub.traffic.internal.FakeLinks
import com.geoiphub.traffic.internal.FakePlatform
import com.geoiphub.traffic.internal.Json
import com.geoiphub.traffic.internal.ManualScheduler
import com.geoiphub.traffic.internal.Protocol
import com.geoiphub.traffic.internal.SoftwareProofKey
import com.geoiphub.traffic.internal.store.MemoryStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor

internal class EngineTest {
    private val key = "ak_Q2hhbmdlTWVJblRlc3RzMDEx"
    private val sid = "6f1c2a4e-9b3d-4c5e-8a7f-0123456789ab"
    private val nonce = "q3Xb9LmT2vRk8sPz0aYc1w"
    private val sched = ManualScheduler()
    private val platform = FakePlatform(sched)
    private val links = FakeLinks()
    private val store = MemoryStore()
    private val listeners = CopyOnWriteArrayList<GeoIPHubListener>()
    private val direct = Executor { it.run() }

    private fun engine(options: GeoIPHubOptions = GeoIPHubOptions()) =
        Engine(key, options, platform, links, store, sched, direct, null, listeners)

    private fun Engine.deliver(link: FakeLink, json: String) {
        @Suppress("UNCHECKED_CAST")
        onMessage(link, Json.parse(json) as Map<String, Any?>)
        sched.runDue()
    }

    private fun open(e: Engine): FakeLink {
        e.start()
        e.onForeground()
        sched.runDue()
        val l = links.last
        e.onOpen(l)
        sched.runDue()
        return l
    }

    private fun welcome(e: Engine, l: FakeLink) = e.deliver(l, """{"t":"welcome","sid":"$sid","nonce":"$nonce","st":1795000000153}""")

    private fun runCheck(e: Engine, action: String = "login", n: String? = "n1"): MutableList<CheckResult> {
        val out = ArrayList<CheckResult>()
        e.check(action, n, 0) { out.add(it) }
        sched.runDue()
        return out
    }

    @Test
    fun fullSessionProducesSchemaShapedMessages() {
        val e = engine()
        val l = open(e)
        assertEquals(listOf("hello"), l.types())
        welcome(e, l)
        assertEquals("fp", l.types()[1])
        assertTrue(l.types().contains("udp"))
        assertEquals(sid, e.sessionId)
        e.deliver(l, """{"t":"decision","a":"allow","da":"block","m":"monitor","v":"block"}""")
        assertEquals(DecisionState.ALLOW, e.decision.state)
        assertEquals(Action.BLOCK, e.decision.decided)
        assertEquals(Mode.MONITOR, e.decision.mode)
        assertFalse(e.decision.enforced)
        e.identify("user-42")
        sched.runDue()
        val results = runCheck(e)
        sched.advance(2000)
        val check = l.messages().last { it["t"] == "check" }
        assertEquals("login", check["action"])
        assertEquals("n1", check["nonce"])
        assertEquals(Crypto.accountHash(key, "user-42"), check["acct"])
        assertNotNull(check["motion"])
        assertNotNull(check["att"])
        assertEquals(Crypto.hex(Crypto.checkBinding(sid, check["id"] as String, "login", "n1", nonce)), Crypto.hex(platform.lastBinding!!))
        e.deliver(l, """{"t":"verdict","id":"${check["id"]}","a":"allow","da":"block","m":"monitor","v":"block","s":81,"sr":"high","ag":"none","r":["app_rooted"],"token":"a.b.c","exp":1795000120}""")
        assertEquals(1, results.size)
        val r = results[0]
        assertEquals(Action.ALLOW, r.action)
        assertEquals(Action.BLOCK, r.decided)
        assertEquals(81, r.score)
        assertEquals(ScamRisk.HIGH, r.scamRisk)
        assertEquals("a.b.c", r.token)
        assertEquals(1795000120000L, r.tokenExpiresAtMs)
        assertFalse(r.failOpen)
        l.messages().forEachIndexed { i, m ->
            val t = m["t"] as String
            Protocol.write("client/$t", "android-engine-$i-$t", Json.write(m))
        }
    }

    @Test
    fun enforcedBlockAppliesAndShowsBlockScreenWhenEnabled() {
        val e = engine(GeoIPHubOptions(blockScreen = true))
        var blocked = 0
        listeners.add(object : GeoIPHubListener {
            override fun onBlocked(decision: com.geoiphub.traffic.Decision) {
                blocked++
            }
        })
        val l = open(e)
        welcome(e, l)
        e.deliver(l, """{"t":"decision","a":"block","da":"block","m":"enforce","v":"block","why":"rule"}""")
        assertEquals(DecisionState.BLOCK, e.decision.state)
        assertTrue(e.decision.enforced)
        assertEquals(1, blocked)
        assertEquals(listOf<String?>(sid), platform.blockScreens)
    }

    @Test
    fun monitorOnlyNeverBlocks() {
        val e = engine(GeoIPHubOptions(monitorOnly = true, blockScreen = true))
        val l = open(e)
        welcome(e, l)
        e.deliver(l, """{"t":"decision","a":"block","da":"block","m":"enforce","v":"block"}""")
        assertEquals(DecisionState.ALLOW, e.decision.state)
        assertEquals(Mode.MONITOR, e.decision.mode)
        assertTrue(platform.blockScreens.isEmpty())
        val res = runCheck(e)
        sched.advance(2000)
        val id = l.messages().last { it["t"] == "check" }["id"]
        e.deliver(l, """{"t":"verdict","id":"$id","a":"block","da":"block","m":"enforce","v":"block","sr":"none","ag":"none","token":"a.b.c","exp":1795000120}""")
        assertEquals(Action.ALLOW, res[0].action)
        assertEquals(Action.BLOCK, res[0].decided)
    }

    @Test
    fun checkTimesOutAndFailsOpen() {
        val e = engine()
        val l = open(e)
        welcome(e, l)
        val res = runCheck(e)
        sched.advance(2499)
        assertTrue(res.isEmpty())
        sched.advance(2)
        assertEquals(ErrorCode.TIMEOUT, res[0].error?.code)
        assertEquals(Action.ALLOW, res[0].action)
        assertNull(res[0].token)
    }

    @Test
    fun offlineAndInvalidStatesReturnAtOnce() {
        val e = engine()
        assertEquals(ErrorCode.NOT_STARTED, runCheck(e)[0].error?.code)
        open(e)
        platform.online = false
        assertEquals(ErrorCode.OFFLINE, runCheck(e)[0].error?.code)
    }

    @Test
    fun consentRequiredBlocksEverything() {
        val e = engine(GeoIPHubOptions(consentRequired = true))
        e.start()
        e.onForeground()
        sched.runDue()
        assertTrue(links.links.isEmpty())
        assertEquals(ErrorCode.CONSENT_REQUIRED, runCheck(e)[0].error?.code)
        e.setConsent(true)
        sched.runDue()
        assertEquals(1, links.links.size)
        e.setConsent(false)
        sched.runDue()
        assertTrue(links.last.closed)
        assertEquals(ErrorCode.CONSENT_REQUIRED, e.decision.error?.code)
    }

    @Test
    fun sessionErrorFailsOpenAndBadKeyStopsRetries() {
        val e = engine()
        val l = open(e)
        welcome(e, l)
        e.deliver(l, """{"t":"err","code":"bad_website"}""")
        assertTrue(e.decision.failOpen)
        assertEquals(ErrorCode.BAD_KEY, e.decision.error?.code)
        assertTrue(l.closed)
        assertEquals(ErrorCode.BAD_KEY, runCheck(e)[0].error?.code)
        sched.advance(60_000)
        assertEquals(1, links.links.size)
    }

    @Test
    fun requestErrorOnlyFailsThatCheck() {
        val e = engine()
        val l = open(e)
        welcome(e, l)
        val res = runCheck(e)
        sched.advance(2000)
        val id = l.messages().last { it["t"] == "check" }["id"]
        e.deliver(l, """{"t":"err","code":"check_limit","id":"$id"}""")
        assertEquals(ErrorCode.CHECK_LIMIT, res[0].error?.code)
        assertFalse(l.closed)
    }

    @Test
    fun notReadyIsRetriedOnce() {
        val e = engine()
        val l = open(e)
        welcome(e, l)
        val res = runCheck(e)
        sched.advance(2000)
        val id = l.messages().last { it["t"] == "check" }["id"]
        e.deliver(l, """{"t":"err","code":"not_ready","id":"$id"}""")
        sched.advance(300)
        assertEquals(2, l.messages().count { it["t"] == "check" })
        assertTrue(res.isEmpty())
        e.deliver(l, """{"t":"err","code":"not_ready","id":"$id"}""")
        assertEquals(ErrorCode.UNAVAILABLE, res[0].error?.code)
    }

    @Test
    fun localCheckLimitFromConfig() {
        val e = engine()
        val l = open(e)
        welcome(e, l)
        e.deliver(l, """{"t":"cfg","ver":3,"ttl_s":3600,"enf":"monitor","limits":{"checks":1}}""")
        runCheck(e)
        val second = runCheck(e)
        assertEquals(ErrorCode.CHECK_LIMIT, second[0].error?.code)
    }

    @Test
    fun killSwitchDisablesAndPersists() {
        val e = engine()
        val l = open(e)
        welcome(e, l)
        e.deliver(l, """{"t":"cfg","ver":9,"ttl_s":3600,"enf":"monitor","kill":true}""")
        assertTrue(l.closed)
        assertEquals(ErrorCode.DISABLED, e.decision.error?.code)
        assertEquals(ErrorCode.DISABLED, runCheck(e)[0].error?.code)
        val e2 = engine()
        e2.start()
        e2.onForeground()
        sched.runDue()
        assertEquals(1, links.links.size)
        assertEquals(ErrorCode.DISABLED, e2.decision.error?.code)
    }

    @Test
    fun cfgOffSwitchesModulesOff() {
        val e = engine()
        val l = open(e)
        welcome(e, l)
        e.deliver(l, """{"t":"cfg","ver":4,"ttl_s":3600,"enf":"monitor","off":["scam","motion"]}""")
        assertEquals(false, e.mods()["scam"])
        assertEquals(false, e.mods()["motion"])
        assertEquals(true, e.mods()["input"])
    }

    @Test
    fun socketBlockedFallsBackToHttpWithSameSession() {
        val e = engine()
        e.start()
        e.onForeground()
        sched.runDue()
        val ws = links.last
        e.onFailure(ws, false, 0)
        sched.runDue()
        val http = links.last
        assertTrue(http.http)
        e.onOpen(http)
        sched.runDue()
        assertEquals("hello", http.types()[0])
        welcome(e, http)
        assertEquals("fp", http.types()[1])
    }

    @Test
    fun droppedSocketBacksOffAndResumesWithSid() {
        val e = engine()
        val l = open(e)
        welcome(e, l)
        e.onFailure(l, true, 0)
        sched.runDue()
        assertEquals(1, links.links.size)
        sched.advance(1300)
        assertEquals(2, links.links.size)
        val l2 = links.last
        e.onOpen(l2)
        sched.runDue()
        assertEquals(sid, l2.messages()[0]["sid"])
    }

    @Test
    fun backgroundClosesAndResumeKeepsSession() {
        val e = engine()
        val l = open(e)
        welcome(e, l)
        e.onBackground()
        sched.runDue()
        assertTrue(l.closed)
        assertTrue(l.messages().any { it["t"] == "ev" && it["k"] == "bg" })
        sched.advance(60_000)
        e.onForeground()
        sched.runDue()
        val l2 = links.last
        e.onOpen(l2)
        sched.runDue()
        assertEquals(sid, l2.messages()[0]["sid"])
        welcome(e, l2)
        assertTrue(l2.messages().any { it["t"] == "ev" && it["k"] == "fg" })
    }

    @Test
    fun longBackgroundStartsNewSession() {
        val e = engine()
        val l = open(e)
        welcome(e, l)
        e.onBackground()
        sched.runDue()
        sched.advance(31 * 60_000L)
        e.onForeground()
        sched.runDue()
        val l2 = links.last
        e.onOpen(l2)
        sched.runDue()
        assertNull(l2.messages()[0]["sid"])
    }

    @Test
    fun strictModeConnectsOnlyForChecks() {
        val e = engine(GeoIPHubOptions(collection = Collection.STRICT))
        e.start()
        e.onForeground()
        sched.runDue()
        assertTrue(links.links.isEmpty())
        val res = runCheck(e)
        val l = links.last
        e.onOpen(l)
        sched.runDue()
        assertEquals("strict", l.messages()[0]["mode"])
        welcome(e, l)
        sched.advance(2000)
        val id = l.messages().last { it["t"] == "check" }["id"]
        e.deliver(l, """{"t":"verdict","id":"$id","a":"allow","da":"allow","m":"monitor","v":"allow","sr":"none","ag":"none","token":"a.b.c","exp":1795000120}""")
        assertEquals(Action.ALLOW, res[0].action)
        sched.advance(1500)
        assertTrue(l.closed)
    }

    @Test
    fun childModeSendsNoIdsAndNoAccount() {
        val e = engine(GeoIPHubOptions(childDirected = true))
        val l = open(e)
        assertEquals(true, l.messages()[0]["child"])
        welcome(e, l)
        e.identify("user-1")
        sched.runDue()
        @Suppress("UNCHECKED_CAST")
        val app = ((l.messages()[1]["d"] as Map<String, Any?>)["app"] as Map<String, Any?>)
        assertNull(app["ids"])
        assertFalse(l.types().contains("account"))
        Protocol.write("client/fp", "android-engine-child", l.sent[1])
    }

    @Test
    fun eventsAreCappedAndCountedAsDropped() {
        val e = engine()
        val l = open(e)
        welcome(e, l)
        e.deliver(l, """{"t":"cfg","ver":5,"ttl_s":3600,"enf":"monitor","limits":{"ev":2}}""")
        repeat(5) { e.onEvent("call_start", null) }
        sched.runDue()
        assertEquals(2, l.messages().count { it["t"] == "ev" })
        e.onFactsChanged()
        sched.runDue()
        @Suppress("UNCHECKED_CAST")
        val fps = l.messages().filter { it["t"] == "fp" }.map { (it["d"] as Map<String, Any?>)["app"] as Map<String, Any?> }
        assertEquals(3L, fps.last()["ev_dropped"])
    }

    @Test
    fun inlineTokenRequestedAndRefreshed() {
        platform.proof = SoftwareProofKey()
        val e = engine(GeoIPHubOptions(inline = InlineOptions(listOf("api.example.com"))))
        val l = open(e)
        welcome(e, l)
        val req = l.messages().first { it["t"] == "inline" }
        assertEquals(platform.proof!!.jkt, req["jkt"])
        Protocol.write("client/inline", "android-inline", Json.write(req))
        val exp = (platform.nowMs() / 1000) + 300
        e.deliver(l, """{"t":"inline","id":"${req["id"]}","token":"x.y.z","exp":$exp}""")
        assertEquals("x.y.z", e.inlineHeaders()?.first)
        sched.advance(241_000)
        assertTrue(l.messages().count { it["t"] == "inline" } >= 2 || links.links.size > 1)
    }

    @Test
    fun linkTokenRoundTrip() {
        val e = engine()
        val l = open(e)
        welcome(e, l)
        var token: String? = "unset"
        e.linkToken { token = it }
        sched.runDue()
        val id = l.messages().last { it["t"] == "link" }["id"]
        e.deliver(l, """{"t":"link","id":"$id","token":"l.i.nk","exp":1795000060}""")
        assertEquals("l.i.nk", token)
    }

    @Test
    fun unknownServerMessagesAndFieldsAreIgnored() {
        val e = engine()
        val l = open(e)
        welcome(e, l)
        e.deliver(l, """{"t":"future_thing","x":1}""")
        e.deliver(l, """{"t":"decision","a":"maybe","m":"enforce","zzz":true}""")
        assertEquals(DecisionState.ALLOW, e.decision.state)
    }

    @Test
    fun decisionTimeoutFailsOpen() {
        val e = engine()
        val l = open(e)
        welcome(e, l)
        sched.advance(15_001)
        assertTrue(e.decision.failOpen)
        assertEquals(ErrorCode.TIMEOUT, e.decision.error?.code)
        assertEquals(Mode.MONITOR, e.decision.mode)
    }
}
