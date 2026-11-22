import { NativeEventEmitter, NativeModules, Platform } from 'react-native';
import NativeGeoIPHub, { type Spec } from './NativeGeoIPHub';
import { createGeoIPHub, type EventSource, type GeoIPHubApi } from './core';

export * from './types';
export type { GeoIPHubApi } from './core';

function resolveNative(): Spec | null {
  if (Platform.OS !== 'android' && Platform.OS !== 'ios') return null;
  try {
    return (NativeGeoIPHub ?? (NativeModules.GeoIPHub as Spec | undefined) ?? null) as Spec | null;
  } catch {
    return null;
  }
}

function isExpo(): boolean {
  const g = globalThis as { expo?: unknown };
  return typeof g.expo === 'object' && g.expo !== null;
}

const native = resolveNative();
let events: EventSource | null = null;
if (native) {
  try {
    events = new NativeEventEmitter(native as never) as unknown as EventSource;
  } catch {
    events = null;
  }
}

const GeoIPHub: GeoIPHubApi = createGeoIPHub({
  native,
  events,
  wrapperName: isExpo() ? 'expo' : 'react-native',
  unsupportedReason:
    Platform.OS === 'android' || Platform.OS === 'ios'
      ? 'The GeoIPHub native module is not linked (Expo Go or missing pod install / rebuild).'
      : `GeoIPHub has no native SDK on ${Platform.OS}.`,
});

export default GeoIPHub;
