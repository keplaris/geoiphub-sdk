# Kotlin Multiplatform integration guide

Status: **beta (0.9.0)**. Outline; the full guide is written in W12.

## Install

```kotlin
commonMain.dependencies { implementation("com.geoiphub:traffic-kmp:0.9.0") }
```

On iOS also add the `GeoIPHubTraffic` Swift package to the Xcode app project.

## Start and check

```kotlin
GeoIPHub.start("ak_...")
val r = GeoIPHub.check("login", nonce)
```

API: `../../spec/platforms/kmp.md`.

## Outline still to write (W12)

Compose Multiplatform sample, Ktor client plugin for inline headers.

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
