# Changelog: com.geoiphub:traffic-kmp

## [0.9.0] (beta), unreleased

### Added

- `expect object GeoIPHub` in common code with the 0.9.0 public API: `start`, `stop`, `decision`,
  `sessionId`, suspend `check`, `identify`, `accountHash`, `setConsent`, `setModuleEnabled`, `headers`,
  suspend `linkToken`, `showBlockScreen`, `addListener`.
- Common types: `GeoIPHubOptions`, `Modules`, `Decision`, `CheckResult`, `SdkError` and enums with wire names.
- Android actual over `com.geoiphub:traffic-android:0.9.0`, `androidx.startup` context initializer, and
  Android-only `start(context, …)`, `setLocation`, `protect`, `markSensitive`, `showBlockScreen(activity)`,
  `interceptor`.
- iOS actual over the `GHTraffic` Objective-C facade through cinterop, with fail-open `unsupported_platform`
  when the Swift package is not linked.
- Compose Multiplatform sample.
