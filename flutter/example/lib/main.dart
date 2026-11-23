import 'dart:async';

import 'package:flutter/material.dart' hide Action;
import 'package:geoiphub_traffic/geoiphub_traffic.dart';

const String appKey = 'ak_test_xxxxxxxxxxxxxxxxxxxxxxxx';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  GeoIPHub.start(
    appKey,
    options: const GeoIPHubOptions(
      inline: InlineOptions(hosts: <String>['api.example.com']),
      logLevel: LogLevel.debug,
    ),
  );
  runApp(const ExampleApp());
}

class ExampleApp extends StatelessWidget {
  const ExampleApp({super.key});

  @override
  Widget build(BuildContext context) {
    return const MaterialApp(
      title: 'GeoIPHub example',
      home: ExampleHome(),
    );
  }
}

class ExampleHome extends StatefulWidget {
  const ExampleHome({super.key});

  @override
  State<ExampleHome> createState() => _ExampleHomeState();
}

class _ExampleHomeState extends State<ExampleHome> {
  final List<String> _log = <String>[];
  StreamSubscription<GeoIPHubEvent>? _events;
  String _decision = 'pending';

  @override
  void initState() {
    super.initState();
    _events = GeoIPHub.events.listen(_onEvent);
  }

  @override
  void dispose() {
    _events?.cancel();
    super.dispose();
  }

  void _onEvent(GeoIPHubEvent event) {
    final line = switch (event) {
      SessionStarted(:final sessionId) => 'session $sessionId',
      DecisionChanged(:final decision) => 'decision ${decision.state.name}',
      Blocked(:final decision) => 'blocked (${decision.mode.name})',
      CheckCompleted(:final result) => 'check ${result.action.name} score ${result.score}',
      ErrorEvent(:final error) => 'error ${error.code.wire}',
    };
    if (event is DecisionChanged) _decision = event.decision.state.name;
    _add(line);
  }

  void _add(String line) {
    if (!mounted) return;
    setState(() => _log.insert(0, line));
  }

  Future<void> _check(String action) async {
    final r = await GeoIPHub.check(action, nonce: 'example-nonce');
    if (r.action == Action.block) {
      _add('$action blocked');
      return;
    }
    final token = r.token;
    _add('$action ${r.verdict?.name ?? 'no verdict'} token ${token == null ? 'none' : '${token.length} chars'}');
  }

  Future<void> _signedRequest() async {
    final client = GeoIPHubHttpClient();
    try {
      final res = await client.get(Uri.parse('https://api.example.com/v1/ping'));
      _add('inline request ${res.statusCode}');
    } catch (e) {
      _add('inline request failed: $e');
    } finally {
      client.close();
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('GeoIPHub ${GeoIPHub.version} beta')),
      body: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: <Widget>[
            Text('Session decision: $_decision'),
            const SizedBox(height: 16),
            Wrap(
              spacing: 8,
              runSpacing: 8,
              children: <Widget>[
                FilledButton(onPressed: () => _check('login'), child: const Text('Check login')),
                OutlinedButton(onPressed: () => _check('test_block'), child: const Text('test_block')),
                OutlinedButton(onPressed: () => _check('test_scam_high'), child: const Text('test_scam_high')),
                OutlinedButton(onPressed: _signedRequest, child: const Text('Signed request')),
                OutlinedButton(onPressed: GeoIPHub.showBlockScreen, child: const Text('Block screen')),
              ],
            ),
            const SizedBox(height: 16),
            Expanded(
              child: ListView.separated(
                itemCount: _log.length,
                separatorBuilder: (BuildContext context, int index) => const Divider(height: 1),
                itemBuilder: (BuildContext context, int index) => Padding(
                  padding: const EdgeInsets.symmetric(vertical: 8),
                  child: Text(_log[index]),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
