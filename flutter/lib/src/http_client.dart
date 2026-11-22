import 'package:http/http.dart' as http;

import 'geoiphub.dart';

class GeoIPHubHttpClient extends http.BaseClient {
  GeoIPHubHttpClient([http.Client? inner]) : _inner = inner ?? http.Client();

  final http.Client _inner;

  @override
  Future<http.StreamedResponse> send(http.BaseRequest request) async {
    final extra = await GeoIPHub.headers(request.url, request.method);
    if (extra.isNotEmpty) request.headers.addAll(extra);
    return _inner.send(request);
  }

  @override
  void close() => _inner.close();
}
