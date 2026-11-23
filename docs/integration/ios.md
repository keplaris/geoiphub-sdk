# iOS (Swift) integration guide

Status: **beta (0.9.0)**. Outline; the full guide is written in W12.

## Install

Xcode → File → Add Package Dependencies → `https://github.com/keplaris/geoiphub-sdk`, version `0.9.0`,
product `GeoIPHubTraffic`. iOS 15+. No CocoaPods.

## Start

```swift
GeoIPHub.start(appKey: "ak_...")   // App init or didFinishLaunching
```

## Check

`await GeoIPHub.check("login", nonce: nonce)`. See `../../spec/platforms/swift.md`.

A check is sent at once. For `payment`, `transfer`, `payee_add`, `withdrawal` and `password_reset` the SDK first
samples motion for up to 1.5 s; set `options.motionOnCheck` to `.always` or `.never` to change that.

## Optional

- App Attest: add the App Attest capability in Xcode and your Team ID in the dashboard. DeviceCheck bits
  need a DeviceCheck key uploaded in the dashboard (optional).
- Inline mode: `GeoIPHub.sign(&request)`.
- The SDK ships its own privacy manifest; Xcode merges it.

## Outline still to write (W12)

SwiftUI and UIKit block screen, WKWebView link token, sample app, attack simulator.

## Verify on your backend

Optional but the only defence against bots that skip your app: see `../backend/verify-token.md`.

## Test keys

Use an `ak_test_` key and the actions `test_allow`, `test_challenge`, `test_block`, `test_scam_high`,
`test_agent_undeclared`, `test_unavailable`, `test_timeout` to see each result without real traffic.

## Store forms

Answers for Google Play Data safety and Apple privacy: `../privacy/README.md`.

## Troubleshooting

- Sessions do not show up: check the app id and platform in the dashboard match the build; look for
  `bad_key` in the `error` event.
- Every result is `allow`: the app key is in monitor mode (default for new keys), or the SDK failed open;
  read `failOpen` and `error`.
