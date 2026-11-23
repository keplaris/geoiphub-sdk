import CFNetwork
import Foundation

struct ProxyFacts: Equatable, Sendable {
    var set: Bool
    var kind: String?
    var cls: String?
    var hostPort: String?
}

struct NetFacts: Equatable, Sendable {
    var satisfied: Bool
    var transports: [String]
    var vpn: Bool?
    var metered: Bool?
    var constrained: Bool?
    var proxy: ProxyFacts?

    static let unknown = NetFacts(satisfied: true, transports: [], vpn: nil, metered: nil, constrained: nil, proxy: nil)
}

enum ProxySettings {
    static let tunnelPrefixes = ["utun", "ipsec", "ppp", "tap", "tun"]

    static func read() -> (proxy: ProxyFacts?, vpn: Bool?) {
        guard let raw = CFNetworkCopySystemProxySettings()?.takeRetainedValue() as? [String: Any] else { return (nil, nil) }
        return (proxy(from: raw), vpn(from: raw))
    }

    static func vpn(from raw: [String: Any]) -> Bool? {
        guard let scoped = raw["__SCOPED__"] as? [String: Any] else { return false }
        return scoped.keys.contains { k in tunnelPrefixes.contains { k.lowercased().hasPrefix($0) } }
    }

    static func proxy(from raw: [String: Any]) -> ProxyFacts {
        func enabled(_ k: String) -> Bool {
            if let n = raw[k] as? NSNumber { return n.boolValue }
            return false
        }
        if enabled("ProxyAutoConfigEnable"), let s = raw["ProxyAutoConfigURLString"] as? String, let u = URL(string: s), let h = u.host {
            let port = u.port ?? ((u.scheme?.lowercased() == "https") ? 443 : 80)
            return ProxyFacts(set: true, kind: "pac", cls: addressClass(h), hostPort: "\(h.lowercased()):\(port)")
        }
        if enabled("ProxyAutoDiscoveryEnable") {
            return ProxyFacts(set: true, kind: "pac", cls: nil, hostPort: nil)
        }
        for (en, host, port) in [("HTTPEnable", "HTTPProxy", "HTTPPort"), ("HTTPSEnable", "HTTPSProxy", "HTTPSPort")] where enabled(en) {
            if let h = raw[host] as? String, !h.isEmpty {
                let p = (raw[port] as? NSNumber)?.intValue ?? 80
                return ProxyFacts(set: true, kind: "http", cls: addressClass(h), hostPort: "\(h.lowercased()):\(p)")
            }
        }
        if enabled("SOCKSEnable"), let h = raw["SOCKSProxy"] as? String, !h.isEmpty {
            let p = (raw["SOCKSPort"] as? NSNumber)?.intValue ?? 1080
            return ProxyFacts(set: true, kind: "socks", cls: addressClass(h), hostPort: "\(h.lowercased()):\(p)")
        }
        return ProxyFacts(set: false, kind: nil, cls: nil, hostPort: nil)
    }

    static func addressClass(_ host: String) -> String {
        let h = host.lowercased().trimmingCharacters(in: CharacterSet(charactersIn: "[]"))
        if h == "localhost" || h.hasSuffix(".localhost") { return "loopback" }
        var v4 = in_addr()
        if inet_pton(AF_INET, h, &v4) == 1 {
            let b = withUnsafeBytes(of: v4.s_addr) { Array($0) }
            if b[0] == 127 { return "loopback" }
            if b[0] == 10 || (b[0] == 172 && (16...31).contains(b[1])) || (b[0] == 192 && b[1] == 168)
                || (b[0] == 169 && b[1] == 254) || (b[0] == 100 && (64...127).contains(b[1])) || b[0] == 0 {
                return "private"
            }
            return "public"
        }
        var v6 = in6_addr()
        if inet_pton(AF_INET6, h, &v6) == 1 {
            let b = withUnsafeBytes(of: v6) { Array($0) }
            if b[0..<15].allSatisfy({ $0 == 0 }) && b[15] == 1 { return "loopback" }
            if (b[0] & 0xfe) == 0xfc || (b[0] == 0xfe && (b[1] & 0xc0) == 0x80) { return "private" }
            if b[0..<10].allSatisfy({ $0 == 0 }) && b[10] == 0xff && b[11] == 0xff {
                if b[12] == 127 { return "loopback" }
                if b[12] == 10 || (b[12] == 192 && b[13] == 168) || (b[12] == 172 && (16...31).contains(b[13])) { return "private" }
            }
            return "public"
        }
        return "name"
    }
}
