# iOS SDK (`GeoIPHubTraffic`, 0.9.0 beta)

Swift package for iOS 15+ (Xcode 27 cannot target iOS 14). No dependencies outside the OS. Builds clean in Swift 6
language mode. API: `../spec/SDK-API.md`, `../spec/platforms/swift.md`; wrapper facade `GHTraffic`:
`../spec/wrapper-bridge.md`; wire format: `../protocol/`.

```swift
.package(url: "https://github.com/keplaris/geoiphub-sdk", from: "0.9.0")
```

## Layout

```
Package.swift                          repository root (SwiftPM requires it there)
ios/
  Sources/GeoIPHubTraffic/
    API/          GeoIPHub, public types, listener, @objc GHTraffic facade
    Core/         Engine (session state machine on one serial queue), JSON, crypto, logging
    Wire/         Client message builders and lenient server message parsing
    Config/       Remote config parsing and cache (narrowing only)
    Transport/    URLSessionWebSocketTask, HTTP batch fallback, backoff, TLS pin check
    Collect/      Device and identity, network, scam, input, motion, locale and host location
    NetProbe/     STUN over NWConnection, DNS resolver name, IPv4 / IPv6 probes
    Attest/       App Attest attest and assert, DeviceCheck token, device lock state
    Inline/       Device proof key (Secure Enclave P-256), GeoIPHub-Proof signing
    Integrity/    Finds the closed module with NSClassFromString
    Block/        Optional block screen
    Platform/     UIKit lifecycle and collectors behind a protocol (fakes in tests)
    PrivacyInfo.xcprivacy                generated from the data map
  Tests/GeoIPHubTrafficTests/            unit, engine, protocol contract and live-socket tests
  Tests/contract/                        mock edge and the node checker for test output
  Sample/                                sample app (Xcode project, local package reference)
  scripts/measure-size.sh                arm64 size of the linked module
```

## Test

```bash
xcodebuild test -scheme GeoIPHubTraffic -destination 'platform=iOS Simulator,name=iPhone 17'
node ios/Tests/contract/validate-ios-output.mjs
```

The tests write every client message they produce to `.build/ios-contract/`; the node checker validates them
against `protocol/schemas`, checks the account hash, keyed hashes, check binding and key thumbprint against the
reference code in `tools/lib`, and verifies an SDK-made inline proof with the reference verifier.

Live-socket tests run when a mock edge is up:

```bash
node ios/Tests/contract/mock-edge.mjs 8787 &
node ios/Tests/contract/mock-edge.mjs 8788 --no-ws &
TEST_RUNNER_GH_MOCK_EDGE=ws://127.0.0.1:8787 TEST_RUNNER_GH_MOCK_EDGE_HTTP_ONLY=ws://127.0.0.1:8788 \
  xcodebuild test -scheme GeoIPHubTraffic -destination 'platform=iOS Simulator,name=iPhone 17'
```

Sample app: open `ios/Sample/GeoIPHubSample.xcodeproj`. Launch environment `GH_APP_KEY` and `GH_ENDPOINT`
(test keys and debug builds only) point it at a test key or the mock edge.

## Integrity module

Closed `GeoIPHubIntegrity.xcframework` (private repository `keplaris/geoiphub-sdk-integrity`), attached to this
repository's release. The release adds to `Package.swift`:

```swift
.binaryTarget(name: "GeoIPHubIntegrity", url: "https://github.com/keplaris/geoiphub-sdk/releases/download/0.9.0/GeoIPHubIntegrity.xcframework.zip", checksum: "<sha256>")
```

The open module never imports it: it looks up `GHIntegrity` with `NSClassFromString`, checks that `+version` returns
an object (it overrides `+[NSObject version]`) with the same major and minor version, and calls
`+runWithSet:params:` off the main thread with a 150 ms limit. Absent: `integrity_local: null`.

## Rules

- Identity is a Keychain install id plus a keyed hash of `identifierForVendor` only. No hardware fingerprint, no
  `canOpenURL`, no `CTCarrier`, no disk space, keyboards, file timestamps or boot time (elapsed time only, 35F9.1).
- No permission prompts. Location only when the host passes one in.
- Nothing collected is written to disk. On disk: install id (Keychain), cached config, App Attest key id.
