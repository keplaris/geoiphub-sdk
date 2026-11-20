# Capacitor and Ionic (TypeScript)

Package: `@geoiphub/traffic-capacitor@0.9.0`. Capacitor ≥ 6. Plugin name `GeoIPHub`. Capacitor methods
take one object argument and return promises; shapes follow `../wrapper-bridge.md`.

```ts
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
  addListener(event: "sessionStarted" | "decision" | "blocked" | "checkCompleted" | "error",
              cb: (payload: any) => void): Promise<PluginListenerHandle>;
  removeAllListeners(): Promise<void>;
}
export const GeoIPHub: GeoIPHubPlugin;
export function geoiphubFetch(input: string, init?: RequestInit): Promise<Response>;
```

The types are the same as `react-native.md`. Promises always resolve. The web implementation is a no-op
(`unsupported_platform`); for the web part of an Ionic app use the website script instead.

## Example

```ts
import { GeoIPHub } from "@geoiphub/traffic-capacitor";

await GeoIPHub.start({ appKey: "ak_xxxxxxxxxxxxxxxxxxxxxxxx" });
const r = await GeoIPHub.check({ action: "checkout", nonce });
if (r.action === "block") showBlocked();
```
