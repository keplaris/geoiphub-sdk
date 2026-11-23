import type { PluginListenerHandle } from '@capacitor/core';

export type Collection = 'full' | 'strict';
export type Action = 'allow' | 'block';
export type Verdict = 'allow' | 'challenge' | 'block';
export type Mode = 'monitor' | 'enforce';
export type ScamRisk = 'none' | 'elevated' | 'high';
export type LogLevel = 'none' | 'error' | 'warn' | 'info' | 'debug';
export type MotionOnCheck = 'sensitive' | 'always' | 'never';
export type Module =
  | 'scam'
  | 'input'
  | 'motion'
  | 'networkProbes'
  | 'attestation'
  | 'touchBehaviour'
  | 'accessibilitySummary'
  | 'remoteAccessQuery'
  | 'hostLocation';
export type ErrorCode =
  | 'not_started'
  | 'invalid_argument'
  | 'consent_required'
  | 'disabled'
  | 'bad_key'
  | 'offline'
  | 'timeout'
  | 'network'
  | 'rate_limited'
  | 'check_limit'
  | 'unavailable'
  | 'protocol'
  | 'unsupported_platform'
  | 'internal';

export interface SdkError {
  code: ErrorCode;
  message: string;
  retryable: boolean;
}

export interface Decision {
  state: 'pending' | Action;
  enforced: boolean;
  decided: Action | null;
  mode: Mode;
  verdict: Verdict | null;
  failOpen: boolean;
  error: SdkError | null;
}

export interface CheckResult {
  action: Action;
  decided: Action | null;
  verdict: Verdict | null;
  mode: Mode;
  score: number | null;
  scamRisk: ScamRisk;
  agent: string;
  reasons: string[];
  token: string | null;
  tokenExpiresAtMs: number | null;
  sessionId: string | null;
  failOpen: boolean;
  error: SdkError | null;
}

export interface BlockScreenText {
  title: string;
  message: string;
}

export interface InlineOptions {
  hosts: string[];
}

export interface GeoIPHubOptions {
  collection?: Collection;
  consentRequired?: boolean;
  childDirected?: boolean;
  monitorOnly?: boolean;
  blockScreen?: boolean;
  blockScreenText?: BlockScreenText;
  modules?: Partial<Record<Module, boolean>>;
  inline?: InlineOptions;
  checkTimeoutMs?: number;
  motionOnCheck?: MotionOnCheck;
  logLevel?: LogLevel;
  playCloudProjectNumber?: number;
  endpoint?: string;
}

export interface HostLocation {
  latitude: number;
  longitude: number;
  accuracy?: number;
  timestampMs?: number;
  mock?: boolean;
}

export interface GeoIPHubEvents {
  sessionStarted: { sessionId: string };
  decision: Decision;
  blocked: Decision;
  checkCompleted: CheckResult;
  error: SdkError;
}

export type GeoIPHubEventName = keyof GeoIPHubEvents;

export interface GeoIPHubPlugin {
  start(o: { appKey: string; options?: GeoIPHubOptions }): Promise<void>;
  stop(): Promise<void>;
  getDecision(): Promise<Decision>;
  getSessionId(): Promise<{ sessionId: string | null }>;
  check(o: { action: string; nonce?: string; timeoutMs?: number }): Promise<CheckResult>;
  identify(o: { accountId: string | null }): Promise<void>;
  accountHash(o: { appKey: string; accountId: string }): Promise<{ hash: string }>;
  setConsent(o: { granted: boolean }): Promise<void>;
  setModuleEnabled(o: { module: Module; enabled: boolean }): Promise<void>;
  setLocation(o: { location: HostLocation | null }): Promise<void>;
  headers(o: { url: string; method: string }): Promise<{ headers: Record<string, string> }>;
  linkToken(): Promise<{ token: string | null }>;
  showBlockScreen(): Promise<void>;
  addListener<E extends GeoIPHubEventName>(
    event: E,
    cb: (payload: GeoIPHubEvents[E]) => void,
  ): Promise<PluginListenerHandle>;
  removeAllListeners(): Promise<void>;
}
