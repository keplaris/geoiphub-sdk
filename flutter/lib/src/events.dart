import 'codec.dart';
import 'types.dart';

sealed class GeoIPHubEvent {
  const GeoIPHubEvent();
}

final class SessionStarted extends GeoIPHubEvent {
  const SessionStarted(this.sessionId);

  final String sessionId;
}

final class DecisionChanged extends GeoIPHubEvent {
  const DecisionChanged(this.decision);

  final Decision decision;
}

final class Blocked extends GeoIPHubEvent {
  const Blocked(this.decision);

  final Decision decision;
}

final class CheckCompleted extends GeoIPHubEvent {
  const CheckCompleted(this.result);

  final CheckResult result;
}

final class ErrorEvent extends GeoIPHubEvent {
  const ErrorEvent(this.error);

  final SdkError error;
}

GeoIPHubEvent? parseEvent(Object? raw) {
  final envelope = asMap(raw);
  final type = envelope['type'];
  final data = asMap(envelope['data']);
  if (type == 'sessionStarted') {
    final sessionId = asString(data['sessionId']);
    return sessionId == null ? null : SessionStarted(sessionId);
  }
  if (type == 'decision') return DecisionChanged(Decision.fromMap(data));
  if (type == 'blocked') return Blocked(Decision.fromMap(data));
  if (type == 'checkCompleted') return CheckCompleted(CheckResult.fromMap(data));
  if (type == 'error') return ErrorEvent(SdkError.fromMap(data));
  return null;
}
