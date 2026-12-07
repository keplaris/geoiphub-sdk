# Developing the GeoIPHub app SDK

This page is for a developer who joins the team. Read it once from top to bottom. It explains what the SDK
does, where the code lives, how to build and test each platform, and the rules you must follow.

The server side has its own page in the main repository: `server/apps/core/src/traffic-analyzer/APP-SDK.md`
(branch `sdk/integration`). Read it after this one.

## 1. What the SDK does

An app adds the SDK and calls `start` with an app key (`ak_...`) from the GeoIPHub dashboard. The SDK opens a
session with our edge, sends facts about the device, the app and the network, and gets a decision back. Before
a sensitive action (login, signup, payment) the app calls `check(action, nonce)`. The answer has a signed
verdict token. The app sends that token to its own backend. The backend verifies the token offline with our
public keys (JWKS) and then decides.

```
 App + SDK                      Edge (s.geoiphub.com)                Core (scoring)            Customer backend
 ─────────                      ─────────────────────                ──────────────            ────────────────
 start(appKey)
   hello, fp, ev, udp ───────▶  WebSocket wss://.../v1/c  ─────────▶ hello, ingest, decide
                                (fallback: POST /v1/e + poll)        scores the session
   ◀──────── decision ────────  (monitor or enforce, action)  ◀──────
 check("login", nonce) ──────▶  ─────────────────────────────────▶  check: attestation,
                                                                     rules, lists, rescore
   ◀──── verdict + token ─────  ◀──────────────────────────────────  signs Ed25519 token
 app sends token ────────────────────────────────────────────────────────────────────────▶ verify token
                                GET /.well-known/jwks.json  ◀───────────────────────────── (cached 1 h)
```

Key facts:

- Transport: one WebSocket per session (`wss://s.geoiphub.com/v1/c?k=<appKey>&v=1`). When the socket fails or
  is blocked, the SDK sends HTTP batches to `POST /v1/e` and waits for answers with `poll` messages
  (`protocol/README.md`, sections 2 and 3).
- The SDK never throws into the host app. When the edge cannot be reached, `check()` fails open
  (`failOpen: true`).
- Tokens are compact JWS, `alg: EdDSA`. Spec: `protocol/token/TOKEN-SPEC.md`.
- New app keys start in **monitor** mode. Most detections run in **shadow** (stored, never block).

## 2. Repository map

| Path | What lives there |
|---|---|
| `protocol/` | The wire contract: JSON Schemas, samples, token spec and vectors, reason catalogue, data map, versioning rules. Single source of truth |
| `spec/` | Public SDK API: `SDK-API.md` (all platforms), `platforms/*.md` (per language), `wrapper-bridge.md` (how wrappers call the native SDKs) |
| `android/` | Native Android SDK (`traffic/`), sample app (`sample/`), contract checker (`tools/validate-produced.mjs`) |
| `ios/` | Native iOS SDK sources and tests, sample app, `scripts/measure-size.sh`. The SwiftPM manifest is the root `Package.swift` |
| `react-native/` | React Native and Expo wrapper (TypeScript, Android Kotlin, iOS Swift, Expo config plugin), examples in `example/bare` and `example/expo` |
| `flutter/` | Flutter plugin `geoiphub_traffic`, example in `example/` |
| `capacitor/` | Capacitor plugin, example in `example/` |
| `kmp/` | Kotlin Multiplatform facade (`traffic-kmp/`), Compose sample (`sample/`), a fake native layer for CI without the Android build (`native-fake/`) |
| `unity/` | Unity package `com.geoiphub.traffic`, .NET tests in `tests-dotnet/` |
| `docs/integration/` | One integration guide per platform |
| `docs/backend/` | Token verifiers in Node, Python, Go, Java and PHP, each tested against the token vectors |
| `docs/privacy/` | Store form guidance (`README.md`) and generated answers (`generated/`, never edit by hand) |
| `tools/` | Contract validator, token vector maker, privacy answer generator. Node only, no npm dependencies |
| `.github/workflows/` | CI (section 7) |
| `RELEASING.md` | Accounts, secrets and release steps |

### The private integrity module

The tamper checks (emulator, root, jailbreak, hooking, debugger and similar) are closed source. They live in
the private repository `keplaris/geoiphub-sdk-integrity`. Its `INTERFACE.md` is the only contract.

- **No compile-time link.** The open SDK finds the module at run time:
  - Android: `Class.forName("com.geoiphub.traffic.integrity.Integrity")`, then `moduleVersion()` and
    `run(context, set, paramsJson)` (`android/.../internal/integrity/IntegrityBridge.kt`).
  - iOS: `NSClassFromString("GHIntegrity")`, then `+moduleVersion` and `+runWithSet:params:`
    (`ios/Sources/GeoIPHubTraffic/Integrity/IntegrityBridge.swift`).
- **How it ships.** Android: a separate AAR, `com.geoiphub:traffic-integrity`. iOS:
  `GeoIPHubIntegrity.xcframework.zip` attached to this repository's GitHub Release and referenced by a binary
  target in `Package.swift`. Wrappers copy the xcframework in when `GEOIPHUB_INTEGRITY_XCFRAMEWORK` is set at
  pack time.
- **When it is absent** (or its major.minor does not match the SDK), the SDK works normally and sends
  `integrity_local: null`. Tests run without it.
- To build the Android sample with it: `-Pgeoiphub.integrityDir=../../geoiphub-sdk-integrity/android`.

## 3. The protocol

| What | Where |
|---|---|
| Message schemas | `protocol/schemas/client/`, `server/`, `api/`, `token/`, `common.schema.json` |
| Samples (valid, invalid, forward-compatible) | `protocol/samples/`, mapped to schemas in `samples/manifest.json` |
| Token spec | `protocol/token/TOKEN-SPEC.md` |
| Test keys, test JWKS, token vectors | `protocol/token/test-keys.json`, `test-jwks.json`, `vectors/` |
| Reason catalogue | `protocol/reasons/catalogue.json` (source) and `README.md` (generated) |
| Data map | `protocol/data-map/data-map.json` (source) and `DATA-MAP.md` (generated) |
| Versioning rules | `protocol/VERSIONING.md` |

Rules:

1. **Protocol changes go first.** Change schemas, samples, the data map and the catalogue here. Then the server
   ships support. Only then an SDK may send the new field. An SDK never ships a field the production server
   does not accept.
2. **Minor change** (new optional field, new message type, new reason, new data-map row): bump `pv` by one.
   Receivers ignore unknown fields, so old SDKs and old servers keep working.
3. **Breaking change**: `v: 2`, its own schema folder, and the server accepts v1 and v2 together for at least
   12 months after the first SDK that sends v2.
4. Run the contract check after every protocol change:

```bash
node tools/validate-protocol.mjs           # check
node tools/validate-protocol.mjs --write   # regenerate DATA-MAP.md, reasons README, privacy answers, PrivacyInfo.xcprivacy
```

Never edit generated files by hand. Edit the JSON source and run `--write`.

The server keeps a pinned copy of this folder in `server/apps/core/src/traffic-analyzer/sdk-protocol/`
(main repository). Its `VERSION` file names the commit of this repository it was copied from.

## 4. Each platform

CI runs on GitHub-hosted runners: `ubuntu-latest` for JVM, Node and Flutter jobs, `macos-latest` for iOS and
KMP. Use the same tools locally.

### Android

- Tools: JDK 17, Android SDK platform 36, Gradle wrapper (committed), AGP 8.13.2, Kotlin 2.2.21. Min SDK 23.
- Folder: `android/`.

```bash
cd android
./gradlew :traffic:testDebugUnitTest              # unit and contract tests (JVM)
node tools/validate-produced.mjs traffic/build/contract
./gradlew :traffic:lintRelease
./gradlew :traffic:assembleRelease :traffic:sizeReport
./gradlew :sample:installDebug                    # sample app on a device or emulator
./gradlew :traffic:connectedDebugAndroidTest      # instrumented tests (CI: API 26, 30, 34)
```

- Size: `sizeReport` prints the size of `traffic-release.aar` and fails above 200 KB (`-Pgeoiphub.aarBudgetKb`
  changes it). 0.9.0 is 194.3 KB; the target in `spec/SDK-API.md` section 18 is 150 KB.
- Release unit tests are turned off on purpose: they would run against R8-renamed classes.

### iOS

- Tools: Xcode 27 (iOS 15 is the lowest target it can build), Swift tools 5.9; the code must build clean in
  Swift 6 language mode with warnings as errors.
- Folder: `ios/`, manifest `Package.swift` at the root.

```bash
node ios/Tests/contract/mock-edge.mjs 8787 &
node ios/Tests/contract/mock-edge.mjs 8788 --no-ws &
DEST=$(xcrun simctl list devices available | grep -m1 "iPhone " | grep -oE "[0-9A-F-]{36}")
TEST_RUNNER_GH_MOCK_EDGE=ws://127.0.0.1:8787 TEST_RUNNER_GH_MOCK_EDGE_HTTP_ONLY=ws://127.0.0.1:8788 \
  xcodebuild test -scheme GeoIPHubTraffic -destination "id=$DEST" -derivedDataPath .build/dd -quiet
node ios/Tests/contract/validate-ios-output.mjs
ios/scripts/measure-size.sh
```

- Sample app: `ios/Sample/GeoIPHubSample.xcodeproj`. Set the launch environment `GH_APP_KEY` and `GH_ENDPOINT`
  (test keys and debug builds only).
- Size: `measure-size.sh` builds the arm64 module twice and sums all sections. It fails above 600 KB at -O
  (the Swift Package Manager default) or above 520 KB at -Osize (what the React Native, Flutter and Capacitor
  pods use for Release). 0.9.0 on the CI runner: 580.5 KB and 505.5 KB (Xcode 27.2: 566.5 KB and 491.9 KB).

### React Native and Expo

- Tools: Node 22 (CI), npm. Dev dependency React Native 0.76.9; apps need React Native 0.74 or later.
- Folder: `react-native/`.

```bash
cd react-native
npm ci
npm run typecheck && npm test -- --ci && npm run build
node scripts/vendor-ios.mjs && npm pack --dry-run --ignore-scripts && rm -rf ios/GeoIPHubTraffic
```

- `vendor-ios.mjs` copies `ios/Sources/GeoIPHubTraffic` into the package; `prepack` does it on publish.
- Examples: `example/bare` (React Native 0.76) and `example/expo` (development build with the config plugin).

### Flutter

- Tools: Flutter stable, Dart 3.4 or later, Flutter 3.22 or later.
- Folder: `flutter/`.

```bash
cd flutter
flutter pub get && flutter analyze --no-fatal-infos && flutter test
cd example && flutter create --platforms=android,ios --org com.geoiphub.example . && flutter run
```

- `tool/vendor_ios.sh` copies the iOS sources into `ios/GeoIPHubTrafficVendor` before a publish.

### Capacitor

- Tools: Node 22 (CI), npm. Apps need Capacitor 6 or later.
- Folder: `capacitor/`.

```bash
cd capacitor
npm ci && npm run typecheck && npm test && npm run build && npm pack --dry-run --ignore-scripts
```

- Example: `example/` (`npm install`, `npx cap add android`, `npx cap add ios`, `npm run sync`).

### Kotlin Multiplatform

- Tools: JDK 17, Kotlin 2.2.21, AGP 8.13.2, a Mac for the iOS targets.
- Folder: `kmp/`. When `../android` exists, Gradle uses the Android SDK from source (included build); without
  it, pass `-Pgeoiphub.nativeFake=true`.

```bash
cd kmp
./gradlew :traffic-kmp:testDebugUnitTest :traffic-kmp:iosSimulatorArm64Test
```

- Sample: `sample/` is a separate Compose Multiplatform build (Android app and iOS entry point).

### Unity

- Tools: .NET 8 SDK for the core tests; Unity 2022.3 for EditMode tests.
- Folder: `unity/com.geoiphub.traffic`.

```bash
dotnet test unity/tests-dotnet --configuration Release --nologo
```

- The EditMode job in CI runs only when the `UNITY_LICENSE` secret exists.
- Sample: `Samples~/Demo` (import it from the Package Manager).

### Token verifiers (`docs/backend/`)

Each verifier checks the vectors in `protocol/token/vectors/`. Set `GEOIPHUB_VECTORS` to that folder.

```bash
export GEOIPHUB_VECTORS=$PWD/protocol/token/vectors
(cd docs/backend/node && node --test)
(cd docs/backend/python && python3 test_vectors.py)
(cd docs/backend/go && go test ./...)
(cd docs/backend/java && javac -d build *.java && java -cp build VectorTest)
(cd docs/backend/php && php test_vectors.php)
```

## 5. End-to-end tests

### Mock edge (no server needed)

`ios/Tests/contract/mock-edge.mjs` is a small edge in Node. It answers `hello`, `fp`, `check` and the other
messages with fixed answers. `--no-ws` makes it refuse WebSocket so the HTTP batch and `poll` path runs. The
iOS live-socket tests use it (section 4).

### A real local edge

Run core and the edge from the main repository on your machine. The steps are in `APP-SDK.md`, section 6
(databases, core, edge with `wrangler dev --local`, then a test key from the local dashboard). Then:

```bash
cd android
GEOIPHUB_E2E_ENDPOINT=<your local edge URL> GEOIPHUB_E2E_KEY=ak_test_... \
  ./gradlew :traffic:testDebugUnitTest --tests '*LiveEdgeE2ETest*'
```

```bash
TEST_RUNNER_GH_E2E_EDGE=<your local edge URL> TEST_RUNNER_GH_E2E_KEY=ak_test_... \
  xcodebuild test -scheme GeoIPHubTraffic -destination "id=$DEST" -only-testing:GeoIPHubTrafficTests/LocalEdgeE2ETests
```

Optional: `GEOIPHUB_E2E_APP_ID` / `GH_E2E_BUNDLE_ID` (app id the key allows) and `GEOIPHUB_E2E_OUT` /
`GH_E2E_OUT` (write the exchanged messages to a file). Without the endpoint and key the tests are skipped.

**Never point a local harness at `s.geoiphub.com`.** Use a test key or a debug build against your own edge.

### Test keys and magic actions

A test key starts with `ak_test_`. Its tokens carry `env: "test"`. With a test key, `check()` gives fixed
results for these actions:

| Action | Result |
|---|---|
| `test_allow`, `test_challenge`, `test_block` | That verdict |
| `test_scam_high` | Scam risk high |
| `test_agent_undeclared` | An undeclared automation agent |
| `test_unavailable` | The server answers `err unavailable` |
| `test_timeout` | The server never answers, so the SDK times out |

Any other action on a test key returns `allow` with a test token.

## 6. Add a new device signal or reason

Follow these steps in order. Each step is a separate pull request where possible.

1. **Protocol** (this repository).
   - Add the field to the right schema in `protocol/schemas/client/` (usually `fp.schema.json`) and add
     samples in `protocol/samples/`.
   - Add a data-map row in `protocol/data-map/data-map.json`: what, why, platforms, module, default, permission,
     form, retention, child mode, Google Play and Apple categories. The validator refuses a field without one.
   - For a new reason, add it to `protocol/reasons/catalogue.json` with `status: "beta-shadow"`.
   - Run `node tools/validate-protocol.mjs --write`. This regenerates `DATA-MAP.md`, the reasons README, the
     privacy answers in `docs/privacy/generated/` and `PrivacyInfo.xcprivacy`. Then run it without `--write`.
2. **Server** (main repository, branch `sdk/integration`, folder `server/apps/core/src/traffic-analyzer/`).
   - Copy the protocol into `sdk-protocol/` and update `sdk-protocol/VERSION`.
   - Read the fact in `scoring/app/facts.ts`, add the reason to `scoring/app/reasons.ts` with `shadow` status,
     and fire it in `scoring/app/app.scorer.ts`. Add specs. The catalogue spec fails until code and catalogue
     agree.
   - Add a dashboard label in `platform/src/app/(dashboard)/traffic-analyzer/reason-labels.ts` and public docs
     in `docs/content/docs/app-sdk/reasons.mdx`.
   - Deploy the server.
3. **SDK collectors** (this repository), only after the server accepts the field.
   - Android: a collector under `android/traffic/src/main/kotlin/com/geoiphub/traffic/internal/collect/`,
     wired in `AndroidPlatform.buildFacts`.
   - iOS: a collector under `ios/Sources/GeoIPHubTraffic/Collect/`, wired in `Core/Engine+Facts.swift`.
   - Respect the module switch and child mode from the data-map row. Add unit tests; the contract tests then
     check the produced messages against the schema.
4. **Shadow first.** The reason is stored in `shadow_reasons` and never blocks. It goes live only after
   calibration (precision 0.98 or more on 500 or more labelled sessions from 2 or more apps), by changing the
   status in the catalogue and in `reasons.ts` together.

## 7. CI

| Workflow | Runs on | What it checks |
|---|---|---|
| `contract.yml` | every pull request, push to `main` | `node tools/validate-protocol.mjs`; every workflow file parses |
| `android.yml` | changes in `android/`, `protocol/`, `tools/`; tags | unit tests, produced messages against the schemas, lint, AAR and sample build, AAR size gate, instrumented tests on API 26, 30, 34; on a tag, the Maven Central publish job |
| `ios.yml` | changes in `ios/`, `Package.swift`, `protocol/`, `tools/`; tags | SwiftPM resolution, Swift 6 build for simulator and device, privacy manifest, consumer resolution; unit, contract and live-socket tests on iPhone and iPad simulators; sample build; size gate; on a tag, the release job |
| `wrappers.yml` | changes in wrapper folders or `ios/Sources/` | React Native, Capacitor, Flutter, KMP, Unity tests; wrapper Swift code against the native iOS sources; KMP header against the Swift facade |
| `verifiers.yml` | changes in `docs/backend/` or `protocol/token/` | the five token verifiers against the vectors |

Run a workflow by hand (every workflow allows it):

```bash
gh workflow run android.yml --ref <branch>
gh run list --workflow android.yml --limit 3
gh run watch <run-id>
gh run rerun <run-id> --failed
```

Or use the **Actions** tab > the workflow > **Run workflow**.

## 8. Rules for contributors

**Privacy**

- No permission beyond the list in the data map. Every permission is install-time; the SDK never asks for a
  runtime permission.
- Never collect: advertising id, IMEI, IMSI, SIM serial, phone number, MAC, Wi-Fi name, installed app list,
  clipboard, key values, screen content, precise location requested by the SDK. On iOS: no hardware
  fingerprint (no boot time, disk space, keyboards or file timestamps).
- Never send content: no text the user types, no screen content, no message bodies.
- Every new field needs a data-map row. Child mode sends no identifiers.
- Retention texts live only in `data-map.json` (`retention_classes`). Today: sessions for the plan's history
  window (7, 30 or 365 days), install link records 12 months after the install was last seen.

**Budgets** (`spec/SDK-API.md` section 18)

- Android AAR target 150 KB (CI gate 200 KB today), iOS arm64 slice target 500 KB (CI gates 600 KB at -O and
  520 KB at -Osize). Do not grow them. Measure before and after a change. Never change how size is measured to
  make a number smaller.
- `start()` main-thread time 5 ms or less, collector CPU 50 ms or less per session, less than 30 KB sent per
  session, 2 MB heap.
- Android dependencies: Kotlin stdlib, OkHttp, Play Integrity (`compileOnly`). iOS: nothing outside the OS.

**API**

- No breaking public API change in 0.9.x. Public API changes start in `spec/SDK-API.md` and apply to every
  platform.
- Defaults stay safe: new app keys in monitor mode, new reasons in shadow, the SDK fails open.

**Code**

- No code comments; clear names instead. Follow the style of the nearby code.
- Tests for every change. The SDK never throws into the host app.

## 9. Server side: where to look (main repository)

All paths are in the main repository, branch `sdk/integration`.

| Path | What |
|---|---|
| `server/apps/core/src/traffic-analyzer/APP-SDK.md` | Server guide for the app SDK: flow, data, keys, local run, tests |
| `server/apps/core/src/traffic-analyzer/TRAFFIC-ANALYZER-CONTRACT.md` | Full contract (sections 11 and 12 cover apps) |
| `server/apps/core/src/traffic-analyzer/edge/` | Cloudflare Worker for `s.geoiphub.com` (Durable Object per session, WebSocket, HTTP batch, JWKS) |
| `server/apps/core/src/traffic-analyzer/traffic-internal.controller.ts` | Internal routes the edge calls: hello, ingest, decide, check, inline, link, probe, jwks |
| `server/apps/core/src/traffic-analyzer/traffic-app.service.ts` | App decide, check, inline, link, probes, purge, test actions |
| `server/apps/core/src/traffic-analyzer/scoring/app/` | App scorer, reasons, decision, facts, network helpers |
| `server/apps/core/src/traffic-analyzer/attest/` | Key attestation, Play Integrity, App Attest, DeviceCheck, check binding |
| `server/apps/core/src/traffic-analyzer/tokens/` | Token signing, keyring, `keygen.ts` |
| `server/apps/core/src/traffic-analyzer/apps/` | App keys, `cfg`, policy, app scoring context |
| `server/apps/core/src/traffic-analyzer/store/` | Tables and repositories, retention purge |
| `server/apps/core/src/traffic-analyzer/sdk-protocol/` | Pinned copy of `protocol/` |
| `server/apps/core/src/traffic-analyzer/sensor/` | Rust sensor: own STUN and DNS echo probes |
| `platform/src/app/(dashboard)/traffic-analyzer/apps/` | Dashboard pages for apps |
| `docs/content/docs/app-sdk/` | Public docs for the app SDK |
