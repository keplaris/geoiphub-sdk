import { beforeEach, describe, expect, it, vi } from 'vitest';

const native = vi.hoisted(() => ({
  start: vi.fn(),
  stop: vi.fn(),
  getDecision: vi.fn(),
  getSessionId: vi.fn(),
  check: vi.fn(),
  identify: vi.fn(),
  accountHash: vi.fn(),
  setConsent: vi.fn(),
  setModuleEnabled: vi.fn(),
  setLocation: vi.fn(),
  headers: vi.fn(),
  linkToken: vi.fn(),
  showBlockScreen: vi.fn(),
  addListener: vi.fn(),
  removeAllListeners: vi.fn(),
}));

const registered = vi.hoisted(() => ({ name: '' }));

vi.mock('@capacitor/core', () => ({
  registerPlugin: (name: string) => {
    registered.name = name;
    return native;
  },
  WebPlugin: class {},
}));

import { GeoIPHub, geoiphubFetch, protocolVersion, version } from '../src/index';
import type { CheckResult, Decision } from '../src/index';

const blockDecision: Decision = {
  state: 'block',
  enforced: true,
  decided: 'block',
  mode: 'enforce',
  verdict: 'block',
  failOpen: false,
  error: null,
};

const sample: CheckResult = {
  action: 'allow',
  decided: 'block',
  verdict: 'block',
  mode: 'monitor',
  score: 81,
  scamRisk: 'none',
  agent: 'none',
  reasons: [],
  token: 'eyJ.x.y',
  tokenExpiresAtMs: 1795000120000,
  sessionId: '6f1c2a4e-9b3d-4c5e-8a7f-0123456789ab',
  failOpen: false,
  error: null,
};

beforeEach(() => {
  for (const fn of Object.values(native)) fn.mockReset();
});

describe('GeoIPHub capacitor plugin', () => {
  it('registers the native plugin under the spec name', () => {
    expect(registered.name).toBe('GeoIPHub');
    expect(version).toBe('0.9.0');
    expect(protocolVersion).toBe('1.0');
  });

  it('forwards start with the app key and options unchanged', async () => {
    native.start.mockResolvedValue(undefined);
    const options = { inline: { hosts: ['api.example.com'] }, modules: { touchBehaviour: true }, checkTimeoutMs: 3000, motionOnCheck: 'never' as const };
    await GeoIPHub.start({ appKey: 'ak_xxxxxxxxxxxxxxxxxxxxxxxx', options });
    expect(native.start).toHaveBeenCalledWith({ appKey: 'ak_xxxxxxxxxxxxxxxxxxxxxxxx', options });
  });

  it('forwards every call with its single object argument', async () => {
    for (const fn of Object.values(native)) fn.mockResolvedValue(undefined);
    await GeoIPHub.stop();
    await GeoIPHub.identify({ accountId: 'u1' });
    await GeoIPHub.identify({ accountId: null });
    await GeoIPHub.setConsent({ granted: true });
    await GeoIPHub.setModuleEnabled({ module: 'networkProbes', enabled: false });
    await GeoIPHub.setLocation({ location: { latitude: 1.25, longitude: 2.5, mock: true } });
    await GeoIPHub.setLocation({ location: null });
    await GeoIPHub.showBlockScreen();
    await GeoIPHub.removeAllListeners();
    expect(native.stop).toHaveBeenCalledTimes(1);
    expect(native.identify.mock.calls).toEqual([[{ accountId: 'u1' }], [{ accountId: null }]]);
    expect(native.setConsent).toHaveBeenCalledWith({ granted: true });
    expect(native.setModuleEnabled).toHaveBeenCalledWith({ module: 'networkProbes', enabled: false });
    expect(native.setLocation.mock.calls).toEqual([
      [{ location: { latitude: 1.25, longitude: 2.5, mock: true } }],
      [{ location: null }],
    ]);
    expect(native.showBlockScreen).toHaveBeenCalledTimes(1);
    expect(native.removeAllListeners).toHaveBeenCalledTimes(1);
  });

  it('returns native check results unchanged', async () => {
    native.check.mockResolvedValue(sample);
    const r = await GeoIPHub.check({ action: 'login', nonce: 'n-1', timeoutMs: 1500 });
    expect(native.check).toHaveBeenCalledWith({ action: 'login', nonce: 'n-1', timeoutMs: 1500 });
    expect(r).toEqual(sample);
  });

  it('maps a rejected check to a fail-open allow', async () => {
    native.check.mockRejectedValue(new Error('bridge down'));
    const r = await GeoIPHub.check({ action: 'payment' });
    expect(r.action).toBe('allow');
    expect(r.failOpen).toBe(true);
    expect(r.token).toBeNull();
    expect(r.scamRisk).toBe('none');
    expect(r.error).toEqual({ code: 'internal', message: 'bridge down', retryable: false });
  });

  it('maps a missing native implementation to unsupported_platform', async () => {
    native.getDecision.mockRejectedValue(Object.assign(new Error('not implemented'), { code: 'UNIMPLEMENTED' }));
    native.check.mockRejectedValue(Object.assign(new Error('not implemented'), { code: 'UNIMPLEMENTED' }));
    const d = await GeoIPHub.getDecision();
    const r = await GeoIPHub.check({ action: 'login' });
    expect(d.state).toBe('allow');
    expect(d.failOpen).toBe(true);
    expect(d.error?.code).toBe('unsupported_platform');
    expect(r.error?.code).toBe('unsupported_platform');
  });

  it('never rejects on any other call', async () => {
    for (const fn of Object.values(native)) fn.mockRejectedValue(new Error('x'));
    await expect(GeoIPHub.start({ appKey: 'bad' })).resolves.toBeUndefined();
    await expect(GeoIPHub.stop()).resolves.toBeUndefined();
    await expect(GeoIPHub.getSessionId()).resolves.toEqual({ sessionId: null });
    await expect(GeoIPHub.accountHash({ appKey: 'a', accountId: 'b' })).resolves.toEqual({ hash: '' });
    await expect(GeoIPHub.headers({ url: 'https://api.example.com/', method: 'GET' })).resolves.toEqual({ headers: {} });
    await expect(GeoIPHub.linkToken()).resolves.toEqual({ token: null });
    await expect(GeoIPHub.identify({ accountId: 'u' })).resolves.toBeUndefined();
    await expect(GeoIPHub.setConsent({ granted: false })).resolves.toBeUndefined();
    await expect(GeoIPHub.setModuleEnabled({ module: 'scam', enabled: true })).resolves.toBeUndefined();
    await expect(GeoIPHub.setLocation({ location: null })).resolves.toBeUndefined();
    await expect(GeoIPHub.showBlockScreen()).resolves.toBeUndefined();
    await expect(GeoIPHub.removeAllListeners()).resolves.toBeUndefined();
    const handle = await GeoIPHub.addListener('error', () => undefined);
    await expect(handle.remove()).resolves.toBeUndefined();
  });

  it('forwards listeners to the native plugin and returns its handle', async () => {
    const remove = vi.fn().mockResolvedValue(undefined);
    native.addListener.mockResolvedValue({ remove });
    const cb = vi.fn();
    const handle = await GeoIPHub.addListener('blocked', cb);
    expect(native.addListener).toHaveBeenCalledWith('blocked', cb);
    const forwarded = native.addListener.mock.calls[0][1] as (d: Decision) => void;
    forwarded(blockDecision);
    expect(cb).toHaveBeenCalledWith(blockDecision);
    await handle.remove();
    expect(remove).toHaveBeenCalledTimes(1);
    expect(native.getDecision).not.toHaveBeenCalled();
  });

  it('delivers the current decision once to a new decision listener', async () => {
    native.addListener.mockResolvedValue({ remove: vi.fn() });
    native.getDecision.mockResolvedValue(blockDecision);
    const cb = vi.fn();
    await GeoIPHub.addListener('decision', cb);
    await vi.waitFor(() => expect(cb).toHaveBeenCalledTimes(1));
    expect(cb).toHaveBeenCalledWith(blockDecision);
  });

  it('accepts the same payload shapes as the bridge for headers and session', async () => {
    native.headers.mockResolvedValue({ headers: { 'GeoIPHub-Token': 't', 'GeoIPHub-Proof': 'p' } });
    native.getSessionId.mockResolvedValue({ sessionId: 's-1' });
    native.linkToken.mockResolvedValue({ token: 'lt' });
    native.accountHash.mockResolvedValue({ hash: 'h' });
    expect(await GeoIPHub.headers({ url: 'https://api.example.com/v1', method: 'POST' })).toEqual({
      headers: { 'GeoIPHub-Token': 't', 'GeoIPHub-Proof': 'p' },
    });
    expect(native.headers).toHaveBeenCalledWith({ url: 'https://api.example.com/v1', method: 'POST' });
    expect(await GeoIPHub.getSessionId()).toEqual({ sessionId: 's-1' });
    expect(await GeoIPHub.linkToken()).toEqual({ token: 'lt' });
    expect(await GeoIPHub.accountHash({ appKey: 'a', accountId: 'b' })).toEqual({ hash: 'h' });
  });
});

describe('geoiphubFetch', () => {
  it('adds the inline headers for the request and keeps the caller headers', async () => {
    native.headers.mockResolvedValue({ headers: { 'GeoIPHub-Token': 'tok', 'GeoIPHub-Proof': 'proof' } });
    const fetchMock = vi.fn().mockResolvedValue(new Response('ok'));
    vi.stubGlobal('fetch', fetchMock);
    const res = await geoiphubFetch('https://api.example.com/v1/pay', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: '{}',
    });
    expect(await res.text()).toBe('ok');
    expect(native.headers).toHaveBeenCalledWith({ url: 'https://api.example.com/v1/pay', method: 'POST' });
    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    const sent = new Headers(init.headers);
    expect(url).toBe('https://api.example.com/v1/pay');
    expect(sent.get('GeoIPHub-Token')).toBe('tok');
    expect(sent.get('GeoIPHub-Proof')).toBe('proof');
    expect(sent.get('Content-Type')).toBe('application/json');
    expect(init.body).toBe('{}');
    vi.unstubAllGlobals();
  });

  it('uses GET by default and passes the request through when there are no headers', async () => {
    native.headers.mockResolvedValue({ headers: {} });
    const fetchMock = vi.fn().mockResolvedValue(new Response(''));
    vi.stubGlobal('fetch', fetchMock);
    await geoiphubFetch('https://other.example.org/');
    expect(native.headers).toHaveBeenCalledWith({ url: 'https://other.example.org/', method: 'GET' });
    expect(fetchMock).toHaveBeenCalledWith('https://other.example.org/', undefined);
    vi.unstubAllGlobals();
  });

  it('still fetches when the bridge fails', async () => {
    native.headers.mockRejectedValue(new Error('x'));
    const fetchMock = vi.fn().mockResolvedValue(new Response(''));
    vi.stubGlobal('fetch', fetchMock);
    await geoiphubFetch('https://api.example.com/', { method: 'DELETE' });
    expect(fetchMock).toHaveBeenCalledWith('https://api.example.com/', { method: 'DELETE' });
    vi.unstubAllGlobals();
  });
});
