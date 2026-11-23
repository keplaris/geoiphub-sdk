import Foundation

@objc public final class GHTraffic: NSObject {
    private final class ListenerToken: NSObject {
        let subscription: Subscription
        init(_ s: Subscription) { subscription = s }
    }

    private final class BlockListener: GeoIPHubListener, @unchecked Sendable {
        let block: (String, [String: Any]) -> Void
        init(_ block: @escaping (String, [String: Any]) -> Void) { self.block = block }
        func sessionStarted(_ sessionId: String) { block("sessionStarted", ["sessionId": sessionId]) }
        func decisionChanged(_ decision: Decision) { block("decision", GHTraffic.dict(decision)) }
        func blocked(_ decision: Decision) { block("blocked", GHTraffic.dict(decision)) }
        func checkCompleted(_ result: CheckResult) { block("checkCompleted", GHTraffic.dict(result)) }
        func error(_ error: SdkError) { block("error", GHTraffic.dict(error)) }
    }

    @objc public static func start(appKey: String, options: [String: Any]) {
        GeoIPHub.start(appKey: appKey, options: parseOptions(options))
    }

    @objc public static func stop() {
        GeoIPHub.stop()
    }

    @objc public static func setWrapper(name: String, version: String) {
        GeoIPHub.setWrapper(name: name, version: version)
    }

    @objc public static func decision() -> [String: Any] {
        dict(GeoIPHub.decision)
    }

    @objc public static func sessionId() -> String? {
        GeoIPHub.sessionId
    }

    @objc public static func check(action: String, nonce: String?, timeoutMs: Int, completion: @escaping ([String: Any]) -> Void) {
        let timeout: TimeInterval? = timeoutMs > 0 ? TimeInterval(timeoutMs) / 1000 : nil
        let box = UncheckedBox(completion)
        GeoIPHub.check(action, nonce: nonce, timeout: timeout) { r in
            box.value(dict(r))
        }
    }

    @objc public static func identify(accountId: String?) {
        GeoIPHub.identify(accountId)
    }

    @objc public static func setConsent(_ granted: Bool) {
        GeoIPHub.setConsent(granted)
    }

    @objc public static func setModuleEnabled(_ module: String, enabled: Bool) {
        guard let m = Module(rawValue: module) else { return }
        GeoIPHub.setModuleEnabled(m, enabled)
    }

    @objc public static func setLocation(_ location: [String: Any]?) {
        let l = location.flatMap { parseLocation($0) }
        let e = GeoIPHub.shared
        e.q.async { e.setLocation(l) }
    }

    @objc public static func headers(url: String, method: String) -> [String: String] {
        guard let u = URL(string: url) else { return [:] }
        return GeoIPHub.headers(url: u, method: method)
    }

    @objc public static func linkToken(completion: @escaping (String?) -> Void) {
        let box = UncheckedBox(completion)
        GeoIPHub.linkToken { t in box.value(t) }
    }

    @objc public static func showBlockScreen() {
        GeoIPHub.showBlockScreen()
    }

    @objc public static func addListener(_ block: @escaping (String, [String: Any]) -> Void) -> NSObject {
        ListenerToken(GeoIPHub.addListener(BlockListener(block)))
    }

    @objc public static func removeListener(_ token: NSObject) {
        (token as? ListenerToken)?.subscription.remove()
    }

    static func parseOptions(_ d: [String: Any]) -> GeoIPHubOptions {
        var o = GeoIPHubOptions()
        if let s = d["collection"] as? String, let c = Collection(rawValue: s) { o.collection = c }
        if let b = d["consentRequired"] as? Bool { o.consentRequired = b }
        if let b = d["childDirected"] as? Bool { o.childDirected = b }
        if let b = d["monitorOnly"] as? Bool { o.monitorOnly = b }
        if let b = d["blockScreen"] as? Bool { o.blockScreen = b }
        if let t = d["blockScreenText"] as? [String: Any], let title = t["title"] as? String, let msg = t["message"] as? String {
            o.blockScreenText = BlockScreenText(title: title, message: msg)
        }
        if let m = d["modules"] as? [String: Any] {
            for module in Module.allCases {
                if let b = m[module.rawValue] as? Bool { o.modules[module] = b }
            }
        }
        if let i = d["inline"] as? [String: Any], let hosts = i["hosts"] as? [String] {
            o.inline = InlineOptions(hosts: hosts)
        }
        if let s = d["motionOnCheck"] as? String, let m = MotionOnCheck(rawValue: s) { o.motionOnCheck = m }
        if let n = d["checkTimeoutMs"] as? NSNumber { o.checkTimeout = GeoIPHubOptions.clampTimeout(n.doubleValue / 1000) }
        if let s = d["logLevel"] as? String, let l = LogLevel(rawValue: s) { o.logLevel = l }
        if let s = d["endpoint"] as? String, let u = URL(string: s) { o.endpoint = u }
        return o
    }

    static func parseLocation(_ d: [String: Any]) -> HostLocation? {
        guard let lat = (d["latitude"] as? NSNumber)?.doubleValue, let lon = (d["longitude"] as? NSNumber)?.doubleValue,
              lat.isFinite, lon.isFinite, abs(lat) <= 90, abs(lon) <= 180 else { return nil }
        let rawAcc = (d["accuracy"] as? NSNumber)?.doubleValue
        let acc = rawAcc.flatMap { $0.isFinite && $0 >= 0 ? $0 : nil }
        let ts = (d["timestampMs"] as? NSNumber).map { Date(timeIntervalSince1970: $0.doubleValue / 1000) } ?? Date()
        let mock = (d["mock"] as? NSNumber)?.boolValue
        return HostLocation(lat: lat, lon: lon, accuracy: acc, timestamp: ts, mock: mock)
    }

    static func value<T>(_ v: T?) -> Any { v.map { $0 as Any } ?? NSNull() }

    static func dict(_ e: SdkError?) -> Any {
        guard let e else { return NSNull() }
        return dict(e)
    }

    static func dict(_ e: SdkError) -> [String: Any] {
        ["code": e.code.rawValue, "message": e.message, "retryable": e.retryable]
    }

    static func dict(_ d: Decision) -> [String: Any] {
        ["state": d.state.rawValue, "enforced": d.enforced, "decided": value(d.decided?.rawValue), "mode": d.mode.rawValue,
         "verdict": value(d.verdict?.rawValue), "failOpen": d.failOpen, "error": dict(d.error as SdkError?)]
    }

    static func dict(_ r: CheckResult) -> [String: Any] {
        ["action": r.action.rawValue, "decided": value(r.decided?.rawValue), "verdict": value(r.verdict?.rawValue),
         "mode": r.mode.rawValue, "score": value(r.score), "scamRisk": r.scamRisk.rawValue, "agent": r.agent,
         "reasons": r.reasons, "token": value(r.token),
         "tokenExpiresAtMs": value(r.tokenExpiresAt.map { Int64(($0.timeIntervalSince1970 * 1000).rounded()) }),
         "sessionId": value(r.sessionId), "failOpen": r.failOpen, "error": dict(r.error as SdkError?)]
    }
}
