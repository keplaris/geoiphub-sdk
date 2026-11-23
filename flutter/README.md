# geoiphub_traffic (Flutter)

**Beta (0.9.0).** Flutter plugin for the GeoIPHub app SDK. It forwards every call to the native Android and
iOS SDKs and maps the types; it adds no detection or scoring logic of its own.

- Package: `geoiphub_traffic: 0.9.0`
- Flutter 3.22 or later, Dart 3.4 or later
- Android: minSdk 23, compileSdk 36. Pins `com.geoiphub:traffic-android:0.9.0`
- iOS: 14 or later. Pins the `GeoIPHubTraffic` Swift package 0.9.0
- Web and desktop: every call is a no-op and checks return `allow` with error `unsupported_platform`

API reference: `../spec/platforms/flutter.md` and `../spec/SDK-API.md`.

## Install

```bash
flutter pub add geoiphub_traffic:0.9.0
```

### Android

Nothing to add. The plugin brings `com.geoiphub:traffic-android:0.9.0` from Maven Central and its manifest
merges only install-time permissions. Your app must compile with `compileSdk 36` or later.

For Play Integrity attestation pass your Cloud project number in `playCloudProjectNumber`. For the optional
remote-access check add the manifest snippet from the Android guide and turn on `remoteAccessQuery`.

### iOS

The plugin supports both iOS dependency managers Flutter uses:

| Flutter setup | How the native SDK is linked |
|---|---|
| Swift Package Manager enabled (Flutter 3.24 or later, `flutter config --enable-swift-package-manager`) | `ios/geoiphub_traffic/Package.swift` depends on `https://github.com/keplaris/geoiphub-sdk.git`, exact version `0.9.0`, product `GeoIPHubTraffic`. Xcode resolves it; no extra step |
| CocoaPods (default) | The published package contains the native iOS sources in `ios/GeoIPHubTrafficVendor/`; the podspec compiles them into the plugin pod. Run `pod install` as usual |

Why both: the native iOS SDK ships only as a Swift package, while most Flutter apps still build their iOS
plugins with CocoaPods. Swift Package Manager is the primary path and is used automatically once you turn
it on. The CocoaPods path compiles the same, pinned 0.9.0 sources, so the behaviour is identical.

Working from a git checkout instead of pub.dev: run `tool/vendor_ios.sh` once to copy the native sources
into `ios/GeoIPHubTrafficVendor/` before `pod install`.

No entitlement and no `Info.plist` key are needed.

## Start

Call `start` once, as early as possible:

```dart
import 'package:flutter/widgets.dart' hide Action;
import 'package:geoiphub_traffic/geoiphub_traffic.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  GeoIPHub.start(
    'ak_xxxxxxxxxxxxxxxxxxxxxxxx',
    options: const GeoIPHubOptions(inline: InlineOptions(hosts: ['api.example.com'])),
  );
  runApp(const App());
}
```

The plugin's `Action` enum has the same name as a Flutter widgets class. Hide one of them
(`import 'package:flutter/material.dart' hide Action;`) or import the plugin with a prefix.

## Check a moment

```dart
Future<void> signUp() async {
  final nonce = await api.signupNonce();
  final r = await GeoIPHub.check('signup', nonce: nonce);
  if (r.action == Action.block) return showBlocked();
  await api.signUp(verdictToken: r.token);
}
```

Futures always complete with a value, never with an error. On any failure the result is `allow` with
`failOpen == true` and an `error`. Send `r.token` to your backend and verify it there
(`../docs/backend/verify-token.md`).

## Session decision and events

```dart
final decision = await GeoIPHub.decision();
final sessionId = await GeoIPHub.sessionId();

final sub = GeoIPHub.events.listen((event) {
  switch (event) {
    case SessionStarted(:final sessionId):
      debugPrint('session $sessionId');
    case DecisionChanged(:final decision):
      debugPrint('decision ${decision.state.name}');
    case Blocked():
      navigator.pushNamed('/blocked');
    case CheckCompleted(:final result):
      debugPrint('check ${result.action.name}');
    case ErrorEvent(:final error):
      debugPrint('error ${error.code.wire}');
  }
});
```

Each new listener receives the current decision once, then live events. `sub.cancel()` stops it.

## Accounts

```dart
await GeoIPHub.identify(user.id);
await GeoIPHub.identify(null);
final hash = GeoIPHub.accountHash(appKey, user.id);
```

Pass your own stable internal id, never an email or phone number. `accountHash` runs in Dart and gives the
same value as the token's `uh` claim and the backend helpers.

## Inline mode

With `inline.hosts` set, the SDK signs requests to those hosts:

```dart
final client = GeoIPHubHttpClient();
final res = await client.get(Uri.parse('https://api.example.com/v1/orders'));

final headers = await GeoIPHub.headers(Uri.parse('https://api.example.com/v1/pay'), 'POST');
```

`GeoIPHubHttpClient` wraps any `package:http` client (`GeoIPHubHttpClient(myClient)`). Hosts that are not
listed never get the headers.

## Privacy controls

```dart
await GeoIPHub.setConsent(true);
await GeoIPHub.setModuleEnabled(GeoIPHubModule.touchBehaviour, false);
await GeoIPHub.setLocation(HostLocation(latitude: 52.52, longitude: 13.40, accuracy: 25));
```

With `consentRequired: true` nothing is collected or sent until `setConsent(true)`. The SDK never asks for
location; `setLocation` only matters with the `hostLocation` module on.

## Other calls

| Call | Use |
|---|---|
| `GeoIPHub.linkToken()` | 60 s one-use token; open your web page with `?ghl=<token>` to join the web and app sessions |
| `GeoIPHub.showBlockScreen()` | Shows the built-in block screen on demand (for testing) |
| `GeoIPHub.stop()` | Ends the session and removes the block screen |
| `GeoIPHub.version`, `GeoIPHub.protocolVersion` | `0.9.0`, `1.0` |

`protect` and `markSensitive` are native-only in 0.9.0.

## Test keys

With an `ak_test_` key the actions `test_allow`, `test_challenge`, `test_block`, `test_scam_high`,
`test_agent_undeclared`, `test_unavailable` and `test_timeout` return fixed results without real traffic.

## Example

`example/` is a skeleton app. Generate its platform folders and run it:

```bash
cd example
flutter create --platforms=android,ios --org com.geoiphub.example .
flutter run
```

## Development

```bash
flutter pub get
flutter analyze
flutter test
```

Tests mock the method and event channels, so they run without a device.

## Licence

Apache-2.0, see `LICENSE`.
