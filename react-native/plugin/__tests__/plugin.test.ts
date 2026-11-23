import { addRemoteAccessQueries, PLAY_PROJECT_META, setPlayProjectNumber } from '../src';

function manifest(): any {
  return {
    manifest: {
      $: { 'xmlns:android': 'http://schemas.android.com/apk/res/android' },
      application: [{ $: { 'android:name': '.MainApplication' }, 'meta-data': [] }],
    },
  };
}

describe('expo config plugin', () => {
  it('adds the remote-access queries once', () => {
    const m = manifest();
    addRemoteAccessQueries(m, ['a.b', 'c.d']);
    addRemoteAccessQueries(m, ['a.b', 'c.d']);
    expect(m.manifest.queries).toEqual([
      { package: [{ $: { 'android:name': 'a.b' } }, { $: { 'android:name': 'c.d' } }] },
    ]);
  });

  it('keeps existing queries from the host', () => {
    const m = manifest();
    m.manifest.queries = [{ intent: [{}] }, { package: [{ $: { 'android:name': 'a.b' } }] }];
    addRemoteAccessQueries(m, ['a.b', 'e.f']);
    expect(m.manifest.queries).toHaveLength(3);
    expect(m.manifest.queries[2]).toEqual({ package: [{ $: { 'android:name': 'e.f' } }] });
  });

  it('ships the default package list', () => {
    const m = manifest();
    addRemoteAccessQueries(m);
    expect(m.manifest.queries[0].package.length).toBeGreaterThan(5);
  });

  it('writes and removes the Play project number meta-data', () => {
    const m = manifest();
    setPlayProjectNumber(m, 123456789012);
    expect(m.manifest.application[0]['meta-data']).toEqual([
      { $: { 'android:name': PLAY_PROJECT_META, 'android:value': '123456789012' } },
    ]);
    setPlayProjectNumber(m, 0);
    expect(m.manifest.application[0]['meta-data']).toEqual([]);
  });
});

describe('remote-access list', () => {
  const { existsSync, readFileSync } = require('fs');
  const { join } = require('path');
  const xml = join(__dirname, '..', '..', '..', 'android', 'traffic', 'remote-access-queries.xml');
  const run = existsSync(xml) ? it : it.skip;
  run('matches the list the Android SDK queries', () => {
    const native = [...readFileSync(xml, 'utf8').matchAll(/android:name="([^"]+)"/g)].map((m: RegExpMatchArray) => m[1]);
    expect(require('../remote-access-queries.json').packages).toEqual(native);
  });
});
