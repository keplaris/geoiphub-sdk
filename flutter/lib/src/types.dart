import 'package:flutter/foundation.dart';

import 'codec.dart';

enum Collection { full, strict }

enum GeoIPHubAction { allow, block }

enum DecisionState { pending, allow, block }

enum Verdict { allow, challenge, block }

enum Mode { monitor, enforce }

enum ScamRisk { none, elevated, high }

enum LogLevel { none, error, warn, info, debug }

enum MotionOnCheck { sensitive, always, never }

enum GeoIPHubModule {
  scam,
  input,
  motion,
  networkProbes,
  attestation,
  touchBehaviour,
  accessibilitySummary,
  remoteAccessQuery,
  hostLocation,
}

enum ErrorCode {
  notStarted('not_started'),
  invalidArgument('invalid_argument'),
  consentRequired('consent_required'),
  disabled('disabled'),
  badKey('bad_key'),
  offline('offline'),
  timeout('timeout'),
  network('network'),
  rateLimited('rate_limited'),
  checkLimit('check_limit'),
  unavailable('unavailable'),
  protocol('protocol'),
  unsupportedPlatform('unsupported_platform'),
  internal('internal');

  const ErrorCode(this.wire);

  final String wire;

  static ErrorCode? fromWire(Object? raw) {
    for (final code in ErrorCode.values) {
      if (code.wire == raw) return code;
    }
    return null;
  }
}

@immutable
class SdkError {
  const SdkError({
    required this.code,
    required this.message,
    required this.retryable,
  });

  factory SdkError.fromMap(Map<String, Object?> map) => SdkError(
        code: ErrorCode.fromWire(map['code']) ?? ErrorCode.internal,
        message: asString(map['message']) ?? '',
        retryable: asBool(map['retryable']),
      );

  static SdkError? maybeFrom(Object? raw) =>
      raw is Map ? SdkError.fromMap(asMap(raw)) : null;

  final ErrorCode code;
  final String message;
  final bool retryable;

  Map<String, Object?> toMap() => <String, Object?>{
        'code': code.wire,
        'message': message,
        'retryable': retryable,
      };

  @override
  String toString() => 'SdkError(${code.wire}: $message)';
}

@immutable
class BlockScreenText {
  const BlockScreenText({required this.title, required this.message});

  final String title;
  final String message;

  Map<String, Object?> toMap() => <String, Object?>{
        'title': title,
        'message': message,
      };
}

@immutable
class InlineOptions {
  const InlineOptions({required this.hosts});

  final List<String> hosts;

  Map<String, Object?> toMap() => <String, Object?>{
        'hosts': List<String>.of(hosts),
      };
}

@immutable
class Modules {
  const Modules({
    this.scam = true,
    this.input = true,
    this.motion = true,
    this.networkProbes = true,
    this.attestation = true,
    this.touchBehaviour = false,
    this.accessibilitySummary = false,
    this.remoteAccessQuery = false,
    this.hostLocation = false,
  });

  final bool scam;
  final bool input;
  final bool motion;
  final bool networkProbes;
  final bool attestation;
  final bool touchBehaviour;
  final bool accessibilitySummary;
  final bool remoteAccessQuery;
  final bool hostLocation;

  Map<String, Object?> toMap() => <String, Object?>{
        'scam': scam,
        'input': input,
        'motion': motion,
        'networkProbes': networkProbes,
        'attestation': attestation,
        'touchBehaviour': touchBehaviour,
        'accessibilitySummary': accessibilitySummary,
        'remoteAccessQuery': remoteAccessQuery,
        'hostLocation': hostLocation,
      };
}

@immutable
class GeoIPHubOptions {
  const GeoIPHubOptions({
    this.collection = Collection.full,
    this.consentRequired = false,
    this.childDirected = false,
    this.monitorOnly = false,
    this.blockScreen = false,
    this.blockScreenText,
    this.modules = const Modules(),
    this.inline,
    this.checkTimeout = const Duration(milliseconds: 2500),
    this.motionOnCheck = MotionOnCheck.sensitive,
    this.logLevel = LogLevel.warn,
    this.playCloudProjectNumber,
    this.endpoint,
  });

  final Collection collection;
  final bool consentRequired;
  final bool childDirected;
  final bool monitorOnly;
  final bool blockScreen;
  final BlockScreenText? blockScreenText;
  final Modules modules;
  final InlineOptions? inline;
  final Duration checkTimeout;
  final MotionOnCheck motionOnCheck;
  final LogLevel logLevel;
  final int? playCloudProjectNumber;
  final String? endpoint;

  Map<String, Object?> toMap() => <String, Object?>{
        'collection': collection.name,
        'consentRequired': consentRequired,
        'childDirected': childDirected,
        'monitorOnly': monitorOnly,
        'blockScreen': blockScreen,
        'blockScreenText': blockScreenText?.toMap(),
        'modules': modules.toMap(),
        'inline': inline?.toMap(),
        'checkTimeoutMs': checkTimeout.inMilliseconds,
        'motionOnCheck': motionOnCheck.name,
        'logLevel': logLevel.name,
        'playCloudProjectNumber': playCloudProjectNumber,
        'endpoint': endpoint,
      };
}

@immutable
class HostLocation {
  const HostLocation({
    required this.latitude,
    required this.longitude,
    this.accuracy,
    this.timestamp,
    this.mock = false,
  });

  final double latitude;
  final double longitude;
  final double? accuracy;
  final DateTime? timestamp;
  final bool mock;

  Map<String, Object?> toMap() => <String, Object?>{
        'latitude': latitude,
        'longitude': longitude,
        'accuracy': accuracy,
        'timestampMs': timestamp?.millisecondsSinceEpoch,
        'mock': mock,
      };
}

@immutable
class Decision {
  const Decision({
    required this.state,
    required this.enforced,
    required this.mode,
    required this.failOpen,
    this.decided,
    this.verdict,
    this.error,
  });

  factory Decision.fromMap(Map<String, Object?> map) => Decision(
        state: byName(DecisionState.values, map['state']) ?? DecisionState.allow,
        enforced: asBool(map['enforced']),
        decided: byName(GeoIPHubAction.values, map['decided']),
        mode: byName(Mode.values, map['mode']) ?? Mode.monitor,
        verdict: byName(Verdict.values, map['verdict']),
        failOpen: asBool(map['failOpen']),
        error: SdkError.maybeFrom(map['error']),
      );

  factory Decision.failedOpen(SdkError error) => Decision(
        state: DecisionState.allow,
        enforced: false,
        mode: Mode.monitor,
        failOpen: true,
        error: error,
      );

  final DecisionState state;
  final bool enforced;
  final GeoIPHubAction? decided;
  final Mode mode;
  final Verdict? verdict;
  final bool failOpen;
  final SdkError? error;

  Map<String, Object?> toMap() => <String, Object?>{
        'state': state.name,
        'enforced': enforced,
        'decided': decided?.name,
        'mode': mode.name,
        'verdict': verdict?.name,
        'failOpen': failOpen,
        'error': error?.toMap(),
      };
}

@immutable
class CheckResult {
  const CheckResult({
    required this.action,
    required this.mode,
    required this.scamRisk,
    required this.agent,
    required this.reasons,
    required this.failOpen,
    this.decided,
    this.verdict,
    this.score,
    this.token,
    this.tokenExpiresAt,
    this.sessionId,
    this.error,
  });

  factory CheckResult.fromMap(Map<String, Object?> map) {
    final reasons = map['reasons'];
    final expiresAtMs = asInt(map['tokenExpiresAtMs']);
    return CheckResult(
      action: byName(GeoIPHubAction.values, map['action']) ?? GeoIPHubAction.allow,
      decided: byName(GeoIPHubAction.values, map['decided']),
      verdict: byName(Verdict.values, map['verdict']),
      mode: byName(Mode.values, map['mode']) ?? Mode.monitor,
      score: asInt(map['score']),
      scamRisk: byName(ScamRisk.values, map['scamRisk']) ?? ScamRisk.none,
      agent: asString(map['agent']) ?? 'none',
      reasons: reasons is List
          ? List<String>.unmodifiable(reasons.whereType<String>())
          : const <String>[],
      token: asString(map['token']),
      tokenExpiresAt: expiresAtMs == null
          ? null
          : DateTime.fromMillisecondsSinceEpoch(expiresAtMs, isUtc: true),
      sessionId: asString(map['sessionId']),
      failOpen: asBool(map['failOpen']),
      error: SdkError.maybeFrom(map['error']),
    );
  }

  factory CheckResult.failedOpen(SdkError error) => CheckResult(
        action: GeoIPHubAction.allow,
        mode: Mode.monitor,
        scamRisk: ScamRisk.none,
        agent: 'none',
        reasons: const <String>[],
        failOpen: true,
        error: error,
      );

  final GeoIPHubAction action;
  final GeoIPHubAction? decided;
  final Verdict? verdict;
  final Mode mode;
  final int? score;
  final ScamRisk scamRisk;
  final String agent;
  final List<String> reasons;
  final String? token;
  final DateTime? tokenExpiresAt;
  final String? sessionId;
  final bool failOpen;
  final SdkError? error;

  Map<String, Object?> toMap() => <String, Object?>{
        'action': action.name,
        'decided': decided?.name,
        'verdict': verdict?.name,
        'mode': mode.name,
        'score': score,
        'scamRisk': scamRisk.name,
        'agent': agent,
        'reasons': List<String>.of(reasons),
        'token': token,
        'tokenExpiresAtMs': tokenExpiresAt?.millisecondsSinceEpoch,
        'sessionId': sessionId,
        'failOpen': failOpen,
        'error': error?.toMap(),
      };
}
