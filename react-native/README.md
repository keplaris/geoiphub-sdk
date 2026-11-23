# GeoIPHub for React Native and Expo

> **Public beta, version 0.9.0.** The API is frozen for 0.9.x. New app keys start in monitor mode.

`@geoiphub/traffic-react-native` brings the GeoIPHub app SDK to React Native and Expo. It is a thin
TurboModule over the native Android SDK (`com.geoiphub:traffic-android:0.9.0`) and the native iOS SDK
(`GeoIPHubTraffic` 0.9.0). The JavaScript layer adds no detection logic: it forwards calls, maps types and
makes sure no promise ever rejects.

- React Native 0.74 or later, New Architecture (TurboModule) and the old architecture.
- Expo SDK 51 or later with a development build (`expo prebuild`). Expo Go has no native code.
- Android minSdk 23, compileSdk 36. iOS 15.

## Install

```bash
npm install @geoiphub/traffic-react-native@0.9.0
cd ios && pod install
```

Autolinking registers the module on both platforms. Nothing else is needed: the iOS SDK is compiled into the
`GeoIPHubTrafficReactNative` pod (see [iOS linking](#ios-linking)), and the Android SDK comes from Maven
Central with an exact version pin.

### Expo

```json
{
  "expo": {
    "plugins": [
      ["@geoiphub/traffic-react-native", { "remoteAccessQuery": false, "playCloudProjectNumber": 0 }]
    ]
  }
}
```

```bash
npx expo prebuild
npx expo run:android   # or run:ios
```

| Plugin option | Default | Effect |
|---|---|---|
| `remoteAccessQuery` | `false` | Adds the remote-access `<queries>` block to the Android manifest. Also pass `modules: { remoteAccessQuery: true }` to `start`. Adds an "Installed apps" answer to your Data safety form |
| `playCloudProjectNumber` | `0` | Writes your Google Cloud project number to the manifest; used for Play Integrity when `start` does not pass one |

## Start

Call `start` as early as possible, at the top of your entry file:

```ts
import GeoIPHub from '@geoiphub/traffic-react-native';

GeoIPHub.start('ak_xxxxxxxxxxxxxxxxxxxxxxxx', {
  inline: { hosts: ['api.example.com'] },
});
```

## Check before a sensitive step

```ts
async function login(email: string, password: string) {
  const { nonce } = await api.loginNonce();
  const r = await GeoIPHub.check('login', { nonce });
  if (r.action === 'block') return showBlocked();
  return api.login({ email, password, verdictToken: r.token });
}
```

Send `r.token` to your backend and verify it there (`docs/backend/verify-token.md` in this repository).
`check` always resolves. On any failure the result is `action: 'allow'` with `failOpen: true` and an `error`.

## API

| Call | Returns | Notes |
|---|---|---|
| `start(appKey, options?)` | `void` | Options as in the SDK reference: `collection`, `consentRequired`, `childDirected`, `monitorOnly`, `blockScreen`, `blockScreenText`, `modules`, `inline`, `checkTimeoutMs`, `motionOnCheck` (`sensitive` default, `always`, `never`), `logLevel`, `playCloudProjectNumber`, `endpoint` |
| `stop()` | `void` | Ends the session |
| `getDecision()` | `Promise<Decision>` | Session decision |
| `getSessionId()` | `Promise<string \| null>` | |
| `check(action, { nonce?, timeoutMs? })` | `Promise<CheckResult>` | Never rejects |
| `identify(accountId \| null)` | `void` | Your internal user id, never an email or phone number |
| `accountHash(appKey, accountId)` | `Promise<string>` | Same hash your backend computes |
| `setConsent(granted)` | `void` | Call on every start when `consentRequired` is on |
| `setModuleEnabled(module, enabled)` | `void` | |
| `setLocation({ latitude, longitude, accuracy?, timestampMs?, mock? } \| null)` | `void` | Only with the `hostLocation` module. `mock` is used on Android only |
| `headers(url, method)` | `Promise<Record<string, string>>` | Inline headers for one request, empty when not ready |
| `fetch(input, init?)` | `Promise<Response>` | Global `fetch` with the inline headers added |
| `linkToken()` | `Promise<string \| null>` | 60 s, one-use token for your web page (`?ghl=`) |
| `showBlockScreen()` | `void` | Shows the built-in block screen on demand |
| `addListener(event, cb)` | `Subscription` | `sessionStarted`, `decision`, `blocked`, `checkCompleted`, `error` |
| `version`, `protocolVersion` | `'0.9.0'`, `'1.0'` | |

All types (`Decision`, `CheckResult`, `SdkError`, `GeoIPHubOptions`, `Module`, `ErrorCode`, …) are exported
from the package. A new `decision` listener receives the current decision once, then every change.

```ts
const sub = GeoIPHub.addListener('blocked', () => navigation.navigate('Blocked'));
sub.remove();
```

`protect` and `markSensitive` are native-only in 0.9.0. Call them from your own native code if you need them.

## Inline mode

With `inline.hosts` set, `GeoIPHub.fetch` adds `GeoIPHub-Token` and `GeoIPHub-Proof` to requests for those
hosts only:

```ts
const res = await GeoIPHub.fetch('https://api.example.com/v1/orders', { method: 'POST', body });
```

For another HTTP client, call `await GeoIPHub.headers(url, method)` and add the returned headers.

## Test keys

With an `ak_test_` key the actions `test_allow`, `test_challenge`, `test_block`, `test_scam_high`,
`test_agent_undeclared`, `test_unavailable` and `test_timeout` return fixed results without real traffic.

## Unsupported platforms

On web, in Expo Go, or when the native module is not linked, every call is a no-op and `check` resolves
`allow` with error `unsupported_platform`.

## iOS linking

The native iOS SDK is a Swift package, while React Native links native modules with CocoaPods. This wrapper
compiles the pinned iOS SDK sources into its own pod:

- At `npm pack` the `prepack` script copies `ios/Sources/GeoIPHubTraffic` from the same repository tag into
  `ios/GeoIPHubTraffic/` of the npm package, after checking that its version is the pinned `0.9.0`. When the
  release attaches the integrity framework, it is vendored into `ios/Frameworks/` the same way.
- `GeoIPHubTrafficReactNative.podspec` builds the wrapper and those sources as one module, with the SDK's
  privacy manifest as a resource bundle.

Why this and not React Native's Swift Package support in the podspec: that helper exists only from React
Native 0.75, is marked experimental, and needs extra steps with static frameworks and Expo prebuild, while this
package supports 0.74. Vendoring keeps one pinned native version per wrapper version, works with
`use_frameworks!` in both linkages and with Expo prebuild, and needs no separate CocoaPods trunk pod for the SDK.

Do not also add the `GeoIPHubTraffic` Swift package to the same app target: you would run two SDK copies.

Working from a git checkout instead of npm: run `npm run vendor:ios` in `react-native/` before `pod install`.

## Android

The module depends on `com.geoiphub:traffic-android` with a strict `0.9.0` pin. The SDK's manifest merges
only install-time permissions. The Play Integrity project number comes from `start` options or from the Expo
plugin's manifest entry.

## Example apps

- `example/bare`: React Native 0.76 app with buttons for each test action, inline fetch and the block screen.
- `example/expo`: the same screen as an Expo development build with the config plugin.

## Development

```bash
npm install
npm test          # Jest, mocked native module
npm run typecheck
npm run build     # lib/ and plugin/build/
```

Licence: Apache-2.0.
