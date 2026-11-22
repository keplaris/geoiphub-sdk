import Foundation

struct StunServer: Equatable, Sendable {
    var host: String
    var port: Int
    var own: Bool
}

struct RemoteConfig: Equatable, Sendable {
    var version: Int
    var ttl: TimeInterval
    var enforcement: Mode
    var kill: Bool
    var off: Set<String>
    var probeSet: String?
    var probeParams: JSON
    var stun: [StunServer]
    var dnsZone: String?
    var dualV4: String?
    var dualV6: String?
    var pins: [String]
    var maxChecks: Int?
    var maxEvents: Int?
    var checkTimeoutMs: Int?
    var bgSessionS: Int?
    var raw: JSON

    static let knownOff: Set<String> = ["scam", "input", "touch", "motion", "net_probe", "attest", "a11y", "ra_q", "loc", "integrity", "ev", "udp", "inline", "link"]

    static func parse(_ json: JSON) -> RemoteConfig? {
        guard json["t"]?.string == "cfg", let ver = json["ver"]?.int, ver >= 1 else { return nil }
        let ttl = max(60, min(2_592_000, json["ttl_s"]?.int ?? 86400))
        var c = RemoteConfig(
            version: Int(min(ver, Int64(Int32.max))),
            ttl: TimeInterval(ttl),
            enforcement: Mode(rawValue: json["enf"]?.string ?? "") ?? .monitor,
            kill: json["kill"]?.bool ?? false,
            off: Set((json["off"]?.array ?? []).compactMap { $0.string }.filter { knownOff.contains($0) }),
            probeSet: nil,
            probeParams: .object([:]),
            stun: [],
            dnsZone: nil,
            dualV4: nil,
            dualV6: nil,
            pins: [],
            maxChecks: nil,
            maxEvents: nil,
            checkTimeoutMs: nil,
            bgSessionS: nil,
            raw: json)
        if let p = json["probes"], let set = p["set"]?.string, Patterns.probeSet.matches(set) {
            c.probeSet = set
            if let params = p["p"]?.object {
                var clean: [String: JSON] = [:]
                for (k, v) in params.prefix(32) {
                    switch v {
                    case .string(let s) where s.count <= 256: clean[k] = v
                    case .int, .double, .bool: clean[k] = v
                    default: continue
                    }
                }
                c.probeParams = .object(clean)
            }
        }
        for s in (json["stun"]?.array ?? []).prefix(4) {
            guard let h = s["h"]?.string, Patterns.host.matches(h), let p = s["p"]?.int, p >= 1, p <= 65535 else { continue }
            c.stun.append(StunServer(host: h, port: Int(p), own: s["own"]?.bool ?? false))
        }
        if let z = json["dns"]?["zone"]?.string, Patterns.host.matches(z) { c.dnsZone = z }
        if let d = json["dual"], let v4 = d["v4"]?.string, let v6 = d["v6"]?.string, Patterns.host.matches(v4), Patterns.host.matches(v6) {
            c.dualV4 = v4
            c.dualV6 = v6
        }
        c.pins = (json["pins"]?.array ?? []).compactMap { $0.string }.filter { Patterns.pin.matches($0) }
        if let l = json["limits"] {
            if let v = l["checks"]?.int, v >= 0, v <= 100 { c.maxChecks = Int(v) }
            if let v = l["ev"]?.int, v >= 0, v <= 200 { c.maxEvents = Int(v) }
            if let v = l["check_timeout_ms"]?.int, v >= 500, v <= 10000 { c.checkTimeoutMs = Int(v) }
            if let v = l["bg_session_s"]?.int, v >= 60, v <= 86400 { c.bgSessionS = Int(v) }
        }
        return c
    }

    func isOff(_ name: String) -> Bool {
        off.contains(name)
    }
}

final class ConfigStore: @unchecked Sendable {
    private let defaults: UserDefaults
    private let prefix = "com.geoiphub.traffic.cfg."

    init(defaults: UserDefaults) {
        self.defaults = defaults
    }

    private func key(_ appKey: String) -> String {
        prefix + Crypto.base64url(Crypto.sha256(appKey)).prefix(16)
    }

    func load(appKey: String) -> (RemoteConfig, Date)? {
        guard let d = defaults.dictionary(forKey: key(appKey)),
              let text = d["json"] as? String,
              let at = d["at"] as? Double,
              let json = JSON.parse(text),
              let c = RemoteConfig.parse(json) else { return nil }
        return (c, Date(timeIntervalSince1970: at))
    }

    func save(_ c: RemoteConfig, appKey: String, at: Date) {
        defaults.set(["json": c.raw.encoded(), "at": at.timeIntervalSince1970], forKey: key(appKey))
    }

    func loadValue(_ name: String) -> String? {
        defaults.string(forKey: prefix + name)
    }

    func saveValue(_ name: String, _ value: String?) {
        if let value { defaults.set(value, forKey: prefix + name) } else { defaults.removeObject(forKey: prefix + name) }
    }
}
