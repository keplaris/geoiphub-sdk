import CryptoKit
import Foundation

enum Crypto {
    static func base64url(_ data: Data) -> String {
        data.base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }

    static func base64urlDecode(_ s: String) -> Data? {
        guard s.allSatisfy({ $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-" || $0 == "_") }) else { return nil }
        var t = s.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        let pad = (4 - t.count % 4) % 4
        if pad == 3 { return nil }
        t += String(repeating: "=", count: pad)
        return Data(base64Encoded: t)
    }

    static func sha256(_ data: Data) -> Data {
        Data(SHA256.hash(data: data))
    }

    static func sha256(_ text: String) -> Data {
        sha256(Data(text.utf8))
    }

    static func hmacSHA256(key: String, message: String) -> Data {
        let mac = HMAC<SHA256>.authenticationCode(for: Data(message.utf8), using: SymmetricKey(data: Data(key.utf8)))
        return Data(mac)
    }

    static func keyedHash(appKey: String, _ message: String) -> String {
        base64url(hmacSHA256(key: appKey, message: message))
    }

    static func accountHash(appKey: String, accountId: String) -> String {
        base64url(sha256("gh-acct-v1\n" + appKey + "\n" + accountId))
    }

    static func checkBinding(sid: String, id: String, action: String, nonce: String?, serverNonce: String) -> Data {
        sha256("gh-check-v1\n" + sid + "\n" + id + "\n" + action + "\n" + (nonce ?? "") + "\n" + serverNonce)
    }

    static func randomBytes(_ n: Int) -> Data {
        var bytes = [UInt8](repeating: 0, count: n)
        if SecRandomCopyBytes(kSecRandomDefault, n, &bytes) != errSecSuccess {
            for i in 0..<n { bytes[i] = UInt8.random(in: 0...255) }
        }
        return Data(bytes)
    }

    static func hex(_ data: Data) -> String {
        data.map { String(format: "%02x", $0) }.joined()
    }

    static func jwkThumbprint(x: String, y: String) -> String {
        base64url(sha256("{\"crv\":\"P-256\",\"kty\":\"EC\",\"x\":\"" + x + "\",\"y\":\"" + y + "\"}"))
    }

    static func derSignatureToRaw(_ der: Data, size: Int = 32) -> Data? {
        let b = [UInt8](der)
        var i = 0
        func readLen() -> Int? {
            guard i < b.count else { return nil }
            var len = Int(b[i]); i += 1
            if len & 0x80 != 0 {
                let n = len & 0x7f
                guard n > 0, n <= 2, i + n <= b.count else { return nil }
                len = 0
                for _ in 0..<n { len = (len << 8) | Int(b[i]); i += 1 }
            }
            return len
        }
        guard i < b.count, b[i] == 0x30 else { return nil }
        i += 1
        guard readLen() != nil else { return nil }
        var out = Data()
        for _ in 0..<2 {
            guard i < b.count, b[i] == 0x02 else { return nil }
            i += 1
            guard let len = readLen(), i + len <= b.count else { return nil }
            var part = Array(b[i..<(i + len)])
            i += len
            while part.count > size, part.first == 0 { part.removeFirst() }
            guard part.count <= size else { return nil }
            out.append(Data(repeating: 0, count: size - part.count))
            out.append(contentsOf: part)
        }
        return out
    }
}
