import Foundation

public enum Collection: String, Sendable, CaseIterable {
    case full
    case strict
}

public enum LogLevel: String, Sendable, CaseIterable {
    case none
    case error
    case warn
    case info
    case debug
}

public enum Module: String, Sendable, CaseIterable {
    case scam
    case input
    case motion
    case networkProbes
    case attestation
    case touchBehaviour
    case hostLocation
}

public enum MotionOnCheck: String, Sendable, CaseIterable {
    case sensitive
    case always
    case never
}

public enum Action: String, Sendable {
    case allow
    case block
}

public enum Verdict: String, Sendable {
    case allow
    case challenge
    case block
}

public enum Mode: String, Sendable {
    case monitor
    case enforce
}

public enum ScamRisk: String, Sendable {
    case none
    case elevated
    case high
}

public enum DecisionState: String, Sendable {
    case pending
    case allow
    case block
}

public enum ErrorCode: String, Sendable, CaseIterable {
    case notStarted = "not_started"
    case invalidArgument = "invalid_argument"
    case consentRequired = "consent_required"
    case disabled
    case badKey = "bad_key"
    case offline
    case timeout
    case network
    case rateLimited = "rate_limited"
    case checkLimit = "check_limit"
    case unavailable
    case `protocol`
    case unsupportedPlatform = "unsupported_platform"
    case `internal`

    public var retryable: Bool {
        switch self {
        case .offline, .timeout, .network, .rateLimited, .unavailable: return true
        default: return false
        }
    }
}

public struct SdkError: Error, Sendable, Equatable {
    public let code: ErrorCode
    public let message: String
    public let retryable: Bool

    public init(code: ErrorCode, message: String) {
        self.code = code
        self.message = message
        self.retryable = code.retryable
    }
}

public struct Decision: Sendable, Equatable {
    public let state: DecisionState
    public let enforced: Bool
    public let decided: Action?
    public let mode: Mode
    public let verdict: Verdict?
    public let failOpen: Bool
    public let error: SdkError?

    public init(state: DecisionState, enforced: Bool, decided: Action?, mode: Mode, verdict: Verdict?, failOpen: Bool, error: SdkError?) {
        self.state = state
        self.enforced = enforced
        self.decided = decided
        self.mode = mode
        self.verdict = verdict
        self.failOpen = failOpen
        self.error = error
    }

    static func pending(mode: Mode) -> Decision {
        Decision(state: .pending, enforced: false, decided: nil, mode: mode, verdict: nil, failOpen: false, error: nil)
    }

    static func failedOpen(_ error: SdkError, mode: Mode) -> Decision {
        Decision(state: .allow, enforced: false, decided: nil, mode: mode, verdict: nil, failOpen: true, error: error)
    }
}

public struct CheckResult: Sendable, Equatable {
    public let action: Action
    public let decided: Action?
    public let verdict: Verdict?
    public let mode: Mode
    public let score: Int?
    public let scamRisk: ScamRisk
    public let agent: String
    public let reasons: [String]
    public let token: String?
    public let tokenExpiresAt: Date?
    public let sessionId: String?
    public let failOpen: Bool
    public let error: SdkError?

    public init(action: Action, decided: Action?, verdict: Verdict?, mode: Mode, score: Int?, scamRisk: ScamRisk,
                agent: String, reasons: [String], token: String?, tokenExpiresAt: Date?, sessionId: String?,
                failOpen: Bool, error: SdkError?) {
        self.action = action
        self.decided = decided
        self.verdict = verdict
        self.mode = mode
        self.score = score
        self.scamRisk = scamRisk
        self.agent = agent
        self.reasons = reasons
        self.token = token
        self.tokenExpiresAt = tokenExpiresAt
        self.sessionId = sessionId
        self.failOpen = failOpen
        self.error = error
    }

    static func failedOpen(_ error: SdkError, mode: Mode, sessionId: String?) -> CheckResult {
        CheckResult(action: .allow, decided: nil, verdict: nil, mode: mode, score: nil, scamRisk: .none, agent: "none",
                    reasons: [], token: nil, tokenExpiresAt: nil, sessionId: sessionId, failOpen: true, error: error)
    }
}

public struct BlockScreenText: Sendable, Equatable {
    public var title: String
    public var message: String

    public init(title: String, message: String) {
        self.title = title
        self.message = message
    }
}

public struct InlineOptions: Sendable, Equatable {
    public var hosts: [String]

    public init(hosts: [String]) {
        self.hosts = hosts
    }
}

public struct Modules: Sendable, Equatable {
    public var scam = true
    public var input = true
    public var motion = true
    public var networkProbes = true
    public var attestation = true
    public var touchBehaviour = false
    public var hostLocation = false

    public init() {}

    public subscript(module: Module) -> Bool {
        get {
            switch module {
            case .scam: return scam
            case .input: return input
            case .motion: return motion
            case .networkProbes: return networkProbes
            case .attestation: return attestation
            case .touchBehaviour: return touchBehaviour
            case .hostLocation: return hostLocation
            }
        }
        set {
            switch module {
            case .scam: scam = newValue
            case .input: input = newValue
            case .motion: motion = newValue
            case .networkProbes: networkProbes = newValue
            case .attestation: attestation = newValue
            case .touchBehaviour: touchBehaviour = newValue
            case .hostLocation: hostLocation = newValue
            }
        }
    }
}

public struct GeoIPHubOptions: Sendable {
    public var collection: Collection = .full
    public var consentRequired = false
    public var childDirected = false
    public var monitorOnly = false
    public var blockScreen = false
    public var blockScreenText: BlockScreenText? = nil
    public var modules = Modules()
    public var inline: InlineOptions? = nil
    public var checkTimeout: TimeInterval = 2.5
    public var motionOnCheck: MotionOnCheck = .sensitive
    public var logLevel: LogLevel = .warn
    public var endpoint: URL? = nil
    public var callbackQueue: DispatchQueue = .main

    public init() {}

    var clampedCheckTimeout: TimeInterval {
        Self.clampTimeout(checkTimeout)
    }

    static func clampTimeout(_ t: TimeInterval) -> TimeInterval {
        guard t.isFinite else { return 2.5 }
        return min(10, max(0.5, t))
    }
}
