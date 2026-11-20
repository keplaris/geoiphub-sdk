# Unity package (placeholder)

Owner: wrappers workstream (W9). API: `../spec/platforms/unity.md`. Package `com.geoiphub.traffic` 0.9.0.

```
unity/com.geoiphub.traffic/
  package.json                 UPM manifest
  Runtime/                     GeoIPHub.cs, types, main-thread dispatcher, Android (AndroidJavaObject) and iOS (DllImport "__Internal") bridges, editor no-op
  Plugins/iOS/GHTrafficUnity.swift   @_cdecl C shim over GHTraffic
  Plugins/Android/Dependencies.xml   pulls com.geoiphub:traffic-android
  Editor/                      iOS post-build step adding the Swift package; Android Gradle template check
  Samples~/Demo/
```

Rules: callbacks on the main thread; editor and standalone are no-ops returning `UnsupportedPlatform`;
`setWrapper("unity", version)` before `start`.
