import { emit, nativeCalls, nativeResponses, Platform } from './react-native-mock';

beforeEach(() => {
  nativeCalls.length = 0;
  for (const k of Object.keys(nativeResponses)) delete nativeResponses[k];
  jest.resetModules();
});

function load() {
  let mod: typeof import('../index');
  jest.isolateModules(() => {
    mod = require('../index');
  });
  return mod!.default;
}

describe('index wiring', () => {
  it('uses the TurboModule on iOS and reports react-native as the wrapper', () => {
    Platform.OS = 'ios';
    const g = load();
    g.start('ak_test_abcdefghijklmnopqrstuvwx');
    expect(nativeCalls[0]).toEqual({ method: 'start', args: ['ak_test_abcdefghijklmnopqrstuvwx', {}, 'react-native', '0.9.0'] });
  });

  it('reports expo when the Expo runtime is present', () => {
    Platform.OS = 'android';
    (globalThis as { expo?: unknown }).expo = {};
    try {
      const g = load();
      g.start('ak_x');
      expect(nativeCalls[0].args[2]).toBe('expo');
    } finally {
      delete (globalThis as { expo?: unknown }).expo;
    }
  });

  it('routes native events through the emitter', () => {
    Platform.OS = 'android';
    const g = load();
    const cb = jest.fn();
    g.addListener('sessionStarted', cb);
    emit('GeoIPHub.sessionStarted', { sessionId: 's-1' });
    expect(cb).toHaveBeenCalledWith({ sessionId: 's-1' });
  });

  it('is a no-op on web', async () => {
    Platform.OS = 'web';
    const g = load();
    g.start('ak_x');
    const r = await g.check('login');
    expect(nativeCalls).toEqual([]);
    expect(r.error?.code).toBe('unsupported_platform');
    expect(r.error?.message).toContain('web');
  });
});
