import Foundation
import Security

enum PinResult: String, Sendable {
    case ok
    case mismatch
    case error
    case skipped
}

enum Pins {
    static let builtIn: Set<String> = [
        "hxqRlPTu1bMS/0DITB1SSu0vd4u/8l8TjPgfaAp63Gc=",
        "Vfd95BwDeSQo+NUYxVEEIlvkOlWY2SalKK1lPhzOx78=",
        "QXnt2YHvdHR3tJYmQIr0Paosp6t/nggsEGD4QJZ3Q0g=",
        "mEflZT5enoR1FuXLgYYGqnVEoZvmf9c2bVBpiOjYQ0c=",
        "K87oWBWM9UZfyddvDfoxL+8lpNyoUB2ptGtn0fv6G2Q=",
        "C5+lpZ7tcVwmwQIMcRtPbsQtWLABXhQzejna0wHFr8M=",
        "diGVwiVYbubAI3RW4hB9xU8e/CH2GnkuvVFZE8zmgzI=",
        "0cRTd+vc1hjNFlHcLgLCHXUeWqn80bNDH/bs9qMTSPo=",
        "oyD01TTXvpfBro3QSZc1vIlcMjrdLTiL/M9mLCPX+Zo=",
    ]

    static let pinnedHosts: Set<String> = ["s.geoiphub.com"]
}

final class PinEvaluator: @unchecked Sendable {
    private let extra = Locked<Set<String>>([])
    private let lastResult = Locked<PinResult?>(nil)
    private let passedBuiltIn = Locked(false)

    func setExtraPins(_ pins: [String]) {
        extra.set(Set(pins))
    }

    var result: PinResult? { lastResult.get() }

    var lastPassedBuiltIn: Bool { passedBuiltIn.get() }

    func reset() {
        lastResult.set(nil)
        passedBuiltIn.set(false)
    }

    func evaluate(trust: SecTrust, host: String) -> PinResult {
        guard Pins.pinnedHosts.contains(host.lowercased()) else {
            lastResult.set(.skipped)
            passedBuiltIn.set(false)
            return .skipped
        }
        var cfError: CFError?
        let trusted = SecTrustEvaluateWithError(trust, &cfError)
        let spkis = PinEvaluator.chainSPKIHashes(trust)
        let r: PinResult
        var builtInHit = false
        if spkis.isEmpty {
            r = .error
        } else {
            builtInHit = !spkis.isDisjoint(with: Pins.builtIn)
            let extraHit = !spkis.isDisjoint(with: extra.get())
            r = (builtInHit || extraHit) ? .ok : .mismatch
        }
        let final = (!trusted && r == .ok) ? PinResult.error : r
        lastResult.set(final)
        passedBuiltIn.set(trusted && builtInHit)
        return final
    }

    static func chainSPKIHashes(_ trust: SecTrust) -> Set<String> {
        var out = Set<String>()
        for cert in chain(trust) {
            let der = SecCertificateCopyData(cert) as Data
            if let spki = DER.subjectPublicKeyInfo(fromCertificate: der) {
                out.insert(Crypto.sha256(spki).base64EncodedString())
            }
        }
        return out
    }

    private static func chain(_ trust: SecTrust) -> [SecCertificate] {
        (SecTrustCopyCertificateChain(trust) as? [SecCertificate]) ?? []
    }
}

enum DER {
    struct Node {
        let tag: UInt8
        let start: Int
        let headerLength: Int
        let length: Int
        var end: Int { start + headerLength + length }
        var contentStart: Int { start + headerLength }
    }

    static func read(_ b: [UInt8], at i: Int) -> Node? {
        guard i + 2 <= b.count else { return nil }
        let tag = b[i]
        var len = Int(b[i + 1])
        var header = 2
        if len & 0x80 != 0 {
            let n = len & 0x7f
            guard n >= 1, n <= 4, i + 2 + n <= b.count else { return nil }
            len = 0
            for k in 0..<n { len = (len << 8) | Int(b[i + 2 + k]) }
            header += n
        }
        guard i + header + len <= b.count else { return nil }
        return Node(tag: tag, start: i, headerLength: header, length: len)
    }

    static func subjectPublicKeyInfo(fromCertificate der: Data) -> Data? {
        let b = [UInt8](der)
        guard let cert = read(b, at: 0), cert.tag == 0x30,
              let tbs = read(b, at: cert.contentStart), tbs.tag == 0x30 else { return nil }
        var i = tbs.contentStart
        var index = 0
        while i < tbs.end {
            guard let n = read(b, at: i) else { return nil }
            if index == 0 && n.tag == 0xa0 {
                i = n.end
                continue
            }
            if index == 5 {
                guard n.tag == 0x30 else { return nil }
                return Data(b[n.start..<n.end])
            }
            index += 1
            i = n.end
        }
        return nil
    }
}
