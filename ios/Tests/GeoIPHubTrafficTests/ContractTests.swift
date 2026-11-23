import CryptoKit
import XCTest
@testable import GeoIPHubTraffic

final class ContractTests: XCTestCase {
    let serverGroups = ["batch", "cfg", "decision", "err", "inline", "link", "ping", "verdict", "welcome"]

    func testEveryValidAndForwardServerSampleParses() {
        var count = 0
        for g in serverGroups {
            for kind in ["valid", "forward"] {
                for (name, j) in Repo.samples("server/\(g)", kind) {
                    count += 1
                    let msgs = g == "batch" ? (j["msgs"]?.array ?? []) : [j]
                    XCTAssertFalse(msgs.isEmpty, name)
                    for m in msgs {
                        XCTAssertNotEqual(ServerMessage.parse(m), .unknown, "server/\(g)/\(kind)/\(name)")
                    }
                }
            }
        }
        XCTAssertGreaterThan(count, 15)
    }

    func testUnknownServerTypeIsIgnored() {
        for (name, j) in Repo.samples("server/message", "invalid") {
            XCTAssertEqual(ServerMessage.parse(j), .unknown, name)
        }
    }

    func testServerSampleMeanings() throws {
        guard case .decision(let mon) = ServerMessage.parse(try Repo.json("samples/server/decision/valid/monitor-would-block.json")) else { return XCTFail() }
        XCTAssertEqual(mon, ServerDecision(applied: .allow, decided: .block, mode: .monitor, verdict: .block))
        guard case .decision(let web) = ServerMessage.parse(try Repo.json("samples/server/decision/valid/web-style.json")) else { return XCTFail() }
        XCTAssertEqual(web.applied, .allow)
        XCTAssertNil(web.mode)
        guard case .verdict(let v) = ServerMessage.parse(try Repo.json("samples/server/verdict/valid/monitor-with-reasons.json")) else { return XCTFail() }
        XCTAssertEqual(v.scamRisk, .high)
        XCTAssertEqual(v.agent, "undeclared")
        XCTAssertEqual(v.reasons, ["app_scam_coached", "app_remote_control"])
        guard case .verdict(let f) = ServerMessage.parse(try Repo.json("samples/server/verdict/forward/future-field.json")) else { return XCTFail() }
        XCTAssertFalse(f.token.isEmpty)
        guard case .cfg(let c) = ServerMessage.parse(try Repo.json("samples/server/cfg/valid/full.json")) else { return XCTFail() }
        XCTAssertEqual(c.version, 7)
        XCTAssertEqual(c.stun, [StunServer(host: "stun.geoiphub.com", port: 3478, own: true)])
        XCTAssertEqual(c.dnsZone, "d.geoiphub.com")
        XCTAssertEqual(c.maxChecks, 20)
        XCTAssertEqual(c.bgSessionS, 1800)
        XCTAssertEqual(c.pins.count, 1)
        guard case .cfg(let k) = ServerMessage.parse(try Repo.json("samples/server/cfg/valid/kill-switch.json")) else { return XCTFail() }
        XCTAssertTrue(k.kill)
        guard case .cfg(let on) = ServerMessage.parse(try Repo.json("samples/server/cfg/invalid/turns-module-on.json")) else { return }
        XCTAssertTrue(on.off.isSubset(of: RemoteConfig.knownOff))
        guard case .err(let e) = ServerMessage.parse(try Repo.json("samples/server/err/valid/check-unavailable-retry.json")) else { return XCTFail() }
        XCTAssertEqual(e, ServerError(code: .unavailable, id: "c3", retryMs: 2000))
        XCTAssertEqual(ServerMessage.parse(["t": "verdict", "id": "c1", "a": "maybe", "da": "x", "m": "y", "v": "z", "sr": "w", "ag": "none", "token": "a.b.c", "exp": 1]),
                       .verdict(ServerVerdict(id: "c1", applied: .allow, decided: .allow, mode: .monitor, verdict: .allow, score: nil, scamRisk: .none, agent: "none", reasons: [], token: "a.b.c", exp: 1)))
    }

    func testHelloMatchesGoldenSample() throws {
        let golden = try Repo.json("samples/client/hello/valid/ios-strict-resume.json")
        let h = Wire.hello(HelloInput(
            appKey: "ak_Q2hhbmdlTWVJblRlc3RzMDEx", sid: sampleSid, clientTimeMs: 1795000000123, tzOffsetMin: -300, mode: .strict,
            child: false, cfgVersion: 7,
            app: AppIdentity(bundleId: "com.example.shop", version: "4.12.0", build: "2026.11.3", installer: "app_store", team: "AB12CD34EF", debuggable: false),
            sdkVersion: "0.9.0", wrapper: nil, integrityVersion: nil))
        XCTAssertEqual(h, golden)
        Repo.writeContract("hello-ios", schema: "client/hello.schema.json", h)
        let wrapped = Wire.hello(HelloInput(appKey: testKey, sid: nil, clientTimeMs: 1795000000123, tzOffsetMin: 60, mode: .full, child: true,
                                            cfgVersion: 0, app: AppIdentity(bundleId: "com.example.kids", version: "1.0"), sdkVersion: "0.9.0",
                                            wrapper: WrapperInfo(name: "react-native", version: "0.9.0"), integrityVersion: "0.9.0"))
        Repo.writeContract("hello-wrapped-child", schema: "client/hello.schema.json", wrapped)
        let badWrapper = Wire.hello(HelloInput(appKey: testKey, sid: nil, clientTimeMs: 1795000000123, tzOffsetMin: 0, mode: .full, child: false,
                                               cfgVersion: 0, app: AppIdentity(bundleId: "com.example", version: "1"), sdkVersion: "0.9.0",
                                               wrapper: WrapperInfo(name: "cordova", version: "1"), integrityVersion: nil))
        XCTAssertNil(badWrapper["app"]?["wrap"])
    }

    func testCheckMessagesMatchGoldenSamples() throws {
        let login = Wire.check(id: "c1", action: "login", nonce: "srv-req-7f3a9c", acct: nil, jkt: nil, motion: nil, fields: nil, att: .object([:]))
        XCTAssertEqual(login, try Repo.json("samples/client/check/valid/login-minimal.json"))
        let asr = AttestationResult(keyId: "bXlrZXlpZGJhc2U2NA==", assertion: "omlzaWduYXR1cmVYRzBF", environment: "production", deviceCheckError: nil)
        XCTAssertEqual(Wire.check(id: "c4", action: "login", nonce: nil, acct: nil, jkt: nil, motion: nil, fields: nil, att: asr.json),
                       try Repo.json("samples/client/check/valid/login-ios-assertion.json"))
        let first = AttestationResult(keyId: "bXlrZXlpZGJhc2U2NA==", attestation: "o2NmbXRvYXBwbGUtYXBwYXR0ZXN0", environment: "production", deviceCheck: "ZGV2aWNlY2hlY2t0b2tlbg==")
        XCTAssertEqual(Wire.check(id: "c3", action: "signup", nonce: nil, acct: nil, jkt: nil, motion: nil, fields: nil, att: first.json),
                       try Repo.json("samples/client/check/valid/signup-ios-attest-first-use.json"))
        let errs = AttestationResult(appAttestError: "unsupported", deviceCheckError: "timeout")
        let full = Wire.check(id: "c9", action: "payment", nonce: "n-1", acct: Crypto.accountHash(appKey: testKey, accountId: "u"),
                              jkt: SoftwareProofKey().thumbprint, motion: MotionSample(count: 120, ms: 600, acc: 2, gyr: 1, constant: false).json,
                              fields: ["marked": 2, "paste": 1, "dwell_b": "2to10s", "app_switch": 0], att: errs.json)
        Repo.writeContract("check-full", schema: "client/check.schema.json", full)
        Repo.writeContract("check-assertion", schema: "client/check.schema.json", Wire.check(id: "c4", action: "login", nonce: nil, acct: nil, jkt: nil, motion: nil, fields: nil, att: asr.json))
    }

    func testSmallMessagesMatchGoldenSamples() throws {
        XCTAssertEqual(Wire.pong(n: 3, clientTimeMs: 1795000000923), try Repo.json("samples/client/pong/valid/pong.json"))
        XCTAssertEqual(Wire.link(id: "l1"), try Repo.json("samples/client/link/valid/link.json"))
        XCTAssertEqual(Wire.inline(id: "i1", jkt: "Zx8Wq2Er4Ty6Ui8Op0As2Df4Gh6Jk8Lz0Xc2Vb4Nm6Q"), try Repo.json("samples/client/inline/valid/inline.json"))
        XCTAssertEqual(Wire.account(hash: "kP3v9QzX2mL8tR4wY7bN1cF6hJ0sD5aE9gU2iO3pK1M"), try Repo.json("samples/client/account/valid/identify.json"))
        XCTAssertEqual(Wire.account(hash: nil), try Repo.json("samples/client/account/valid/sign-out.json"))
        XCTAssertEqual(Wire.ev(kind: "call_start", atMs: 1795000005123), try Repo.json("samples/client/ev/valid/call-start.json"))
        XCTAssertEqual(Wire.udp(StunResult(own: true, ok: true, address: "203.0.113.7", port: 40211, family: 4, server: "stun.geoiphub.com", ms: 38)),
                       try Repo.json("samples/client/udp/valid/own-stun-ok.json"))
        Repo.writeContract("udp-timeout", schema: "client/udp.schema.json", Wire.udp(StunResult(own: true, ok: false, server: "stun.geoiphub.com", ms: 1500, error: "timeout")))
        Repo.writeContract("udp-v6", schema: "client/udp.schema.json", Wire.udp(StunResult(own: false, ok: true, address: "2001:db8::1", port: 3478, family: 6, server: "stun.example.net", ms: 40)))
        Repo.writeContract("ev-net", schema: "client/ev.schema.json", Wire.ev(kind: "net_change", atMs: 1795000009123, detail: ["transport": ["cellular"]]))
        Repo.writeContract("batch", schema: "client/batch.schema.json", Wire.batch(sid: sampleSid, msgs: [Wire.link(id: "l1"), Wire.pong(n: 1, clientTimeMs: 1795000000000)]))
    }

    func testFpFromEngineIsSchemaValid() {
        let h = Harness()
        h.platform.scam.set(ScamFacts(call: true, callStartedAt: h.clock.now().addingTimeInterval(-400), capture: true, mirror: false, externalDisplays: 1, screenshots: 2))
        var input = InputFacts()
        input.total = 120
        input.taps = 40
        input.swipes = 12
        input.tapHistogram = [0, 8, 20, 9, 3, 0]
        input.keyHistogram = [0, 1, 12, 20, 8, 2]
        input.pressures = [0.2, 0.4, 0.3]
        input.sizes = [20, 24, 22]
        h.platform.input.set(input)
        h.start {
            $0.modules.touchBehaviour = true
            $0.modules.hostLocation = true
        }
        h.sync { $0.setLocation(HostLocation(lat: 40.71234, lon: -74.0061, accuracy: 35, timestamp: h.clock.now().addingTimeInterval(-30), mock: false)) }
        h.sync { $0.setNetwork(NetFacts(satisfied: true, transports: ["wifi"], vpn: true, metered: false, constrained: false,
                                        proxy: ProxyFacts(set: true, kind: "http", cls: "loopback", hostPort: "127.0.0.1:8888"))) }
        h.welcome()
        h.waitFor("probes fp") { h.net.sent("fp").count >= 2 }
        let fp = h.net.sent("fp").last!
        let app = fp["d"]!["app"]!
        XCTAssertEqual(app["scam"]?["call_b"]?.string, "5to15m")
        XCTAssertEqual(app["loc"]?["lat"], .double(40.7))
        XCTAssertEqual(app["loc"]?["acc"]?.string, "lt100m")
        XCTAssertEqual(h.net.sent("fp").first?["d"]?["app"]?["input"]?["bhv"]?["taps"]?.int, 40)
        for (i, m) in h.net.sent.get().enumerated() {
            Repo.writeContract("engine-\(i)-\(m["t"]?.string ?? "x")", schema: "client/message.schema.json", m)
        }
        for (i, f) in h.net.sent("fp").enumerated() {
            Repo.writeContract("fp-\(i)", schema: "client/fp.schema.json", f)
        }
    }

    func testDerivedValues() {
        let jsonVectors: JSON = [
            "accountHash": ["appKey": .string(testKey), "accountId": "user-42", "value": .string(Crypto.accountHash(appKey: testKey, accountId: "user-42"))],
            "keyed": ["appKey": .string(testKey), "message": "127.0.0.1:8888", "value": .string(Crypto.keyedHash(appKey: testKey, "127.0.0.1:8888"))],
            "binding": ["sid": .string(sampleSid), "id": "c1", "action": "login", "nonce": "srv-req-7f3a9c", "serverNonce": .string(sampleNonce),
                        "value": .string(Crypto.hex(Crypto.checkBinding(sid: sampleSid, id: "c1", action: "login", nonce: "srv-req-7f3a9c", serverNonce: sampleNonce)))],
            "thumbprint": ["x": "f4O3FggEYRaBsJp8JYxyRfZLUMiSCfUz1HuZbHIIO_A", "y": "89i81Kv0nxIVPIm0beinLayOWGITY-jlH1IohHKahyY",
                           "value": .string(Crypto.jwkThumbprint(x: "f4O3FggEYRaBsJp8JYxyRfZLUMiSCfUz1HuZbHIIO_A", y: "89i81Kv0nxIVPIm0beinLayOWGITY-jlH1IohHKahyY"))],
        ]
        try? jsonVectors.encoded(sorted: true).write(to: Repo.contractOut.appendingPathComponent("derived.vectors"), atomically: true, encoding: .utf8)
        XCTAssertEqual(Crypto.jwkThumbprint(x: "f4O3FggEYRaBsJp8JYxyRfZLUMiSCfUz1HuZbHIIO_A", y: "89i81Kv0nxIVPIm0beinLayOWGITY-jlH1IohHKahyY"),
                       "KLoiuHVeq57oGDth7buOsPcqnu7Ut0_CSh9rm0kkEbU")
        XCTAssertEqual(GeoIPHub.accountHash(appKey: testKey, accountId: "user-42"), Crypto.accountHash(appKey: testKey, accountId: "user-42"))
        XCTAssertEqual(Crypto.base64url(Data([0xfb, 0xff])), "-_8")
        XCTAssertEqual(Crypto.base64urlDecode("-_8"), Data([0xfb, 0xff]))
    }

    func testInlineProofVerifiesWithReferenceVerifier() throws {
        let vector = try Repo.json("token/vectors/inline-valid.json")
        let keys = try Repo.json("token/test-keys.json")
        let d = Crypto.base64urlDecode(keys["device"]!["d"]!.string!)!
        let key = SoftwareProofKey(key: try P256.Signing.PrivateKey(rawRepresentation: d))
        XCTAssertEqual(key.publicX, keys["device"]!["x"]!.string!)
        let token = vector["token"]!.string!
        let url = URL(string: "https://api.example.com/v1/orders?id=42#frag")!
        let proof = InlineSigner.proof(token: token, method: "post", url: url, key: key, now: Date(timeIntervalSince1970: 1795000058), jti: "pR4f8sK2mZ9xQ1wE")!
        let parts = proof.split(separator: ".").map(String.init)
        let sig = try P256.Signing.ECDSASignature(rawRepresentation: Crypto.base64urlDecode(parts[2])!)
        let pub = try P256.Signing.PublicKey(x963Representation: Data([4]) + Crypto.base64urlDecode(key.publicX)! + Crypto.base64urlDecode(key.publicY)!)
        XCTAssertTrue(pub.isValidSignature(sig, for: Data((parts[0] + "." + parts[1]).utf8)))
        let claims = JSON.parse(Crypto.base64urlDecode(parts[1])!)!
        XCTAssertEqual(claims["htu"]?.string, "https://api.example.com/v1/orders")
        XCTAssertEqual(claims["htm"]?.string, "POST")
        let out: JSON = ["token": .string(token), "proof": .string(proof), "method": "POST", "url": .string(url.absoluteString), "now": 1795000060]
        try out.encoded().write(to: Repo.contractOut.appendingPathComponent("inline.proof"), atomically: true, encoding: .utf8)
        XCTAssertEqual(InlineSigner.htu(URL(string: "https://API.example.com:443")!), "https://api.example.com/")
        XCTAssertEqual(InlineSigner.htu(URL(string: "http://h.example:8080/a%20b?q")!), "http://h.example:8080/a%20b")
        XCTAssertEqual(Crypto.derSignatureToRaw(Data([0x30, 0x08, 0x02, 0x02, 0x00, 0x81, 0x02, 0x02, 0x00, 0x01]), size: 2), Data([0x00, 0x81, 0x00, 0x01]))
    }

    func testInlineTokenRefreshAt80Percent() throws {
        let token = try Repo.json("token/vectors/inline-valid.json")["token"]!.string!
        let t = InlineToken(token: token, exp: Date(timeIntervalSince1970: 1795000300), fallbackIat: Date())
        XCTAssertEqual(t.iat, Date(timeIntervalSince1970: 1795000000))
        XCTAssertEqual(t.refreshAt, Date(timeIntervalSince1970: 1795000240))
    }
}
