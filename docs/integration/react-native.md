# React Native and Expo integration guide

Status: **beta (0.9.0)**. Outline; the full guide is written in W12.

## Install

```bash
npm install @geoiphub/traffic-react-native@0.9.0
cd ios && pod install
```

### iOS pod

- The `GeoIPHubTrafficReactNative` pod contains the iOS SDK sources, so `pod install` is the only iOS step. Do not
  also add the `GeoIPHubTraffic` Swift package to the app target (two SDK copies).
- The pod needs **iOS 15** or later. React Native 0.76 and later already default to 15.1. On React Native 0.74
  and 0.75 raise the floor in `ios/Podfile` (`platform :ios, '15.0'`, or set `min_ios_version_supported` to
  `'15.0'`) and the app target's deployment target, then run `pod install` again.
- `use_frameworks!` is not required. The pod builds as a static library (the default) and with
  `use_frameworks! :linkage => :static` or `:dynamic`.
- No `Info.plist` key and no entitlement are needed.

Expo (development build): add `"plugins": ["@geoiphub/traffic-react-native"]` to `app.json`, then
`npx expo prebuild`. On Expo SDK 51 also set the iOS deployment target to 15.0 with `expo-build-properties`
(`["expo-build-properties", { "ios": { "deploymentTarget": "15.0" } }]`); Expo SDK 52 and later already use
15.1. Expo Go is not supported (no native code).

## Start and check

```ts
GeoIPHub.start("ak_...");
const r = await GeoIPHub.check("login", { nonce });
```

API: `../../spec/platforms/react-native.md`.

## Outline still to write (W12)

iOS linking details per React Native version, Expo plugin options, `GeoIPHub.fetch`, sample app.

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
