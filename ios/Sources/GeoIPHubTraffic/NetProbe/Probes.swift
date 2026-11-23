import Foundation
import Network

struct StunResult: Equatable, Sendable {
    var own: Bool
    var ok: Bool
    var address: String?
    var port: Int?
    var family: Int?
    var server: String?
    var ms: Int?
    var error: String?
}

struct DnsResult: Equatable, Sendable {
    var ok: Bool
    var ms: Int
}

enum Stun {
    static let magic: UInt32 = 0x2112A442

    static func request(transactionId: Data) -> Data {
        var d = Data([0x00, 0x01, 0x00, 0x00, 0x21, 0x12, 0xA4, 0x42])
        d.append(transactionId.prefix(12))
        if transactionId.count < 12 { d.append(Data(repeating: 0, count: 12 - transactionId.count)) }
        return d
    }

    static func parse(response: Data, transactionId: Data) -> (address: String, port: Int, family: Int)? {
        let b = [UInt8](response)
        guard b.count >= 20, b[0] == 0x01, b[1] == 0x01 else { return nil }
        guard b[4] == 0x21, b[5] == 0x12, b[6] == 0xA4, b[7] == 0x42 else { return nil }
        guard Array(b[8..<20]) == Array(transactionId.prefix(12)) else { return nil }
        let len = Int(b[2]) << 8 | Int(b[3])
        guard 20 + len <= b.count else { return nil }
        var i = 20
        var mapped: (String, Int, Int)?
        while i + 4 <= 20 + len {
            let type = Int(b[i]) << 8 | Int(b[i + 1])
            let alen = Int(b[i + 2]) << 8 | Int(b[i + 3])
            let v = i + 4
            guard v + alen <= b.count else { return nil }
            if (type == 0x0020 || type == 0x0001), alen >= 8 {
                let xor = type == 0x0020
                let fam = b[v + 1]
                var port = Int(b[v + 2]) << 8 | Int(b[v + 3])
                if xor { port ^= 0x2112 }
                if fam == 0x01 {
                    var a = Array(b[(v + 4)..<(v + 8)])
                    if xor { for k in 0..<4 { a[k] ^= [0x21, 0x12, 0xA4, 0x42][k] } }
                    let s = a.map(String.init).joined(separator: ".")
                    if xor || mapped == nil { mapped = (s, port, 4) }
                } else if fam == 0x02, alen >= 20 {
                    var a = Array(b[(v + 4)..<(v + 20)])
                    if xor {
                        let mask = [0x21, 0x12, 0xA4, 0x42] + Array(b[8..<20])
                        for k in 0..<16 { a[k] ^= mask[k] }
                    }
                    if let s = ipv6String(a), xor || mapped == nil { mapped = (s, port, 6) }
                }
            }
            i = v + ((alen + 3) & ~3)
        }
        guard let m = mapped, m.1 >= 1, m.1 <= 65535 else { return nil }
        return m
    }

    static func ipv6String(_ bytes: [UInt8]) -> String? {
        guard bytes.count == 16 else { return nil }
        var addr = in6_addr()
        withUnsafeMutableBytes(of: &addr) { raw in
            for i in 0..<16 { raw[i] = bytes[i] }
        }
        var buf = [CChar](repeating: 0, count: Int(INET6_ADDRSTRLEN))
        guard inet_ntop(AF_INET6, &addr, &buf, socklen_t(buf.count)) != nil else { return nil }
        return String(decoding: buf.prefix { $0 != 0 }.map { UInt8(bitPattern: $0) }, as: UTF8.self)
    }
}

protocol ProbeRunning: AnyObject, Sendable {
    func stun(server: StunServer, transactionId: Data, timeout: TimeInterval, completion: @escaping @Sendable (StunResult) -> Void)
    func dns(name: String, timeout: TimeInterval, completion: @escaping @Sendable (DnsResult) -> Void)
    func dual(host: String, sid: String, timeout: TimeInterval, completion: @escaping @Sendable (Bool?) -> Void)
}

final class ProbeRunner: ProbeRunning, @unchecked Sendable {
    private let queue = DispatchQueue(label: "com.geoiphub.traffic.probe", qos: .utility)

    func stun(server: StunServer, transactionId: Data, timeout: TimeInterval, completion: @escaping @Sendable (StunResult) -> Void) {
        guard let port = NWEndpoint.Port(rawValue: UInt16(server.port)) else {
            completion(StunResult(own: server.own, ok: false, server: server.host, error: "other"))
            return
        }
        let params = NWParameters.udp
        params.prohibitedInterfaceTypes = [.loopback]
        let conn = NWConnection(host: NWEndpoint.Host(server.host), port: port, using: params)
        let start = DispatchTime.now()
        let once = Once()
        let elapsed: @Sendable () -> Int = { Int((DispatchTime.now().uptimeNanoseconds - start.uptimeNanoseconds) / 1_000_000) }
        let finish: @Sendable (StunResult) -> Void = { r in
            guard once.run() else { return }
            conn.cancel()
            completion(r)
        }
        conn.stateUpdateHandler = { state in
            switch state {
            case .ready:
                conn.send(content: Stun.request(transactionId: transactionId), completion: .contentProcessed { err in
                    if err != nil { finish(StunResult(own: server.own, ok: false, server: server.host, ms: elapsed(), error: "blocked")) }
                })
                conn.receiveMessage { data, _, _, err in
                    let ms = min(30000, elapsed())
                    guard err == nil, let data else {
                        finish(StunResult(own: server.own, ok: false, server: server.host, ms: ms, error: "blocked"))
                        return
                    }
                    if let m = Stun.parse(response: data, transactionId: transactionId) {
                        finish(StunResult(own: server.own, ok: true, address: m.address, port: m.port, family: m.family, server: server.host, ms: ms))
                    } else {
                        finish(StunResult(own: server.own, ok: false, server: server.host, ms: ms, error: "parse"))
                    }
                }
            case .waiting:
                finish(StunResult(own: server.own, ok: false, server: server.host, ms: elapsed(), error: "no_network"))
            case .failed:
                finish(StunResult(own: server.own, ok: false, server: server.host, ms: elapsed(), error: "blocked"))
            default:
                break
            }
        }
        conn.start(queue: queue)
        queue.asyncAfter(deadline: .now() + timeout) {
            finish(StunResult(own: server.own, ok: false, server: server.host, ms: min(30000, elapsed()), error: "timeout"))
        }
    }

    func dns(name: String, timeout: TimeInterval, completion: @escaping @Sendable (DnsResult) -> Void) {
        let once = Once()
        let start = DispatchTime.now()
        let elapsed: @Sendable () -> Int = { min(30000, Int((DispatchTime.now().uptimeNanoseconds - start.uptimeNanoseconds) / 1_000_000)) }
        Thread.detachNewThread {
            var hints = addrinfo()
            hints.ai_family = AF_UNSPEC
            hints.ai_socktype = SOCK_STREAM
            var res: UnsafeMutablePointer<addrinfo>?
            let rc = getaddrinfo(name, nil, &hints, &res)
            let ok = rc == 0 && res != nil
            if let res { freeaddrinfo(res) }
            let ms = elapsed()
            if once.run() { completion(DnsResult(ok: ok, ms: ms)) }
        }
        queue.asyncAfter(deadline: .now() + timeout) {
            if once.run() { completion(DnsResult(ok: false, ms: elapsed())) }
        }
    }

    func dual(host: String, sid: String, timeout: TimeInterval, completion: @escaping @Sendable (Bool?) -> Void) {
        var c = URLComponents()
        c.scheme = "https"
        c.host = host
        c.path = "/v1/p"
        c.queryItems = [URLQueryItem(name: "sid", value: sid)]
        guard let url = c.url else {
            completion(nil)
            return
        }
        let cfg = URLSessionConfiguration.ephemeral
        cfg.timeoutIntervalForRequest = timeout
        cfg.timeoutIntervalForResource = timeout
        cfg.httpShouldSetCookies = false
        cfg.urlCache = nil
        cfg.waitsForConnectivity = false
        let s = URLSession(configuration: cfg)
        var req = URLRequest(url: url)
        req.httpMethod = "GET"
        req.cachePolicy = .reloadIgnoringLocalCacheData
        s.dataTask(with: req) { _, resp, err in
            s.finishTasksAndInvalidate()
            if err != nil {
                completion(false)
                return
            }
            completion((resp as? HTTPURLResponse)?.statusCode == 204)
        }.resume()
    }
}
