import Foundation

struct AppIdentity: Sendable, Equatable {
    var bundleId: String
    var version: String
    var build: String?
    var installer: String?
    var team: String?
    var debuggable: Bool?
    var aaEnvironment: String?
    var aaEntitled: Bool?
}

struct WrapperInfo: Sendable, Equatable {
    var name: String
    var version: String

    static let names: Set<String> = ["react-native", "expo", "flutter", "capacitor", "kmp", "unity"]

    var valid: Bool {
        WrapperInfo.names.contains(name) && Patterns.semver.matches(version)
    }
}

struct HelloInput {
    var appKey: String
    var sid: String?
    var clientTimeMs: Int64
    var tzOffsetMin: Int
    var mode: Collection
    var child: Bool
    var cfgVersion: Int
    var app: AppIdentity
    var sdkVersion: String
    var wrapper: WrapperInfo?
    var integrityVersion: String?
}

enum Patterns {
    static let appKey = Regex("^ak_(test_)?[A-Za-z0-9_-]{24}$")
    static let action = Regex("^[a-z0-9][a-z0-9_]{0,31}$")
    static let nonce = Regex("^[A-Za-z0-9._~:+/=-]{1,64}$")
    static let sid = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
    static let serverNonce = Regex("^[A-Za-z0-9_-]{22}$")
    static let reqId = Regex("^[A-Za-z0-9_-]{1,32}$")
    static let semver = Regex("^[0-9]{1,4}\\.[0-9]{1,4}\\.[0-9]{1,6}(-[0-9A-Za-z.-]{1,32})?$")
    static let bundleId = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,254}$")
    static let team = Regex("^[A-Z0-9]{10}$")
    static let jws = Regex("^[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+$")
    static let reason = Regex("^[a-z][a-z0-9_]{1,47}$")
    static let agent = Regex("^(none|undeclared|declared:[a-z0-9][a-z0-9.-]{0,62})$")
    static let host = Regex("^(?=.{1,253}$)[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)*$")
    static let probeSet = Regex("^[a-z0-9]{1,16}$")
    static let marker = Regex("^[a-z]{1,4}[0-9]{1,3}$")
    static let pin = Regex("^[A-Za-z0-9+/]{43}=$")
}

struct Regex: @unchecked Sendable {
    private let re: NSRegularExpression?

    init(_ pattern: String) {
        re = try? NSRegularExpression(pattern: pattern)
    }

    func matches(_ s: String) -> Bool {
        guard let re else { return false }
        let r = NSRange(s.startIndex..<s.endIndex, in: s)
        guard let m = re.firstMatch(in: s, options: [.anchored], range: r) else { return false }
        return m.range == r
    }
}

enum Wire {
    static let protocolMinor = 0

    static func hello(_ h: HelloInput) -> JSON {
        var app = JSONObject()
        app.set("platform", "ios")
        app.set("id", h.app.bundleId)
        app.set("ver", String(h.app.version.prefix(32)))
        if let b = h.app.build, !b.isEmpty { app.set("build", String(b.prefix(32))) }
        app.set("sdk", h.sdkVersion)
        if let w = h.wrapper, w.valid { app["wrap"] = ["n": .string(w.name), "v": .string(w.version)] }
        if let i = h.app.installer { app.set("installer", i) }
        if let t = h.app.team, Patterns.team.matches(t) { app.set("team", t) }
        if let d = h.app.debuggable { app.set("dbg", d) }
        if let iv = h.integrityVersion, Patterns.semver.matches(iv) { app.set("integrity", iv) }
        var o = JSONObject()
        o.set("t", "hello")
        o.set("v", 1)
        o.set("pv", protocolMinor)
        o.set("sk", h.appKey)
        if let sid = h.sid { o.set("sid", sid) }
        o.set("ct", h.clientTimeMs)
        o.set("tzo", max(-1440, min(1440, h.tzOffsetMin)))
        o.set("mode", h.mode.rawValue)
        if h.child { o.set("child", true) }
        o.set("cfgv", max(0, h.cfgVersion))
        o["app"] = app.json
        return o.json
    }

    static func pong(n: Int64, clientTimeMs: Int64) -> JSON {
        ["t": "pong", "n": .int(n), "ct": .int(clientTimeMs)]
    }

    static func fp(app: JSON) -> JSON {
        ["t": "fp", "d": ["app": app]]
    }

    static func ev(kind: String, atMs: Int64, detail: JSON? = nil) -> JSON {
        var o = JSONObject()
        o.set("t", "ev")
        o.set("k", kind)
        o.set("at", atMs)
        o.set("d", detail)
        return o.json
    }

    static func account(hash: String?) -> JSON {
        ["t": "account", "h": hash.map { JSON.string($0) } ?? .null]
    }

    static func link(id: String) -> JSON {
        ["t": "link", "id": .string(id)]
    }

    static func inline(id: String, jkt: String) -> JSON {
        ["t": "inline", "id": .string(id), "jkt": .string(jkt)]
    }

    static func check(id: String, action: String, nonce: String?, acct: String?, jkt: String?, motion: JSON?, fields: JSON?, att: JSON?) -> JSON {
        var o = JSONObject()
        o.set("t", "check")
        o.set("id", id)
        o.set("action", action)
        o.set("nonce", nonce)
        o.set("acct", acct)
        o.set("jkt", jkt)
        o.set("motion", motion)
        o.set("fields", fields)
        if let att, let obj = att.object, !obj.isEmpty { o["att"] = att }
        return o.json
    }

    static func poll(ids: [String], waitMs: Int, clientTimeMs: Int64) -> JSON {
        var o = JSONObject()
        o.set("t", "poll")
        if !ids.isEmpty { o["ids"] = .array(ids.map { .string($0) }) }
        o.set("w", max(0, min(2000, waitMs)))
        o.set("ct", clientTimeMs)
        return o.json
    }

    static func udp(_ r: StunResult) -> JSON {
        var o = JSONObject()
        o.set("t", "udp")
        o.set("via", r.own ? "own" : "public")
        o.set("ok", r.ok)
        if r.ok {
            o.set("addr", r.address)
            o.set("port", r.port)
            o.set("fam", r.family)
            o.set("ms", r.ms)
        } else {
            o.set("err", r.error ?? "other")
            o.set("ms", r.ms)
        }
        if let h = r.server, Patterns.host.matches(h) { o.set("srv", h) }
        return o.json
    }

    static func batch(sid: String?, msgs: [JSON]) -> JSON {
        var o = JSONObject()
        o.set("sid", sid)
        o["msgs"] = .array(msgs)
        return o.json
    }
}

struct ServerDecision: Equatable {
    var applied: Action
    var decided: Action?
    var mode: Mode?
    var verdict: Verdict?
}

struct ServerVerdict: Equatable {
    var id: String
    var applied: Action
    var decided: Action
    var mode: Mode
    var verdict: Verdict
    var score: Int?
    var scamRisk: ScamRisk
    var agent: String
    var reasons: [String]
    var token: String
    var exp: Int64
}

struct ServerToken: Equatable {
    var id: String
    var token: String
    var exp: Int64
}

enum ServerErrorCode: String {
    case badWebsite = "bad_website"
    case rateLimited = "rate_limited"
    case tooLarge = "too_large"
    case badMessage = "bad_message"
    case unavailable
    case checkLimit = "check_limit"
    case notReady = "not_ready"
    case disabled
    case unknown
}

struct ServerError: Equatable {
    var code: ServerErrorCode
    var id: String?
    var retryMs: Int64?
}

enum ServerMessage: Equatable {
    case welcome(sid: String, nonce: String, serverTimeMs: Int64)
    case ping(n: Int64, serverTimeMs: Int64?)
    case cfg(RemoteConfig)
    case decision(ServerDecision)
    case verdict(ServerVerdict)
    case link(ServerToken)
    case inline(ServerToken)
    case err(ServerError)
    case unknown

    static func parse(_ json: JSON) -> ServerMessage {
        guard let t = json["t"]?.string else { return .unknown }
        switch t {
        case "welcome":
            guard let sid = json["sid"]?.string, Patterns.sid.matches(sid),
                  let nonce = json["nonce"]?.string, Patterns.serverNonce.matches(nonce) else { return .unknown }
            return .welcome(sid: sid, nonce: nonce, serverTimeMs: json["st"]?.int ?? 0)
        case "ping":
            guard let n = json["n"]?.int, n >= 0 else { return .unknown }
            return .ping(n: n, serverTimeMs: json["st"]?.int)
        case "cfg":
            guard let c = RemoteConfig.parse(json) else { return .unknown }
            return .cfg(c)
        case "decision":
            let applied = Action(rawValue: json["a"]?.string ?? "") ?? .allow
            let decided = json["da"]?.string.map { Action(rawValue: $0) ?? .allow }
            let mode = json["m"]?.string.flatMap { Mode(rawValue: $0) }
            let verdict = json["v"]?.string.map { Verdict(rawValue: $0) ?? .allow }
            return .decision(ServerDecision(applied: applied, decided: decided, mode: mode, verdict: verdict))
        case "verdict":
            guard let id = json["id"]?.string, let token = json["token"]?.string, Patterns.jws.matches(token) else { return .unknown }
            let reasons = (json["r"]?.array ?? []).compactMap { $0.string }.filter { Patterns.reason.matches($0) }
            let agent = json["ag"]?.string.flatMap { Patterns.agent.matches($0) ? $0 : nil } ?? "none"
            var score: Int?
            if let s = json["s"]?.int, s >= 0, s <= 100 { score = Int(s) }
            return .verdict(ServerVerdict(
                id: id,
                applied: Action(rawValue: json["a"]?.string ?? "") ?? .allow,
                decided: Action(rawValue: json["da"]?.string ?? "") ?? .allow,
                mode: Mode(rawValue: json["m"]?.string ?? "") ?? .monitor,
                verdict: Verdict(rawValue: json["v"]?.string ?? "") ?? .allow,
                score: score,
                scamRisk: ScamRisk(rawValue: json["sr"]?.string ?? "") ?? .none,
                agent: agent,
                reasons: Array(reasons.prefix(5)),
                token: token,
                exp: json["exp"]?.int ?? 0))
        case "link", "inline":
            guard let id = json["id"]?.string, let token = json["token"]?.string, Patterns.jws.matches(token) else { return .unknown }
            let tok = ServerToken(id: id, token: token, exp: json["exp"]?.int ?? 0)
            return t == "link" ? .link(tok) : .inline(tok)
        case "err":
            let code = ServerErrorCode(rawValue: json["code"]?.string ?? "") ?? .unknown
            return .err(ServerError(code: code, id: json["id"]?.string, retryMs: json["retry_ms"]?.int))
        default:
            return .unknown
        }
    }
}
