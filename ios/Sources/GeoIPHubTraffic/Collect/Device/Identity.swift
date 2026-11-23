import Foundation
import Security

protocol SecureStore: AnyObject, Sendable {
    func read(_ account: String) -> Data?
    func write(_ account: String, _ data: Data) -> Bool
    func delete(_ account: String)
    func accessGroupPrefix() -> String?
}

final class KeychainStore: SecureStore, @unchecked Sendable {
    private let service = "com.geoiphub.traffic"

    private func base(_ account: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword,
         kSecAttrService as String: service,
         kSecAttrAccount as String: account]
    }

    func read(_ account: String) -> Data? {
        var q = base(account)
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var out: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess else { return nil }
        return out as? Data
    }

    func write(_ account: String, _ data: Data) -> Bool {
        let q = base(account)
        let attrs: [String: Any] = [kSecValueData as String: data,
                                    kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]
        let s = SecItemUpdate(q as CFDictionary, attrs as CFDictionary)
        if s == errSecSuccess { return true }
        if s == errSecItemNotFound {
            var add = q
            for (k, v) in attrs { add[k] = v }
            return SecItemAdd(add as CFDictionary, nil) == errSecSuccess
        }
        return false
    }

    func delete(_ account: String) {
        SecItemDelete(base(account) as CFDictionary)
    }

    func accessGroupPrefix() -> String? {
        var q = base("iid")
        q[kSecReturnAttributes as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var out: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess,
              let attrs = out as? [String: Any],
              let group = attrs[kSecAttrAccessGroup as String] as? String,
              let dot = group.firstIndex(of: ".") else { return nil }
        return String(group[..<dot])
    }
}

final class MemoryStore: SecureStore, @unchecked Sendable {
    private let items = Locked<[String: Data]>([:])

    func read(_ account: String) -> Data? { items.get()[account] }

    func write(_ account: String, _ data: Data) -> Bool {
        items.update { $0[account] = data }
        return true
    }

    func delete(_ account: String) {
        items.update { $0[account] = nil }
    }

    func accessGroupPrefix() -> String? { nil }
}

struct InstallIdentity: Equatable, Sendable {
    var iid: String
    var created: Bool
    var ageDays: Int
    var restored: Bool
}

enum Identity {
    static let seenKey = "com.geoiphub.traffic.iid.seen"

    static func load(store: SecureStore, defaults: UserDefaults, now: Date) -> InstallIdentity {
        let seen = defaults.bool(forKey: seenKey)
        if let data = store.read("iid"), let json = JSON.parse(data),
           let iid = json["iid"]?.string, Patterns.sid.matches(iid) {
            let c = json["c"]?.int ?? Int64(now.timeIntervalSince1970)
            let age = max(0, min(10000, Int((now.timeIntervalSince1970 - Double(c)) / 86400)))
            if !seen { defaults.set(true, forKey: seenKey) }
            return InstallIdentity(iid: iid, created: false, ageDays: age, restored: !seen)
        }
        let iid = UUID().uuidString.lowercased()
        let payload: JSON = ["iid": .string(iid), "c": .int(Int64(now.timeIntervalSince1970))]
        _ = store.write("iid", payload.data)
        defaults.set(true, forKey: seenKey)
        return InstallIdentity(iid: iid, created: true, ageDays: 0, restored: false)
    }
}
