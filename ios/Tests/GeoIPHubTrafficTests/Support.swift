import Foundation
import UIKit
import XCTest
@testable import GeoIPHubTraffic

let testKey = "ak_test_Q2hhbmdlTWVJblRlc3RzMDEx"
let liveKey = "ak_Q2hhbmdlTWVJblRlc3RzMDEx"
let sampleSid = "6f1c2a4e-9b3d-4c5e-8a7f-0123456789ab"
let sampleNonce = "q1w2e3r4t5y6u7i8o9p0aA"

enum Repo {
    static let root: URL = {
        var u = URL(fileURLWithPath: #filePath)
        for _ in 0..<4 { u.deleteLastPathComponent() }
        return u
    }()

    static var protocolDir: URL { root.appendingPathComponent("protocol") }

    static func json(_ rel: String) throws -> JSON {
        let d = try Data(contentsOf: protocolDir.appendingPathComponent(rel))
        guard let j = JSON.parse(d) else { throw NSError(domain: "test", code: 1) }
        return j
    }

    static func samples(_ group: String, _ kind: String) -> [(String, JSON)] {
        let dir = protocolDir.appendingPathComponent("samples/\(group)/\(kind)")
        guard let names = try? FileManager.default.contentsOfDirectory(atPath: dir.path) else { return [] }
        return names.filter { $0.hasSuffix(".json") }.sorted().compactMap { n in
            guard let d = try? Data(contentsOf: dir.appendingPathComponent(n)), let j = JSON.parse(d) else { return nil }
            return (n, j)
        }
    }

    static let contractOut: URL = {
        let u = root.appendingPathComponent(".build/ios-contract", isDirectory: true)
        try? FileManager.default.createDirectory(at: u, withIntermediateDirectories: true)
        return u
    }()

    static func writeContract(_ name: String, schema: String, _ value: JSON) {
        let body: JSON = ["schema": .string(schema), "value": value]
        try? body.encoded().write(to: contractOut.appendingPathComponent(name + ".json"), atomically: true, encoding: .utf8)
    }
}

final class Clock: @unchecked Sendable {
    private let t = Locked(Date(timeIntervalSince1970: 1_795_000_000))
    func now() -> Date { t.get() }
    func advance(_ s: TimeInterval) { t.update { $0 = $0.addingTimeInterval(s) } }
    func set(_ d: Date) { t.set(d) }
}

final class FakeTransport: Transport, @unchecked Sendable {
    let kind: TransportKind
    weak var listener: TransportListener?
    let queue: DispatchQueue
    let hub: FakeNetwork
    private(set) var sent: [JSON] = []
    private(set) var closed = false
    var opened = false

    init(kind: TransportKind, queue: DispatchQueue, hub: FakeNetwork) {
        self.kind = kind
        self.queue = queue
        self.hub = hub
    }

    func open() {
        hub.record(self)
        queue.async {
            guard !self.closed else { return }
            if self.hub.failing.get().contains(self.kind) {
                self.closed = true
                self.listener?.transport(self, didFail: .connect)
                return
            }
            self.opened = true
            self.listener?.transportDidOpen(self)
        }
    }

    func send(_ messages: [JSON], sid: String?) {
        guard !closed else { return }
        sent.append(contentsOf: messages)
        hub.sent.update { $0.append(contentsOf: messages) }
        var count = 0
        if let auto = hub.autoReply.get() {
            for m in messages {
                let replies = auto(m)
                count += replies.count
                if !replies.isEmpty {
                    queue.async {
                        guard !self.closed else { return }
                        self.listener?.transport(self, didReceive: replies)
                    }
                }
            }
        }
        if kind == .http && hub.finishBatches.get() {
            let n = count
            queue.async {
                guard !self.closed else { return }
                self.listener?.transport(self, didFinishBatch: messages, received: n)
            }
        }
    }

    func finish(_ batch: [JSON], replies: [JSON]) {
        queue.async {
            guard !self.closed else { return }
            if !replies.isEmpty { self.listener?.transport(self, didReceive: replies) }
            guard !self.closed else { return }
            self.listener?.transport(self, didFinishBatch: batch, received: replies.count)
        }
    }

    func close() {
        closed = true
    }

    func deliver(_ msgs: [JSON]) {
        queue.async {
            guard !self.closed else { return }
            self.listener?.transport(self, didReceive: msgs)
        }
    }

    func drop() {
        queue.async {
            guard !self.closed else { return }
            self.closed = true
            self.listener?.transport(self, didFail: .closed)
        }
    }
}

final class FakeNetwork: @unchecked Sendable {
    let transports = Locked<[FakeTransport]>([])
    let sent = Locked<[JSON]>([])
    let failing = Locked<Set<TransportKind>>([])
    let autoReply = Locked<(@Sendable (JSON) -> [JSON])?>(nil)
    let finishBatches = Locked(true)

    func record(_ t: FakeTransport) { transports.update { $0.append(t) } }

    var last: FakeTransport? { transports.get().last }

    func sent(_ type: String) -> [JSON] { sent.get().filter { $0["t"]?.string == type } }
}

final class FakePlatform: Platform, @unchecked Sendable {
    weak var sink: PlatformSink?
    let collectors = Locked(ActiveCollectors(scam: false, input: false, touch: false))
    let started = Locked(false)
    let input = Locked(InputFacts())
    let fields = Locked<FieldFacts?>(nil)
    let scam = Locked(ScamFacts.empty)
    let blockShown = Locked<(String, String, String?)?>(nil)
    var identity = AppIdentity(bundleId: "com.example.shop", version: "4.12.0", build: "2026.11.3", installer: "app_store",
                               team: "AB12CD34EF", debuggable: false, aaEnvironment: "production", aaEntitled: true)
    var vendor: String? = "11111111-2222-3333-4444-555555555555"
    var autoForeground = true

    func start(sink: PlatformSink, collectors: ActiveCollectors) {
        self.sink = sink
        self.collectors.set(collectors)
        started.set(true)
        if autoForeground {
            sink.platformNetwork(NetFacts(satisfied: true, transports: ["wifi"], vpn: false, metered: false, constrained: false,
                                          proxy: ProxyFacts(set: false, kind: nil, cls: nil, hostPort: nil)))
            sink.platformForeground(true)
        }
    }

    func update(collectors: ActiveCollectors) { self.collectors.set(collectors) }
    func stop() { started.set(false) }
    func refreshNetwork() {}
    func deviceFacts() -> DeviceFacts { DeviceFacts(model: "iPhone17,1", os: "ios", osVersion: "27.2") }
    func vendorId() -> String? { vendor }
    func appIdentity() -> AppIdentity { identity }
    func takeInput() -> InputFacts {
        input.update { v -> InputFacts in
            let o = v
            v = InputFacts()
            return o
        }
    }
    func takeFields() -> FieldFacts? {
        fields.update { v -> FieldFacts? in
            let o = v
            v = nil
            return o
        }
    }
    func scamSnapshot() -> ScamFacts { scam.get() }
    func resetSessionCounters() {}
    func lockSet() -> Bool? { true }
    func showBlock(title: String, message: String, reference: String?) { blockShown.set((title, message, reference)) }
    func hideBlock() { blockShown.set(nil) }
    func markSensitive(_ view: UIView) {}
}

final class FakeAttestor: Attesting, @unchecked Sendable {
    let bindings = Locked<[Data]>([])
    let prepared = Locked(0)
    var result = AttestationResult(keyId: "bXlrZXlpZGJhc2U2NA==", assertion: "omlzaWduYXR1cmVYRzBF", environment: "production")
    var delay: TimeInterval = 0

    func prepare() { prepared.update { $0 += 1 } }

    func attest(binding: Data, timeout: TimeInterval, completion: @escaping @Sendable (AttestationResult) -> Void) {
        bindings.update { $0.append(binding) }
        let r = result
        if delay > 0 {
            DispatchQueue.global().asyncAfter(deadline: .now() + delay) { completion(r) }
        } else {
            completion(r)
        }
    }
}

final class FakeMotion: MotionSampling, @unchecked Sendable {
    var sample: MotionSample? = MotionSample(count: 100, ms: 500, acc: 3, gyr: 2, constant: false)
    var delay: TimeInterval = 0
    let windows = Locked<[TimeInterval]>([])
    func sample(window: TimeInterval, completion: @escaping @Sendable (MotionSample?) -> Void) {
        windows.update { $0.append(window) }
        let s = sample
        if delay > 0 {
            DispatchQueue.global().asyncAfter(deadline: .now() + delay) { completion(s) }
        } else {
            completion(s)
        }
    }
}

final class FakeIntegrity: IntegrityRunning, @unchecked Sendable {
    var version: String? = "0.9.0"
    let result = Locked<JSON?>(["v": "0.9.0", "set": "i1", "ms": 4, "jb": ["n": 0], "hook": ["n": 0], "debugger": false, "instr": false, "on_mac": false, "sim_env": true])
    let runs = Locked(0)
    func run(set: String, params: JSON, completion: @escaping @Sendable (JSON?) -> Void) {
        runs.update { $0 += 1 }
        completion(result.get())
    }
}

final class FakeProbes: ProbeRunning, @unchecked Sendable {
    let stunCalls = Locked<[(StunServer, Data)]>([])
    let dnsNames = Locked<[String]>([])
    var stunResult: @Sendable (StunServer) -> StunResult = { s in
        StunResult(own: s.own, ok: true, address: "203.0.113.7", port: 50000, family: 4, server: s.host, ms: 21)
    }

    func stun(server: StunServer, transactionId: Data, timeout: TimeInterval, completion: @escaping @Sendable (StunResult) -> Void) {
        stunCalls.update { $0.append((server, transactionId)) }
        completion(stunResult(server))
    }

    func dns(name: String, timeout: TimeInterval, completion: @escaping @Sendable (DnsResult) -> Void) {
        dnsNames.update { $0.append(name) }
        completion(DnsResult(ok: true, ms: 12))
    }

    func dual(host: String, sid: String, timeout: TimeInterval, completion: @escaping @Sendable (Bool?) -> Void) {
        completion(host.hasPrefix("v4"))
    }
}

final class RecordingListener: GeoIPHubListener, @unchecked Sendable {
    let events = Locked<[String]>([])
    let decisions = Locked<[Decision]>([])
    let checks = Locked<[CheckResult]>([])
    let errors = Locked<[SdkError]>([])
    func sessionStarted(_ sessionId: String) { events.update { $0.append("sessionStarted:" + sessionId) } }
    func decisionChanged(_ decision: Decision) {
        decisions.update { $0.append(decision) }
        events.update { $0.append("decision:" + decision.state.rawValue) }
    }
    func blocked(_ decision: Decision) { events.update { $0.append("blocked") } }
    func checkCompleted(_ result: CheckResult) { checks.update { $0.append(result) } }
    func error(_ error: SdkError) { errors.update { $0.append(error) } }
}

final class Harness {
    let clock = Clock()
    let net = FakeNetwork()
    let platform = FakePlatform()
    let attestor = FakeAttestor()
    let motion = FakeMotion()
    let integrity = FakeIntegrity()
    let probes = FakeProbes()
    let store = MemoryStore()
    let defaults: UserDefaults
    let proofKey = SoftwareProofKey()
    var engine: Engine!
    let callbackQueue = DispatchQueue(label: "test.callbacks")

    init(linger: TimeInterval = 30, decisionWait: TimeInterval = 12, configure: ((Harness) -> Void)? = nil) {
        let name = "gh.test." + UUID().uuidString
        defaults = UserDefaults(suiteName: name)!
        configure?(self)
        let net = self.net
        let clock = self.clock
        let deps = Dependencies(
            now: { clock.now() },
            defaults: defaults,
            store: store,
            platform: platform,
            makeTransport: { kind, _, q, _ in FakeTransport(kind: kind, queue: q, hub: net) },
            makeAttestor: { [attestor] _, _ in attestor },
            motion: motion,
            makeIntegrity: { [integrity] in integrity },
            probes: probes,
            makeProofKey: { [proofKey] in proofKey },
            random: { 0 },
            decisionWait: decisionWait,
            linger: linger,
            fpDebounce: 0.05)
        engine = Engine(deps: deps)
        engine.hub.setQueue(callbackQueue)
    }

    func options(_ f: (inout GeoIPHubOptions) -> Void = { _ in }) -> GeoIPHubOptions {
        var o = GeoIPHubOptions()
        o.callbackQueue = callbackQueue
        f(&o)
        return o
    }

    func start(key: String = testKey, _ f: (inout GeoIPHubOptions) -> Void = { _ in }) {
        let o = options(f)
        let e = engine!
        e.q.sync { e.start(appKey: key, options: o) }
    }

    func sync<T>(_ f: (Engine) -> T) -> T {
        let e = engine!
        return e.q.sync { f(e) }
    }

    func waitFor(_ what: String, timeout: TimeInterval = 3, file: StaticString = #filePath, line: UInt = #line, _ cond: () -> Bool) {
        let end = Date().addingTimeInterval(timeout)
        while Date() < end {
            if sync({ _ in cond() }) { return }
            Thread.sleep(forTimeInterval: 0.01)
        }
        XCTFail("timed out waiting for \(what)", file: file, line: line)
    }

    func flush() {
        sync { _ in }
        callbackQueue.sync {}
        sync { _ in }
    }

    func server(_ msgs: JSON...) {
        net.last?.deliver(msgs)
        flush()
    }

    func welcome(sid: String = sampleSid, nonce: String = sampleNonce) {
        waitFor("hello") { !net.sent("hello").isEmpty }
        server(["t": "welcome", "sid": .string(sid), "nonce": .string(nonce), "st": 1795000000100])
    }

    func check(_ action: String, nonce: String? = nil, timeout: TimeInterval? = nil) -> Locked<CheckResult?> {
        let out = Locked<CheckResult?>(nil)
        let e = engine!
        e.q.async { e.check(action: action, nonce: nonce, timeout: timeout) { r in out.set(r) } }
        return out
    }

    func await(_ r: Locked<CheckResult?>, timeout: TimeInterval = 3, file: StaticString = #filePath, line: UInt = #line) -> CheckResult? {
        let end = Date().addingTimeInterval(timeout)
        while Date() < end {
            if let v = r.get() { return v }
            Thread.sleep(forTimeInterval: 0.01)
        }
        XCTFail("check did not complete", file: file, line: line)
        return nil
    }
}

protocol ReflectionEquatable: Equatable {}
extension ReflectionEquatable {
    public static func == (a: Self, b: Self) -> Bool { String(reflecting: a) == String(reflecting: b) }
}
extension ServerMessage: ReflectionEquatable {}
extension ServerDecision: ReflectionEquatable {}
extension ServerVerdict: ReflectionEquatable {}
extension ServerToken: ReflectionEquatable {}
extension ServerError: ReflectionEquatable {}
extension StunServer: ReflectionEquatable {}
