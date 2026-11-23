import Foundation
import ObjectiveC
import XCTest
@testable import GeoIPHubTraffic

enum FakeModules {
    static func make(_ name: String, version: String?, selector: String = "moduleVersion", delay: TimeInterval = 0, output: String) {
        guard NSClassFromString(name) == nil, let cls = objc_allocateClassPair(NSObject.self, name, 0) else { return }
        objc_registerClassPair(cls)
        let meta: AnyClass = object_getClass(cls)!
        if let version {
            let v: @convention(block) (AnyObject) -> NSString = { _ in version as NSString }
            class_replaceMethod(meta, NSSelectorFromString(selector), imp_implementationWithBlock(v), "@@:")
        }
        let r: @convention(block) (AnyObject, NSString, NSString) -> NSString = { _, set, _ in
            if delay > 0 { Thread.sleep(forTimeInterval: delay) }
            return output.replacingOccurrences(of: "$SET", with: set as String) as NSString
        }
        class_addMethod(meta, NSSelectorFromString("runWithSet:params:"), imp_implementationWithBlock(r), "@@:@@")
    }

    static func install() {
        make("GHIntegrityTestModule", version: "0.9.4",
             output: "{\"v\":\"0.9.4\",\"set\":\"$SET\",\"ms\":7,\"jb\":{\"n\":1,\"m\":[\"j01\",\"j01\",\"BAD-ID\"]},\"hook\":{\"n\":0},\"debugger\":false,\"secret\":\"x\",\"sim_env\":true}")
        make("GHIntegrityOldModule", version: "0.8.0", output: "{}")
        make("GHIntegritySlowModule", version: "0.9.0", delay: 0.5, output: "{\"v\":\"0.9.0\",\"set\":\"i1\"}")
        make("GHIntegrityNoVersion", version: nil, output: "{}")
        make("GHIntegrityLegacyVersion", version: "0.9.0", selector: "version", output: "{}")
        if NSClassFromString("GHIntegrityIntVersion") == nil, let cls = objc_allocateClassPair(NSObject.self, "GHIntegrityIntVersion", 0) {
            objc_registerClassPair(cls)
            let n: @convention(block) (AnyObject) -> Int = { _ in 9 }
            class_addMethod(object_getClass(cls)!, NSSelectorFromString("moduleVersion"), imp_implementationWithBlock(n), "q@:")
            let r: @convention(block) (AnyObject, NSString, NSString) -> NSString = { _, _, _ in "{}" }
            class_addMethod(object_getClass(cls)!, NSSelectorFromString("runWithSet:params:"), imp_implementationWithBlock(r), "@@:@@")
        }
    }
}

final class UnitTests: XCTestCase {
    static let gtsRootR4 = "MIICCTCCAY6gAwIBAgINAgPlwGjvYxqccpBQUjAKBggqhkjOPQQDAzBHMQswCQYDVQQGEwJVUzEiMCAGA1UEChMZR29vZ2xlIFRydXN0IFNlcnZpY2VzIExMQzEUMBIGA1UEAxMLR1RTIFJvb3QgUjQwHhcNMTYwNjIyMDAwMDAwWhcNMzYwNjIyMDAwMDAwWjBHMQswCQYDVQQGEwJVUzEiMCAGA1UEChMZR29vZ2xlIFRydXN0IFNlcnZpY2VzIExMQzEUMBIGA1UEAxMLR1RTIFJvb3QgUjQwdjAQBgcqhkjOPQIBBgUrgQQAIgNiAATzdHOnaItgrkO4NcWBMHtLSZ37wWHO5t5GvWvVYRg1rkDdc/eJkTBa6zzuhXyiQHY7qca4R9gq55KRanPpsXI5nymfopjTX15YhmUPoYRlBtHci8nHc8iMai/lxKvRHYqjQjBAMA4GA1UdDwEB/wQEAwIBhjAPBgNVHRMBAf8EBTADAQH/MB0GA1UdDgQWBBSATNbrdP9JNqPV2Py1PsVq8JQdjDAKBggqhkjOPQQDAwNpADBmAjEA6ED/g94D9J+uHXqnLrmvT/aDHQ4thQEd0dlq7A/Cr8deVl5c1RxYIigL9zC2L7F8AjEA8GE8p/SgguMh1YQdc4acLa/KNJvxn7kjNuK8YAOdgLOaVsjh4rsUecrNIdSUtUlD"

    func testSPKIPinOfKnownRoot() {
        let der = Data(base64Encoded: UnitTests.gtsRootR4)!
        let spki = DER.subjectPublicKeyInfo(fromCertificate: der)!
        let pin = Crypto.sha256(spki).base64EncodedString()
        XCTAssertEqual(pin, "mEflZT5enoR1FuXLgYYGqnVEoZvmf9c2bVBpiOjYQ0c=")
        XCTAssertTrue(Pins.builtIn.contains(pin))
        XCTAssertNil(DER.subjectPublicKeyInfo(fromCertificate: Data([0x30, 0x03, 0x02, 0x01, 0x01])))
    }

    func testPinEvaluatorSkipsOtherHostsAndMatchesChain() {
        let cert = SecCertificateCreateWithData(nil, Data(base64Encoded: UnitTests.gtsRootR4)! as CFData)!
        var trust: SecTrust?
        SecTrustCreateWithCertificates(cert, SecPolicyCreateSSL(true, "s.geoiphub.com" as CFString), &trust)
        let p = PinEvaluator()
        XCTAssertEqual(p.evaluate(trust: trust!, host: "example.com"), .skipped)
        XCTAssertEqual(PinEvaluator.chainSPKIHashes(trust!), ["mEflZT5enoR1FuXLgYYGqnVEoZvmf9c2bVBpiOjYQ0c="])
        XCTAssertEqual(p.evaluate(trust: trust!, host: "s.geoiphub.com"), .error)
    }

    func testStunRequestAndXorMappedParse() {
        let tx = Data((0..<12).map { UInt8($0) })
        let req = Stun.request(transactionId: tx)
        XCTAssertEqual(req.count, 20)
        XCTAssertEqual([UInt8](req.prefix(8)), [0, 1, 0, 0, 0x21, 0x12, 0xA4, 0x42])
        var resp: [UInt8] = [0x01, 0x01, 0x00, 0x0c, 0x21, 0x12, 0xA4, 0x42] + [UInt8](tx)
        let port: UInt16 = 40211 ^ 0x2112
        let ip: [UInt8] = [203, 0, 113, 7]
        let x = zip(ip, [0x21, 0x12, 0xA4, 0x42] as [UInt8]).map { $0 ^ $1 }
        resp += [0x00, 0x20, 0x00, 0x08, 0x00, 0x01, UInt8(port >> 8), UInt8(port & 0xff)] + x
        let m = Stun.parse(response: Data(resp), transactionId: tx)
        XCTAssertEqual(m?.address, "203.0.113.7")
        XCTAssertEqual(m?.port, 40211)
        XCTAssertEqual(m?.family, 4)
        XCTAssertNil(Stun.parse(response: Data(resp), transactionId: Data(repeating: 9, count: 12)))
        var v6: [UInt8] = [0x01, 0x01, 0x00, 0x18, 0x21, 0x12, 0xA4, 0x42] + [UInt8](tx)
        let addr: [UInt8] = [0x20, 0x01, 0x0d, 0xb8] + [UInt8](repeating: 0, count: 11) + [1]
        let mask: [UInt8] = [0x21, 0x12, 0xA4, 0x42] + [UInt8](tx)
        v6 += [0x00, 0x20, 0x00, 0x14, 0x00, 0x02, UInt8(port >> 8), UInt8(port & 0xff)] + zip(addr, mask).map { $0 ^ $1 }
        XCTAssertEqual(Stun.parse(response: Data(v6), transactionId: tx)?.address, "2001:db8::1")
    }

    func testProxyAddressClassesAndSettings() {
        XCTAssertEqual(ProxySettings.addressClass("127.0.0.1"), "loopback")
        XCTAssertEqual(ProxySettings.addressClass("localhost"), "loopback")
        XCTAssertEqual(ProxySettings.addressClass("::1"), "loopback")
        XCTAssertEqual(ProxySettings.addressClass("192.168.1.20"), "private")
        XCTAssertEqual(ProxySettings.addressClass("10.0.0.1"), "private")
        XCTAssertEqual(ProxySettings.addressClass("100.72.0.1"), "private")
        XCTAssertEqual(ProxySettings.addressClass("fd00::1"), "private")
        XCTAssertEqual(ProxySettings.addressClass("8.8.8.8"), "public")
        XCTAssertEqual(ProxySettings.addressClass("proxy.corp.example"), "name")
        let http = ProxySettings.proxy(from: ["HTTPEnable": 1, "HTTPProxy": "Proxy.Example", "HTTPPort": 3128])
        XCTAssertEqual(http, ProxyFacts(set: true, kind: "http", cls: "name", hostPort: "proxy.example:3128"))
        let pac = ProxySettings.proxy(from: ["ProxyAutoConfigEnable": 1, "ProxyAutoConfigURLString": "http://10.0.0.2/p.pac"])
        XCTAssertEqual(pac, ProxyFacts(set: true, kind: "pac", cls: "private", hostPort: "10.0.0.2:80"))
        XCTAssertEqual(ProxySettings.proxy(from: [:]).set, false)
        XCTAssertEqual(ProxySettings.vpn(from: ["__SCOPED__": ["en0": [:], "utun4": [:]]]), true)
        XCTAssertEqual(ProxySettings.vpn(from: ["__SCOPED__": ["en0": [:], "pdp_ip0": [:]]]), false)
    }

    func testProvisioningParse() {
        let plist = """
        <?xml version="1.0" encoding="UTF-8"?><plist version="1.0"><dict>
        <key>TeamIdentifier</key><array><string>AB12CD34EF</string></array>
        <key>Entitlements</key><dict><key>get-task-allow</key><true/>
        <key>com.apple.developer.devicecheck.appattest-environment</key><string>development</string></dict>
        </dict></plist>
        """
        let data = Data([0x30, 0x80]) + Data(plist.utf8) + Data([0, 0])
        let p = ProvisioningInfo.parse(data)
        XCTAssertEqual(p.team, "AB12CD34EF")
        XCTAssertEqual(p.getTaskAllow, true)
        XCTAssertEqual(p.appAttestEnvironment, "development")
        XCTAssertFalse(p.provisionsAllDevices)
        let none = ProvisioningInfo(present: false, getTaskAllow: nil, provisionsAllDevices: false, team: nil, appAttestEnvironment: nil)
        XCTAssertEqual(DeviceInfo.installer(none, receiptName: "sandboxReceipt"), DeviceInfo.isSimulator ? "development" : "testflight")
    }

    func testIntegrityBridgeDiscoversSanitisesAndChecksVersion() {
        FakeModules.install()
        XCTAssertNil(IntegrityBridge(className: "GHIntegrityMissing").version)
        XCTAssertNil(IntegrityBridge(className: "GHIntegrityNoVersion").version)
        XCTAssertNil(IntegrityBridge(className: "GHIntegrityOldModule").version)
        XCTAssertNil(IntegrityBridge(className: "GHIntegrityLegacyVersion").version)
        XCTAssertNil(IntegrityBridge(className: "GHIntegrityIntVersion").version)
        let b = IntegrityBridge(className: "GHIntegrityTestModule")
        XCTAssertEqual(b.version, "0.9.4")
        let exp = expectation(description: "run")
        let out = Locked<JSON?>(nil)
        b.run(set: "i1", params: ["x": 1]) { j in
            out.set(j)
            exp.fulfill()
        }
        wait(for: [exp], timeout: 2)
        let j = out.get()!
        XCTAssertEqual(j["set"]?.string, "i1")
        XCTAssertEqual(j["jb"]?["m"], ["j01"])
        XCTAssertNil(j["secret"])
        XCTAssertEqual(j["sim_env"]?.bool, true)
        Repo.writeContract("integrity-bridge", schema: "client/fp.schema.json", Wire.fp(app: ["seq": 1, "mods": ["scam": false, "input": false, "touch": false, "motion": false, "net_probe": false, "attest": false, "a11y": false, "ra_q": false, "loc": false, "integrity": true], "integrity_local": j]))
    }

    func testIntegrityBridgeTimesOut() {
        FakeModules.install()
        let b = IntegrityBridge(className: "GHIntegritySlowModule")
        let exp = expectation(description: "run")
        let start = Date()
        b.run(set: "i1", params: [:]) { j in
            XCTAssertNil(j)
            exp.fulfill()
        }
        wait(for: [exp], timeout: 2)
        XCTAssertLessThan(Date().timeIntervalSince(start), 0.4)
    }

    func testEndpoints() {
        let d = Endpoints.make(base: nil, appKey: testKey)
        XCTAssertEqual(d.socket.absoluteString, "wss://s.geoiphub.com/v1/c?k=\(testKey)&v=1")
        XCTAssertEqual(d.batch.absoluteString, "https://s.geoiphub.com/v1/e?k=\(testKey)&v=1")
        let l = Endpoints.make(base: URL(string: "ws://127.0.0.1:8787")!, appKey: testKey)
        XCTAssertEqual(l.socket.absoluteString, "ws://127.0.0.1:8787/v1/c?k=\(testKey)&v=1")
        XCTAssertEqual(l.batch.absoluteString, "http://127.0.0.1:8787/v1/e?k=\(testKey)&v=1")
    }

    func testBackoffSteps() {
        XCTAssertEqual(Backoff.delay(attempt: 0, random: { 0 }), 1)
        XCTAssertEqual(Backoff.delay(attempt: 5, random: { 0 }), 30)
        XCTAssertEqual(Backoff.delay(attempt: 9, random: { 1 }), 36, accuracy: 0.001)
        XCTAssertEqual(Backoff.delay(attempt: 2, random: { -1 }), 3.2, accuracy: 0.001)
    }

    func testMotionSummary() {
        let flat = MotionSample.summarise(acc: Array(repeating: (0, 0, 1), count: 50), gyr: Array(repeating: (0, 0, 0), count: 50), ms: 1000)
        XCTAssertEqual(flat.constant, true)
        XCTAssertEqual(flat.acc, 0)
        let shaky = MotionSample.summarise(acc: (0..<50).map { i in (Double(i % 2), 0, 1) }, gyr: (0..<50).map { i in (0, Double(i % 3), 0) }, ms: 1000)
        XCTAssertEqual(shaky.constant, false)
        XCTAssertGreaterThan(shaky.acc!, 4)
        XCTAssertEqual(shaky.json["n"]?.int, 100)
    }

    func testLocaleAndLocation() {
        let l = LocaleFacts.current(now: Date(timeIntervalSince1970: 1795000000), timeZone: TimeZone(identifier: "America/New_York")!,
                                    locale: Locale(identifier: "en_US"), preferred: ["en-US", "es-US"])
        XCTAssertEqual(l.tz, "America/New_York")
        XCTAssertEqual(l.tzOffsetMin, -300)
        XCTAssertEqual(l.region, "us")
        XCTAssertEqual(l.h24, false)
        let gb = LocaleFacts.current(locale: Locale(identifier: "en_GB"))
        XCTAssertEqual(gb.h24, true)
        let loc = HostLocation(lat: 51.50735, lon: -0.12776, accuracy: 4000, timestamp: Date(timeIntervalSince1970: 100), mock: true)
        let j = loc.json(now: Date(timeIntervalSince1970: 160))
        XCTAssertEqual(j["lat"], .double(51.5))
        XCTAssertEqual(j["lon"], .double(-0.1))
        XCTAssertEqual(j["acc"]?.string, "lt10km")
        XCTAssertEqual(j["age_s"]?.int, 60)
        XCTAssertEqual(j["mock"]?.bool, true)
    }

    func testIdentityKeepsInstallIdAndDetectsKeychainRestore() {
        let store = MemoryStore()
        let d1 = UserDefaults(suiteName: "gh.id." + UUID().uuidString)!
        let t = Date(timeIntervalSince1970: 1795000000)
        let a = Identity.load(store: store, defaults: d1, now: t)
        XCTAssertTrue(a.created)
        XCTAssertTrue(Patterns.sid.matches(a.iid))
        let b = Identity.load(store: store, defaults: d1, now: t.addingTimeInterval(86400 * 3))
        XCTAssertEqual(b.iid, a.iid)
        XCTAssertFalse(b.created)
        XCTAssertEqual(b.ageDays, 3)
        XCTAssertFalse(b.restored)
        let d2 = UserDefaults(suiteName: "gh.id." + UUID().uuidString)!
        let c = Identity.load(store: store, defaults: d2, now: t)
        XCTAssertEqual(c.iid, a.iid)
        XCTAssertTrue(c.restored)
    }

    func testJSONRoundTripKeepsTypes() {
        let j = JSON.parse("{\"a\":true,\"b\":1,\"c\":1.5,\"d\":null,\"e\":[\"x\\n\\u0001\"]}")!
        XCTAssertEqual(j["a"], .bool(true))
        XCTAssertEqual(j["b"], .int(1))
        XCTAssertEqual(j["c"], .double(1.5))
        XCTAssertEqual(j["d"], .null)
        XCTAssertEqual(JSON.parse(j.encoded()), j)
        XCTAssertEqual(JSON.from(["k": 0.0])?["k"], .int(0))
    }

    func testInlineHostMatching() {
        XCTAssertTrue(InlineSigner.hostMatches("API.example.com", patterns: ["api.example.com"]))
        XCTAssertTrue(InlineSigner.hostMatches("a.b.example.com", patterns: ["*.example.com"]))
        XCTAssertFalse(InlineSigner.hostMatches("example.com", patterns: ["*.example.com"]))
        XCTAssertFalse(InlineSigner.hostMatches("badexample.com", patterns: ["*.example.com"]))
        XCTAssertFalse(InlineSigner.hostMatches("api.example.com", patterns: []))
    }

    func testObjectiveCFacadeShapes() {
        let o = GHTraffic.parseOptions([
            "collection": "strict", "consentRequired": true, "childDirected": true, "monitorOnly": true, "blockScreen": true,
            "blockScreenText": ["title": "T", "message": "M"], "modules": ["scam": false, "touchBehaviour": true, "remoteAccessQuery": true],
            "inline": ["hosts": ["api.example.com"]], "checkTimeoutMs": 20000, "logLevel": "debug", "endpoint": NSNull(),
            "playCloudProjectNumber": 1234, "unknownKey": 1,
        ])
        XCTAssertEqual(o.collection, .strict)
        XCTAssertTrue(o.consentRequired && o.childDirected && o.monitorOnly && o.blockScreen)
        XCTAssertEqual(o.blockScreenText, BlockScreenText(title: "T", message: "M"))
        XCTAssertFalse(o.modules.scam)
        XCTAssertTrue(o.modules.touchBehaviour)
        XCTAssertEqual(o.inline?.hosts, ["api.example.com"])
        XCTAssertEqual(o.checkTimeout, 10)
        XCTAssertEqual(o.logLevel, .debug)
        XCTAssertNil(o.endpoint)
        let d = GHTraffic.dict(Decision.pending(mode: .monitor))
        XCTAssertEqual(Set(d.keys), ["state", "enforced", "decided", "mode", "verdict", "failOpen", "error"])
        XCTAssertTrue(d["decided"] is NSNull)
        XCTAssertTrue(d["error"] is NSNull)
        let r = CheckResult(action: .allow, decided: .block, verdict: .block, mode: .monitor, score: 81, scamRisk: .none, agent: "none", reasons: [],
                            token: "eyJ.a.b", tokenExpiresAt: Date(timeIntervalSince1970: 1795000120), sessionId: sampleSid, failOpen: false, error: nil)
        let rd = GHTraffic.dict(r)
        XCTAssertEqual(Set(rd.keys), ["action", "decided", "verdict", "mode", "score", "scamRisk", "agent", "reasons", "token", "tokenExpiresAtMs", "sessionId", "failOpen", "error"])
        XCTAssertEqual(rd["tokenExpiresAtMs"] as? Int64, 1795000120000)
        XCTAssertEqual(rd["score"] as? Int, 81)
        let e = GHTraffic.dict(SdkError(code: .timeout, message: "No verdict within 2500 ms."))
        XCTAssertEqual(e["code"] as? String, "timeout")
        XCTAssertEqual(e["retryable"] as? Bool, true)
        let json = try? JSONSerialization.data(withJSONObject: rd)
        XCTAssertNotNil(json)
    }

    func testPublicSurfaceBeforeStartFailsOpen() async {
        let r = await GeoIPHub.check("login")
        XCTAssertEqual(r.action, .allow)
        XCTAssertEqual(r.error?.code, .notStarted)
        XCTAssertNil(GeoIPHub.sessionId)
        XCTAssertTrue(GeoIPHub.headers(url: URL(string: "https://api.example.com")!, method: "GET").isEmpty)
        let t = await GeoIPHub.linkToken()
        XCTAssertNil(t)
        XCTAssertEqual(GeoIPHub.version, "0.9.0")
        XCTAssertEqual(GeoIPHub.protocolVersion, "1.0")
    }

    func testCheckBindingIsStable() {
        let b = Crypto.checkBinding(sid: sampleSid, id: "c1", action: "login", nonce: nil, serverNonce: sampleNonce)
        let b2 = Crypto.sha256("gh-check-v1\n\(sampleSid)\nc1\nlogin\n\n\(sampleNonce)")
        XCTAssertEqual(b, b2)
        XCTAssertEqual(b.count, 32)
    }
}
