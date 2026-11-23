# GeoIPHub Traffic Analyzer for Capacitor and Ionic

`@geoiphub/traffic-capacitor` 0.9.0, **beta**. Apache-2.0.

A thin Capacitor plugin over the native GeoIPHub app SDKs. It adds no logic: every call is forwarded to the
native Android or iOS SDK and the results come back in the shapes of `../spec/wrapper-bridge.md`. The full
API contract is `../spec/SDK-API.md`; this plugin follows `../spec/platforms/capacitor.md`.

| | Version |
|---|---|
| Capacitor | 6 or later (Ionic Angular, React and Vue included) |
| Android | minSdk 23, compileSdk 36; native `com.geoiphub:traffic-android:0.9.0` (exact pin) |
| iOS | 15 or later; native Swift package `GeoIPHubTraffic` 0.9.0 (exact pin) |
| Web | no-op, see below |

## Install

```bash
npm install @geoiphub/traffic-capacitor@0.9.0
npx cap sync
```

Android: the native SDK needs `minSdkVersion = 23` in `android/variables.gradle` (Capacitor's default is
lower). Nothing else: the plugin's Gradle file pulls the native SDK from Maven Central, and the manifest only
merges the install-time permissions listed in the API spec, section 11.

iOS: see "iOS linking" below. No `Info.plist` key and no entitlement are needed.

## Start and check

Start once, as early as possible (for example in `main.ts` before the app mounts):

```ts
import { GeoIPHub } from '@geoiphub/traffic-capacitor';

await GeoIPHub.start({
  appKey: 'ak_xxxxxxxxxxxxxxxxxxxxxxxx',
  options: { inline: { hosts: ['api.example.com'] } },
});
```

Ask for a verdict at the moments that matter and send the token to your backend:

```ts
const { nonce } = await api.checkoutNonce();
const r = await GeoIPHub.check({ action: 'checkout', nonce });
if (r.action === 'block') return showBlocked();
await api.checkout({ verdictToken: r.token });
```

Every promise resolves; none rejects. On any failure the result is `allow` with `failOpen: true` and an
`error` that says why. Only a server `block` on an app key in enforce mode gives `action: 'block'`.

## API

| Method | Returns |
|---|---|
| `start({ appKey, options? })` | `void` |
| `stop()` | `void` |
| `getDecision()` | `Decision` |
| `getSessionId()` | `{ sessionId: string \| null }` |
| `check({ action, nonce?, timeoutMs? })` | `CheckResult` |
| `identify({ accountId })` | `void`; pass your own stable user id, or `null` on sign-out |
| `accountHash({ appKey, accountId })` | `{ hash }`, the same value your backend computes |
| `setConsent({ granted })` | `void` |
| `setModuleEnabled({ module, enabled })` | `void` |
| `setLocation({ location })` | `void`; `{ latitude, longitude, accuracy?, timestampMs?, mock? }` or `null` |
| `headers({ url, method })` | `{ headers }`, empty when the host is not listed in `inline.hosts` |
| `linkToken()` | `{ token: string \| null }`, 60 s, one use, for `?ghl=<token>` on your web page |
| `showBlockScreen()` | `void` |
| `addListener(event, cb)` | `PluginListenerHandle` |
| `removeAllListeners()` | `void` |

Options, results and errors are typed in `dist/esm/definitions.d.ts` (`GeoIPHubOptions`, `Decision`,
`CheckResult`, `SdkError`, `Module`, `ErrorCode` and the rest). The SDK and protocol versions are exported as
`version` (`"0.9.0"`) and `protocolVersion` (`"1.0"`).

### Events

```ts
const sub = await GeoIPHub.addListener('blocked', (decision) => router.navigate('/blocked'));
await GeoIPHub.addListener('checkCompleted', (result) => console.log(result.verdict));
await sub.remove();
```

| Event | Payload |
|---|---|
| `sessionStarted` | `{ sessionId }` |
| `decision` | `Decision`; a new listener also gets the current value once |
| `blocked` | `Decision`, enforced blocks only |
| `checkCompleted` | `CheckResult`, every check including failed ones |
| `error` | `SdkError`, at most one per code per minute |

### Inline mode and `geoiphubFetch`

With `options.inline.hosts` set, requests to those hosts can carry the device-bound inline headers:

```ts
import { geoiphubFetch } from '@geoiphub/traffic-capacitor';

const res = await geoiphubFetch('https://api.example.com/v1/cart', { method: 'POST', body });
```

`geoiphubFetch` asks the native SDK for the headers of this exact URL and method, adds them to your own
headers and calls the global `fetch`. For other HTTP clients, call `GeoIPHub.headers({ url, method })` and
set the returned headers yourself. Headers are never added to hosts that are not listed.

### Test keys

With an `ak_test_` key the actions `test_allow`, `test_challenge`, `test_block`, `test_scam_high`,
`test_agent_undeclared`, `test_unavailable` and `test_timeout` return fixed results without real traffic.

## Web

The web implementation is a no-op: every call resolves at once, checks return `allow` with
`failOpen: true` and error `unsupported_platform`, and `headers` is empty. `accountHash` still returns the
correct hash. For the web part of an Ionic app, use the GeoIPHub website script instead.

## iOS linking

The native iOS SDK is a Swift package. The plugin supports both ways a Capacitor iOS project can be built:

1. **Swift Package Manager (recommended).** The plugin's `Package.swift` depends on the Capacitor Swift
   package and on `https://github.com/keplaris/geoiphub-sdk.git` at exactly `0.9.0`, product
   `GeoIPHubTraffic`. Projects created with `npx cap add ios --packagemanager SPM` pick it up on
   `npx cap sync`; no extra step.
2. **CocoaPods.** `GeoiphubTrafficCapacitor.podspec` is used by projects that still run CocoaPods. Because
   the native SDK has no pod of its own, the published npm package carries the native SDK's Swift sources
   (copied at pack time from this repository at the same 0.9.0 tag, version-checked) and the pod compiles
   them into the plugin. The closed integrity framework is included when it is part of the release.

Why: Capacitor 6 and later support Swift Package Manager for plugins, and the native SDK is only published
as a Swift package, so SPM gives one exact native version with no copy. CocoaPods projects are still
common, so the podspec keeps them working without a separate native pod to publish and keep in step.

## Privacy

The plugin collects nothing itself. What the native SDK collects, the defaults, child mode and strict mode
are described in `../protocol/data-map/DATA-MAP.md`; Play Data safety and App Store privacy answers are in
`../docs/privacy/README.md`.

## Develop

```bash
npm ci
npm run typecheck
npm test
npm run build
```

`test/` runs the TypeScript layer against a mocked native plugin. The Android and iOS plugin classes build
in CI against the native 0.9.0 SDKs. `example/` is a minimal Capacitor app (`npm install`, `npx cap add
android`, `npx cap add ios`, `npm run sync`).
