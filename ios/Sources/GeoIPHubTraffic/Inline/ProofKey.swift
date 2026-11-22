import CryptoKit
import Foundation
import Security

protocol ProofSigning: AnyObject, Sendable {
    var publicX: String { get }
    var publicY: String { get }
    func sign(_ message: Data) -> Data?
}

extension ProofSigning {
    var thumbprint: String { Crypto.jwkThumbprint(x: publicX, y: publicY) }

    var jwk: JSON {
        ["kty": "EC", "crv": "P-256", "x": .string(publicX), "y": .string(publicY)]
    }
}

final class SecKeyProofKey: ProofSigning, @unchecked Sendable {
    let publicX: String
    let publicY: String
    let hardware: Bool
    private let key: SecKey

    private init?(key: SecKey, hardware: Bool) {
        guard let pub = SecKeyCopyPublicKey(key),
              let raw = SecKeyCopyExternalRepresentation(pub, nil) as Data?,
              raw.count == 65, raw.first == 0x04 else { return nil }
        self.key = key
        self.hardware = hardware
        publicX = Crypto.base64url(raw.subdata(in: 1..<33))
        publicY = Crypto.base64url(raw.subdata(in: 33..<65))
    }

    static let tag = Data("com.geoiphub.traffic.proof".utf8)

    static func loadOrCreate() -> SecKeyProofKey? {
        if let k = find() { return k }
        if !DeviceInfo.isSimulator, let k = create(secureEnclave: true) { return k }
        return create(secureEnclave: false)
    }

    private static func find() -> SecKeyProofKey? {
        let q: [String: Any] = [kSecClass as String: kSecClassKey,
                                kSecAttrApplicationTag as String: tag,
                                kSecAttrKeyType as String: kSecAttrKeyTypeECSECPrimeRandom,
                                kSecReturnRef as String: true,
                                kSecReturnAttributes as String: true]
        var out: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let attrs = out as? [String: Any],
              let ref = attrs[kSecValueRef as String] else { return nil }
        let key = ref as! SecKey
        let token = attrs[kSecAttrTokenID as String] as? String
        return SecKeyProofKey(key: key, hardware: token == (kSecAttrTokenIDSecureEnclave as String))
    }

    private static func create(secureEnclave: Bool) -> SecKeyProofKey? {
        var flags: SecAccessControlCreateFlags = []
        if secureEnclave { flags = [.privateKeyUsage] }
        guard let access = SecAccessControlCreateWithFlags(nil, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly, flags, nil) else { return nil }
        var priv: [String: Any] = [kSecAttrIsPermanent as String: true,
                                   kSecAttrApplicationTag as String: tag,
                                   kSecAttrAccessControl as String: access]
        if !secureEnclave { priv[kSecAttrIsExtractable as String] = false }
        var attrs: [String: Any] = [kSecAttrKeyType as String: kSecAttrKeyTypeECSECPrimeRandom,
                                    kSecAttrKeySizeInBits as String: 256,
                                    kSecPrivateKeyAttrs as String: priv]
        if secureEnclave { attrs[kSecAttrTokenID as String] = kSecAttrTokenIDSecureEnclave }
        guard let key = SecKeyCreateRandomKey(attrs as CFDictionary, nil) else { return nil }
        return SecKeyProofKey(key: key, hardware: secureEnclave)
    }

    func sign(_ message: Data) -> Data? {
        guard let der = SecKeyCreateSignature(key, .ecdsaSignatureMessageX962SHA256, message as CFData, nil) as Data? else { return nil }
        return Crypto.derSignatureToRaw(der)
    }
}

final class SoftwareProofKey: ProofSigning, @unchecked Sendable {
    let publicX: String
    let publicY: String
    private let key: P256.Signing.PrivateKey

    init(key: P256.Signing.PrivateKey = P256.Signing.PrivateKey()) {
        self.key = key
        let raw = key.publicKey.x963Representation
        publicX = Crypto.base64url(raw.subdata(in: 1..<33))
        publicY = Crypto.base64url(raw.subdata(in: 33..<65))
    }

    func sign(_ message: Data) -> Data? {
        try? key.signature(for: message).rawRepresentation
    }
}

struct InlineToken: Equatable, Sendable {
    var token: String
    var exp: Date
    var iat: Date

    init(token: String, exp: Date, fallbackIat: Date) {
        self.token = token
        self.exp = exp
        var iat = fallbackIat
        let parts = token.split(separator: ".")
        if parts.count == 3, let d = Crypto.base64urlDecode(String(parts[1])), let j = JSON.parse(d), let i = j["iat"]?.int {
            iat = Date(timeIntervalSince1970: TimeInterval(i))
        }
        self.iat = min(iat, exp)
    }

    var refreshAt: Date {
        let life = max(10, exp.timeIntervalSince(iat))
        return iat.addingTimeInterval(life * 0.8)
    }
}

enum InlineSigner {
    static func hostMatches(_ host: String, patterns: [String]) -> Bool {
        let h = host.lowercased().trimmingCharacters(in: CharacterSet(charactersIn: "."))
        guard !h.isEmpty else { return false }
        for raw in patterns {
            let p = raw.lowercased().trimmingCharacters(in: .whitespaces)
            if p.hasPrefix("*.") {
                let suffix = String(p.dropFirst(1))
                if h.hasSuffix(suffix) && h.count > suffix.count { return true }
            } else if p == h {
                return true
            }
        }
        return false
    }

    static func htu(_ url: URL) -> String? {
        guard let c = URLComponents(url: url, resolvingAgainstBaseURL: false), let scheme = c.scheme?.lowercased(), let host = c.host?.lowercased() else { return nil }
        var hostPart = host.contains(":") && !host.hasPrefix("[") ? "[\(host)]" : host
        if let port = c.port {
            let def = (scheme == "https" && port == 443) || (scheme == "http" && port == 80)
            if !def { hostPart += ":\(port)" }
        }
        var path = c.percentEncodedPath
        if path.isEmpty { path = "/" }
        return "\(scheme)://\(hostPart)\(path)"
    }

    static func proof(token: String, method: String, url: URL, key: ProofSigning, now: Date, jti: String) -> String? {
        guard let htu = htu(url) else { return nil }
        let header: JSON = ["alg": "ES256", "typ": "gh-proof+jwt", "jwk": key.jwk]
        let claims: JSON = ["htm": .string(method.uppercased()), "htu": .string(htu), "iat": .int(Int64(now.timeIntervalSince1970)),
                            "jti": .string(jti), "ath": .string(Crypto.base64url(Crypto.sha256(token)))]
        let input = Crypto.base64url(header.data) + "." + Crypto.base64url(claims.data)
        guard let sig = key.sign(Data(input.utf8)), sig.count == 64 else { return nil }
        return input + "." + Crypto.base64url(sig)
    }
}
