# iOS SDK (placeholder)

Owner: iOS workstream (W8). Build against `../spec/SDK-API.md`, `../spec/platforms/swift.md` and
`../protocol/`. Status: only `Version.swift`, the shipped privacy manifest and one test exist.

## Layout

```
Package.swift                         (repository root: SwiftPM requires it there)
ios/
  Sources/GeoIPHubTraffic/            open module, Apache-2.0
    PrivacyInfo.xcprivacy             generated from the data map; validator keeps it in sync
  Tests/GeoIPHubTrafficTests/
  Sample/                             sample app (Xcode project, not part of the package)
  AttackSimulator/                    attack simulator app
```

## Source folders inside `GeoIPHubTraffic`

| Folder | Job | Signals (plan section 2 rows) |
|---|---|---|
| `API/` | `GeoIPHub`, options, results, listener, and the `@objc GHTraffic` facade for wrappers | |
| `Transport/` | `URLSessionWebSocketTask`, HTTP batch fallback, backoff, `SecTrust` pin check | 49 |
| `Session/`, `Config/` | Sessions, decision state, monitor / enforce, `cfg` cache | |
| `Collect/Device` | `hw.machine`, OS, Keychain install id, IDFV HMAC, installer hint. **No hardware fingerprint** | 23, 25 |
| `Collect/Network` | `NWPathMonitor`, VPN heuristic, proxy class + HMAC | 1–4 |
| `Collect/Scam` | `CXCallObserver`, `sceneCaptureState`, screenshots, external screens | 19, 34–36 |
| `Collect/Input` | Key-window gesture observer (`cancelsTouchesInView = false`), XCTest / WebDriverAgent presence counts, marked fields | 21, 39, 57 |
| `Collect/Motion` | CoreMotion 2 s at check | 20 |
| `NetProbe/` | `NWConnection` STUN, DNS check, v4 / v6 probes | 10, 50–52 |
| `Attest/` | App Attest attest / assert with the check binding, DeviceCheck token | 32, 44, 46 |
| `Account/`, `Inline/` | Account hash, Secure Enclave P-256 key, `sign(request)` | 55, 56 |
| `Block/` | Block screen | |
| `Integrity/` | Finds and calls the closed module (below) | 12–14, 40, 53 |

## Closed integrity module

Private repository `geoiphub-sdk-integrity`. Shipped as `GeoIPHubIntegrity.xcframework`, attached to this
repository's GitHub Release. The release workflow adds to `Package.swift`:

```swift
.binaryTarget(name: "GeoIPHubIntegrity", url: "https://github.com/geoiphub/geoiphub-sdk/releases/download/0.9.0/GeoIPHubIntegrity.xcframework.zip", checksum: "<sha256>")
```

and makes `GeoIPHubTraffic` depend on it. The open module never imports it: it looks up the Objective-C class
`GHIntegrity` with `NSClassFromString` and calls `+version` and `+runWithSet:params:` (JSON in, JSON out,
shape `protocol/schemas/client/fp.schema.json#/$defs/integrity`). Absent → `integrity_local: null`.

## Rules

- iOS 14+, no dependencies, Swift 6 strict concurrency clean.
- Never: `canOpenURL` scheme lists, `CTCarrier`, disk space, keyboards, file timestamps, boot time beyond
  elapsed-time measurement (reason 35F9.1), advertising id.
- Size ≤ 500 KB per slice. `swift build` / `swift test` locally are fine; simulators and releases run in CI.
