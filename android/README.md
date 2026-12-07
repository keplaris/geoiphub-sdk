# Android SDK

Status: **beta, 0.9.0**. Built against `../spec/SDK-API.md`, `../spec/platforms/kotlin.md` and `../protocol/`.
Artifact `com.geoiphub:traffic-android:0.9.0`, source https://github.com/keplaris/geoiphub-sdk.

## Build and test

JDK 17 and the Android SDK (platform 36) are needed. The Gradle wrapper is committed.

```bash
./gradlew :traffic:testDebugUnitTest            # JVM unit and contract tests
node tools/validate-produced.mjs                # produced messages against ../protocol/schemas
./gradlew :traffic:assembleRelease :traffic:sizeReport
./gradlew :sample:assembleDebug                 # sample app
./gradlew :traffic:connectedDebugAndroidTest    # device or emulator tests (CI runs API 26, 30, 34)
```

With the closed integrity module checked out next to this repository, add
`-Pgeoiphub.integrityDir=../../geoiphub-sdk-integrity/android` to build the sample with it.

## Gradle project layout

```
android/
  settings.gradle.kts, build.gradle.kts, gradle/libs.versions.toml, gradlew (wrapper committed)
  traffic/            open library, artifact com.geoiphub:traffic-android, Apache-2.0
  sample/             sample app (start, check, token shown, inline OkHttp call)
  tools/              validate-produced.mjs (contract check of the messages the unit tests write)
```

The attack simulator app is planned and not in 0.9.0.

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
`com.geoiphub.traffic.integrity.Integrity` by reflection (`moduleVersion(): String`,
`run(context, set, paramsJson): String`), whose JSON result must match
`protocol/schemas/client/fp.schema.json#/$defs/integrity`. Missing class → `integrity_local: null`.

## Rules

- The optional remote-access query list is in `traffic/remote-access-queries.xml`; a host that turns on
  `remoteAccessQuery` copies its `<queries>` block into its own manifest.
- minSdk 23, compileSdk 36, Java 8 bytecode, explicit API mode, no kotlinx-coroutines, no reflection on
  other apps, no `QUERY_ALL_PACKAGES`, no `READ_PHONE_STATE`.
- Manifest: only the permissions in `../spec/SDK-API.md` section 11.
- Consumer R8 rules in the AAR. The release AAR is 194.3 KB (0.9.0). The target is 150 KB; CI fails above 200 KB.
- Contract tests: unit tests read `../protocol/samples` in place, parse every server sample, and write the
  client messages the SDK produces to `traffic/build/contract/<group>/`; `tools/validate-produced.mjs`
  validates them with the repository's own schema validator (`../tools/lib/schema.mjs`).
- JVM unit tests (no Robolectric needed: the engine runs against a fake platform and a manual clock); instrumented tests on API 26, 30, 34 emulators in CI only.
