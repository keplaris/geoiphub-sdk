# Unity integration guide

Status: **beta (0.9.0)**. Outline; the full guide is written in W12.

## Install

Package Manager → Add package from git URL →
`https://github.com/keplaris/geoiphub-sdk.git?path=unity/com.geoiphub.traffic#0.9.0`, or OpenUPM
`com.geoiphub.traffic`.

## Start and check

```csharp
GeoIPHubTraffic.Start("ak_...");
var r = await GeoIPHubTraffic.CheckAsync("payment", nonce);
```

API: `../../spec/platforms/unity.md`. In the editor every call returns `Allow` with `UnsupportedPlatform`.

## Outline still to write (W12)

Android Gradle templates, iOS post-build step, IL2CPP notes, sample scene.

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
