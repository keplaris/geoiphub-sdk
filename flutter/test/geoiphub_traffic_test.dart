import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:geoiphub_traffic/geoiphub_traffic.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';

const MethodChannel methods = MethodChannel('com.geoiphub.traffic/methods');
const EventChannel events = EventChannel('com.geoiphub.traffic/events');

const Map<String, Object?> checkPayload = <String, Object?>{
  'action': 'allow',
  'decided': 'block',
  'verdict': 'block',
  'mode': 'monitor',
  'score': 81,
  'scamRisk': 'elevated',
  'agent': 'declared:shopbot',
  'reasons': <Object?>['proxy_residential', 'emulator'],
  'token': 'eyJ.test.token',
  'tokenExpiresAtMs': 1795000120000,
  'sessionId': '6f1c2a4e-9b3d-4c5e-8a7f-0123456789ab',
  'failOpen': false,
  'error': null,
};

const Map<String, Object?> blockDecision = <String, Object?>{
  'state': 'block',
  'enforced': true,
  'decided': 'block',
  'mode': 'enforce',
  'verdict': 'block',
  'failOpen': false,
  'error': null,
};

const Map<String, Object?> pendingDecision = <String, Object?>{
  'state': 'pending',
  'enforced': false,
  'decided': null,
  'mode': 'monitor',
  'verdict': null,
  'failOpen': false,
  'error': null,
};

Future<void> settle() => Future<void>.delayed(const Duration(milliseconds: 20));

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  final calls = <MethodCall>[];

  void answer(Object? Function(MethodCall call) handler) {
    messenger.setMockMethodCallHandler(methods, (MethodCall call) async {
      calls.add(call);
      return handler(call);
    });
  }

  Map<Object?, Object?> argsOf(String method) =>
      calls.firstWhere((MethodCall c) => c.method == method).arguments
          as Map<Object?, Object?>;

  setUp(() {
    calls.clear();
    debugDefaultTargetPlatformOverride = TargetPlatform.android;
  });

  tearDown(() {
    messenger.setMockMethodCallHandler(methods, null);
    messenger.setMockStreamHandler(events, null);
    debugDefaultTargetPlatformOverride = null;
  });

  group('constants', () {
    test('versions', () {
      expect(GeoIPHub.version, '0.9.0');
      expect(GeoIPHub.protocolVersion, '1.0');
    });
  });

  group('start', () {
    test('default options match the bridge defaults', () {
      expect(const GeoIPHubOptions().toMap(), <String, Object?>{
        'collection': 'full',
        'consentRequired': false,
        'childDirected': false,
        'monitorOnly': false,
        'blockScreen': false,
        'blockScreenText': null,
        'modules': <String, Object?>{
          'scam': true,
          'input': true,
          'motion': true,
          'networkProbes': true,
          'attestation': true,
          'touchBehaviour': false,
          'accessibilitySummary': false,
          'remoteAccessQuery': false,
          'hostLocation': false,
        },
        'inline': null,
        'checkTimeoutMs': 2500,
        'motionOnCheck': 'sensitive',
        'logLevel': 'warn',
        'playCloudProjectNumber': null,
        'endpoint': null,
      });
    });

    test('sends the key, wrapper and serialised options', () async {
      answer((_) => null);
      await GeoIPHub.start(
        'ak_test_abcdefghijklmnopqrstuvwx',
        options: const GeoIPHubOptions(
          collection: Collection.strict,
          consentRequired: true,
          childDirected: true,
          monitorOnly: true,
          blockScreen: true,
          blockScreenText: BlockScreenText(title: 'T', message: 'M'),
          modules: Modules(motion: false, touchBehaviour: true),
          inline: InlineOptions(hosts: <String>['api.example.com', '*.example.org']),
          checkTimeout: Duration(seconds: 4),
          motionOnCheck: MotionOnCheck.always,
          logLevel: LogLevel.debug,
          playCloudProjectNumber: 123456789012,
          endpoint: 'wss://staging.example.com',
        ),
      );
      expect(calls.single.method, 'start');
      final args = argsOf('start');
      expect(args['appKey'], 'ak_test_abcdefghijklmnopqrstuvwx');
      expect(args['wrapper'], 'flutter');
      expect(args['wrapperVersion'], '0.9.0');
      final options = args['options']! as Map<Object?, Object?>;
      expect(options['collection'], 'strict');
      expect(options['consentRequired'], true);
      expect(options['childDirected'], true);
      expect(options['monitorOnly'], true);
      expect(options['blockScreen'], true);
      expect(options['blockScreenText'], <String, Object?>{'title': 'T', 'message': 'M'});
      final modules = options['modules']! as Map<Object?, Object?>;
      expect(modules['motion'], false);
      expect(modules['touchBehaviour'], true);
      expect(modules['scam'], true);
      expect(options['inline'], <String, Object?>{
        'hosts': <Object?>['api.example.com', '*.example.org'],
      });
      expect(options['checkTimeoutMs'], 4000);
      expect(options['motionOnCheck'], 'always');
      expect(options['logLevel'], 'debug');
      expect(options['playCloudProjectNumber'], 123456789012);
      expect(options['endpoint'], 'wss://staging.example.com');
    });

    test('completes when the native call fails', () async {
      answer((_) => throw const PlatformException(code: 'internal', message: 'boom'));
      await expectLater(GeoIPHub.start('ak_bad'), completes);
      await expectLater(GeoIPHub.stop(), completes);
    });
  });

  group('check', () {
    test('maps the native result', () async {
      answer((MethodCall call) => call.method == 'check' ? checkPayload : null);
      final r = await GeoIPHub.check(
        'login',
        nonce: 'n-123',
        timeout: const Duration(milliseconds: 1500),
      );
      final args = argsOf('check');
      expect(args['action'], 'login');
      expect(args['nonce'], 'n-123');
      expect(args['timeoutMs'], 1500);
      expect(r.action, GeoIPHubAction.allow);
      expect(r.decided, GeoIPHubAction.block);
      expect(r.verdict, Verdict.block);
      expect(r.mode, Mode.monitor);
      expect(r.score, 81);
      expect(r.scamRisk, ScamRisk.elevated);
      expect(r.agent, 'declared:shopbot');
      expect(r.reasons, <String>['proxy_residential', 'emulator']);
      expect(r.token, 'eyJ.test.token');
      expect(
        r.tokenExpiresAt,
        DateTime.fromMillisecondsSinceEpoch(1795000120000, isUtc: true),
      );
      expect(r.sessionId, '6f1c2a4e-9b3d-4c5e-8a7f-0123456789ab');
      expect(r.failOpen, false);
      expect(r.error, isNull);
      expect(r.toMap(), checkPayload);
    });

    test('default timeout is sent as zero', () async {
      answer((_) => checkPayload);
      await GeoIPHub.check('signup');
      final args = argsOf('check');
      expect(args['timeoutMs'], 0);
      expect(args['nonce'], isNull);
    });

    test('maps a native fail-open result with its error', () async {
      answer((_) => <String, Object?>{
            'action': 'allow',
            'mode': 'monitor',
            'scamRisk': 'none',
            'agent': 'none',
            'reasons': <Object?>[],
            'failOpen': true,
            'error': <String, Object?>{
              'code': 'timeout',
              'message': 'No verdict within 2500 ms.',
              'retryable': true,
            },
          });
      final r = await GeoIPHub.check('payment');
      expect(r.failOpen, true);
      expect(r.token, isNull);
      expect(r.error!.code, ErrorCode.timeout);
      expect(r.error!.retryable, true);
    });

    test('fails open on a platform exception', () async {
      answer((_) => throw const PlatformException(code: 'internal', message: 'boom'));
      final r = await GeoIPHub.check('login');
      expect(r.action, GeoIPHubAction.allow);
      expect(r.failOpen, true);
      expect(r.token, isNull);
      expect(r.scamRisk, ScamRisk.none);
      expect(r.agent, 'none');
      expect(r.error!.code, ErrorCode.internal);
      expect(r.error!.message, 'boom');
    });

    test('keeps a known error code from a platform exception', () async {
      answer((_) => throw const PlatformException(code: 'invalid_argument'));
      final r = await GeoIPHub.check('Bad Name');
      expect(r.error!.code, ErrorCode.invalidArgument);
    });

    test('fails open with unsupported_platform when the plugin is missing', () async {
      final r = await GeoIPHub.check('login');
      expect(r.action, GeoIPHubAction.allow);
      expect(r.failOpen, true);
      expect(r.error!.code, ErrorCode.unsupportedPlatform);
    });

    test('fails open on a malformed result', () async {
      answer((_) => 'nonsense');
      final r = await GeoIPHub.check('login');
      expect(r.failOpen, true);
      expect(r.error!.code, ErrorCode.internal);
    });
  });

  group('unsupported platforms', () {
    test('every call is a no-op', () async {
      debugDefaultTargetPlatformOverride = TargetPlatform.linux;
      answer((_) => checkPayload);
      await GeoIPHub.start('ak_test_abcdefghijklmnopqrstuvwx');
      final r = await GeoIPHub.check('login');
      final d = await GeoIPHub.decision();
      expect(r.action, GeoIPHubAction.allow);
      expect(r.error!.code, ErrorCode.unsupportedPlatform);
      expect(d.state, DecisionState.allow);
      expect(d.failOpen, true);
      expect(d.error!.code, ErrorCode.unsupportedPlatform);
      expect(await GeoIPHub.sessionId(), isNull);
      expect(await GeoIPHub.linkToken(), isNull);
      expect(await GeoIPHub.headers(Uri.parse('https://api.example.com/'), 'GET'), isEmpty);
      expect(calls, isEmpty);
    });

    test('events deliver the fail-open decision once', () async {
      debugDefaultTargetPlatformOverride = TargetPlatform.macOS;
      final got = <GeoIPHubEvent>[];
      final sub = GeoIPHub.events.listen(got.add);
      await settle();
      await sub.cancel();
      expect(got, hasLength(1));
      final d = (got.single as DecisionChanged).decision;
      expect(d.error!.code, ErrorCode.unsupportedPlatform);
    });
  });

  group('state', () {
    test('decision maps every field', () async {
      answer((MethodCall call) => call.method == 'decision' ? blockDecision : null);
      final d = await GeoIPHub.decision();
      expect(d.state, DecisionState.block);
      expect(d.enforced, true);
      expect(d.decided, GeoIPHubAction.block);
      expect(d.mode, Mode.enforce);
      expect(d.verdict, Verdict.block);
      expect(d.failOpen, false);
      expect(d.toMap(), blockDecision);
    });

    test('decision with unknown values falls back to allow and monitor', () async {
      answer((_) => <String, Object?>{'state': 'weird', 'mode': 'other'});
      final d = await GeoIPHub.decision();
      expect(d.state, DecisionState.allow);
      expect(d.mode, Mode.monitor);
      expect(d.decided, isNull);
    });

    test('session id and link token', () async {
      answer((MethodCall call) {
        if (call.method == 'sessionId') return 'sid-1';
        if (call.method == 'linkToken') return 'ghl-token';
        return null;
      });
      expect(await GeoIPHub.sessionId(), 'sid-1');
      expect(await GeoIPHub.linkToken(), 'ghl-token');
    });
  });

  group('controls', () {
    test('identify, consent, modules, location and block screen', () async {
      answer((_) => null);
      await GeoIPHub.identify('user-42');
      await GeoIPHub.identify(null);
      await GeoIPHub.setConsent(true);
      await GeoIPHub.setModuleEnabled(GeoIPHubModule.networkProbes, false);
      await GeoIPHub.setLocation(HostLocation(
        latitude: 52.52,
        longitude: 13.405,
        accuracy: 25,
        timestamp: DateTime.fromMillisecondsSinceEpoch(1795000000000, isUtc: true),
        mock: true,
      ));
      await GeoIPHub.setLocation(null);
      await GeoIPHub.showBlockScreen();
      expect(calls.map((MethodCall c) => c.method), <String>[
        'identify',
        'identify',
        'setConsent',
        'setModuleEnabled',
        'setLocation',
        'setLocation',
        'showBlockScreen',
      ]);
      expect(calls[0].arguments, <String, Object?>{'accountId': 'user-42'});
      expect(calls[1].arguments, <String, Object?>{'accountId': null});
      expect(calls[2].arguments, <String, Object?>{'granted': true});
      expect(calls[3].arguments, <String, Object?>{'module': 'networkProbes', 'enabled': false});
      expect(calls[4].arguments, <String, Object?>{
        'location': <String, Object?>{
          'latitude': 52.52,
          'longitude': 13.405,
          'accuracy': 25.0,
          'timestampMs': 1795000000000,
          'mock': true,
        },
      });
      expect(calls[5].arguments, <String, Object?>{'location': null});
    });

    test('module wire names', () {
      expect(GeoIPHubModule.values.map((GeoIPHubModule m) => m.name), <String>[
        'scam',
        'input',
        'motion',
        'networkProbes',
        'attestation',
        'touchBehaviour',
        'accessibilitySummary',
        'remoteAccessQuery',
        'hostLocation',
      ]);
    });

    test('error code wire names', () {
      expect(ErrorCode.values.map((ErrorCode c) => c.wire), <String>[
        'not_started',
        'invalid_argument',
        'consent_required',
        'disabled',
        'bad_key',
        'offline',
        'timeout',
        'network',
        'rate_limited',
        'check_limit',
        'unavailable',
        'protocol',
        'unsupported_platform',
        'internal',
      ]);
      expect(ErrorCode.fromWire('bad_key'), ErrorCode.badKey);
      expect(ErrorCode.fromWire('nope'), isNull);
    });
  });

  group('accountHash', () {
    test('matches the reference vectors', () {
      expect(
        GeoIPHub.accountHash('ak_test_abcdefghijklmnopqrstuvwx', 'user-42'),
        'prAMwGxhbpMjlNWbpj_F0a-EmBLIpgVuWUz66aSjgZ8',
      );
      expect(
        GeoIPHub.accountHash(
          'ak_ABCDEFGHIJKLMNOPQRSTUVWX',
          '8f14e45f-ceea-467f-a0e6-5a7d7e2f9c01',
        ),
        'XsnPTsMytjyrgPQs5UGenyYZjabFzdqf1ews_b8WUw4',
      );
    });
  });

  group('headers', () {
    test('returns the native headers', () async {
      answer((_) => <String, Object?>{'GeoIPHub-Token': 'tok', 'GeoIPHub-Proof': 'proof'});
      final h = await GeoIPHub.headers(Uri.parse('https://api.example.com/v1/pay?x=1'), 'POST');
      expect(h, <String, String>{'GeoIPHub-Token': 'tok', 'GeoIPHub-Proof': 'proof'});
      expect(argsOf('headers'), <String, Object?>{
        'url': 'https://api.example.com/v1/pay?x=1',
        'method': 'POST',
      });
    });

    test('returns an empty map on failure', () async {
      answer((_) => throw const PlatformException(code: 'internal'));
      expect(await GeoIPHub.headers(Uri.parse('https://api.example.com/'), 'GET'), isEmpty);
    });

    test('http client adds inline headers', () async {
      answer((_) => <String, Object?>{'GeoIPHub-Token': 'tok', 'GeoIPHub-Proof': 'proof'});
      http.BaseRequest? seen;
      final client = GeoIPHubHttpClient(MockClient((http.Request request) async {
        seen = request;
        return http.Response('ok', 200);
      }));
      final res = await client.post(Uri.parse('https://api.example.com/v1/pay'), body: 'x');
      client.close();
      expect(res.statusCode, 200);
      expect(seen!.headers['GeoIPHub-Token'], 'tok');
      expect(seen!.headers['GeoIPHub-Proof'], 'proof');
      expect(argsOf('headers')['method'], 'POST');
    });

    test('http client sends the request unchanged when there are no headers', () async {
      answer((_) => <String, Object?>{});
      http.BaseRequest? seen;
      final client = GeoIPHubHttpClient(MockClient((http.Request request) async {
        seen = request;
        return http.Response('ok', 200);
      }));
      await client.get(Uri.parse('https://other.example.net/'), headers: <String, String>{'A': 'b'});
      client.close();
      expect(seen!.headers.containsKey('GeoIPHub-Token'), false);
      expect(seen!.headers['A'], 'b');
    });
  });

  group('events', () {
    test('parses every native event in order', () async {
      answer((MethodCall call) => call.method == 'decision' ? pendingDecision : null);
      messenger.setMockStreamHandler(
        events,
        MockStreamHandler.inline(
          onListen: (Object? arguments, MockStreamHandlerEventSink sink) {
            sink.success(<String, Object?>{'type': 'decision', 'data': pendingDecision});
            sink.success(<String, Object?>{
              'type': 'sessionStarted',
              'data': <String, Object?>{'sessionId': 'sid-1'},
            });
            sink.success(<String, Object?>{'type': 'blocked', 'data': blockDecision});
            sink.success(<String, Object?>{'type': 'checkCompleted', 'data': checkPayload});
            sink.success(<String, Object?>{
              'type': 'error',
              'data': <String, Object?>{
                'code': 'offline',
                'message': 'No network.',
                'retryable': true,
              },
            });
            sink.success(<String, Object?>{'type': 'future', 'data': <String, Object?>{}});
          },
        ),
      );
      final got = <GeoIPHubEvent>[];
      final sub = GeoIPHub.events.listen(got.add);
      await settle();
      await sub.cancel();
      expect(got, hasLength(5));
      expect((got[0] as DecisionChanged).decision.state, DecisionState.pending);
      expect((got[1] as SessionStarted).sessionId, 'sid-1');
      expect((got[2] as Blocked).decision.enforced, true);
      expect((got[3] as CheckCompleted).result.score, 81);
      final error = (got[4] as ErrorEvent).error;
      expect(error.code, ErrorCode.offline);
      expect(error.retryable, true);
    });

    test('a later listener gets the current decision once', () async {
      answer((MethodCall call) => call.method == 'decision' ? blockDecision : null);
      messenger.setMockStreamHandler(
        events,
        MockStreamHandler.inline(
          onListen: (Object? arguments, MockStreamHandlerEventSink sink) {
            sink.success(<String, Object?>{'type': 'decision', 'data': blockDecision});
          },
        ),
      );
      final first = <GeoIPHubEvent>[];
      final second = <GeoIPHubEvent>[];
      final a = GeoIPHub.events.listen(first.add);
      await settle();
      final b = GeoIPHub.events.listen(second.add);
      await settle();
      await a.cancel();
      await b.cancel();
      expect(first, hasLength(1));
      expect(second, hasLength(1));
      expect((second.single as DecisionChanged).decision.state, DecisionState.block);
    });

    test('bridge failures are reported as error events', () async {
      answer((MethodCall call) {
        if (call.method == 'identify') {
          throw const PlatformException(code: 'internal', message: 'bridge down');
        }
        return pendingDecision;
      });
      messenger.setMockStreamHandler(
        events,
        MockStreamHandler.inline(
          onListen: (Object? arguments, MockStreamHandlerEventSink sink) {},
        ),
      );
      final got = <GeoIPHubEvent>[];
      final sub = GeoIPHub.events.listen(got.add);
      await settle();
      await GeoIPHub.identify('user-42');
      await settle();
      await sub.cancel();
      final errors = got.whereType<ErrorEvent>().toList();
      expect(errors, hasLength(1));
      expect(errors.single.error.message, 'bridge down');
    });
  });
}
