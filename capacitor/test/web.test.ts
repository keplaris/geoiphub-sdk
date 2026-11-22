import { describe, expect, it } from 'vitest';

import { GeoIPHubWeb } from '../src/web';

describe('web implementation', () => {
  const web = new GeoIPHubWeb();

  it('fails open with unsupported_platform', async () => {
    const r = await web.check();
    expect(r).toEqual({
      action: 'allow',
      decided: null,
      verdict: null,
      mode: 'monitor',
      score: null,
      scamRisk: 'none',
      agent: 'none',
      reasons: [],
      token: null,
      tokenExpiresAtMs: null,
      sessionId: null,
      failOpen: true,
      error: { code: 'unsupported_platform', message: 'No native GeoIPHub SDK on this platform.', retryable: false },
    });
    const d = await web.getDecision();
    expect(d.state).toBe('allow');
    expect(d.enforced).toBe(false);
    expect(d.failOpen).toBe(true);
    expect(d.error?.code).toBe('unsupported_platform');
  });

  it('is a no-op for every other call', async () => {
    await expect(web.start()).resolves.toBeUndefined();
    await expect(web.stop()).resolves.toBeUndefined();
    await expect(web.identify()).resolves.toBeUndefined();
    await expect(web.setConsent()).resolves.toBeUndefined();
    await expect(web.setModuleEnabled()).resolves.toBeUndefined();
    await expect(web.setLocation()).resolves.toBeUndefined();
    await expect(web.showBlockScreen()).resolves.toBeUndefined();
    await expect(web.getSessionId()).resolves.toEqual({ sessionId: null });
    await expect(web.headers()).resolves.toEqual({ headers: {} });
    await expect(web.linkToken()).resolves.toEqual({ token: null });
  });

  it('computes the account hash of the spec', async () => {
    await expect(web.accountHash({ appKey: 'ak_test_abcdefghijklmnopqrstuvwx', accountId: 'user-42' })).resolves.toEqual({
      hash: 'prAMwGxhbpMjlNWbpj_F0a-EmBLIpgVuWUz66aSjgZ8',
    });
    await expect(
      web.accountHash({ appKey: 'ak_ABCDEFGHIJKLMNOPQRSTUVWX', accountId: '8f14e45f-ceea-467f-a0e6-5a7d7e2f9c01' }),
    ).resolves.toEqual({ hash: 'XsnPTsMytjyrgPQs5UGenyYZjabFzdqf1ews_b8WUw4' });
  });

  it('accepts listeners without native events', async () => {
    const handle = await web.addListener('decision', () => undefined);
    await expect(handle.remove()).resolves.toBeUndefined();
  });
});
