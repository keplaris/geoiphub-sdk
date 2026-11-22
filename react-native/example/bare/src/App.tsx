import React, { useEffect, useState } from 'react';
import { Button, SafeAreaView, ScrollView, StyleSheet, Text } from 'react-native';
import GeoIPHub, { type CheckResult, type Decision } from '@geoiphub/traffic-react-native';

const ACTIONS = ['test_allow', 'test_challenge', 'test_block', 'test_scam_high', 'test_timeout', 'login'];

export default function App() {
  const [decision, setDecision] = useState<Decision | null>(null);
  const [result, setResult] = useState<CheckResult | null>(null);
  const [log, setLog] = useState<string[]>([]);

  useEffect(() => {
    const subs = [
      GeoIPHub.addListener('decision', setDecision),
      GeoIPHub.addListener('sessionStarted', (e) => setLog((l) => [`session ${e.sessionId}`, ...l])),
      GeoIPHub.addListener('blocked', () => setLog((l) => ['blocked', ...l])),
      GeoIPHub.addListener('error', (e) => setLog((l) => [`error ${e.code}: ${e.message}`, ...l])),
    ];
    return () => subs.forEach((s) => s.remove());
  }, []);

  async function run(action: string) {
    setResult(await GeoIPHub.check(action, { nonce: `n${Date.now()}` }));
  }

  async function callApi() {
    const res = await GeoIPHub.fetch('https://api.example.com/v1/ping');
    setLog((l) => [`api ${res.status}`, ...l]);
  }

  return (
    <SafeAreaView style={styles.root}>
      <ScrollView contentContainerStyle={styles.content}>
        <Text style={styles.title}>GeoIPHub {GeoIPHub.version}</Text>
        <Text>Decision: {decision ? `${decision.state} (${decision.mode})` : '…'}</Text>
        {ACTIONS.map((a) => (
          <Button key={a} title={`check("${a}")`} onPress={() => run(a)} />
        ))}
        <Button title="Inline fetch" onPress={callApi} />
        <Button title="Show block screen" onPress={() => GeoIPHub.showBlockScreen()} />
        <Text selectable style={styles.mono}>{result ? JSON.stringify(result, null, 2) : ''}</Text>
        {log.map((line, i) => (
          <Text key={i} style={styles.mono}>{line}</Text>
        ))}
      </ScrollView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  root: { flex: 1 },
  content: { padding: 16, gap: 8 },
  title: { fontSize: 20, fontWeight: '600' },
  mono: { fontFamily: 'Menlo', fontSize: 12 },
});
