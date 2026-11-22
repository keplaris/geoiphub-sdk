import Foundation

struct Dependencies: @unchecked Sendable {
    var now: @Sendable () -> Date
    var defaults: UserDefaults
    var store: SecureStore
    var platform: Platform
    var makeTransport: (TransportKind, Endpoints, DispatchQueue, PinEvaluator) -> Transport
    var makeAttestor: (AppIdentity, UserDefaults) -> Attesting
    var motion: MotionSampling
    var makeIntegrity: () -> IntegrityRunning
    var probes: ProbeRunning
    var makeProofKey: () -> ProofSigning?
    var random: () -> Double
    var decisionWait: TimeInterval
    var linger: TimeInterval
    var fpDebounce: TimeInterval

    static func production() -> Dependencies {
        let store = KeychainStore()
        let now: @Sendable () -> Date = { Date() }
        return Dependencies(
            now: now,
            defaults: .standard,
            store: store,
            platform: IOSPlatform(store: store, now: now),
            makeTransport: { kind, ep, q, pins in
                switch kind {
                case .webSocket: return WebSocketTransport(url: ep.socket, queue: q, pins: pins)
                case .http: return HTTPBatchTransport(url: ep.batch, queue: q, pins: pins)
                }
            },
            makeAttestor: { app, defaults in Attestor(defaults: defaults, environment: app.aaEnvironment, entitled: app.aaEntitled) },
            motion: MotionSampler(),
            makeIntegrity: { IntegrityBridge() },
            probes: ProbeRunner(),
            makeProofKey: { SecKeyProofKey.loadOrCreate() ?? SoftwareProofKey() },
            random: { Double.random(in: -1...1) },
            decisionWait: 12,
            linger: 30,
            fpDebounce: 1.5)
    }
}

struct SessionState {
    var sid: String
    var nonce: String
    var nonceBytes: Data
    var fpSeq = 0
    var evSent = 0
    var evDropped = 0
    var checks = 0
    var decided = false
    var lockSet: Bool??
}

struct ProbeFacts: Equatable {
    var pin: PinResult?
    var dns: DnsResult?
    var v4: Bool??
    var v6: Bool??

    var json: JSON? {
        var o = JSONObject()
        o.set("pin", pin?.rawValue)
        if let d = dns { o["dns"] = ["ok": .bool(d.ok), "ms": .int(Int64(min(30000, d.ms)))] }
        if let v = v4 { o["v4"] = v.map { JSON.bool($0) } ?? .null }
        if let v = v6 { o["v6"] = v.map { JSON.bool($0) } ?? .null }
        return o.isEmpty ? nil : o.json
    }
}

enum RequestKind {
    case check(action: String, nonce: String?)
    case link
    case inline
}

enum RequestState {
    case waiting
    case preparing
    case sent
}

final class PendingRequest: @unchecked Sendable {
    let id: String
    let kind: RequestKind
    let deadline: Date
    let timeout: TimeInterval
    var state = RequestState.waiting
    var message: JSON?
    var preparedSid: String?
    var sentGeneration = -1
    var notReadyRetried = false
    var timer: DispatchWorkItem?
    var onCheck: (@Sendable (CheckResult) -> Void)?
    var onToken: ((ServerToken?) -> Void)?

    init(id: String, kind: RequestKind, deadline: Date, timeout: TimeInterval) {
        self.id = id
        self.kind = kind
        self.deadline = deadline
        self.timeout = timeout
    }

    var isCheck: Bool {
        if case .check = kind { return true }
        return false
    }
}

struct InlineState: @unchecked Sendable {
    var active: Bool
    var hosts: [String]
    var token: InlineToken?
    var key: ProofSigning?
}
