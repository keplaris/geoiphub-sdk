import CoreLocation
import Foundation
import UIKit

public enum GeoIPHub {
    public static let version: String = GeoIPHubVersion.sdk
    public static let protocolVersion: String = GeoIPHubVersion.protocolVersion

    static let engine = Locked<Engine?>(nil)

    static var shared: Engine {
        engine.update { e -> Engine in
            if let e { return e }
            let n = Engine(deps: .production())
            e = n
            return n
        }
    }

    static func install(_ e: Engine) {
        engine.set(e)
    }

    public static func start(appKey: String, options: GeoIPHubOptions = .init()) {
        let e = shared
        e.q.async { e.start(appKey: appKey, options: options) }
    }

    public static func stop() {
        let e = shared
        e.q.async { e.stopOnQueue() }
    }

    public static var decision: Decision { shared.decisionSnap.get() }

    public static var sessionId: String? { shared.sidSnap.get() }

    public static func check(_ action: String, nonce: String? = nil, timeout: TimeInterval? = nil) async -> CheckResult {
        await withCheckedContinuation { (c: CheckedContinuation<CheckResult, Never>) in
            let e = shared
            let once = Once()
            e.q.async {
                e.check(action: action, nonce: nonce, timeout: timeout) { r in
                    if once.run() { c.resume(returning: r) }
                }
            }
        }
    }

    public static func check(_ action: String, nonce: String? = nil, timeout: TimeInterval? = nil,
                             completion: @escaping @Sendable (CheckResult) -> Void) {
        let e = shared
        e.q.async { e.check(action: action, nonce: nonce, timeout: timeout, completion: completion) }
    }

    public static func identify(_ accountId: String?) {
        let e = shared
        e.q.async { e.identify(accountId) }
    }

    public static func accountHash(appKey: String, accountId: String) -> String {
        Crypto.accountHash(appKey: appKey, accountId: accountId)
    }

    public static func setConsent(_ granted: Bool) {
        let e = shared
        e.q.async { e.setConsent(granted) }
    }

    public static func setModuleEnabled(_ module: Module, _ enabled: Bool) {
        let e = shared
        e.q.async { e.setModule(module, enabled) }
    }

    public static func setLocation(_ location: CLLocation?) {
        let l = location.flatMap { HostLocation($0) }
        let e = shared
        e.q.async { e.setLocation(l) }
    }

    public static func headers(url: URL, method: String) -> [String: String] {
        shared.headers(url: url, method: method)
    }

    public static func sign(_ request: inout URLRequest) {
        guard let url = request.url else { return }
        for (k, v) in headers(url: url, method: request.httpMethod ?? "GET") {
            request.setValue(v, forHTTPHeaderField: k)
        }
    }

    public static func sign(_ request: URLRequest) -> URLRequest {
        var r = request
        sign(&r)
        return r
    }

    public static func linkToken() async -> String? {
        await withCheckedContinuation { (c: CheckedContinuation<String?, Never>) in
            let e = shared
            let once = Once()
            e.q.async {
                e.linkToken { t in
                    if once.run() { c.resume(returning: t) }
                }
            }
        }
    }

    public static func linkToken(completion: @escaping @Sendable (String?) -> Void) {
        let e = shared
        e.q.async { e.linkToken(completion: completion) }
    }

    public static func protect(_ window: UIWindow) {}

    public static func markSensitive(_ view: UIView) {
        let e = shared
        guard e.startedSnap.get() else { return }
        e.deps.platform.markSensitive(view)
    }

    public static func showBlockScreen() {
        let e = shared
        e.q.async { e.showBlockScreen() }
    }

    public static func addListener(_ listener: any GeoIPHubListener) -> Subscription {
        let e = shared
        return e.hub.add(listener, current: e.decisionSnap.get())
    }

    static func setWrapper(name: String, version: String) {
        let w = WrapperInfo(name: name, version: version)
        shared.wrapperSnap.set(w.valid ? w : nil)
    }
}
