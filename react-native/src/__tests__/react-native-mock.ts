type Listener = (payload: unknown) => void;

export const listeners = new Map<string, Set<Listener>>();

export function emit(name: string, payload: unknown): void {
  for (const l of listeners.get(name) ?? []) l(payload);
}

export const nativeCalls: Array<{ method: string; args: unknown[] }> = [];

export const nativeResponses: Record<string, (...args: unknown[]) => unknown> = {};

function method(name: string) {
  return (...args: unknown[]) => {
    nativeCalls.push({ method: name, args });
    const r = nativeResponses[name];
    return r ? r(...args) : undefined;
  };
}

export const mockNative = {
  start: method('start'),
  stop: method('stop'),
  getDecision: method('getDecision'),
  getSessionId: method('getSessionId'),
  check: method('check'),
  identify: method('identify'),
  accountHash: method('accountHash'),
  setConsent: method('setConsent'),
  setModuleEnabled: method('setModuleEnabled'),
  setLocation: method('setLocation'),
  headers: method('headers'),
  linkToken: method('linkToken'),
  showBlockScreen: method('showBlockScreen'),
  addListener: method('addListener'),
  removeListeners: method('removeListeners'),
};

export const Platform: { OS: string } = { OS: 'ios' };

export const NativeModules: Record<string, unknown> = { GeoIPHub: mockNative };

export const TurboModuleRegistry = {
  get: (name: string) => (name === 'GeoIPHub' ? mockNative : null),
};

export class NativeEventEmitter {
  addListener(name: string, cb: Listener) {
    const set = listeners.get(name) ?? new Set<Listener>();
    set.add(cb);
    listeners.set(name, set);
    return { remove: () => set.delete(cb) };
  }
}
