import 'dart:async';
import 'dart:convert';

import 'package:crypto/crypto.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import 'codec.dart';
import 'events.dart';
import 'types.dart';

abstract final class GeoIPHub {
  static const String version = '0.9.0';
  static const String protocolVersion = '1.0';

  static const String _wrapperName = 'flutter';
  static const MethodChannel _methods =
      MethodChannel('com.geoiphub.traffic/methods');
  static const EventChannel _events =
      EventChannel('com.geoiphub.traffic/events');

  static StreamController<GeoIPHubEvent>? _hubController;
  static StreamSubscription<Object?>? _native;

  static bool get _supported =>
      !kIsWeb &&
      (defaultTargetPlatform == TargetPlatform.android ||
          defaultTargetPlatform == TargetPlatform.iOS);

  static const SdkError _unsupported = SdkError(
    code: ErrorCode.unsupportedPlatform,
    message: 'The GeoIPHub native SDK is not available on this platform.',
    retryable: false,
  );

  static Future<void> start(
    String appKey, {
    GeoIPHubOptions options = const GeoIPHubOptions(),
  }) =>
      _run('start', <String, Object?>{
        'appKey': appKey,
        'options': options.toMap(),
        'wrapper': _wrapperName,
        'wrapperVersion': version,
      });

  static Future<void> stop() => _run('stop');

  static Future<Decision> decision() async {
    final (value, error) = await _invoke('decision');
    if (error != null) return Decision.failedOpen(error);
    if (value is! Map) {
      return Decision.failedOpen(_internal('Malformed decision from the native SDK.'));
    }
    return Decision.fromMap(asMap(value));
  }

  static Future<String?> sessionId() async {
    final (value, _) = await _invoke('sessionId');
    return asString(value);
  }

  static Future<CheckResult> check(
    String action, {
    String? nonce,
    Duration? timeout,
  }) async {
    final (value, error) = await _invoke('check', <String, Object?>{
      'action': action,
      'nonce': nonce,
      'timeoutMs': timeout?.inMilliseconds ?? 0,
    });
    if (error != null) return CheckResult.failedOpen(error);
    if (value is! Map) {
      return CheckResult.failedOpen(_internal('Malformed check result from the native SDK.'));
    }
    return CheckResult.fromMap(asMap(value));
  }

  static Future<void> identify(String? accountId) =>
      _run('identify', <String, Object?>{'accountId': accountId});

  static String accountHash(String appKey, String accountId) {
    final digest =
        sha256.convert(utf8.encode('gh-acct-v1\n$appKey\n$accountId'));
    return base64Url.encode(digest.bytes).replaceAll('=', '');
  }

  static Future<void> setConsent(bool granted) =>
      _run('setConsent', <String, Object?>{'granted': granted});

  static Future<void> setModuleEnabled(GeoIPHubModule module, bool enabled) =>
      _run('setModuleEnabled', <String, Object?>{
        'module': module.name,
        'enabled': enabled,
      });

  static Future<void> setLocation(HostLocation? location) =>
      _run('setLocation', <String, Object?>{'location': location?.toMap()});

  static Future<Map<String, String>> headers(Uri url, String method) async {
    final (value, _) = await _invoke('headers', <String, Object?>{
      'url': url.toString(),
      'method': method,
    });
    final out = <String, String>{};
    if (value is Map) {
      value.forEach((Object? key, Object? header) {
        if (key is String && header is String) out[key] = header;
      });
    }
    return out;
  }

  static Future<String?> linkToken() async {
    final (value, _) = await _invoke('linkToken');
    return asString(value);
  }

  static Future<void> showBlockScreen() => _run('showBlockScreen');

  static Stream<GeoIPHubEvent> get events =>
      Stream<GeoIPHubEvent>.multi((MultiStreamController<GeoIPHubEvent> c) {
        final replayCurrent = _native != null || !_supported;
        final subscription = _hub.stream.listen(c.add);
        c.onCancel = subscription.cancel;
        if (replayCurrent) {
          decision().then((Decision current) {
            if (c.hasListener) c.add(DecisionChanged(current));
          });
        }
      });

  static StreamController<GeoIPHubEvent> get _hub =>
      _hubController ??= StreamController<GeoIPHubEvent>.broadcast(
        onListen: _attachNative,
        onCancel: _detachNative,
      );

  static void _attachNative() {
    if (!_supported || _native != null) return;
    _native = _events.receiveBroadcastStream().listen(
      (Object? raw) {
        final event = parseEvent(raw);
        if (event != null) _hub.add(event);
      },
      onError: (Object error) {
        _emit(ErrorEvent(_internal('Event channel error: $error')));
      },
    );
  }

  static void _detachNative() {
    final native = _native;
    _native = null;
    native?.cancel();
  }

  static void _emit(GeoIPHubEvent event) {
    final hub = _hubController;
    if (hub != null && hub.hasListener) hub.add(event);
  }

  static SdkError _internal(String message) =>
      SdkError(code: ErrorCode.internal, message: message, retryable: false);

  static Future<void> _run(String method, [Map<String, Object?>? arguments]) async {
    await _invoke(method, arguments);
  }

  static Future<(Object?, SdkError?)> _invoke(
    String method, [
    Map<String, Object?>? arguments,
  ]) async {
    if (!_supported) return (null, _unsupported);
    try {
      final value = await _methods.invokeMethod<Object?>(method, arguments);
      return (value, null);
    } on MissingPluginException {
      return (null, _unsupported);
    } on PlatformException catch (e) {
      final error = SdkError(
        code: ErrorCode.fromWire(e.code) ?? ErrorCode.internal,
        message: e.message ?? 'Native call $method failed.',
        retryable: false,
      );
      _emit(ErrorEvent(error));
      return (null, error);
    } catch (e) {
      final error = _internal('Native call $method failed: $e');
      _emit(ErrorEvent(error));
      return (null, error);
    }
  }
}
