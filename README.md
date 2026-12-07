# GeoIPHub app SDK

> **Public beta, version 0.9.0.** APIs are frozen for 0.9.x. New detections run in shadow mode and new app
> keys start in monitor mode until you turn on enforcement. Feedback: GitHub Issues and Discussions.

Fraud, bot and proxy detection for mobile apps. Add one dependency and one line at start-up with the app key
from your GeoIPHub dashboard. Each app session then appears on your Traffic page next to your website
visits, with plain-language reasons.

- **Device facts meet IP facts.** The SDK reports what the device itself sees (network type, VPN, proxy
  settings, SIM country, a raw UDP address check, tamper and emulator checks). Our server joins that with
  the connection's own fingerprint and our IP data, so a real phone relaying traffic through a proxy shows
  up as one.
- **Scam signals without risky permissions.** Active call, screen sharing, remote control, overlays and
  automation, all from APIs that need no runtime permission.
- **Signed verdicts, no secret.** `check("login")` returns a token your backend verifies offline with our
  public keys.
- **Privacy first.** No permission prompts, no advertising id, no hardware fingerprint on iOS, no installed
  app list. A public data map and generated store-form answers.
- **Open source** (Apache-2.0). Only the tamper probes ship as a small closed binary module.

## Install

| Platform | Package | Snippet |
|---|---|---|
| Android | Maven Central `com.geoiphub:traffic-android:0.9.0` | `implementation("com.geoiphub:traffic-android:0.9.0")` |
| iOS | Swift Package Manager, this repository, `0.9.0` | product `GeoIPHubTraffic` |
| React Native / Expo | npm `@geoiphub/traffic-react-native@0.9.0` | `npm i @geoiphub/traffic-react-native` |
| Flutter | pub.dev `geoiphub_traffic: 0.9.0` | `flutter pub add geoiphub_traffic` |
| Capacitor / Ionic | npm `@geoiphub/traffic-capacitor@0.9.0` | `npm i @geoiphub/traffic-capacitor && npx cap sync` |
| Kotlin Multiplatform | Maven Central `com.geoiphub:traffic-kmp:0.9.0` | `implementation("com.geoiphub:traffic-kmp:0.9.0")` |
| Unity | OpenUPM `com.geoiphub.traffic` or git URL `…geoiphub-sdk.git?path=unity/com.geoiphub.traffic#0.9.0` | Package Manager |

Minimum OS: Android API 23 (Android 6.0), iOS 15.

Size (0.9.0): the Android release AAR is 194.3 KB (target 150 KB). The iOS arm64 code is 566.5 to 580.5 KB with
Swift Package Manager's default optimisation and 491.9 to 505.5 KB in the React Native, Flutter and Capacitor
pods, depending on the Xcode version (target 500 KB). Details: `CHANGELOG.md`.

Packages are published when the beta launches.

## Use

```kotlin
GeoIPHub.start(context, "ak_...")
val r = GeoIPHub.check("login", nonceFromYourBackend)
api.login(user, password, verdictToken = r.token)
```

```swift
GeoIPHub.start(appKey: "ak_...")
let r = await GeoIPHub.check("login", nonce: nonceFromYourBackend)
```

Verify the token on your server: `docs/backend/verify-token.md`.

## Repository

| Path | What |
|---|---|
| `protocol/` | Wire contract: JSON Schemas, samples, token spec, reason catalogue, data map |
| `spec/` | Public SDK API for every platform |
| `docs/` | Integration guides, backend verification, privacy form answers |
| `android/`, `ios/` (+ root `Package.swift`) | Native SDKs |
| `react-native/`, `flutter/`, `capacitor/`, `kmp/`, `unity/` | Wrappers over the native SDKs |
| `tools/` | Contract validator, token test vectors, privacy answer generator (Node, no dependencies) |

```bash
node tools/validate-protocol.mjs
```

All packages share one version and are released together.

## Links

- Security reports: `SECURITY.md`
- Contributing: `CONTRIBUTING.md`
- New to the code: `docs/DEVELOPING.md`
- Releasing: `RELEASING.md`
- Changes: `CHANGELOG.md`
- Website: https://geoiphub.com

Licence: Apache-2.0 (`LICENSE`, `NOTICE`). The integrity module binary has its own terms.
