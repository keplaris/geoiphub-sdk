import XCTest
@testable import GeoIPHubTraffic

final class PollTests: XCTestCase {
    let decision: JSON = ["t": "decision", "a": "allow", "da": "allow", "m": "enforce", "v": "allow"]

    func verdict(_ id: String, a: String = "allow") -> JSON {
        ["t": "verdict", "id": .string(id), "a": .string(a), "da": .string(a), "m": "enforce", "v": .string(a), "s": 12,
         "sr": "none", "ag": "none", "token": "aaa.bbb.ccc", "exp": 1795000120]
    }

    func httpHarness() -> (Harness, FakeTransport) {
        let h = Harness()
        h.net.failing.set([.webSocket])
        h.net.finishBatches.set(false)
        h.start()
        h.waitFor("http transport", timeout: 4) { h.net.last?.kind == .http && h.net.last?.sent.contains { $0["t"]?.string == "hello" } == true }
        let t = h.net.last!
        h.net.failing.set([])
        let hello = t.sent.first { $0["t"]?.string == "hello" }!
        t.finish([hello], replies: [["t": "welcome", "sid": .string(sampleSid), "nonce": .string(sampleNonce), "st": 1795000000100]])
        h.flush()
        return (h, t)
    }

    func polls(_ t: FakeTransport) -> [JSON] { t.sent.filter { $0["t"]?.string == "poll" } }

    func settle(_ h: Harness, _ s: TimeInterval = 0.05) {
        Thread.sleep(forTimeInterval: s)
        h.flush()
    }

    func testDecisionArrivesOnlyThroughPoll() {
        let (h, t) = httpHarness()
        h.waitFor("first poll") { !polls(t).isEmpty }
        let p = polls(t)[0]
        XCTAssertNil(p["ids"])
        XCTAssertEqual(p["w"]?.int, 2000)
        XCTAssertNotNil(p["ct"]?.int)
        Repo.writeContract("poll-decision", schema: "client/poll.schema.json", p)
        Repo.writeContract("poll-decision-batch", schema: "client/batch.schema.json", Wire.batch(sid: sampleSid, msgs: [p]))
        t.finish([["t": "fp"]], replies: [])
        settle(h)
        XCTAssertEqual(polls(t).count, 1, "one poll in flight")
        XCTAssertEqual(h.sync { $0.decisionSnap.get().state }, .pending)
        t.finish([p], replies: [decision])
        settle(h)
        XCTAssertEqual(h.sync { $0.decisionSnap.get().state }, .allow)
        XCTAssertFalse(h.sync { $0.decisionSnap.get().failOpen })
        settle(h, 0.35)
        XCTAssertEqual(polls(t).count, 1, "nothing open, no more polls")
    }

    func testEmptyPollsAreSpacedAndVerdictStopsPolling() {
        let (h, t) = httpHarness()
        h.waitFor("first poll") { !polls(t).isEmpty }
        t.finish([polls(t)[0]], replies: [decision])
        settle(h)
        let r = h.check("login")
        h.waitFor("check sent") { t.sent.contains { $0["t"]?.string == "check" } }
        let check = t.sent.first { $0["t"]?.string == "check" }!
        let id = check["id"]!.string!
        XCTAssertEqual(polls(t).count, 1, "no poll before the check response")
        t.finish([check], replies: [])
        h.waitFor("poll for the check") { polls(t).count == 2 }
        let p = polls(t)[1]
        XCTAssertEqual(p["ids"], .array([.string(id)]))
        XCTAssertEqual(p["w"]?.int, 2000)
        Repo.writeContract("poll-check", schema: "client/poll.schema.json", p)
        let emptyAt = Date()
        t.finish([p], replies: [])
        settle(h, 0.1)
        XCTAssertEqual(polls(t).count, 2, "empty response waits 250 ms")
        h.waitFor("next poll", timeout: 1) { polls(t).count == 3 }
        XCTAssertGreaterThanOrEqual(Date().timeIntervalSince(emptyAt), Engine.pollGap - 0.01)
        t.finish([polls(t)[2]], replies: [decision, verdict(id, a: "block")])
        let res = h.await(r)
        XCTAssertEqual(res?.action, .block)
        XCTAssertFalse(res?.failOpen ?? true)
        settle(h, 0.35)
        XCTAssertEqual(polls(t).count, 3)
    }

    func testPollWaitFollowsTimeoutAndStopsAfterIt() {
        let (h, t) = httpHarness()
        h.waitFor("first poll") { !polls(t).isEmpty }
        t.finish([polls(t)[0]], replies: [decision])
        settle(h)
        let r = h.check("login", timeout: 0.6)
        h.waitFor("check sent") { t.sent.contains { $0["t"]?.string == "check" } }
        t.finish([t.sent.first { $0["t"]?.string == "check" }!], replies: [])
        h.waitFor("poll") { polls(t).count == 2 }
        XCTAssertEqual(polls(t)[1]["w"]?.int, 600)
        XCTAssertEqual(h.await(r)?.error?.code, .timeout)
        t.finish([polls(t)[1]], replies: [])
        settle(h, 0.4)
        XCTAssertEqual(polls(t).count, 2, "timed out request is not polled")
    }

    func testPollListsAtMostEightOpenIdsOnce() {
        let (h, t) = httpHarness()
        h.waitFor("first poll") { !polls(t).isEmpty }
        t.finish([polls(t)[0]], replies: [decision])
        settle(h)
        for _ in 0..<10 { _ = h.check("login") }
        h.waitFor("checks sent") { t.sent.filter { $0["t"]?.string == "check" }.count == 10 }
        t.finish([t.sent.first { $0["t"]?.string == "check" }!], replies: [])
        h.waitFor("poll") { polls(t).count == 2 }
        let ids = polls(t)[1]["ids"]?.array?.compactMap { $0.string } ?? []
        XCTAssertEqual(ids.count, 8)
        XCTAssertEqual(Set(ids).count, 8)
        Repo.writeContract("poll-eight", schema: "client/poll.schema.json", polls(t)[1])
    }

    func testRepeatedDecisionKeepsTheFirst() {
        let (h, t) = httpHarness()
        h.waitFor("first poll") { !polls(t).isEmpty }
        t.finish([polls(t)[0]], replies: [decision])
        settle(h)
        _ = h.check("login")
        h.waitFor("check sent") { t.sent.contains { $0["t"]?.string == "check" } }
        t.finish([t.sent.first { $0["t"]?.string == "check" }!], replies: [["t": "decision", "a": "block", "da": "block", "m": "enforce", "v": "block"]])
        settle(h)
        XCTAssertEqual(h.sync { $0.decisionSnap.get().state }, .allow)
    }

    func testWebSocketNeverPolls() {
        let h = Harness()
        h.start()
        h.welcome()
        let r = h.check("login")
        h.waitFor("check") { !h.net.sent("check").isEmpty }
        settle(h, 0.3)
        XCTAssertTrue(h.net.sent("poll").isEmpty)
        h.server(verdict(h.net.sent("check")[0]["id"]!.string!))
        _ = h.await(r)
    }

    func testPollMessageClampsWait() {
        XCTAssertEqual(Wire.poll(ids: [], waitMs: 5000, clientTimeMs: 1)["w"]?.int, 2000)
        XCTAssertEqual(Wire.poll(ids: [], waitMs: -3, clientTimeMs: 1)["w"]?.int, 0)
        XCTAssertNil(Wire.poll(ids: [], waitMs: 10, clientTimeMs: 1)["ids"])
        XCTAssertEqual(Wire.poll(ids: ["c1", "l2"], waitMs: 10, clientTimeMs: 1)["ids"], ["c1", "l2"])
    }
}
