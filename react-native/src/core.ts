import type { Spec } from './NativeGeoIPHub';
import {
  describeError,
  failOpenCheck,
  failOpenDecision,
  sdkError,
  toCheckResult,
  toDecision,
  toError,
  toHeaders,
} from './results';
import type {
  CheckOptions,
  CheckResult,
  Decision,
  GeoIPHubEventName,
  GeoIPHubEvents,
  GeoIPHubOptions,
  HostLocation,
  Module,
  SdkError,
  Subscription,
} from './types';

export const VERSION = '0.9.0';
export const PROTOCOL_VERSION = '1.0';
export const EVENT_PREFIX = 'GeoIPHub.';

export interface NativeSubscription {
  remove(): void;
}

export interface EventSource {
  addListener(eventName: string, cb: (payload: unknown) => void): NativeSubscription;
}

export interface CoreDeps {
  native: Spec | null;
  events: EventSource | null;
  wrapperName: 'react-native' | 'expo';
  unsupportedReason?: string;
  fetchImpl?: () => typeof fetch | undefined;
}

export interface GeoIPHubApi {
  readonly version: string;
  readonly protocolVersion: string;
  start(appKey: string, options?: GeoIPHubOptions): void;
  stop(): void;
  getDecision(): Promise<Decision>;
  getSessionId(): Promise<string | null>;
  check(action: string, opts?: CheckOptions): Promise<CheckResult>;
  identify(accountId: string | null): void;
  accountHash(appKey: string, accountId: string): Promise<string>;
  setConsent(granted: boolean): void;
  setModuleEnabled(module: Module, enabled: boolean): void;
  setLocation(loc: HostLocation | null): void;
  headers(url: string, method: string): Promise<Record<string, string>>;
  fetch(input: string, init?: RequestInit): Promise<Response>;
  linkToken(): Promise<string | null>;
  showBlockScreen(): void;
  addListener<E extends GeoIPHubEventName>(event: E, cb: (payload: GeoIPHubEvents[E]) => void): Subscription;
}

const EVENT_NAMES: readonly GeoIPHubEventName[] = ['sessionStarted', 'decision', 'blocked', 'checkCompleted', 'error'];

function plain<T>(value: T): T {
  if (Array.isArray(value)) return value.map((v) => plain(v)) as unknown as T;
  if (typeof value === 'object' && value !== null) {
    const out: Record<string, unknown> = {};
    for (const [k, v] of Object.entries(value as Record<string, unknown>)) {
      if (v !== undefined) out[k] = plain(v);
    }
    return out as T;
  }
  return value;
}

function mapPayload<E extends GeoIPHubEventName>(event: E, raw: unknown): GeoIPHubEvents[E] {
  switch (event) {
    case 'sessionStarted': {
      const sid = typeof raw === 'object' && raw !== null ? (raw as Record<string, unknown>).sessionId : null;
      return { sessionId: typeof sid === 'string' ? sid : '' } as GeoIPHubEvents[E];
    }
    case 'decision':
    case 'blocked':
      return toDecision(raw) as GeoIPHubEvents[E];
    case 'checkCompleted':
      return toCheckResult(raw) as GeoIPHubEvents[E];
    default:
      return (toError(raw) ?? sdkError('internal', 'Unknown error payload.')) as GeoIPHubEvents[E];
  }
}

function safe(cb: () => void): void {
  try {
    cb();
  } catch {
    return;
  }
}

export function createGeoIPHub(deps: CoreDeps): GeoIPHubApi {
  const native = deps.native;
  const unsupported = (): SdkError =>
    sdkError('unsupported_platform', deps.unsupportedReason ?? 'No native GeoIPHub SDK on this platform.');

  async function call<T>(run: (n: Spec) => Promise<unknown>, map: (raw: unknown) => T, fallback: (e: SdkError) => T): Promise<T> {
    if (!native) return fallback(unsupported());
    try {
      return map(await run(native));
    } catch (e) {
      return fallback(sdkError('internal', describeError(e)));
    }
  }

  function fire(run: (n: Spec) => void): void {
    if (!native) return;
    safe(() => run(native));
  }

  const api: GeoIPHubApi = {
    version: VERSION,
    protocolVersion: PROTOCOL_VERSION,

    start(appKey, options) {
      fire((n) => n.start(appKey, plain(options ?? {}), deps.wrapperName, VERSION));
    },

    stop() {
      fire((n) => n.stop());
    },

    getDecision() {
      return call((n) => n.getDecision(), toDecision, failOpenDecision);
    },

    getSessionId() {
      return call(
        (n) => n.getSessionId(),
        (raw) => (typeof raw === 'string' ? raw : null),
        () => null,
      );
    },

    check(action, opts) {
      return call(
        (n) => n.check(action, opts?.nonce ?? null, opts?.timeoutMs ?? 0),
        toCheckResult,
        failOpenCheck,
      );
    },

    identify(accountId) {
      fire((n) => n.identify(accountId ?? null));
    },

    accountHash(appKey, accountId) {
      return call(
        (n) => n.accountHash(appKey, accountId),
        (raw) => (typeof raw === 'string' ? raw : ''),
        () => '',
      );
    },

    setConsent(granted) {
      fire((n) => n.setConsent(granted));
    },

    setModuleEnabled(module, enabled) {
      fire((n) => n.setModuleEnabled(module, enabled));
    },

    setLocation(loc) {
      fire((n) => n.setLocation(loc ? plain(loc) : null));
    },

    headers(url, method) {
      return call((n) => n.headers(url, method), toHeaders, () => ({}));
    },

    async fetch(input, init) {
      const method = (init?.method ?? 'GET').toUpperCase();
      const extra = await api.headers(input, method);
      const merged: Record<string, string> = {};
      const given = init?.headers;
      if (given) {
        if (typeof Headers !== 'undefined' && given instanceof Headers) {
          (given as unknown as { forEach(cb: (v: string, k: string) => void): void }).forEach((v, k) => {
            merged[k] = v;
          });
        } else if (Array.isArray(given)) {
          for (const [k, v] of given) merged[k] = v;
        } else {
          Object.assign(merged, given as Record<string, string>);
        }
      }
      Object.assign(merged, extra);
      const impl = deps.fetchImpl ? deps.fetchImpl() : globalThis.fetch;
      if (!impl) return Promise.reject(new TypeError('fetch is not available'));
      return impl(input, { ...init, headers: merged });
    },

    linkToken() {
      return call(
        (n) => n.linkToken(),
        (raw) => (typeof raw === 'string' ? raw : null),
        () => null,
      );
    },

    showBlockScreen() {
      fire((n) => n.showBlockScreen());
    },

    addListener(event, cb) {
      if (!EVENT_NAMES.includes(event) || !native || !deps.events) return { remove() {} };
      let active = true;
      let sub: NativeSubscription | null = null;
      safe(() => {
        sub = deps.events!.addListener(EVENT_PREFIX + event, (raw) => {
          if (active) safe(() => cb(mapPayload(event, raw)));
        });
      });
      if (event === 'decision') {
        void api.getDecision().then((d) => {
          if (active) safe(() => (cb as (p: Decision) => void)(d));
        });
      }
      return {
        remove() {
          if (!active) return;
          active = false;
          const s = sub as NativeSubscription | null;
          if (s) safe(() => s.remove());
        },
      };
    },
  };

  return api;
}
