import CoreLocation
import Flutter
import UIKit
#if canImport(GeoIPHubTraffic)
import GeoIPHubTraffic
#endif

public final class GeoIPHubTrafficPlugin: NSObject, FlutterPlugin, FlutterStreamHandler {
    private static let methodsName = "com.geoiphub.traffic/methods"
    private static let eventsName = "com.geoiphub.traffic/events"
    private static let wrapperName = "flutter"
    private static let wrapperVersion = "0.9.0"

    private var sink: FlutterEventSink?
    private var listener: NSObject?

    public static func register(with registrar: FlutterPluginRegistrar) {
        let instance = GeoIPHubTrafficPlugin()
        let methods = FlutterMethodChannel(name: methodsName, binaryMessenger: registrar.messenger())
        registrar.addMethodCallDelegate(instance, channel: methods)
        let events = FlutterEventChannel(name: eventsName, binaryMessenger: registrar.messenger())
        events.setStreamHandler(instance)
    }

    public func handle(_ call: FlutterMethodCall, result: @escaping FlutterResult) {
        let args = Self.clean(call.arguments as? [String: Any] ?? [:])
        switch call.method {
        case "start":
            GHTraffic.setWrapper(
                name: args["wrapper"] as? String ?? Self.wrapperName,
                version: args["wrapperVersion"] as? String ?? Self.wrapperVersion
            )
            GHTraffic.start(appKey: args["appKey"] as? String ?? "", options: args["options"] as? [String: Any] ?? [:])
            result(nil)
        case "stop":
            GHTraffic.stop()
            result(nil)
        case "decision":
            result(GHTraffic.decision())
        case "sessionId":
            result(GHTraffic.sessionId())
        case "check":
            let timeoutMs = (args["timeoutMs"] as? NSNumber)?.intValue ?? 0
            GHTraffic.check(action: args["action"] as? String ?? "", nonce: args["nonce"] as? String, timeoutMs: timeoutMs) { value in
                DispatchQueue.main.async { result(value) }
            }
        case "identify":
            GHTraffic.identify(accountId: args["accountId"] as? String)
            result(nil)
        case "setConsent":
            GHTraffic.setConsent(args["granted"] as? Bool ?? false)
            result(nil)
        case "setModuleEnabled":
            GHTraffic.setModuleEnabled(args["module"] as? String ?? "", enabled: args["enabled"] as? Bool ?? false)
            result(nil)
        case "setLocation":
            GeoIPHub.setLocation(Self.location(args["location"] as? [String: Any]))
            result(nil)
        case "headers":
            result(GHTraffic.headers(url: args["url"] as? String ?? "", method: args["method"] as? String ?? "GET"))
        case "linkToken":
            GHTraffic.linkToken { token in
                DispatchQueue.main.async { result(token) }
            }
        case "showBlockScreen":
            GHTraffic.showBlockScreen()
            result(nil)
        default:
            result(FlutterMethodNotImplemented)
        }
    }

    public func onListen(withArguments arguments: Any?, eventSink events: @escaping FlutterEventSink) -> FlutterError? {
        sink = events
        if let current = listener {
            GHTraffic.removeListener(current)
        }
        listener = GHTraffic.addListener { [weak self] name, payload in
            DispatchQueue.main.async {
                self?.sink?(["type": name, "data": payload])
            }
        }
        return nil
    }

    public func onCancel(withArguments arguments: Any?) -> FlutterError? {
        if let current = listener {
            GHTraffic.removeListener(current)
        }
        listener = nil
        sink = nil
        return nil
    }

    private static func clean(_ map: [String: Any]) -> [String: Any] {
        var out: [String: Any] = [:]
        for (key, value) in map {
            if value is NSNull { continue }
            if let nested = value as? [String: Any] {
                out[key] = clean(nested)
            } else {
                out[key] = value
            }
        }
        return out
    }

    private static func location(_ map: [String: Any]?) -> CLLocation? {
        guard let map,
              let latitude = (map["latitude"] as? NSNumber)?.doubleValue,
              let longitude = (map["longitude"] as? NSNumber)?.doubleValue
        else { return nil }
        let accuracy = (map["accuracy"] as? NSNumber)?.doubleValue ?? 0
        let timestamp = (map["timestampMs"] as? NSNumber).map { Date(timeIntervalSince1970: $0.doubleValue / 1000) } ?? Date()
        return CLLocation(
            coordinate: CLLocationCoordinate2D(latitude: latitude, longitude: longitude),
            altitude: 0,
            horizontalAccuracy: accuracy,
            verticalAccuracy: -1,
            timestamp: timestamp
        )
    }
}
