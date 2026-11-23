import type { Action, CheckResult, Decision, ErrorCode, Mode, ScamRisk, SdkError, Verdict } from './types';

const ERROR_CODES: readonly ErrorCode[] = [
  'not_started',
  'invalid_argument',
  'consent_required',
  'disabled',
  'bad_key',
  'offline',
  'timeout',
  'network',
  'rate_limited',
  'check_limit',
  'unavailable',
  'protocol',
  'unsupported_platform',
  'internal',
];

const RETRYABLE: readonly ErrorCode[] = ['offline', 'timeout', 'network', 'rate_limited', 'unavailable'];

type Raw = Record<string, unknown>;

function isRecord(v: unknown): v is Raw {
  return typeof v === 'object' && v !== null && !Array.isArray(v);
}

function str(v: unknown): string | null {
  return typeof v === 'string' ? v : null;
}

function num(v: unknown): number | null {
  return typeof v === 'number' && Number.isFinite(v) ? v : null;
}

function bool(v: unknown, fallback: boolean): boolean {
  return typeof v === 'boolean' ? v : fallback;
}

function oneOf<T extends string>(v: unknown, allowed: readonly T[]): T | null {
  return typeof v === 'string' && (allowed as readonly string[]).includes(v) ? (v as T) : null;
}

const ACTIONS: readonly Action[] = ['allow', 'block'];
const VERDICTS: readonly Verdict[] = ['allow', 'challenge', 'block'];
const MODES: readonly Mode[] = ['monitor', 'enforce'];
const SCAM: readonly ScamRisk[] = ['none', 'elevated', 'high'];

export function sdkError(code: ErrorCode, message: string): SdkError {
  return { code, message, retryable: RETRYABLE.includes(code) };
}

export function toError(raw: unknown): SdkError | null {
  if (!isRecord(raw)) return null;
  const code = oneOf(raw.code, ERROR_CODES) ?? 'internal';
  return {
    code,
    message: str(raw.message) ?? '',
    retryable: bool(raw.retryable, RETRYABLE.includes(code)),
  };
}

export function failOpenDecision(error: SdkError): Decision {
  return { state: 'allow', enforced: false, decided: null, mode: 'monitor', verdict: null, failOpen: true, error };
}

export function failOpenCheck(error: SdkError): CheckResult {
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

export function toDecision(raw: unknown): Decision {
  if (!isRecord(raw)) return failOpenDecision(sdkError('internal', 'Native decision was not an object.'));
  const state = oneOf(raw.state, ['pending', 'allow', 'block'] as const) ?? 'allow';
  return {
    state,
    enforced: bool(raw.enforced, false),
    decided: oneOf(raw.decided, ACTIONS),
    mode: oneOf(raw.mode, MODES) ?? 'monitor',
    verdict: oneOf(raw.verdict, VERDICTS),
    failOpen: bool(raw.failOpen, false),
    error: toError(raw.error),
  };
}

export function toCheckResult(raw: unknown): CheckResult {
  if (!isRecord(raw)) return failOpenCheck(sdkError('internal', 'Native check result was not an object.'));
  const reasons = Array.isArray(raw.reasons) ? raw.reasons.filter((r): r is string => typeof r === 'string') : [];
  return {
    action: oneOf(raw.action, ACTIONS) ?? 'allow',
    decided: oneOf(raw.decided, ACTIONS),
    verdict: oneOf(raw.verdict, VERDICTS),
    mode: oneOf(raw.mode, MODES) ?? 'monitor',
    score: num(raw.score),
    scamRisk: oneOf(raw.scamRisk, SCAM) ?? 'none',
    agent: str(raw.agent) ?? 'none',
    reasons,
    token: str(raw.token),
    tokenExpiresAtMs: num(raw.tokenExpiresAtMs),
    sessionId: str(raw.sessionId),
    failOpen: bool(raw.failOpen, false),
    error: toError(raw.error),
  };
}

export function toHeaders(raw: unknown): Record<string, string> {
  const out: Record<string, string> = {};
  if (!isRecord(raw)) return out;
  for (const [k, v] of Object.entries(raw)) {
    if (typeof v === 'string') out[k] = v;
  }
  return out;
}

export function describeError(e: unknown): string {
  if (e instanceof Error) return e.message;
  return typeof e === 'string' ? e : 'Native call failed.';
}
