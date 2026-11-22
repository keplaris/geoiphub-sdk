Map<String, Object?> asMap(Object? raw) {
  if (raw is! Map) return const <String, Object?>{};
  return raw.map<String, Object?>(
    (Object? key, Object? value) => MapEntry<String, Object?>('$key', value),
  );
}

String? asString(Object? value) => value is String ? value : null;

int? asInt(Object? value) => value is num ? value.toInt() : null;

bool asBool(Object? value, {bool orElse = false}) =>
    value is bool ? value : orElse;

T? byName<T extends Enum>(List<T> values, Object? raw) {
  if (raw is! String) return null;
  for (final value in values) {
    if (value.name == raw) return value;
  }
  return null;
}
