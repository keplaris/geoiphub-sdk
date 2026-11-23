# Changelog

## 0.9.0 (beta)

- First public beta of the Unity package.
- Full public API of the GeoIPHub app SDK 0.9.0: `Start`, `Stop`, `Decision`, `SessionId`, `CheckAsync` / `Check`,
  `Identify`, `AccountHash`, `SetConsent`, `SetModuleEnabled`, `SetLocation`, `Headers`, `LinkTokenAsync`,
  `ShowBlockScreen` and the `SessionStarted`, `DecisionChanged`, `Blocked`, `CheckCompleted`, `Error` events.
- Android: pins `com.geoiphub:traffic-android:0.9.0`; Java bridge called through `AndroidJavaClass`.
- iOS: pins the `GeoIPHubTraffic` Swift package 0.9.0 (exact), added to the Xcode project by a post-build step;
  a `@_cdecl` shim over the native facade.
- Editor and standalone: every call is a no-op; checks return `Allow` with `UnsupportedPlatform`.
