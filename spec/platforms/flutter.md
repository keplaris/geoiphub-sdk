# Flutter (Dart)

Package: `geoiphub_traffic: 0.9.0` (pub.dev, verified publisher). Flutter ≥ 3.22, Dart ≥ 3.4. Method channel
`com.geoiphub.traffic/methods`, event channel `com.geoiphub.traffic/events`, payloads as in
`../wrapper-bridge.md`.

```dart
class GeoIPHub {
  static const String version = '0.9.0';
  static const String protocolVersion = '1.0';

  static Future<void> start(String appKey, {GeoIPHubOptions options = const GeoIPHubOptions()});
  static Future<void> stop();
  static Future<Decision> decision();
  static Future<String?> sessionId();
  static Future<CheckResult> check(String action, {String? nonce, Duration? timeout});
  static Future<void> identify(String? accountId);
  static String accountHash(String appKey, String accountId);
  static Future<void> setConsent(bool granted);
  static Future<void> setModuleEnabled(GeoIPHubModule module, bool enabled);
  static Future<void> setLocation(HostLocation? location);
  static Future<Map<String, String>> headers(Uri url, String method);
  static Future<String?> linkToken();
  static Future<void> showBlockScreen();
  static Stream<GeoIPHubEvent> get events;
}

sealed class GeoIPHubEvent {}
final class SessionStarted extends GeoIPHubEvent { final String sessionId; }
final class DecisionChanged extends GeoIPHubEvent { final Decision decision; }
final class Blocked extends GeoIPHubEvent { final Decision decision; }
final class CheckCompleted extends GeoIPHubEvent { final CheckResult result; }
final class ErrorEvent extends GeoIPHubEvent { final SdkError error; }
```

`GeoIPHubOptions`, `Decision`, `CheckResult`, `SdkError` are immutable classes with the fields of
`../SDK-API.md` (camelCase, enums `Collection`, `GeoIPHubAction` (named so it does not clash with Flutter's `Action` widget), `MotionOnCheck`, `Verdict`, `Mode`, `ScamRisk`, `ErrorCode`,
`GeoIPHubModule`). Futures always complete with a value, never an error. `accountHash` is pure Dart
(`package:crypto` is allowed). A `GeoIPHubHttpClient` (wraps `package:http` `BaseClient`) adds inline headers.
On web and desktop every call is a no-op with `unsupported_platform`.

## Example

```dart
void main() {
  WidgetsFlutterBinding.ensureInitialized();
  GeoIPHub.start('ak_xxxxxxxxxxxxxxxxxxxxxxxx',
      options: const GeoIPHubOptions(inline: InlineOptions(hosts: ['api.example.com'])));
  runApp(const App());
}

Future<void> signUp() async {
  final nonce = await api.signupNonce();
  final r = await GeoIPHub.check('signup', nonce: nonce);
  if (r.action == GeoIPHubAction.block) return showBlocked();
  await api.signUp(verdictToken: r.token);
}
```
