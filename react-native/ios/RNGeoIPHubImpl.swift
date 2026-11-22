import CoreLocation
import Foundation
#if canImport(GeoIPHubTraffic)
import GeoIPHubTraffic
#endif

@objc(RNGeoIPHubImpl)
public final class RNGeoIPHubImpl: NSObject {

    @objc public static let eventPrefix = "GeoIPHub."

    private var listenerToken: NSObject?
    private let emitter: (String, [String: Any]) -> Void

    @objc public init(emitter: @escaping (String, [String: Any]) -> Void) {
        self.emitter = emitter
        super.init()
        listenerToken = GHTraffic.addListener { [weak self] name, payload in
            self?.emitter(RNGeoIPHubImpl.eventPrefix + name, payload)
        }
    }

    @objc public func invalidate() {
        if let token = listenerToken {
            GHTraffic.removeListener(token)
            listenerToken = nil
        }
    }

    @objc public func start(_ appKey: String, options: [String: Any], wrapperName: String, wrapperVersion: String) {
        GHTraffic.setWrapper(name: wrapperName, version: wrapperVersion)
        GHTraffic.start(appKey: appKey, options: options)
    }

    @objc public func stop() {
        GHTraffic.stop()
    }

    @objc public func decision() -> [String: Any] {
        GHTraffic.decision()
    }

    @objc public func sessionId() -> String? {
        GHTraffic.sessionId()
    }

    @objc public func check(_ action: String, nonce: String?, timeoutMs: Double, completion: @escaping ([String: Any]) -> Void) {
        GHTraffic.check(action: action, nonce: nonce, timeoutMs: Int(timeoutMs), completion: completion)
    }

    @objc public func identify(_ accountId: String?) {
        GHTraffic.identify(accountId: accountId)
    }

    @objc public func accountHash(_ appKey: String, accountId: String) -> String {
        GeoIPHub.accountHash(appKey: appKey, accountId: accountId)
    }

    @objc public func setConsent(_ granted: Bool) {
        GHTraffic.setConsent(granted)
    }

    @objc public func setModuleEnabled(_ module: String, enabled: Bool) {
        GHTraffic.setModuleEnabled(module, enabled: enabled)
    }

    @objc public func setLocation(_ location: [String: Any]?) {
        GeoIPHub.setLocation(RNGeoIPHubImpl.location(from: location))
    }

    @objc public func headers(_ url: String, method: String) -> [String: String] {
        GHTraffic.headers(url: url, method: method)
    }

    @objc public func linkToken(_ completion: @escaping (String?) -> Void) {
        GHTraffic.linkToken(completion: completion)
    }

    @objc public func showBlockScreen() {
        GHTraffic.showBlockScreen()
    }

    static func location(from raw: [String: Any]?) -> CLLocation? {
        guard let raw,
              let lat = (raw["latitude"] as? NSNumber)?.doubleValue,
              let lon = (raw["longitude"] as? NSNumber)?.doubleValue else { return nil }
        let accuracy = (raw["accuracy"] as? NSNumber)?.doubleValue ?? 0
        let timestamp = (raw["timestampMs"] as? NSNumber).map { Date(timeIntervalSince1970: $0.doubleValue / 1000) } ?? Date()
        return CLLocation(
            coordinate: CLLocationCoordinate2D(latitude: lat, longitude: lon),
            altitude: 0,
            horizontalAccuracy: accuracy,
            verticalAccuracy: -1,
            timestamp: timestamp
        )
    }
}
