import CoreLocation
import Foundation
import GeoIPHubTraffic

public typealias GHUEventCallback = @convention(c) (UnsafePointer<CChar>?, UnsafePointer<CChar>?) -> Void
public typealias GHUResultCallback = @convention(c) (Int32, UnsafePointer<CChar>?) -> Void

private final class GHUState: @unchecked Sendable {
    static let shared = GHUState()
    let lock = NSLock()
    var eventCallback: GHUEventCallback?
    var listener: NSObject?
}

private func ghuString(_ pointer: UnsafePointer<CChar>?) -> String? {
    guard let pointer = pointer else { return nil }
    return String(cString: pointer)
}

private func ghuNonEmpty(_ pointer: UnsafePointer<CChar>?) -> String? {
    guard let value = ghuString(pointer), !value.isEmpty else { return nil }
    return value
}

private func ghuCopy(_ value: String?) -> UnsafeMutablePointer<CChar>? {
    guard let value = value else { return nil }
    return strdup(value)
}

private func ghuJSON(_ value: Any) -> String {
    guard JSONSerialization.isValidJSONObject(value),
          let data = try? JSONSerialization.data(withJSONObject: value, options: []),
          let text = String(data: data, encoding: .utf8) else { return "{}" }
    return text
}

private func ghuObject(_ pointer: UnsafePointer<CChar>?) -> [String: Any] {
    guard let text = ghuString(pointer), let data = text.data(using: .utf8),
          let object = try? JSONSerialization.jsonObject(with: data, options: []) as? [String: Any] else { return [:] }
    return object
}

private func ghuNumber(_ value: Any?) -> Double? {
    if let number = value as? NSNumber { return number.doubleValue }
    return nil
}

@_cdecl("GHUSetEventCallback")
public func GHUSetEventCallback(_ callback: GHUEventCallback?) {
    GHUState.shared.lock.lock()
    GHUState.shared.eventCallback = callback
    let needsListener = GHUState.shared.listener == nil
    GHUState.shared.lock.unlock()
    guard needsListener else { return }
    let token = GHTraffic.addListener { name, payload in
        GHUState.shared.lock.lock()
        let target = GHUState.shared.eventCallback
        GHUState.shared.lock.unlock()
        guard let target = target else { return }
        let json = ghuJSON(payload)
        name.withCString { namePointer in
            json.withCString { jsonPointer in
                target(namePointer, jsonPointer)
            }
        }
    }
    GHUState.shared.lock.lock()
    GHUState.shared.listener = token
    GHUState.shared.lock.unlock()
}

@_cdecl("GHUSetWrapper")
public func GHUSetWrapper(_ name: UnsafePointer<CChar>?, _ version: UnsafePointer<CChar>?) {
    GHTraffic.setWrapper(name: ghuString(name) ?? "unity", version: ghuString(version) ?? "")
}

@_cdecl("GHUStart")
public func GHUStart(_ appKey: UnsafePointer<CChar>?, _ optionsJson: UnsafePointer<CChar>?) {
    GHTraffic.start(appKey: ghuString(appKey) ?? "", options: ghuObject(optionsJson))
}

@_cdecl("GHUStop")
public func GHUStop() {
    GHTraffic.stop()
}

@_cdecl("GHUDecision")
public func GHUDecision() -> UnsafeMutablePointer<CChar>? {
    return ghuCopy(ghuJSON(GHTraffic.decision()))
}

@_cdecl("GHUSessionId")
public func GHUSessionId() -> UnsafeMutablePointer<CChar>? {
    return ghuCopy(GHTraffic.sessionId())
}

@_cdecl("GHUCheck")
public func GHUCheck(_ requestId: Int32, _ action: UnsafePointer<CChar>?, _ nonce: UnsafePointer<CChar>?, _ timeoutMs: Int32, _ callback: GHUResultCallback?) {
    GHTraffic.check(action: ghuString(action) ?? "", nonce: ghuNonEmpty(nonce), timeoutMs: Int(timeoutMs)) { result in
        guard let callback = callback else { return }
        ghuJSON(result).withCString { callback(requestId, $0) }
    }
}

@_cdecl("GHUIdentify")
public func GHUIdentify(_ accountId: UnsafePointer<CChar>?) {
    GHTraffic.identify(accountId: ghuString(accountId))
}

@_cdecl("GHUSetConsent")
public func GHUSetConsent(_ granted: Int32) {
    GHTraffic.setConsent(granted != 0)
}

@_cdecl("GHUSetModuleEnabled")
public func GHUSetModuleEnabled(_ module: UnsafePointer<CChar>?, _ enabled: Int32) {
    GHTraffic.setModuleEnabled(ghuString(module) ?? "", enabled: enabled != 0)
}

@_cdecl("GHUSetLocation")
public func GHUSetLocation(_ locationJson: UnsafePointer<CChar>?) {
    let object = ghuObject(locationJson)
    guard let latitude = ghuNumber(object["latitude"]), let longitude = ghuNumber(object["longitude"]) else {
        GeoIPHub.setLocation(nil)
        return
    }
    let accuracy = ghuNumber(object["accuracy"]) ?? -1
    let timestamp = ghuNumber(object["timestampMs"]).map { Date(timeIntervalSince1970: $0 / 1000) } ?? Date()
    let location = CLLocation(
        coordinate: CLLocationCoordinate2D(latitude: latitude, longitude: longitude),
        altitude: 0,
        horizontalAccuracy: accuracy,
        verticalAccuracy: -1,
        timestamp: timestamp)
    GeoIPHub.setLocation(location)
}

@_cdecl("GHUHeaders")
public func GHUHeaders(_ url: UnsafePointer<CChar>?, _ method: UnsafePointer<CChar>?) -> UnsafeMutablePointer<CChar>? {
    return ghuCopy(ghuJSON(GHTraffic.headers(url: ghuString(url) ?? "", method: ghuString(method) ?? "GET")))
}

@_cdecl("GHULinkToken")
public func GHULinkToken(_ requestId: Int32, _ callback: GHUResultCallback?) {
    GHTraffic.linkToken { token in
        guard let callback = callback else { return }
        if let token = token {
            token.withCString { callback(requestId, $0) }
        } else {
            callback(requestId, nil)
        }
    }
}

@_cdecl("GHUShowBlockScreen")
public func GHUShowBlockScreen() {
    GHTraffic.showBlockScreen()
}
