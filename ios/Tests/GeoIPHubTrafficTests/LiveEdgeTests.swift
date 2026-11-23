import Foundation
import XCTest
@testable import GeoIPHubTraffic

final class LiveEdgeTests: XCTestCase {
    func liveHarness(_ env: String) throws -> (Harness, URL) {
        guard let s = ProcessInfo.processInfo.environment[env], let url = URL(string: s) else {
            throw XCTSkip("\(env) not set; start ios/Tests/contract/mock-edge.mjs and pass TEST_RUNNER_\(env)")
        }
        let h = Harness(configure: nil)
        let real = Dependencies.production()
        var deps = h.engine.deps
        deps.makeTransport = real.makeTransport
        h.engine = Engine(deps: deps)
        h.engine.hub.setQueue(h.callbackQueue)
        return (h, url)
    }

    func runFlow(_ env: String, expectKind: TransportKind) throws {
        let (h, url) = try liveHarness(env)
        h.start { $0.endpoint = url }
        h.waitFor("session", timeout: 15) { h.engine.sidSnap.get() != nil }
        h.waitFor("decision", timeout: 15) { h.engine.decisionSnap.get().state == .allow && !h.engine.decisionSnap.get().failOpen }
        XCTAssertEqual(h.sync { $0.link?.kind }, expectKind)
        XCTAssertEqual(h.sync { $0.effectiveMode }, .enforce)
        let ok = h.await(h.check("login", nonce: "n-1"), timeout: 5)
        XCTAssertEqual(ok?.failOpen, false)
        XCTAssertEqual(ok?.verdict, .allow)
        XCTAssertNotNil(ok?.token)
        let block = h.await(h.check("test_block"), timeout: 5)
        XCTAssertEqual(block?.action, .block)
        XCTAssertEqual(block?.scamRisk, .high)
        let late = h.await(h.check("test_timeout", timeout: 0.6), timeout: 3)
        XCTAssertEqual(late?.error?.code, .timeout)
        let link = Locked<String??>(nil)
        h.sync { e in e.linkToken { t in link.set(.some(t)) } }
        h.waitFor("link", timeout: 5) { link.get() != nil }
        XCTAssertNotNil(link.get()!)
        h.sync { $0.stopOnQueue() }
        if expectKind == .http { try checkPolls(url) }
    }

    func checkPolls(_ url: URL) throws {
        var c = URLComponents(url: url, resolvingAgainstBaseURL: false)!
        c.scheme = "http"
        c.path = "/log"
        let done = DispatchSemaphore(value: 0)
        let body = Locked<Data?>(nil)
        URLSession.shared.dataTask(with: c.url!) { d, _, _ in
            body.set(d)
            done.signal()
        }.resume()
        _ = done.wait(timeout: .now() + 5)
        let log = try XCTUnwrap(body.get().flatMap { JSON.parse($0) }?.array)
        let polls = log.filter { $0["via"]?.string == "http" && $0["m"]?["t"]?.string == "poll" }.compactMap { $0["m"] }
        XCTAssertFalse(polls.isEmpty)
        XCTAssertTrue(polls.contains { $0["ids"] == nil })
        XCTAssertTrue(polls.contains { ($0["ids"]?.array?.count ?? 0) > 0 })
        for (i, p) in polls.enumerated() {
            XCTAssertLessThanOrEqual(p["w"]?.int ?? -1, 2000)
            Repo.writeContract("live-poll-\(i)", schema: "client/poll.schema.json", p)
        }
    }

    func testRealWebSocketAgainstMockEdge() throws {
        try runFlow("GH_MOCK_EDGE", expectKind: .webSocket)
    }

    func testHttpFallbackAgainstMockEdge() throws {
        try runFlow("GH_MOCK_EDGE_HTTP_ONLY", expectKind: .http)
    }
}
