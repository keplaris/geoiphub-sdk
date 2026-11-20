# Android (Kotlin and Java) integration guide

Status: **beta (0.9.0)**. Outline; the full guide is written in W12.

## Install

```kotlin
dependencies { implementation("com.geoiphub:traffic-android:0.9.0") }
```

Maven Central, minSdk 23. R8 rules ship in the AAR; nothing to add.

## Start

```kotlin
GeoIPHub.start(this, "ak_...")   // Application.onCreate
```

## Check before a sensitive step

`GeoIPHub.check("login", nonce)` (suspend or callback). See `../../spec/platforms/kotlin.md`.

## Optional

- Play Integrity: link your Google Cloud project in the dashboard and pass `playCloudProjectNumber`.
- Inline mode with OkHttp: `addInterceptor(GeoIPHub.interceptor())` and `inline = InlineOptions(hosts = ...)`.
- Protect payment screens from overlays: `GeoIPHub.protect(activity)`.
- Remote-access app check (off by default): add the `<queries>` snippet from this guide's appendix and
  `modules = Modules(remoteAccessQuery = true)`. It adds an "Installed apps" Data safety answer.
- Consent, strict mode, child mode: `../../spec/SDK-API.md` section 10.

## Outline still to write (W12)

Manifest merge result, Java snippet, Compose block screen, WebView link token, sample app walkthrough,
attack simulator app.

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
