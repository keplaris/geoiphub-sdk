import type { CheckResult, Decision, ErrorCode, SdkError } from './definitions';

export const SDK_VERSION = '0.9.0';
export const PROTOCOL_VERSION = '1.0';

export function sdkError(code: ErrorCode, message: string, retryable = false): SdkError {
  return { code, message, retryable };
}

export function unsupportedPlatform(): SdkError {
  return sdkError('unsupported_platform', 'No native GeoIPHub SDK on this platform.');
}

export function allowDecision(error: SdkError): Decision {
  return {
    state: 'allow',
    enforced: false,
    decided: null,
    mode: 'monitor',
    verdict: null,
    failOpen: true,
    error,
  };
}

export function allowCheck(error: SdkError): CheckResult {
  return {
    action: 'allow',
    decided: null,
    verdict: null,
    mode: 'monitor',
    score: null,
    scamRisk: 'none',
    agent: 'none',
    reasons: [],
    token: null,
    tokenExpiresAtMs: null,
    sessionId: null,
    failOpen: true,
    error,
  };
}

export function bridgeError(e: unknown): SdkError {
  const code = typeof e === 'object' && e !== null ? (e as { code?: unknown }).code : undefined;
  if (code === 'UNIMPLEMENTED' || code === 'UNAVAILABLE') return unsupportedPlatform();
  const message = e instanceof Error ? e.message : typeof e === 'string' ? e : 'Native bridge call failed.';
  return sdkError('internal', message);
}

export async function accountHashSha256(appKey: string, accountId: string): Promise<string> {
  const subtle = globalThis.crypto?.subtle;
  if (!subtle) return '';
  const data = new TextEncoder().encode(`gh-acct-v1\n${appKey}\n${accountId}`);
  const digest = new Uint8Array(await subtle.digest('SHA-256', data));
  let binary = '';
  for (const b of digest) binary += String.fromCharCode(b);
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}
