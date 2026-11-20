# Capacitor plugin (placeholder)

Owner: wrappers workstream (W9). API: `../spec/platforms/capacitor.md`. Bridge: `../spec/wrapper-bridge.md`.
Package `@geoiphub/traffic-capacitor` 0.9.0, covers Ionic.

```
capacitor/
  package.json, src/definitions.ts, src/index.ts, src/web.ts (no-op)
  android/        Capacitor plugin class over com.geoiphub:traffic-android
  ios/            Capacitor plugin over GHTraffic (Swift Package Manager, Capacitor ≥ 6)
  example/
```

Rules: promises always resolve; `setWrapper("capacitor", version)` before `start`.
