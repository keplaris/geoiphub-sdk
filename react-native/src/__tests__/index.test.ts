type RnMock = typeof import('./react-native-mock');

function load(os: string) {
  let rn: RnMock;
  let mod: typeof import('../index');
  jest.isolateModules(() => {
    rn = require('react-native');
    rn.Platform.OS = os;
    mod = require('../index');
  });
  return { g: mod!.default, rn: rn! };
}

describe('index wiring', () => {
  it('uses the TurboModule on iOS and reports react-native as the wrapper', () => {
    const { g, rn } = load('ios');
    g.start('ak_test_abcdefghijklmnopqrstuvwx');
    expect(rn.nativeCalls[0]).toEqual({ method: 'start', args: ['ak_test_abcdefghijklmnopqrstuvwx', {}, 'react-native', '0.9.0'] });
  });

  it('reports expo when the Expo runtime is present', () => {
    (globalThis as { expo?: unknown }).expo = {};
    try {
      const { g, rn } = load('android');
      g.start('ak_x');
      expect(rn.nativeCalls[0].args[2]).toBe('expo');
    } finally {
      delete (globalThis as { expo?: unknown }).expo;
    }
  });

  it('routes native events through the emitter', () => {
    const { g, rn } = load('android');
    const cb = jest.fn();
    g.addListener('sessionStarted', cb);
    rn.emit('GeoIPHub.sessionStarted', { sessionId: 's-1' });
    expect(cb).toHaveBeenCalledWith({ sessionId: 's-1' });
  });

  it('is a no-op on web', async () => {
    const { g, rn } = load('web');
    g.start('ak_x');
    const r = await g.check('login');
    expect(rn.nativeCalls).toEqual([]);
    expect(r.error?.code).toBe('unsupported_platform');
    expect(r.error?.message).toContain('web');
  });
});
