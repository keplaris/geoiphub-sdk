# React Native and Expo integration guide

Status: **beta (0.9.0)**. Outline; the full guide is written in W12.

## Install

```bash
npm install @geoiphub/traffic-react-native@0.9.0
npx pod-install   # only while React Native autolinking still needs it; the iOS SDK itself is a Swift package
```

Expo (development build): add `"plugins": ["@geoiphub/traffic-react-native"]` to `app.json`, then
`npx expo prebuild`. Expo Go is not supported (no native code).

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
