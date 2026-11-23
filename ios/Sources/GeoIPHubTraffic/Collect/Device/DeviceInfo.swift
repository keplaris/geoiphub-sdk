import Foundation

struct DeviceFacts: Equatable, Sendable {
    var model: String?
    var os: String
    var osVersion: String
}

struct ProvisioningInfo: Equatable, Sendable {
    var present: Bool
    var getTaskAllow: Bool?
    var provisionsAllDevices: Bool
    var team: String?
    var appAttestEnvironment: String?

    static func load(bundle: Bundle = .main) -> ProvisioningInfo {
        guard let url = bundle.url(forResource: "embedded", withExtension: "mobileprovision"),
              let data = try? Data(contentsOf: url, options: [.mappedIfSafe]) else {
            return ProvisioningInfo(present: false, getTaskAllow: nil, provisionsAllDevices: false, team: nil, appAttestEnvironment: nil)
        }
        return parse(data)
    }

    static func parse(_ data: Data) -> ProvisioningInfo {
        var info = ProvisioningInfo(present: true, getTaskAllow: nil, provisionsAllDevices: false, team: nil, appAttestEnvironment: nil)
        guard let start = data.range(of: Data("<?xml".utf8)),
              let end = data.range(of: Data("</plist>".utf8), in: start.lowerBound..<data.endIndex) else { return info }
        let plistData = data.subdata(in: start.lowerBound..<end.upperBound)
        guard let plist = (try? PropertyListSerialization.propertyList(from: plistData, options: [], format: nil)) as? [String: Any] else { return info }
        info.provisionsAllDevices = (plist["ProvisionsAllDevices"] as? Bool) ?? false
        if let teams = plist["TeamIdentifier"] as? [String], let t = teams.first { info.team = t }
        if let ent = plist["Entitlements"] as? [String: Any] {
            info.getTaskAllow = ent["get-task-allow"] as? Bool
            if info.team == nil { info.team = ent["com.apple.developer.team-identifier"] as? String }
            info.appAttestEnvironment = ent["com.apple.developer.devicecheck.appattest-environment"] as? String
        }
        return info
    }
}

enum DeviceInfo {
    static var isSimulator: Bool {
        #if targetEnvironment(simulator)
        return true
        #else
        return false
        #endif
    }

    static func machine() -> String? {
        if isSimulator, let m = ProcessInfo.processInfo.environment["SIMULATOR_MODEL_IDENTIFIER"], !m.isEmpty {
            return String(m.prefix(64))
        }
        var u = utsname()
        guard uname(&u) == 0 else { return nil }
        let s = withUnsafeBytes(of: &u.machine) { raw -> String in
            let bytes = raw.prefix { $0 != 0 }
            return String(decoding: bytes, as: UTF8.self)
        }
        return s.isEmpty ? nil : String(s.prefix(64))
    }

    static func osVersion() -> String {
        let v = ProcessInfo.processInfo.operatingSystemVersion
        let s = v.patchVersion > 0 ? "\(v.majorVersion).\(v.minorVersion).\(v.patchVersion)" : "\(v.majorVersion).\(v.minorVersion)"
        return String(s.prefix(16))
    }

    static func installer(_ p: ProvisioningInfo, receiptName: String?) -> String {
        if isSimulator { return "development" }
        if p.present {
            if p.provisionsAllDevices { return "enterprise" }
            if p.getTaskAllow == true { return "development" }
            return "unknown"
        }
        if receiptName == "sandboxReceipt" { return "testflight" }
        if receiptName == "receipt" { return "app_store" }
        return "unknown"
    }

    static func appIdentity(bundle: Bundle = .main, keychainTeam: String?) -> AppIdentity {
        let info = bundle.infoDictionary ?? [:]
        let rawId = bundle.bundleIdentifier ?? "unknown"
        let bid = Patterns.bundleId.matches(rawId) ? rawId : "unknown"
        let ver = (info["CFBundleShortVersionString"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? "0"
        let build = info["CFBundleVersion"] as? String
        let p = ProvisioningInfo.load(bundle: bundle)
        let receipt = bundle.appStoreReceiptURL?.lastPathComponent
        var team = p.team
        if team == nil, let k = keychainTeam, Patterns.team.matches(k) { team = k }
        var dbg: Bool? = p.getTaskAllow
        if isSimulator { dbg = true } else if !p.present { dbg = false }
        var aaEnv = p.appAttestEnvironment
        if aaEnv == nil, !p.present, !isSimulator { aaEnv = "production" }
        let aaEntitled: Bool? = p.present ? (p.appAttestEnvironment != nil) : nil
        return AppIdentity(bundleId: bid, version: ver, build: build, installer: installer(p, receiptName: receipt),
                           team: team, debuggable: dbg, aaEnvironment: aaEnv, aaEntitled: aaEntitled)
    }
}
