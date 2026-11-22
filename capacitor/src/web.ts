import { WebPlugin } from '@capacitor/core';

import type { CheckResult, Decision, GeoIPHubPlugin } from './definitions';
import { accountHashSha256, allowCheck, allowDecision, unsupportedPlatform } from './results';

export class GeoIPHubWeb extends WebPlugin implements Omit<GeoIPHubPlugin, 'addListener' | 'removeAllListeners'> {
  async start(): Promise<void> {
    return undefined;
  }

  async stop(): Promise<void> {
    return undefined;
  }

  async getDecision(): Promise<Decision> {
    return allowDecision(unsupportedPlatform());
  }

  async getSessionId(): Promise<{ sessionId: string | null }> {
    return { sessionId: null };
  }

  async check(): Promise<CheckResult> {
    return allowCheck(unsupportedPlatform());
  }

  async identify(): Promise<void> {
    return undefined;
  }

  async accountHash(o: { appKey: string; accountId: string }): Promise<{ hash: string }> {
    try {
      return { hash: await accountHashSha256(o.appKey, o.accountId) };
    } catch {
      return { hash: '' };
    }
  }

  async setConsent(): Promise<void> {
    return undefined;
  }

  async setModuleEnabled(): Promise<void> {
    return undefined;
  }

  async setLocation(): Promise<void> {
    return undefined;
  }

  async headers(): Promise<{ headers: Record<string, string> }> {
    return { headers: {} };
  }

  async linkToken(): Promise<{ token: string | null }> {
    return { token: null };
  }

  async showBlockScreen(): Promise<void> {
    return undefined;
  }
}
