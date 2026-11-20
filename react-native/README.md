# React Native and Expo wrapper (placeholder)

Owner: wrappers workstream (W9). API: `../spec/platforms/react-native.md`. Bridge shapes:
`../spec/wrapper-bridge.md`. Package `@geoiphub/traffic-react-native` 0.9.0.

```
react-native/
  package.json, tsconfig.json
  src/index.ts, src/types.ts, src/NativeGeoIPHub.ts (TurboModule spec, codegen)
  android/        Kotlin module calling com.geoiphub:traffic-android (exact version pin)
  ios/            Swift module calling GHTraffic; podspec for React Native autolinking
  plugin/         Expo config plugin (queries snippet, Play project number)
  example/        bare React Native sample, and an Expo prebuild sample
```

Rules: no logic in JS; promises never reject; call `setWrapper("react-native" | "expo", version)` before
`start`. Open risk: the iOS SDK is a Swift package while React Native still links native modules with
CocoaPods; use React Native's SPM dependency support in the podspec, or vendor the XCFramework, and record the
choice here.
