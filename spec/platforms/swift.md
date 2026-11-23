# Swift (iOS)

Swift Package Manager, from the repository root `Package.swift`: product `GeoIPHubTraffic`, module
`GeoIPHubTraffic`. The integrity module `GeoIPHubIntegrity` is a binary target added by the release
workflow. iOS 15+, Swift 5.9+ language mode, builds clean under Swift 6 strict concurrency. No CocoaPods.

```swift
import GeoIPHubTraffic

public enum GeoIPHub {
    public static let version: String
    public static let protocolVersion: String

    public static func start(appKey: String, options: GeoIPHubOptions = .init())
    public static func stop()

    public static var decision: Decision { get }
    public static var sessionId: String? { get }

    public static func check(_ action: String, nonce: String? = nil, timeout: TimeInterval? = nil) async -> CheckResult
    public static func check(_ action: String, nonce: String? = nil, timeout: TimeInterval? = nil,
                             completion: @escaping @Sendable (CheckResult) -> Void)

    public static func identify(_ accountId: String?)
    public static func accountHash(appKey: String, accountId: String) -> String

    public static func setConsent(_ granted: Bool)
    public static func setModuleEnabled(_ module: Module, _ enabled: Bool)
    public static func setLocation(_ location: CLLocation?)

    public static func headers(url: URL, method: String) -> [String: String]
    public static func sign(_ request: inout URLRequest)
    public static func sign(_ request: URLRequest) -> URLRequest

    public static func linkToken() async -> String?
    public static func linkToken(completion: @escaping @Sendable (String?) -> Void)

    public static func protect(_ window: UIWindow)
    public static func markSensitive(_ view: UIView)
    public static func showBlockScreen()

    public static func addListener(_ listener: any GeoIPHubListener) -> Subscription
}

public protocol GeoIPHubListener: AnyObject, Sendable {
    func sessionStarted(_ sessionId: String)
    func decisionChanged(_ decision: Decision)
    func blocked(_ decision: Decision)
    func checkCompleted(_ result: CheckResult)
    func error(_ error: SdkError)
}
public final class Subscription: Sendable { public func remove() }

public struct GeoIPHubOptions: Sendable {
    public var collection: Collection = .full
    public var consentRequired = false
    public var childDirected = false
    public var monitorOnly = false
    public var blockScreen = false
    public var blockScreenText: BlockScreenText? = nil
    public var modules = Modules()
    public var inline: InlineOptions? = nil
    public var checkTimeout: TimeInterval = 2.5
    public var motionOnCheck: MotionOnCheck = .sensitive
    public var logLevel: LogLevel = .warn
    public var endpoint: URL? = nil
    public var callbackQueue: DispatchQueue = .main
    public init()
}
public enum MotionOnCheck: String, Sendable, CaseIterable { case sensitive, always, never }
public struct Modules: Sendable {
    public var scam = true, input = true, motion = true, networkProbes = true, attestation = true
    public var touchBehaviour = false, hostLocation = false
    public init()
}
```

Listener methods have empty default implementations in an extension. `accessibilitySummary` and
`remoteAccessQuery` do not exist on iOS. `Module`, `Collection`, `LogLevel`, `Action`, `Verdict`, `Mode`,
`ScamRisk`, `DecisionState` are `String`-backed enums with the wire values; `Decision`, `CheckResult`,
`SdkError` are `Sendable` structs with the fields of `../SDK-API.md` (camelCase, `tokenExpiresAt: Date?`,
`ErrorCode` enum). `protect` is a no-op on iOS.

`check()` latency: by default `check` is sent at once with the cached facts and the attestation (the App Attest
key is prepared at `start`). A motion window (1.0 s, hard cap 1.5 s, in parallel with attestation) runs only when
`motionOnCheck` is `.always`, or `.sensitive` (default) and the action is `payment`, `transfer`, `payee_add`,
`withdrawal` or `password_reset`; the check is sent when both finish or the cap hits. `.never`, or
`modules.motion = false`, never waits for motion.

HTTPS fallback: when a batch response has no decision, or a `check`, `link` or `inline` is still open, the SDK
sends a batch with one `poll` (open ids, `w` = the time left, at most 2,000 ms). One poll in flight, 250 ms after
an empty answer, none once nothing is open or the timeouts passed. The first `decision` per session is kept.

The integrity module is found with `NSClassFromString("GHIntegrity")`; its version accessor is
`+ (NSString *)moduleVersion` (not `+version`, which clashes with `+[NSObject version]`).

## Objective-C facade (required)

Wrappers (React Native, Flutter, Capacitor, KMP, Unity) bridge through a stable Objective-C surface, so the
iOS SDK must also ship `@objc public final class GHTraffic: NSObject` in the same module with completion
handler methods and `NSDictionary` results:

```swift
@objc public final class GHTraffic: NSObject {
    @objc public static func start(appKey: String, options: [String: Any])
    @objc public static func stop()
    @objc public static func setWrapper(name: String, version: String)
    @objc public static func decision() -> [String: Any]
    @objc public static func sessionId() -> String?
    @objc public static func check(action: String, nonce: String?, timeoutMs: Int, completion: @escaping ([String: Any]) -> Void)
    @objc public static func identify(accountId: String?)
    @objc public static func setConsent(_ granted: Bool)
    @objc public static func setModuleEnabled(_ module: String, enabled: Bool)
    @objc public static func setLocation(_ location: [String: Any]?)
    @objc public static func headers(url: String, method: String) -> [String: String]
    @objc public static func linkToken(completion: @escaping (String?) -> Void)
    @objc public static func showBlockScreen()
    @objc public static func addListener(_ block: @escaping (String, [String: Any]) -> Void) -> NSObject
    @objc public static func removeListener(_ token: NSObject)
}
```

Dictionary keys and values are exactly the JSON names of `../wrapper-bridge.md`. `start` options take
`motionOnCheck` as `"sensitive"`, `"always"` or `"never"`. `setLocation` takes `latitude`, `longitude` (degrees,
required), `accuracy` (metres), `timestampMs` (epoch ms, default now) and `mock` (Bool), the names of the wrapper
bridge and the React Native spec; `nil` clears the location, an invalid dictionary is treated as `nil`.

## Example

```swift
@main
struct ShopApp: App {
    init() {
        var o = GeoIPHubOptions()
        o.inline = InlineOptions(hosts: ["api.example.com"])
        GeoIPHub.start(appKey: "ak_xxxxxxxxxxxxxxxxxxxxxxxx", options: o)
    }
    var body: some Scene { WindowGroup { ContentView() } }
}

func pay() async throws {
    let nonce = try await api.paymentNonce()
    let r = await GeoIPHub.check("payment", nonce: nonce)
    if r.scamRisk == .high { return showCoolOff() }
    var req = URLRequest(url: URL(string: "https://api.example.com/v1/pay")!)
    req.httpMethod = "POST"
    req.setValue(r.token, forHTTPHeaderField: "X-Verdict-Token")
    GeoIPHub.sign(&req)
    _ = try await URLSession.shared.data(for: req)
}
```
