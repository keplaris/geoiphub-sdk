# Flutter plugin (placeholder)

Owner: wrappers workstream (W9). API: `../spec/platforms/flutter.md`. Bridge: `../spec/wrapper-bridge.md`.
Package `geoiphub_traffic` 0.9.0.

```
flutter/
  pubspec.yaml, analysis_options.yaml
  lib/geoiphub_traffic.dart, lib/src/*.dart
  android/        Kotlin plugin over com.geoiphub:traffic-android (exact pin)
  ios/            Swift plugin over GHTraffic; Swift Package Manager support (Flutter ≥ 3.24) plus a podspec
  example/
  test/           Dart unit tests with a mocked method channel, fed by ../protocol samples where relevant
```

Rules: futures never complete with an error; `setWrapper("flutter", version)` before `start`; no-op on web
and desktop.
