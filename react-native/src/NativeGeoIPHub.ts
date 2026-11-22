import type { TurboModule } from 'react-native';
import { TurboModuleRegistry } from 'react-native';

export interface Spec extends TurboModule {
  start(appKey: string, options: Object, wrapperName: string, wrapperVersion: string): void;
  stop(): void;
  getDecision(): Promise<Object>;
  getSessionId(): Promise<string | null>;
  check(action: string, nonce: string | null, timeoutMs: number): Promise<Object>;
  identify(accountId: string | null): void;
  accountHash(appKey: string, accountId: string): Promise<string>;
  setConsent(granted: boolean): void;
  setModuleEnabled(module: string, enabled: boolean): void;
  setLocation(location: Object | null): void;
  headers(url: string, method: string): Promise<Object>;
  linkToken(): Promise<string | null>;
  showBlockScreen(): void;
  addListener(eventName: string): void;
  removeListeners(count: number): void;
}

export default TurboModuleRegistry.get<Spec>('GeoIPHub');
