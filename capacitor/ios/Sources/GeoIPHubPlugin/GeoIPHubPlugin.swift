import Capacitor
import CoreLocation
import Foundation
#if canImport(GeoIPHubTraffic)
import GeoIPHubTraffic
#endif

@objc(GeoIPHubPlugin)
public class GeoIPHubPlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "GeoIPHubPlugin"
    public let jsName = "GeoIPHub"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "start", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "stop", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getDecision", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getSessionId", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "check", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "identify", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "accountHash", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "setConsent", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "setModuleEnabled", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "setLocation", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "headers", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "linkToken", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "showBlockScreen", returnType: CAPPluginReturnPromise)
    ]

    static let wrapperName = "capacitor"
    static let wrapperVersion = "0.9.0"
    static let moduleNames: Set<String> = [
        "scam", "input", "motion", "networkProbes", "attestation", "touchBehaviour",
        "accessibilitySummary", "remoteAccessQuery", "hostLocation"
    ]

    private var listenerToken: NSObject?

    override public func load() {
        listenerToken = GHTraffic.addListener { [weak self] event, payload in
            self?.notifyListeners(event, data: payload)
        }
    }

    deinit {
        if let token = listenerToken {
            GHTraffic.removeListener(token)
        }
    }

    @objc func start(_ call: CAPPluginCall) {
        let appKey = call.getString("appKey") ?? ""
        let options = call.options["options"] as? [String: Any] ?? [:]
        GHTraffic.setWrapper(name: Self.wrapperName, version: Self.wrapperVersion)
        GHTraffic.start(appKey: appKey, options: options)
        call.resolve()
    }

    @objc func stop(_ call: CAPPluginCall) {
        GHTraffic.stop()
        call.resolve()
    }

    @objc func getDecision(_ call: CAPPluginCall) {
        call.resolve(GHTraffic.decision())
    }

    @objc func getSessionId(_ call: CAPPluginCall) {
        call.resolve(["sessionId": GHTraffic.sessionId() ?? NSNull()])
    }

    @objc func check(_ call: CAPPluginCall) {
        let action = call.getString("action") ?? ""
        let nonce = call.getString("nonce")
        let timeoutMs = call.getInt("timeoutMs") ?? 0
        GHTraffic.check(action: action, nonce: nonce, timeoutMs: timeoutMs) { result in
            call.resolve(result)
        }
    }

    @objc func identify(_ call: CAPPluginCall) {
        GHTraffic.identify(accountId: call.getString("accountId"))
        call.resolve()
    }

    @objc func accountHash(_ call: CAPPluginCall) {
        let hash = GeoIPHub.accountHash(appKey: call.getString("appKey") ?? "", accountId: call.getString("accountId") ?? "")
        call.resolve(["hash": hash])
    }

    @objc func setConsent(_ call: CAPPluginCall) {
        GHTraffic.setConsent(call.getBool("granted") ?? false)
        call.resolve()
    }

    @objc func setModuleEnabled(_ call: CAPPluginCall) {
        let module = call.getString("module") ?? ""
        if Self.moduleNames.contains(module) {
            GHTraffic.setModuleEnabled(module, enabled: call.getBool("enabled") ?? false)
        } else {
            notifyListeners("error", data: [
                "code": "invalid_argument",
                "message": "Unknown module: \(module)",
                "retryable": false
            ])
        }
        call.resolve()
    }

    @objc func setLocation(_ call: CAPPluginCall) {
        GeoIPHub.setLocation(Self.location(call.getObject("location")))
        call.resolve()
    }

    @objc func headers(_ call: CAPPluginCall) {
        let headers = GHTraffic.headers(url: call.getString("url") ?? "", method: call.getString("method") ?? "GET")
        call.resolve(["headers": headers])
    }

    @objc func linkToken(_ call: CAPPluginCall) {
        GHTraffic.linkToken { token in
            call.resolve(["token": token ?? NSNull()])
        }
    }

    @objc func showBlockScreen(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            GHTraffic.showBlockScreen()
        }
        call.resolve()
    }

    static func location(_ object: JSObject?) -> CLLocation? {
        guard let object = object,
              let latitude = (object["latitude"] as? NSNumber)?.doubleValue,
              let longitude = (object["longitude"] as? NSNumber)?.doubleValue else {
            return nil
        }
        let accuracy = (object["accuracy"] as? NSNumber)?.doubleValue ?? -1
        let timestamp = (object["timestampMs"] as? NSNumber).map { Date(timeIntervalSince1970: $0.doubleValue / 1000) } ?? Date()
        return CLLocation(
            coordinate: CLLocationCoordinate2D(latitude: latitude, longitude: longitude),
            altitude: 0,
            horizontalAccuracy: accuracy,
            verticalAccuracy: -1,
            timestamp: timestamp
        )
    }
}
