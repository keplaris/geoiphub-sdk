# React Native and Expo (TypeScript)

Package: `@geoiphub/traffic-react-native@0.9.0`. New architecture TurboModule with an old-architecture
fallback; Expo config plugin in the same package (`app.json` → `"plugins": ["@geoiphub/traffic-react-native"]`).
React Native ≥ 0.74, Expo SDK ≥ 51 (development build; not Expo Go).

```ts
export type Collection = "full" | "strict";
export type Action = "allow" | "block";
export type Verdict = "allow" | "challenge" | "block";
export type Mode = "monitor" | "enforce";
export type ScamRisk = "none" | "elevated" | "high";
export type Module = "scam" | "input" | "motion" | "networkProbes" | "attestation" | "touchBehaviour"
  | "accessibilitySummary" | "remoteAccessQuery" | "hostLocation";
export type ErrorCode = "not_started" | "invalid_argument" | "consent_required" | "disabled" | "bad_key"
  | "offline" | "timeout" | "network" | "rate_limited" | "check_limit" | "unavailable" | "protocol"
  | "unsupported_platform" | "internal";

export interface SdkError { code: ErrorCode; message: string; retryable: boolean }
export interface Decision { state: "pending" | Action; enforced: boolean; decided: Action | null; mode: Mode;
  verdict: Verdict | null; failOpen: boolean; error: SdkError | null }
export interface CheckResult { action: Action; decided: Action | null; verdict: Verdict | null; mode: Mode;
  score: number | null; scamRisk: ScamRisk; agent: string; reasons: string[]; token: string | null;
  tokenExpiresAtMs: number | null; sessionId: string | null; failOpen: boolean; error: SdkError | null }
export interface GeoIPHubOptions { collection?: Collection; consentRequired?: boolean; childDirected?: boolean;
  monitorOnly?: boolean; blockScreen?: boolean; blockScreenText?: { title: string; message: string };
  modules?: Partial<Record<Module, boolean>>; inline?: { hosts: string[] }; checkTimeoutMs?: number;
  motionOnCheck?: "sensitive" | "always" | "never";
  logLevel?: "none" | "error" | "warn" | "info" | "debug"; playCloudProjectNumber?: number; endpoint?: string }
export interface Subscription { remove(): void }
export interface GeoIPHubEvents { sessionStarted: { sessionId: string }; decision: Decision; blocked: Decision;
  checkCompleted: CheckResult; error: SdkError }

declare const GeoIPHub: {
  readonly version: string;
  readonly protocolVersion: string;
  start(appKey: string, options?: GeoIPHubOptions): void;
  stop(): void;
  getDecision(): Promise<Decision>;
  getSessionId(): Promise<string | null>;
  check(action: string, opts?: { nonce?: string; timeoutMs?: number }): Promise<CheckResult>;
  identify(accountId: string | null): void;
  accountHash(appKey: string, accountId: string): Promise<string>;
  setConsent(granted: boolean): void;
  setModuleEnabled(module: Module, enabled: boolean): void;
  setLocation(loc: { latitude: number; longitude: number; accuracy?: number; timestampMs?: number; mock?: boolean } | null): void;
  headers(url: string, method: string): Promise<Record<string, string>>;
  fetch(input: string, init?: RequestInit): Promise<Response>;
  linkToken(): Promise<string | null>;
  showBlockScreen(): void;
  addListener<E extends keyof GeoIPHubEvents>(event: E, cb: (payload: GeoIPHubEvents[E]) => void): Subscription;
};
export default GeoIPHub;
```

Promises always resolve; they never reject. `getDecision` is async because it crosses the bridge.
`GeoIPHub.fetch` calls `headers()` and then the global `fetch`. `protect` and `markSensitive` are native-only
(not bridged in 0.9.0). In Expo Go or on web every call is a no-op returning `allow` with
`unsupported_platform`.

Expo config plugin options: `{ "remoteAccessQuery": false, "playCloudProjectNumber": 0 }`. It adds the
`<queries>` snippet to the Android manifest only when `remoteAccessQuery` is true.

## Example

```ts
import GeoIPHub from "@geoiphub/traffic-react-native";

GeoIPHub.start("ak_xxxxxxxxxxxxxxxxxxxxxxxx", { inline: { hosts: ["api.example.com"] } });

async function login(email: string, password: string) {
  const { nonce } = await api.loginNonce();
  const r = await GeoIPHub.check("login", { nonce });
  if (r.action === "block") return showBlocked();
  return api.login({ email, password, verdictToken: r.token });
}

const sub = GeoIPHub.addListener("blocked", () => navigation.navigate("Blocked"));
```
