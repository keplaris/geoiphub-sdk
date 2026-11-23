import { registerPlugin } from '@capacitor/core';

import type { GeoIPHubPlugin } from './definitions';
import { createGeoIPHub } from './safe';

const native = registerPlugin<GeoIPHubPlugin>('GeoIPHub', {
  web: () => import('./web').then((m) => new m.GeoIPHubWeb() as unknown as GeoIPHubPlugin),
});

export const GeoIPHub: GeoIPHubPlugin = createGeoIPHub(native);

export async function geoiphubFetch(input: string, init?: RequestInit): Promise<Response> {
  const { headers } = await GeoIPHub.headers({ url: input, method: init?.method ?? 'GET' });
  const names = Object.keys(headers ?? {});
  if (names.length === 0) return fetch(input, init);
  const merged = new Headers(init?.headers);
  for (const name of names) merged.set(name, headers[name]);
  return fetch(input, { ...init, headers: merged });
}

export { SDK_VERSION as version, PROTOCOL_VERSION as protocolVersion } from './results';
export * from './definitions';
