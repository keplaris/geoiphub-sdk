# Kotlin Multiplatform facade (placeholder)

Owner: wrappers workstream (W9). API: `../spec/platforms/kmp.md`. Artifact `com.geoiphub:traffic-kmp` 0.9.0.

```
kmp/
  settings.gradle.kts, build.gradle.kts
  traffic-kmp/src/commonMain   expect object GeoIPHub, common types
  traffic-kmp/src/androidMain  actual: delegates to com.geoiphub:traffic-android
  traffic-kmp/src/iosMain      actual: cinterop to the GHTraffic Objective-C facade
  sample/                      Compose Multiplatform sample
```

Rules: no detection logic; kotlinx-coroutines allowed here only; `setWrapper("kmp", version)` before `start`.
