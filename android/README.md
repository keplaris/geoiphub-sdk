# Android SDK (placeholder)

Owner: Android workstream (W7). Build against `../spec/SDK-API.md`, `../spec/platforms/kotlin.md` and
`../protocol/`. Status: empty, to be built for 0.9.0.

## Gradle project layout

```
android/
  settings.gradle.kts, build.gradle.kts, gradle/libs.versions.toml, gradlew (wrapper committed)
  traffic/            open library, artifact com.geoiphub:traffic-android, Apache-2.0
  sample/             sample app (start, check, token shown, inline OkHttp call)
  attack-simulator/   app that toggles proxy, VPN, mock location, overlay, automation to see reasons fire
```

## Packages inside `traffic/`

| Package | Job | Signals (plan section 2 rows) |
|---|---|---|
| `com.geoiphub.traffic` | Public API only (`GeoIPHub`, options, results, listener). Nothing else public | |
| `.internal.transport` | OkHttp WebSocket to `/v1/c`, HTTP batch fallback `/v1/e`, backoff, pin check | 49 |
| `.internal.session` | Foreground sessions, `hello` / `welcome`, resume, decision state, monitor / enforce | |
| `.internal.config` | `cfg` cache (no-backup storage), narrowing rules, kill switch | |
| `.internal.collect.device` | Model, OS, ABI, screen, sensors, install id, `ANDROID_ID` HMAC, cert, installer, profile | 16, 17, 23–25, 33 |
| `.internal.collect.network` | Transport, VPN, proxy class + HMAC, private DNS, SIM and network operator | 1–6, 54 |
| `.internal.collect.scam` | Audio mode call state, screen recording / capture callbacks, displays, accessibility summary (opt), `<queries>` boolean (opt) | 18, 19, 34–36, 41 |
| `.internal.collect.input` | Window callback wrapper: generated / injected / obscured counts, touch features (opt), marked fields | 21, 37, 39, 57 |
| `.internal.collect.motion` | 2 s accelerometer and gyro at check, variance buckets | 20 |
| `.internal.netprobe` | Own STUN (`DatagramSocket`), DNS check, v4 / v6 probes | 10, 50–52 |
| `.internal.attest` | Play Integrity standard request, key attestation chain, both bound to the check binding | 31, 42–46 |
| `.internal.account`, `.internal.inline` | Account hash, P-256 Keystore proof key, inline tokens, OkHttp interceptor | 55, 56 |
| `.internal.protect`, `.internal.block` | `protect`, `markSensitive`, block screen activity | 38 |
| `.internal.integrity` | Finds and calls the closed module (below), maps its JSON into `fp.app.integrity_local` | 12–15, 17, 40 |

## Closed integrity module

Lives in the private repository `geoiphub-sdk-integrity` (sibling folder), published as
`com.geoiphub:traffic-integrity`. The open module has **no compile-time dependency** on it: it calls
`com.geoiphub.traffic.integrity.Integrity` by reflection (`version(): String`,
`run(context, set, paramsJson): String`), whose JSON result must match
`protocol/schemas/client/fp.schema.json#/$defs/integrity`. Missing class → `integrity_local: null`.

## Rules

- minSdk 23, compileSdk 36, Java 8 bytecode, explicit API mode, no kotlinx-coroutines, no reflection on
  other apps, no `QUERY_ALL_PACKAGES`, no `READ_PHONE_STATE`.
- Manifest: only the permissions in `../spec/SDK-API.md` section 11.
- Consumer R8 rules in the AAR. Size ≤ 150 KB after R8 (CI checks).
- Contract tests: copy `../protocol/samples` into test resources in the Gradle build; parse every server
  sample; validate produced client messages against the schemas (run `node ../tools/validate-protocol.mjs`
  style checks via a small JVM JSON Schema validator, test scope only).
- Unit tests with Robolectric; instrumented tests on API 23, 30, 35 emulators in CI only.
