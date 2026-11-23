import Foundation
import XCTest
@testable import GeoIPHubTraffic

final class RecordingTransport: Transport, TransportListener, @unchecked Sendable {
    let inner: Transport
    let failOpen: Bool
    let queue: DispatchQueue
    weak var listener: TransportListener?
    let log: Locked<[(String, String, Bool)]>
    var kind: TransportKind { inner.kind }

    init(inner: Transport, queue: DispatchQueue, failOpen: Bool, log: Locked<[(String, String, Bool)]>) {
        self.inner = inner
        self.queue = queue
        self.failOpen = failOpen
        self.log = log
    }

    func open() {
        if failOpen {
            queue.async { [weak self] in
                guard let self else { return }
                self.listener?.transport(self, didFail: .connect)
            }
            return
        }
        inner.listener = self
        inner.open()
    }

    func send(_ messages: [JSON], sid: String?) {
        let http = inner.kind == .http
        log.update { l in for m in messages { l.append(("out", m.encoded(), http)) } }
        inner.send(messages, sid: sid)
    }

    func close() {
        inner.listener = nil
        inner.close()
    }

    func transportDidOpen(_ transport: Transport) { listener?.transportDidOpen(self) }

    func transport(_ transport: Transport, didReceive messages: [JSON]) {
        let http = inner.kind == .http
        log.update { l in for m in messages { l.append(("in", m.encoded(), http)) } }
        listener?.transport(self, didReceive: messages)
    }

    func transport(_ transport: Transport, didFail failure: TransportFailure) { listener?.transport(self, didFail: failure) }

    func transport(_ transport: Transport, didFinishBatch sent: [JSON], received: Int) {
        listener?.transport(self, didFinishBatch: sent, received: received)
    }
}

final class LocalEdgeE2ETests: XCTestCase {
    func env(_ name: String) -> String? { ProcessInfo.processInfo.environment[name] }

    func harness(httpOnly: Bool) throws -> (Harness, URL, String, Locked<[(String, String, Bool)]>) {
        guard let s = env("GH_E2E_EDGE"), let url = URL(string: s), let key = env("GH_E2E_KEY") else {
            throw XCTSkip("GH_E2E_EDGE and GH_E2E_KEY not set (pass TEST_RUNNER_GH_E2E_EDGE / TEST_RUNNER_GH_E2E_KEY)")
        }
        let log = Locked<[(String, String, Bool)]>([])
        let h = Harness(configure: { h in
            h.platform.identity.bundleId = ProcessInfo.processInfo.environment["GH_E2E_BUNDLE_ID"] ?? "com.geoiphub.e2e"
            h.platform.identity.debuggable = !key.hasPrefix("ak_test_")
        })
        let real = Dependencies.production()
        var deps = h.engine.deps
        deps.now = { Date() }
        let host = url.host
        deps.makeTransport = { kind, ep, q, pins in
            let foreign = ep.socket.host != host || ep.batch.host != host
            if foreign { XCTFail("engine picked an endpoint other than \(s): \(ep.socket)") }
            return RecordingTransport(inner: real.makeTransport(kind, ep, q, pins), queue: q, failOpen: foreign || (httpOnly && kind == .webSocket), log: log)
        }
        h.engine = Engine(deps: deps)
        h.engine.hub.setQueue(h.callbackQueue)
        return (h, url, key, log)
    }

    func types(_ log: [(String, String, Bool)], _ dir: String) -> [String] {
        log.filter { $0.0 == dir }.compactMap { JSON.parse(Data($0.1.utf8))?["t"]?.string }
    }

    func runFlow(name: String, httpOnly: Bool) throws {
        let (h, url, key, log) = try harness(httpOnly: httpOnly)
        h.start(key: key) { $0.endpoint = url }
        h.waitFor("session", timeout: 15) { h.engine.sidSnap.get() != nil }
        h.waitFor("decision", timeout: 20) { h.engine.decisionSnap.get().state != .pending }
        let d = h.engine.decisionSnap.get()
        XCTAssertFalse(d.failOpen, "decision failed open: \(String(describing: d.error))")
        XCTAssertEqual(d.state, .allow)
        XCTAssertEqual(h.sync { $0.link?.kind }, httpOnly ? .http : .webSocket)
        let nonce = "ios-e2e-\(UUID().uuidString)"
        let r = h.await(h.check("login", nonce: nonce), timeout: 10)
        XCTAssertEqual(r?.failOpen, false, "check error: \(String(describing: r?.error))")
        XCTAssertEqual(r?.verdict, .allow)
        XCTAssertNotNil(r?.token)
        let sid = h.engine.sidSnap.get()
        h.sync { $0.stopOnQueue() }
        let entries = log.get()
        let inTypes = types(entries, "in")
        let outTypes = types(entries, "out")
        XCTAssertTrue(inTypes.contains("welcome"), "\(inTypes)")
        XCTAssertTrue(inTypes.contains("decision"), "\(inTypes)")
        XCTAssertTrue(inTypes.contains("verdict"), "\(inTypes)")
        XCTAssertTrue(outTypes.contains("hello") && outTypes.contains("fp") && outTypes.contains("check"), "\(outTypes)")
        XCTAssertTrue(entries.allSatisfy { $0.2 == httpOnly })
        var afterPoll: [String] = []
        var polls: [String] = []
        for e in entries {
            let t = JSON.parse(Data(e.1.utf8))?["t"]?.string ?? "?"
            if e.0 == "out" && t == "poll" { polls.append(e.1) }
            if e.0 == "in" && !polls.isEmpty { afterPoll.append(t) }
        }
        if httpOnly {
            XCTAssertFalse(polls.isEmpty, "no poll sent over HTTP")
            XCTAssertTrue(afterPoll.contains("decision") || afterPoll.contains("verdict"), "\(afterPoll)")
        }
        let lines = [
            "[\(name)] received=\(inTypes)",
            "[\(name)] sent=\(outTypes) polls=\(polls) receivedAfterFirstPoll=\(afterPoll)",
            "[\(name)] sid=\(sid ?? "nil") decision=\(d.state) mode=\(d.mode) failOpen=\(d.failOpen)",
            "[\(name)] check action=\(String(describing: r?.action)) verdict=\(String(describing: r?.verdict)) score=\(String(describing: r?.score)) failOpen=\(String(describing: r?.failOpen)) token=\(r?.token.map { "present len=\($0.count)" } ?? "none")",
        ]
        lines.forEach { print($0) }
        if let out = env("GH_E2E_OUT") {
            let dir = URL(fileURLWithPath: out)
            try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            try? (lines.joined(separator: "\n") + "\n").write(to: dir.appendingPathComponent("\(name).log"), atomically: true, encoding: .utf8)
            if let t = r?.token { try? t.write(to: dir.appendingPathComponent("\(name).token"), atomically: true, encoding: .utf8) }
            try? nonce.write(to: dir.appendingPathComponent("\(name).nonce"), atomically: true, encoding: .utf8)
            if let sid { try? sid.write(to: dir.appendingPathComponent("\(name).sid"), atomically: true, encoding: .utf8) }
        }
    }

    func testWebSocketAgainstLocalEdge() throws {
        try runFlow(name: "ios-ws", httpOnly: false)
    }

    func testHttpFallbackPollAgainstLocalEdge() throws {
        try runFlow(name: "ios-http", httpOnly: true)
    }
}
