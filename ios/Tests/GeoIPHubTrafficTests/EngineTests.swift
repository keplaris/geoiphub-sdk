import XCTest
@testable import GeoIPHubTraffic

final class EngineTests: XCTestCase {
    func decision(_ a: String, da: String? = nil, m: String? = nil, v: String? = nil) -> JSON {
        var o: [String: JSON] = ["t": "decision", "a": .string(a)]
        if let da { o["da"] = .string(da) }
        if let m { o["m"] = .string(m) }
        if let v { o["v"] = .string(v) }
        return .object(o)
    }

    func verdict(id: String, a: String = "allow", da: String = "allow", m: String = "enforce", v: String = "allow", sr: String = "none") -> JSON {
        ["t": "verdict", "id": .string(id), "a": .string(a), "da": .string(da), "m": .string(m), "v": .string(v), "s": 12,
         "sr": .string(sr), "ag": "none", "token": "aaa.bbb.ccc", "exp": 1795000120]
    }

    func testSessionFlowHelloWelcomeFpPongDecision() {
        let h = Harness()
        let l = RecordingListener()
        _ = h.engine.hub.add(l, current: h.engine.decisionSnap.get())
        h.start()
        h.waitFor("hello") { !h.net.sent("hello").isEmpty }
        let hello = h.net.sent("hello")[0]
        XCTAssertEqual(hello["sk"]?.string, testKey)
        XCTAssertEqual(hello["app"]?["platform"]?.string, "ios")
        XCTAssertNil(hello["sid"])
        XCTAssertEqual(hello["app"]?["integrity"]?.string, "0.9.0")
        XCTAssertEqual(h.net.last?.kind, .webSocket)
        h.welcome()
        XCTAssertEqual(h.sync { $0.sidSnap.get() }, sampleSid)
        h.waitFor("fp") { !h.net.sent("fp").isEmpty }
        let fp = h.net.sent("fp")[0]
        XCTAssertEqual(fp["d"]?["app"]?["seq"]?.int, 1)
        XCTAssertEqual(fp["d"]?["app"]?["hw"]?["model"]?.string, "iPhone17,1")
        XCTAssertNotNil(fp["d"]?["app"]?["ids"]?["vid_h"]?.string)
        h.waitFor("udp") { !h.net.sent("udp").isEmpty }
        XCTAssertEqual(h.probes.stunCalls.get().first?.1, Crypto.base64urlDecode(sampleNonce)!.prefix(12))
        XCTAssertEqual(h.probes.dnsNames.get().first, "n" + Crypto.hex(Crypto.base64urlDecode(sampleNonce)!.prefix(10)) + ".d.geoiphub.com")
        h.server(["t": "ping", "n": 3, "st": 1795000000500])
        let pong = h.net.sent("pong")
        XCTAssertEqual(pong.first?["n"]?.int, 3)
        XCTAssertEqual(h.sync { $0.decisionSnap.get().state }, .pending)
        h.server(decision("allow", da: "block", m: "monitor", v: "block"))
        let d = h.sync { $0.decisionSnap.get() }
        XCTAssertEqual(d.state, .allow)
        XCTAssertEqual(d.decided, .block)
        XCTAssertEqual(d.verdict, .block)
        XCTAssertEqual(d.mode, .monitor)
        XCTAssertFalse(d.enforced)
        h.flush()
        XCTAssertTrue(l.events.get().contains("sessionStarted:" + sampleSid))
        XCTAssertFalse(l.events.get().contains("blocked"))
        h.waitFor("fp after probes") { h.net.sent("fp").count >= 2 }
        let fp2 = h.net.sent("fp").last!
        XCTAssertEqual(fp2["d"]?["app"]?["net_probe"]?["dns"]?["ok"]?.bool, true)
        XCTAssertEqual(fp2["d"]?["app"]?["net_probe"]?["v4"]?.bool, true)
        XCTAssertEqual(fp2["d"]?["app"]?["net_probe"]?["v6"]?.bool, false)
    }

    func testEnforcedBlockEmitsBlockedAndShowsBlockScreen() {
        let h = Harness()
        let l = RecordingListener()
        _ = h.engine.hub.add(l, current: h.engine.decisionSnap.get())
        h.start { $0.blockScreen = true }
        h.welcome()
        h.server(decision("block", da: "block", m: "enforce", v: "block"))
        let d = h.sync { $0.decisionSnap.get() }
        XCTAssertEqual(d.state, .block)
        XCTAssertTrue(d.enforced)
        h.flush()
        XCTAssertTrue(l.events.get().contains("blocked"))
        XCTAssertEqual(h.platform.blockShown.get()?.0, "Access blocked")
        XCTAssertEqual(h.platform.blockShown.get()?.2, String(sampleSid.prefix(8)))
        h.sync { $0.stopOnQueue() }
        XCTAssertNil(h.platform.blockShown.get())
    }

    func testBlockScreenOffByDefault() {
        let h = Harness()
        h.start()
        h.welcome()
        h.server(decision("block", da: "block", m: "enforce", v: "block"))
        XCTAssertEqual(h.sync { $0.decisionSnap.get().state }, .block)
        XCTAssertNil(h.platform.blockShown.get())
    }

    func testMonitorOnlyNeverBlocks() {
        let h = Harness()
        h.start { $0.monitorOnly = true }
        h.welcome()
        h.server(decision("block", da: "block", m: "enforce", v: "block"))
        let d = h.sync { $0.decisionSnap.get() }
        XCTAssertEqual(d.state, .allow)
        XCTAssertEqual(d.mode, .monitor)
        XCTAssertEqual(d.decided, .block)
        let r = h.check("payment")
        h.waitFor("check sent") { !h.net.sent("check").isEmpty }
        let id = h.net.sent("check")[0]["id"]!.string!
        h.server(verdict(id: id, a: "block", da: "block", m: "enforce", v: "block"))
        let res = h.await(r)
        XCTAssertEqual(res?.action, .allow)
        XCTAssertEqual(res?.decided, .block)
        XCTAssertEqual(res?.mode, .monitor)
        XCTAssertEqual(res?.token, "aaa.bbb.ccc")
    }

    func testMonitorAppliesBlockIsTreatedAsAllow() throws {
        let h = Harness()
        h.start()
        h.welcome()
        let bad = try Repo.json("samples/server/decision/invalid/monitor-applies-block.json")
        h.server(bad)
        XCTAssertEqual(h.sync { $0.decisionSnap.get().state }, .allow)
    }

    func testCheckSendsBindingAttestationMotionAndToken() {
        let h = Harness()
        h.start()
        h.welcome()
        h.sync { $0.identify("user-42") }
        let r = h.check("login", nonce: "srv-req-7f3a9c")
        h.waitFor("check sent") { !h.net.sent("check").isEmpty }
        let c = h.net.sent("check")[0]
        let id = c["id"]!.string!
        XCTAssertEqual(c["action"]?.string, "login")
        XCTAssertEqual(c["nonce"]?.string, "srv-req-7f3a9c")
        XCTAssertEqual(c["acct"]?.string, Crypto.accountHash(appKey: testKey, accountId: "user-42"))
        XCTAssertEqual(c["att"]?["aa"]?["asr"]?.string, "omlzaWduYXR1cmVYRzBF")
        XCTAssertEqual(c["motion"]?["acc"]?.int, 3)
        let expected = Crypto.checkBinding(sid: sampleSid, id: id, action: "login", nonce: "srv-req-7f3a9c", serverNonce: sampleNonce)
        XCTAssertEqual(h.attestor.bindings.get().first, expected)
        XCTAssertEqual(h.net.sent("account").first?["h"]?.string, Crypto.accountHash(appKey: testKey, accountId: "user-42"))
        h.server(verdict(id: id, a: "block", da: "block", m: "enforce", v: "block", sr: "high"))
        let res = h.await(r)
        XCTAssertEqual(res?.action, .block)
        XCTAssertEqual(res?.scamRisk, .high)
        XCTAssertEqual(res?.score, 12)
        XCTAssertEqual(res?.sessionId, sampleSid)
        XCTAssertEqual(res?.tokenExpiresAt, Date(timeIntervalSince1970: 1795000120))
        XCTAssertFalse(res?.failOpen ?? true)
    }

    func testCheckBeforeStartAndInvalidArguments() {
        let h = Harness()
        XCTAssertEqual(h.await(h.check("login"))?.error?.code, .notStarted)
        h.start()
        XCTAssertEqual(h.await(h.check("Login"))?.error?.code, .invalidArgument)
        XCTAssertEqual(h.await(h.check("_reserved"))?.error?.code, .invalidArgument)
        XCTAssertEqual(h.await(h.check("login", nonce: String(repeating: "a", count: 65)))?.error?.code, .invalidArgument)
        let pendingCheck = h.check("login", nonce: "x")
        Thread.sleep(forTimeInterval: 0.1)
        XCTAssertNil(pendingCheck.get())
    }

    func testCheckTimesOutAndFailsOpen() {
        let h = Harness()
        h.start()
        h.welcome()
        let started = Date()
        let r = h.check("test_timeout", timeout: 0.5)
        let res = h.await(r)
        XCTAssertEqual(res?.action, .allow)
        XCTAssertEqual(res?.error?.code, .timeout)
        XCTAssertTrue(res?.failOpen ?? false)
        XCTAssertNil(res?.token)
        XCTAssertLessThan(Date().timeIntervalSince(started), 0.5 + 0.4)
    }

    func testCheckBeforeWelcomeWaitsThenSends() {
        let h = Harness()
        h.start()
        let r = h.check("signup")
        h.welcome()
        h.waitFor("check sent") { !h.net.sent("check").isEmpty }
        let id = h.net.sent("check")[0]["id"]!.string!
        h.server(verdict(id: id))
        XCTAssertEqual(h.await(r)?.failOpen, false)
    }

    func testOfflineCheckReturnsAtOnce() {
        let h = Harness()
        h.start()
        h.sync { $0.setNetwork(NetFacts(satisfied: false, transports: ["none"], vpn: nil, metered: nil, constrained: nil, proxy: nil)) }
        let res = h.await(h.check("login"))
        XCTAssertEqual(res?.error?.code, .offline)
        XCTAssertEqual(h.sync { $0.decisionSnap.get().error?.code }, .offline)
        XCTAssertEqual(h.sync { $0.decisionSnap.get().state }, .allow)
    }

    func testCheckLimit() {
        let h = Harness()
        h.start()
        h.welcome()
        h.server(["t": "cfg", "ver": 3, "ttl_s": 600, "enf": "monitor", "limits": ["checks": 1]])
        let first = h.check("login")
        h.waitFor("check") { !h.net.sent("check").isEmpty }
        let second = h.await(h.check("login"))
        XCTAssertEqual(second?.error?.code, .checkLimit)
        h.server(verdict(id: h.net.sent("check")[0]["id"]!.string!))
        XCTAssertEqual(h.await(first)?.failOpen, false)
    }

    func testServerCheckErrors() throws {
        let h = Harness()
        h.start()
        h.welcome()
        let r = h.check("login")
        h.waitFor("check") { !h.net.sent("check").isEmpty }
        let id = h.net.sent("check")[0]["id"]!.string!
        h.server(["t": "err", "code": "not_ready", "id": .string(id)])
        h.waitFor("resend") { h.net.sent("check").count == 2 }
        h.server(["t": "err", "code": "unavailable", "id": .string(id), "retry_ms": 2000])
        XCTAssertEqual(h.await(r)?.error?.code, .unavailable)
        let r2 = h.check("login")
        h.waitFor("check 2") { h.net.sent("check").count == 3 }
        h.server(["t": "err", "code": "check_limit", "id": .string(h.net.sent("check")[2]["id"]!.string!)])
        XCTAssertEqual(h.await(r2)?.error?.code, .checkLimit)
    }

    func testSessionErrorBadKeyFailsOpenWithoutRetry() {
        let h = Harness()
        let l = RecordingListener()
        _ = h.engine.hub.add(l, current: h.engine.decisionSnap.get())
        h.start()
        h.waitFor("hello") { !h.net.sent("hello").isEmpty }
        h.server(["t": "err", "code": "bad_website"])
        let d = h.sync { $0.decisionSnap.get() }
        XCTAssertEqual(d.state, .allow)
        XCTAssertTrue(d.failOpen)
        XCTAssertEqual(d.error?.code, .badKey)
        XCTAssertEqual(h.await(h.check("login"))?.error?.code, .badKey)
        Thread.sleep(forTimeInterval: 0.2)
        XCTAssertEqual(h.net.transports.get().count, 1)
        h.flush()
        XCTAssertEqual(l.errors.get().first?.code, .badKey)
    }

    func testWebSocketFailureFallsBackToHTTPKeepingSid() {
        let h = Harness()
        h.start()
        h.welcome()
        h.server(decision("allow"))
        h.net.failing.set([.webSocket])
        h.net.last?.drop()
        h.flush()
        h.waitFor("reconnect over ws then http", timeout: 4) { h.net.transports.get().contains { $0.kind == .http } }
        h.waitFor("hello on http") { h.net.transports.get().last!.sent.contains { $0["t"]?.string == "hello" } }
        let hello = h.net.transports.get().last!.sent.first { $0["t"]?.string == "hello" }!
        XCTAssertEqual(hello["sid"]?.string, sampleSid)
    }

    func testBothTransportsFailGivesNetworkErrorAndFailOpen() {
        let h = Harness()
        h.net.failing.set([.webSocket, .http])
        h.start()
        h.waitFor("http attempt") { h.net.transports.get().contains { $0.kind == .http } }
        h.waitFor("decision fail open") { h.engine.decisionSnap.get().failOpen }
        XCTAssertEqual(h.sync { $0.decisionSnap.get().error?.code }, .network)
        XCTAssertEqual(h.sync { $0.decisionSnap.get().state }, .allow)
    }

    func testInvalidKeyStaysDormant() {
        let h = Harness()
        h.start(key: "sk_notAnAppKey")
        XCTAssertEqual(h.sync { $0.decisionSnap.get().error?.code }, .invalidArgument)
        XCTAssertEqual(h.await(h.check("login"))?.error?.code, .invalidArgument)
        XCTAssertTrue(h.net.transports.get().isEmpty)
        XCTAssertFalse(h.platform.started.get())
    }

    func testConsentRequiredGatesEverything() {
        let h = Harness()
        h.start { $0.consentRequired = true }
        Thread.sleep(forTimeInterval: 0.05)
        XCTAssertTrue(h.net.transports.get().isEmpty)
        XCTAssertFalse(h.platform.started.get())
        XCTAssertEqual(h.await(h.check("login"))?.error?.code, .consentRequired)
        XCTAssertEqual(h.sync { $0.decisionSnap.get().error?.code }, .consentRequired)
        h.sync { $0.setConsent(true) }
        h.welcome()
        XCTAssertTrue(h.platform.started.get())
        h.sync { $0.setConsent(false) }
        XCTAssertTrue(h.net.last!.closed)
        XCTAssertFalse(h.platform.started.get())
        XCTAssertEqual(h.await(h.check("login"))?.error?.code, .consentRequired)
    }

    func testKillSwitchStopsAndPersistsUntilTtl() {
        let h = Harness()
        h.start()
        h.welcome()
        h.server(["t": "cfg", "ver": 9, "ttl_s": 600, "enf": "monitor", "kill": true])
        XCTAssertEqual(h.sync { $0.decisionSnap.get().error?.code }, .disabled)
        XCTAssertEqual(h.await(h.check("login"))?.error?.code, .disabled)
        h.sync { $0.stopOnQueue() }
        let before = h.net.transports.get().count
        h.start()
        Thread.sleep(forTimeInterval: 0.05)
        XCTAssertEqual(h.net.transports.get().count, before)
        h.sync { $0.stopOnQueue() }
        h.clock.advance(601)
        h.start()
        h.waitFor("reconnect after ttl") { h.net.transports.get().count > before }
        XCTAssertEqual(h.net.sent("hello").last?["cfgv"]?.int, 0)
    }

    func testRemoteConfigCanOnlyNarrow() {
        let h = Harness()
        h.start { $0.modules.touchBehaviour = false }
        h.welcome()
        h.server(["t": "cfg", "ver": 2, "ttl_s": 600, "enf": "monitor", "off": ["scam", "motion"]])
        let mods = h.sync { $0.modsJSON() }
        XCTAssertEqual(mods["scam"]?.bool, false)
        XCTAssertEqual(mods["motion"]?.bool, false)
        XCTAssertEqual(mods["touch"]?.bool, false)
        XCTAssertEqual(mods["input"]?.bool, true)
        XCTAssertEqual(h.platform.collectors.get().scam, false)
    }

    func testStrictModeOpensOnlyForChecksAndClosesAfter() {
        let h = Harness()
        h.start { $0.collection = .strict }
        Thread.sleep(forTimeInterval: 0.05)
        XCTAssertTrue(h.net.transports.get().isEmpty)
        XCTAssertFalse(h.platform.collectors.get().scam)
        let r = h.check("payment")
        h.welcome()
        XCTAssertEqual(h.net.sent("hello").first?["mode"]?.string, "strict")
        XCTAssertTrue(h.platform.collectors.get().scam)
        h.waitFor("check") { !h.net.sent("check").isEmpty }
        XCTAssertFalse(h.net.sent("fp").isEmpty)
        h.server(verdict(id: h.net.sent("check")[0]["id"]!.string!))
        _ = h.await(r)
        h.flush()
        XCTAssertTrue(h.net.last!.closed)
        XCTAssertFalse(h.platform.collectors.get().scam)
        let r2 = h.check("payment")
        h.waitFor("second link") { h.net.transports.get().count == 2 }
        h.waitFor("resume hello") { h.net.sent("hello").count == 2 }
        XCTAssertEqual(h.net.sent("hello")[1]["sid"]?.string, sampleSid)
        h.server(["t": "welcome", "sid": .string(sampleSid), "nonce": .string(sampleNonce), "st": 1795000000100])
        h.waitFor("check 2") { h.net.sent("check").count == 2 }
        h.server(verdict(id: h.net.sent("check")[1]["id"]!.string!))
        XCTAssertEqual(h.await(r2)?.failOpen, false)
    }

    func testLingerClosesSocketAfterDecision() {
        let h = Harness(linger: 0.1)
        h.start()
        h.welcome()
        h.server(decision("allow"))
        h.waitFor("closed after linger") { h.net.last!.closed }
        let r = h.check("login")
        h.waitFor("reopen") { h.net.transports.get().count == 2 }
        h.waitFor("hello 2") { h.net.sent("hello").count == 2 }
        h.server(["t": "welcome", "sid": .string(sampleSid), "nonce": .string(sampleNonce), "st": 1795000000100])
        h.waitFor("check") { !h.net.sent("check").isEmpty }
        h.server(verdict(id: h.net.sent("check")[0]["id"]!.string!))
        XCTAssertEqual(h.await(r)?.failOpen, false)
    }

    func testBackgroundResumeAndNewSessionAfterLimit() {
        let h = Harness()
        h.start()
        h.welcome()
        h.server(decision("allow"))
        h.sync { $0.setForeground(false) }
        XCTAssertTrue(h.net.last!.closed)
        h.clock.advance(60)
        h.sync { $0.setForeground(true) }
        h.waitFor("hello resume") { h.net.sent("hello").count == 2 }
        XCTAssertEqual(h.net.sent("hello")[1]["sid"]?.string, sampleSid)
        h.server(["t": "welcome", "sid": .string(sampleSid), "nonce": .string(sampleNonce), "st": 1795000000100])
        XCTAssertTrue(h.net.sent("ev").contains { $0["k"]?.string == "bg" })
        XCTAssertTrue(h.net.sent("ev").contains { $0["k"]?.string == "fg" })
        h.sync { $0.setForeground(false) }
        h.clock.advance(1801)
        h.sync { $0.setForeground(true) }
        h.waitFor("hello new") { h.net.sent("hello").count == 3 }
        XCTAssertNil(h.net.sent("hello")[2]["sid"])
        XCTAssertEqual(h.sync { $0.decisionSnap.get().state }, .pending)
    }

    func testEventsLimitAndDroppedCount() {
        let h = Harness()
        h.start()
        h.welcome()
        h.server(["t": "cfg", "ver": 2, "ttl_s": 600, "enf": "monitor", "limits": ["ev": 2]])
        h.sync { e in
            for _ in 0..<5 { e.enqueueEvent("shot", detail: nil) }
        }
        XCTAssertEqual(h.net.sent("ev").count, 2)
        h.sync { $0.sendFp(input: nil) }
        XCTAssertEqual(h.net.sent("fp").last?["d"]?["app"]?["ev_dropped"]?.int, 3)
    }

    func testNetworkChangeEventsAndProxyHash() {
        let h = Harness()
        h.start()
        h.welcome()
        let f = NetFacts(satisfied: true, transports: ["cellular"], vpn: true, metered: true, constrained: false,
                         proxy: ProxyFacts(set: true, kind: "http", cls: "loopback", hostPort: "127.0.0.1:8888"))
        h.sync { $0.setNetwork(f) }
        let kinds = h.net.sent("ev").compactMap { $0["k"]?.string }
        XCTAssertTrue(kinds.contains("net_change"))
        XCTAssertTrue(kinds.contains("vpn_on"))
        XCTAssertTrue(kinds.contains("proxy_on"))
        h.sync { $0.sendFp(input: nil) }
        let net = h.net.sent("fp").last!["d"]!["app"]!["net"]!
        XCTAssertEqual(net["proxy"]?["h"]?.string, Crypto.keyedHash(appKey: testKey, "127.0.0.1:8888"))
        XCTAssertEqual(net["proxy"]?["cls"]?.string, "loopback")
        XCTAssertEqual(net["vpn"]?["src"]?.string, "heuristic")
        XCTAssertFalse(net.encoded().contains("8888"))
    }

    func testChildModeSendsNoIdentifiers() {
        let h = Harness()
        h.start {
            $0.childDirected = true
            $0.modules.touchBehaviour = true
        }
        h.sync { $0.identify("user-1") }
        h.welcome()
        h.waitFor("fp") { !h.net.sent("fp").isEmpty }
        let app = h.net.sent("fp")[0]["d"]!["app"]!
        XCTAssertNil(app["ids"])
        XCTAssertNil(app["hw"]?["model"])
        XCTAssertEqual(app["mods"]?["touch"]?.bool, false)
        XCTAssertEqual(h.net.sent("hello")[0]["child"]?.bool, true)
        XCTAssertTrue(h.net.sent("account").isEmpty)
        let r = h.check("login")
        h.waitFor("check") { !h.net.sent("check").isEmpty }
        XCTAssertNil(h.net.sent("check")[0]["acct"])
        h.server(verdict(id: h.net.sent("check")[0]["id"]!.string!))
        _ = h.await(r)
    }

    func testIntegrityAbsentSendsNullAndNoHelloField() {
        let h = Harness()
        h.integrity.version = nil
        h.start()
        h.welcome()
        h.waitFor("fp") { !h.net.sent("fp").isEmpty }
        XCTAssertNil(h.net.sent("hello")[0]["app"]?["integrity"])
        XCTAssertEqual(h.net.sent("fp")[0]["d"]?["app"]?["integrity_local"], .null)
        XCTAssertEqual(h.net.sent("fp")[0]["d"]?["app"]?["mods"]?["integrity"]?.bool, false)
    }

    func testIntegrityRunsBeforeEachCheckAndEmitsHookEvent() {
        let h = Harness()
        h.start()
        h.welcome()
        h.waitFor("integrity") { h.integrity.runs.get() >= 1 }
        h.integrity.result.set(["v": "0.9.0", "set": "i1", "ms": 3, "hook": ["n": 1, "m": ["h12"]], "debugger": true])
        let r = h.check("login")
        h.waitFor("check") { !h.net.sent("check").isEmpty }
        XCTAssertGreaterThanOrEqual(h.integrity.runs.get(), 2)
        let kinds = h.net.sent("ev").compactMap { $0["k"]?.string }
        XCTAssertTrue(kinds.contains("hook_seen"))
        XCTAssertTrue(kinds.contains("debugger_on"))
        let lastFp = h.net.sent("fp").last!
        XCTAssertEqual(lastFp["d"]?["app"]?["integrity_local"]?["hook"]?["n"]?.int, 1)
        h.server(verdict(id: h.net.sent("check")[0]["id"]!.string!))
        _ = h.await(r)
    }

    func testLinkToken() {
        let h = Harness()
        h.start()
        h.welcome()
        let out = Locked<String??>(nil)
        h.sync { e in e.linkToken { t in out.set(.some(t)) } }
        h.waitFor("link") { !h.net.sent("link").isEmpty }
        let id = h.net.sent("link")[0]["id"]!.string!
        h.server(["t": "link", "id": .string(id), "token": "x.y.z", "exp": 1795000060])
        h.waitFor("token") { out.get() != nil }
        XCTAssertEqual(out.get()!, "x.y.z")
    }

    func testInlineHeadersOnlyForListedHosts() throws {
        let h = Harness()
        h.start { $0.inline = InlineOptions(hosts: ["api.example.com", "*.example.org"]) }
        h.welcome()
        h.waitFor("inline request") { !h.net.sent("inline").isEmpty }
        let req = h.net.sent("inline")[0]
        XCTAssertEqual(req["jkt"]?.string, h.proofKey.thumbprint)
        let vector = try Repo.json("token/vectors/inline-valid.json")
        let token = vector["token"]!.string!
        h.server(["t": "inline", "id": req["id"]!, "token": .string(token), "exp": 1795000300])
        let url = URL(string: "https://api.example.com/v1/orders?id=42")!
        let hdrs = h.engine.headers(url: url, method: "post")
        XCTAssertEqual(hdrs["GeoIPHub-Token"], token)
        XCTAssertNotNil(hdrs["GeoIPHub-Proof"])
        XCTAssertFalse(h.engine.headers(url: URL(string: "https://sub.example.org/x")!, method: "GET").isEmpty)
        XCTAssertTrue(h.engine.headers(url: URL(string: "https://example.org/x")!, method: "GET").isEmpty)
        XCTAssertTrue(h.engine.headers(url: URL(string: "https://evil.com/v1/orders")!, method: "POST").isEmpty)
        XCTAssertTrue(h.engine.headers(url: URL(string: "https://api.example.com.evil.com/")!, method: "POST").isEmpty)
        let r = h.check("login")
        h.waitFor("check") { !h.net.sent("check").isEmpty }
        XCTAssertEqual(h.net.sent("check")[0]["jkt"]?.string, h.proofKey.thumbprint)
        h.server(verdict(id: h.net.sent("check")[0]["id"]!.string!))
        _ = h.await(r)
        h.sync { $0.setConsent(false) }
        XCTAssertTrue(h.engine.headers(url: url, method: "POST").isEmpty)
    }

    func testStopCancelsPendingChecksWithNotStarted() {
        let h = Harness()
        h.start()
        h.welcome()
        let r = h.check("login", timeout: 5)
        h.waitFor("check") { !h.net.sent("check").isEmpty }
        h.sync { $0.stopOnQueue() }
        XCTAssertEqual(h.await(r)?.error?.code, .notStarted)
        XCTAssertNil(h.sync { $0.sidSnap.get() })
        XCTAssertTrue(h.net.last!.closed)
    }

    func testListenerGetsCurrentDecisionOnAdd() {
        let h = Harness()
        h.start()
        let l = RecordingListener()
        let sub = h.engine.hub.add(l, current: h.engine.decisionSnap.get())
        h.flush()
        XCTAssertEqual(l.decisions.get().count, 1)
        sub.remove()
        h.welcome()
        h.server(decision("allow"))
        h.flush()
        XCTAssertEqual(l.decisions.get().count, 1)
    }

    func testErrorEventsAreRateLimitedPerCode() {
        let hub = ListenerHub()
        hub.setQueue(DispatchQueue(label: "t"))
        let l = RecordingListener()
        _ = hub.add(l, current: .pending(mode: .monitor))
        let t = Date()
        hub.emit(.error(SdkError(code: .network, message: "a")), now: t)
        hub.emit(.error(SdkError(code: .network, message: "b")), now: t.addingTimeInterval(10))
        hub.emit(.error(SdkError(code: .timeout, message: "c")), now: t.addingTimeInterval(10))
        hub.emit(.error(SdkError(code: .network, message: "d")), now: t.addingTimeInterval(61))
        hub.callbackQueue.sync {}
        XCTAssertEqual(l.errors.get().map { $0.message }, ["a", "c", "d"])
    }

    func testDecisionTimeoutFailsOpen() {
        let h = Harness(decisionWait: 0.2)
        h.start()
        h.welcome()
        h.waitFor("decision timeout") { h.engine.decisionSnap.get().failOpen }
        XCTAssertEqual(h.sync { $0.decisionSnap.get().error?.code }, .timeout)
        h.server(decision("allow", da: "allow", m: "monitor", v: "allow"))
        XCTAssertFalse(h.sync { $0.decisionSnap.get().failOpen })
    }

    func testSecondStartSameKeyIsNoOpOtherKeyRestarts() {
        let h = Harness()
        h.start()
        h.welcome()
        h.start()
        XCTAssertEqual(h.net.transports.get().count, 1)
        h.start(key: liveKey)
        h.waitFor("new link") { h.net.transports.get().count == 2 }
        h.waitFor("hello 2") { h.net.sent("hello").count == 2 }
        XCTAssertEqual(h.net.sent("hello")[1]["sk"]?.string, liveKey)
        XCTAssertNil(h.net.sent("hello")[1]["sid"])
    }
}
