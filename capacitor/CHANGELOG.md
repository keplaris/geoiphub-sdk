# Changelog

## 0.9.0 (beta)

- First public beta of `@geoiphub/traffic-capacitor`, covering Capacitor 6 and later and Ionic apps.
- Full public API of the native SDKs: `start`, `stop`, `getDecision`, `getSessionId`, `check`, `identify`,
  `accountHash`, `setConsent`, `setModuleEnabled`, `setLocation`, `headers`, `linkToken`,
  `showBlockScreen`, events, and the `geoiphubFetch` helper for inline mode.
- Pins native Android `com.geoiphub:traffic-android:0.9.0` and native iOS `GeoIPHubTraffic` 0.9.0.
- iOS through Swift Package Manager, with a CocoaPods podspec for projects that still use CocoaPods.
- Web build is a no-op that fails open with `unsupported_platform`.
