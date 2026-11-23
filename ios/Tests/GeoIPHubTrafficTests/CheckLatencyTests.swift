import XCTest
@testable import GeoIPHubTraffic

final class CheckLatencyTests: XCTestCase {
    func verdict(_ id: String) -> JSON {
        ["t": "verdict", "id": .string(id), "a": "allow", "da": "allow", "m": "enforce", "v": "allow", "s": 12,
         "sr": "none", "ag": "none", "token": "aaa.bbb.ccc", "exp": 1795000120]
    }

    func timedCheck(_ h: Harness, _ action: String) -> (JSON, TimeInterval) {
        let before = h.net.sent("check").count
        let start = Date()
        let r = h.check(action)
        h.waitFor("check sent", timeout: 4) { h.net.sent("check").count > before }
        let took = Date().timeIntervalSince(start)
        let c = h.net.sent("check").last!
        h.server(verdict(c["id"]!.string!))
        _ = h.await(r)
        return (c, took)
    }

    func testAttestationKeyPreparedAtStart() {
        let h = Harness()
        h.start()
        XCTAssertGreaterThanOrEqual(h.attestor.prepared.get(), 1)
        let off = Harness()
        off.start { $0.modules.attestation = false }
        XCTAssertEqual(off.attestor.prepared.get(), 0)
    }

    func testDefaultCheckIsFastAndSkipsMotion() {
        let h = Harness()
        h.motion.delay = 1.0
        h.start()
        h.welcome()
        let (c, took) = timedCheck(h, "login")
        XCTAssertNil(c["motion"])
        XCTAssertLessThan(took, 0.8)
        XCTAssertTrue(h.motion.windows.get().isEmpty)
        XCTAssertNotNil(c["att"]?["aa"])
    }

    func testSensitiveActionWaitsForOneSecondWindow() {
        let h = Harness()
        h.motion.delay = 0.2
        h.start()
        h.welcome()
        for a in ["payment", "transfer", "payee_add", "withdrawal", "password_reset"] {
            let (c, took) = timedCheck(h, a)
            XCTAssertEqual(c["motion"]?["acc"]?.int, 3, a)
            XCTAssertGreaterThanOrEqual(took, 0.18, a)
        }
        XCTAssertEqual(h.motion.windows.get().count, 5)
        XCTAssertEqual(h.motion.windows.get().first, Engine.motionWindow)
    }

    func testSlowMotionIsCappedAtOneAndHalfSeconds() {
        let h = Harness()
        h.motion.delay = 3
        h.start()
        h.welcome()
        let (c, took) = timedCheck(h, "payment")
        XCTAssertNil(c["motion"])
        XCTAssertGreaterThanOrEqual(took, 1.4)
        XCTAssertLessThan(took, 2.6)
        XCTAssertNotNil(c["att"]?["aa"])
    }

    func testAlwaysNeverAndModuleOff() {
        let always = Harness()
        always.start { $0.motionOnCheck = .always }
        always.welcome()
        XCTAssertNotNil(timedCheck(always, "login").0["motion"])

        let never = Harness()
        never.start { $0.motionOnCheck = .never }
        never.welcome()
        XCTAssertNil(timedCheck(never, "payment").0["motion"])

        let off = Harness()
        off.start {
            $0.motionOnCheck = .always
            $0.modules.motion = false
        }
        off.welcome()
        XCTAssertNil(timedCheck(off, "payment").0["motion"])
        XCTAssertTrue(off.motion.windows.get().isEmpty)
    }

    func testFacadeParsesMotionOnCheck() {
        XCTAssertEqual(GHTraffic.parseOptions([:]).motionOnCheck, .sensitive)
        XCTAssertEqual(GHTraffic.parseOptions(["motionOnCheck": "always"]).motionOnCheck, .always)
        XCTAssertEqual(GHTraffic.parseOptions(["motionOnCheck": "never"]).motionOnCheck, .never)
        XCTAssertEqual(GHTraffic.parseOptions(["motionOnCheck": "sometimes"]).motionOnCheck, .sensitive)
        XCTAssertEqual(MotionOnCheck.allCases.map(\.rawValue), ["sensitive", "always", "never"])
    }

    func testFacadeSetLocation() {
        let l = GHTraffic.parseLocation(["latitude": 52.5219, "longitude": 13.4132, "accuracy": 35, "timestampMs": 1_794_999_940_000, "mock": false])
        XCTAssertEqual(l?.lat, 52.5219)
        XCTAssertEqual(l?.lon, 13.4132)
        XCTAssertEqual(l?.accuracy, 35)
        XCTAssertEqual(l?.mock, false)
        XCTAssertEqual(l?.timestamp, Date(timeIntervalSince1970: 1_794_999_940))
        let j = l!.json(now: Date(timeIntervalSince1970: 1_795_000_000))
        XCTAssertEqual(j["lat"], .double(52.5))
        XCTAssertEqual(j["acc"]?.string, "lt100m")
        XCTAssertEqual(j["age_s"]?.int, 60)
        XCTAssertNil(GHTraffic.parseLocation(["latitude": 91, "longitude": 0]))
        XCTAssertNil(GHTraffic.parseLocation(["latitude": "52", "longitude": 13]))
        XCTAssertNil(GHTraffic.parseLocation(["longitude": 13]))
        XCTAssertNil(GHTraffic.parseLocation(["latitude": 1, "longitude": 2])?.accuracy)
        XCTAssertNil(GHTraffic.parseLocation(["latitude": 1, "longitude": 2])?.mock)
    }

    func testFacadeSetLocationReachesTheEngine() {
        let h = Harness()
        h.start { $0.modules.hostLocation = true }
        let e = h.engine!
        let l = GHTraffic.parseLocation(["latitude": 1.25, "longitude": 2.5])
        e.q.sync { e.setLocation(l) }
        XCTAssertEqual(h.sync { $0.location?.lat }, 1.25)
        e.q.sync { e.setLocation(GHTraffic.parseLocation([:])) }
        XCTAssertNil(h.sync { $0.location })
        GHTraffic.setLocation(nil)
        GHTraffic.setLocation(["latitude": 1, "longitude": 2])
    }
}
