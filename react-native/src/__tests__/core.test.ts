import { createGeoIPHub, EVENT_PREFIX, type EventSource } from '../core';
import type { Spec } from '../NativeGeoIPHub';
import type { CheckResult, Decision } from '../types';

const checkSample = {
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

const decisionSample = {
  state: 'pending',
  enforced: false,
  decided: null,
  mode: 'monitor',
  verdict: null,
  failOpen: false,
  error: null,
};

type MockNative = Record<keyof Spec, jest.Mock>;

const asSpec = (m: MockNative): Spec => m as unknown as Spec;

function makeNative(overrides: Partial<MockNative> = {}): MockNative {
  const base = {
    start: jest.fn(),
    stop: jest.fn(),
    getDecision: jest.fn().mockResolvedValue(decisionSample),
    getSessionId: jest.fn().mockResolvedValue('sid-1'),
    check: jest.fn().mockResolvedValue(checkSample),
    identify: jest.fn(),
    accountHash: jest.fn().mockResolvedValue('hash'),
    setConsent: jest.fn(),
    setModuleEnabled: jest.fn(),
    setLocation: jest.fn(),
    headers: jest.fn().mockResolvedValue({ 'GeoIPHub-Token': 't', 'GeoIPHub-Proof': 'p' }),
    linkToken: jest.fn().mockResolvedValue('lt'),
    showBlockScreen: jest.fn(),
    addListener: jest.fn(),
    removeListeners: jest.fn(),
    getConstants: jest.fn(),
    ...overrides,
  };
  return base as unknown as MockNative;
}

function makeEvents() {
  const map = new Map<string, Set<(p: unknown) => void>>();
  const source: EventSource = {
    addListener(name, cb) {
      const set = map.get(name) ?? new Set();
      set.add(cb);
      map.set(name, set);
      return { remove: () => set.delete(cb) };
    },
  };
  const emit = (name: string, payload: unknown) => {
    for (const cb of map.get(EVENT_PREFIX + name) ?? []) cb(payload);
  };
  return { source, emit, map };
}

const flush = () => new Promise<void>((r) => setImmediate(() => r()));

describe('constants', () => {
  it('reports versions', () => {
    const g = createGeoIPHub({ native: asSpec(makeNative()), events: null, wrapperName: 'react-native' });
    expect(g.version).toBe('0.9.0');
    expect(g.protocolVersion).toBe('1.0');
  });
});

describe('start', () => {
  it('forwards key, options without undefined values, wrapper name and version', () => {
    const native = makeNative();
    const g = createGeoIPHub({ native: asSpec(native), events: null, wrapperName: 'expo' });
    g.start('ak_test_abcdefghijklmnopqrstuvwx', {
      collection: 'strict',
      modules: { touchBehaviour: true, scam: undefined },
      inline: { hosts: ['api.example.com', '*.example.org'] },
      checkTimeoutMs: 4000,
      motionOnCheck: 'always',
      endpoint: undefined,
    });
    expect(native.start).toHaveBeenCalledWith(
      'ak_test_abcdefghijklmnopqrstuvwx',
      {
        collection: 'strict',
        modules: { touchBehaviour: true },
        inline: { hosts: ['api.example.com', '*.example.org'] },
        checkTimeoutMs: 4000,
        motionOnCheck: 'always',
      },
      'expo',
      '0.9.0',
    );
  });

  it('sends an empty options object by default', () => {
    const native = makeNative();
    createGeoIPHub({ native: asSpec(native), events: null, wrapperName: 'react-native' }).start('ak_x');
    expect(native.start).toHaveBeenCalledWith('ak_x', {}, 'react-native', '0.9.0');
  });

  it('never throws when the native call throws', () => {
    const native = makeNative({ start: jest.fn(() => { throw new Error('boom'); }) });
    const g = createGeoIPHub({ native: asSpec(native), events: null, wrapperName: 'react-native' });
    expect(() => g.start('ak_x')).not.toThrow();
  });
});

describe('check', () => {
  it('passes nonce and timeout and maps the result', async () => {
    const native = makeNative();
    const g = createGeoIPHub({ native: asSpec(native), events: null, wrapperName: 'react-native' });
    const r = await g.check('login', { nonce: 'n-1', timeoutMs: 3000 });
    expect(native.check).toHaveBeenCalledWith('login', 'n-1', 3000);
    expect(r).toEqual(checkSample);
  });

  it('uses null nonce and 0 timeout by default', async () => {
    const native = makeNative();
    await createGeoIPHub({ native: asSpec(native), events: null, wrapperName: 'react-native' }).check('payment');
    expect(native.check).toHaveBeenCalledWith('payment', null, 0);
  });

  it('resolves allow with internal error when the bridge rejects', async () => {
    const native = makeNative({ check: jest.fn().mockRejectedValue(new Error('bridge down')) });
    const r = await createGeoIPHub({ native: asSpec(native), events: null, wrapperName: 'react-native' }).check('login');
    expect(r.action).toBe('allow');
    expect(r.failOpen).toBe(true);
    expect(r.token).toBeNull();
    expect(r.error).toEqual({ code: 'internal', message: 'bridge down', retryable: false });
  });

  it('resolves allow when the bridge throws synchronously', async () => {
    const native = makeNative({ check: jest.fn(() => { throw new Error('sync'); }) });
    const r = await createGeoIPHub({ native: asSpec(native), events: null, wrapperName: 'react-native' }).check('login');
    expect(r.action).toBe('allow');
    expect(r.error?.code).toBe('internal');
  });

  it('fills defaults for a partial native result', async () => {
    const native = makeNative({ check: jest.fn().mockResolvedValue({ action: 'block', error: { code: 'timeout', message: 'x' } }) });
    const r = await createGeoIPHub({ native: asSpec(native), events: null, wrapperName: 'react-native' }).check('login');
    expect(r).toEqual<CheckResult>({
      action: 'block',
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
      failOpen: false,
      error: { code: 'timeout', message: 'x', retryable: true },
    });
  });

  it('maps a non-object result to allow', async () => {
    const native = makeNative({ check: jest.fn().mockResolvedValue(null) });
    const r = await createGeoIPHub({ native: asSpec(native), events: null, wrapperName: 'react-native' }).check('login');
    expect(r.action).toBe('allow');
    expect(r.failOpen).toBe(true);
  });
});

describe('unsupported platform', () => {
  const g = createGeoIPHub({ native: null, events: null, wrapperName: 'react-native' });

  it('check resolves allow with unsupported_platform', async () => {
    const r = await g.check('login');
    expect(r.action).toBe('allow');
    expect(r.error?.code).toBe('unsupported_platform');
    expect(r.error?.retryable).toBe(false);
  });

  it('decision is a fail-open allow', async () => {
    const d = await g.getDecision();
    expect(d).toEqual<Decision>({
      state: 'allow',
      enforced: false,
      decided: null,
      mode: 'monitor',
      verdict: null,
      failOpen: true,
      error: { code: 'unsupported_platform', message: 'No native GeoIPHub SDK on this platform.', retryable: false },
    });
  });

  it('other calls are no-ops with neutral values', async () => {
    expect(() => {
      g.start('ak_x');
      g.stop();
      g.identify('u');
      g.setConsent(true);
      g.setModuleEnabled('motion', false);
      g.setLocation({ latitude: 1, longitude: 2 });
      g.showBlockScreen();
    }).not.toThrow();
    expect(await g.getSessionId()).toBeNull();
    expect(await g.headers('https://api.example.com/x', 'GET')).toEqual({});
    expect(await g.linkToken()).toBeNull();
    expect(await g.accountHash('ak_x', 'u')).toBe('');
    const sub = g.addListener('decision', () => {});
    expect(() => sub.remove()).not.toThrow();
  });
});

describe('simple forwards', () => {
  it('forwards every sync call', async () => {
    const native = makeNative();
    const g = createGeoIPHub({ native: asSpec(native), events: null, wrapperName: 'react-native' });
    g.stop();
    g.identify('user-42');
    g.identify(null);
    g.setConsent(false);
    g.setModuleEnabled('touchBehaviour', true);
    g.setLocation({ latitude: 52.52, longitude: 13.4, accuracy: 20, timestampMs: 1, mock: false });
    g.setLocation(null);
    g.showBlockScreen();
    expect(native.stop).toHaveBeenCalled();
    expect(native.identify.mock.calls).toEqual([['user-42'], [null]]);
    expect(native.setConsent).toHaveBeenCalledWith(false);
    expect(native.setModuleEnabled).toHaveBeenCalledWith('touchBehaviour', true);
    expect(native.setLocation.mock.calls).toEqual([
      [{ latitude: 52.52, longitude: 13.4, accuracy: 20, timestampMs: 1, mock: false }],
      [null],
    ]);
    expect(native.showBlockScreen).toHaveBeenCalled();
    expect(await g.getSessionId()).toBe('sid-1');
    expect(await g.linkToken()).toBe('lt');
    expect(await g.accountHash('ak_x', 'u')).toBe('hash');
    expect(native.accountHash).toHaveBeenCalledWith('ak_x', 'u');
  });

  it('drops non-string header values', async () => {
    const native = makeNative({ headers: jest.fn().mockResolvedValue({ a: 'b', c: 1 }) });
    const h = await createGeoIPHub({ native: asSpec(native), events: null, wrapperName: 'react-native' }).headers('https://x', 'POST');
    expect(h).toEqual({ a: 'b' });
    expect(native.headers).toHaveBeenCalledWith('https://x', 'POST');
  });
});

describe('fetch', () => {
  it('adds inline headers to the request and keeps the caller headers', async () => {
    const native = makeNative();
    const fetchMock = jest.fn().mockResolvedValue({ ok: true });
    const g = createGeoIPHub({ native: asSpec(native), events: null, wrapperName: 'react-native', fetchImpl: () => fetchMock as unknown as typeof fetch });
    await g.fetch('https://api.example.com/v1/pay', { method: 'post', headers: { 'Content-Type': 'application/json' }, body: '{}' });
    expect(native.headers).toHaveBeenCalledWith('https://api.example.com/v1/pay', 'POST');
    expect(fetchMock).toHaveBeenCalledWith('https://api.example.com/v1/pay', {
      method: 'post',
      body: '{}',
      headers: { 'Content-Type': 'application/json', 'GeoIPHub-Token': 't', 'GeoIPHub-Proof': 'p' },
    });
  });

  it('accepts Headers instances and tuple arrays', async () => {
    const native = makeNative({ headers: jest.fn().mockResolvedValue({}) });
    const fetchMock = jest.fn().mockResolvedValue({ ok: true });
    const g = createGeoIPHub({ native: asSpec(native), events: null, wrapperName: 'react-native', fetchImpl: () => fetchMock as unknown as typeof fetch });
    await g.fetch('https://x/a', { headers: new Headers({ 'x-a': '1' }) });
    await g.fetch('https://x/b', { headers: [['x-b', '2']] });
    expect(native.headers).toHaveBeenCalledWith('https://x/a', 'GET');
    expect(fetchMock.mock.calls[0][1].headers).toEqual({ 'x-a': '1' });
    expect(fetchMock.mock.calls[1][1].headers).toEqual({ 'x-b': '2' });
  });

  it('still sends the request when the SDK is unavailable', async () => {
    const fetchMock = jest.fn().mockResolvedValue({ ok: true });
    const g = createGeoIPHub({ native: null, events: null, wrapperName: 'react-native', fetchImpl: () => fetchMock as unknown as typeof fetch });
    await g.fetch('https://x');
    expect(fetchMock).toHaveBeenCalledWith('https://x', { headers: {} });
  });
});

describe('events', () => {
  it('maps every event type', () => {
    const native = makeNative();
    const ev = makeEvents();
    const g = createGeoIPHub({ native: asSpec(native), events: ev.source, wrapperName: 'react-native' });
    const got: unknown[] = [];
    g.addListener('sessionStarted', (p) => got.push(['s', p]));
    g.addListener('blocked', (p) => got.push(['b', p.state]));
    g.addListener('checkCompleted', (p) => got.push(['c', p.score]));
    g.addListener('error', (p) => got.push(['e', p]));
    ev.emit('sessionStarted', { sessionId: 'abc' });
    ev.emit('blocked', { ...decisionSample, state: 'block', enforced: true, mode: 'enforce' });
    ev.emit('checkCompleted', checkSample);
    ev.emit('error', { code: 'rate_limited', message: 'slow down', retryable: true });
    ev.emit('error', { code: 'not_a_code' });
    expect(got).toEqual([
      ['s', { sessionId: 'abc' }],
      ['b', 'block'],
      ['c', 81],
      ['e', { code: 'rate_limited', message: 'slow down', retryable: true }],
      ['e', { code: 'internal', message: '', retryable: false }],
    ]);
  });

  it('delivers the current decision once to a new decision listener, then changes', async () => {
    const native = makeNative();
    const ev = makeEvents();
    const g = createGeoIPHub({ native: asSpec(native), events: ev.source, wrapperName: 'react-native' });
    const states: string[] = [];
    g.addListener('decision', (d) => states.push(d.state));
    expect(states).toEqual([]);
    await flush();
    expect(states).toEqual(['pending']);
    ev.emit('decision', { ...decisionSample, state: 'allow' });
    expect(states).toEqual(['pending', 'allow']);
  });

  it('stops delivering after remove, including the pending replay', async () => {
    const native = makeNative();
    const ev = makeEvents();
    const g = createGeoIPHub({ native: asSpec(native), events: ev.source, wrapperName: 'react-native' });
    const cb = jest.fn();
    const sub = g.addListener('decision', cb);
    sub.remove();
    sub.remove();
    await flush();
    ev.emit('decision', decisionSample);
    expect(cb).not.toHaveBeenCalled();
    expect(ev.map.get(EVENT_PREFIX + 'decision')?.size).toBe(0);
  });

  it('isolates a throwing listener', () => {
    const ev = makeEvents();
    const g = createGeoIPHub({ native: asSpec(makeNative()), events: ev.source, wrapperName: 'react-native' });
    const second = jest.fn();
    g.addListener('error', () => { throw new Error('host bug'); });
    g.addListener('error', second);
    expect(() => ev.emit('error', { code: 'offline', message: '', retryable: true })).not.toThrow();
    expect(second).toHaveBeenCalled();
  });

  it('ignores unknown event names', () => {
    const ev = makeEvents();
    const g = createGeoIPHub({ native: asSpec(makeNative()), events: ev.source, wrapperName: 'react-native' });
    const sub = g.addListener('nope' as never, () => {});
    expect(ev.map.size).toBe(0);
    sub.remove();
  });
});
