import type { PluginListenerHandle } from '@capacitor/core';

import type { GeoIPHubEventName, GeoIPHubEvents, GeoIPHubPlugin } from './definitions';
import { allowCheck, allowDecision, bridgeError } from './results';

const noopHandle: PluginListenerHandle = { remove: async () => undefined };

async function guard<T>(call: () => Promise<T>, fallback: (e: unknown) => T): Promise<T> {
  try {
    return await call();
  } catch (e) {
    return fallback(e);
  }
}

const nothing = (): void => undefined;

export function createGeoIPHub(native: GeoIPHubPlugin): GeoIPHubPlugin {
  const api: GeoIPHubPlugin = {
    start: (o) => guard(() => native.start(o), nothing),
    stop: () => guard(() => native.stop(), nothing),
    getDecision: () => guard(() => native.getDecision(), (e) => allowDecision(bridgeError(e))),
    getSessionId: () => guard(() => native.getSessionId(), () => ({ sessionId: null })),
    check: (o) => guard(() => native.check(o), (e) => allowCheck(bridgeError(e))),
    identify: (o) => guard(() => native.identify(o), nothing),
    accountHash: (o) => guard(() => native.accountHash(o), () => ({ hash: '' })),
    setConsent: (o) => guard(() => native.setConsent(o), nothing),
    setModuleEnabled: (o) => guard(() => native.setModuleEnabled(o), nothing),
    setLocation: (o) => guard(() => native.setLocation(o), nothing),
    headers: (o) => guard(() => native.headers(o), () => ({ headers: {} })),
    linkToken: () => guard(() => native.linkToken(), () => ({ token: null })),
    showBlockScreen: () => guard(() => native.showBlockScreen(), nothing),
    removeAllListeners: () => guard(() => native.removeAllListeners(), nothing),
    async addListener<E extends GeoIPHubEventName>(
      event: E,
      cb: (payload: GeoIPHubEvents[E]) => void,
    ): Promise<PluginListenerHandle> {
      const handle = await guard(() => native.addListener(event, cb), () => noopHandle);
      if (event === 'decision') {
        void api.getDecision().then((d) => (cb as (payload: GeoIPHubEvents['decision']) => void)(d));
      }
      return handle;
    },
  };
  return api;
}
