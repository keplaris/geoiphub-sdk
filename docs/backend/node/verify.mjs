import { createHash, createPublicKey, verify as cryptoVerify } from "node:crypto";

export const ISSUER = "https://s.geoiphub.com";
export const JWKS_URL = "https://s.geoiphub.com/.well-known/jwks.json";
const LEEWAY_S = 30;
const PROOF_MAX_AGE_S = 60;
const MAX_LIFETIME_S = { "gh-verdict+jwt": 120, "gh-inline+jwt": 300 };
const B64URL = /^[A-Za-z0-9_-]*$/;

const fail = (error) => ({ ok: false, error });
const sha256 = (s) => createHash("sha256").update(s).digest("base64url");

function b64(s) {
  if (typeof s !== "string" || !B64URL.test(s) || s.length % 4 === 1) throw new Error("b64");
  return Buffer.from(s, "base64url");
}

function decode(token) {
  if (typeof token !== "string" || token.length > 4096) return null;
  const parts = token.split(".");
  if (parts.length !== 3 || !parts[0] || !parts[1]) return null;
  try {
    const header = JSON.parse(b64(parts[0]).toString("utf8"));
    const claims = JSON.parse(b64(parts[1]).toString("utf8"));
    if (!isObject(header) || !isObject(claims)) return null;
    return { header, claims, input: Buffer.from(`${parts[0]}.${parts[1]}`), sig: b64(parts[2]) };
  } catch {
    return null;
  }
}

const isObject = (v) => v !== null && typeof v === "object" && !Array.isArray(v);

function verifySigned(token, typ, { jwks, appKeys, now, allowTest = false }) {
  const d = decode(token);
  if (!d) return fail("malformed");
  const { header, claims } = d;
  if (header.alg !== "EdDSA") return fail("alg");
  if (header.typ !== typ) return fail("typ");
  const key = (jwks?.keys ?? []).find((k) => k.kid === header.kid && k.kty === "OKP" && k.crv === "Ed25519");
  if (!key) return fail("kid_unknown");
  let ok = false;
  try {
    const pub = createPublicKey({ key: { kty: "OKP", crv: "Ed25519", x: key.x }, format: "jwk" });
    ok = d.sig.length === 64 && cryptoVerify(null, d.input, pub, d.sig);
  } catch {
    ok = false;
  }
  if (!ok) return fail("signature");
  if (claims.iss !== ISSUER) return fail("iss");
  if (typeof claims.aud !== "string" || !appKeys.includes(claims.aud)) return fail("aud");
  if (!Number.isInteger(claims.iat) || !Number.isInteger(claims.exp)) return fail("claims");
  if (claims.exp <= claims.iat || claims.exp - claims.iat > MAX_LIFETIME_S[typ]) return fail("lifetime");
  if (now > claims.exp + LEEWAY_S) return fail("expired");
  if (now < claims.iat - LEEWAY_S) return fail("not_yet_valid");
  if (claims.env !== "live" && !(allowTest && claims.env === "test")) return fail("test_env");
  return { ok: true, claims, kid: header.kid };
}

const nowS = (now) => now ?? Math.floor(Date.now() / 1000);

export function verifyVerdict(token, { jwks, appKeys, action, nonce, now, allowTest = false }) {
  const r = verifySigned(token, "gh-verdict+jwt", { jwks, appKeys, now: nowS(now), allowTest });
  if (!r.ok) return r;
  if (nonce !== undefined && r.claims.nonce !== nonce) return fail("nonce");
  if (r.claims.act !== action) return fail("action");
  return { ...r, allow: r.claims.a === "allow" };
}

export function jwkThumbprint(jwk) {
  return sha256(`{"crv":"${jwk.crv}","kty":"${jwk.kty}","x":"${jwk.x}","y":"${jwk.y}"}`);
}

export function normaliseHtu(url) {
  const u = new URL(url);
  return `${u.protocol}//${u.host}${u.pathname}`;
}

function validPoint(jwk) {
  try {
    return b64(jwk.x).length === 32 && b64(jwk.y).length === 32;
  } catch {
    return false;
  }
}

export function verifyInline(token, proof, { jwks, appKeys, method, url, now, allowTest = false, seenJti }) {
  const t = nowS(now);
  const r = verifySigned(token, "gh-inline+jwt", { jwks, appKeys, now: t, allowTest });
  if (!r.ok) return r;
  const p = decode(proof);
  if (!p) return fail("proof_malformed");
  const jwk = p.header.jwk;
  if (p.header.typ !== "gh-proof+jwt" || p.header.alg !== "ES256" || !isObject(jwk)) return fail("proof_header");
  if (jwk.kty !== "EC" || jwk.crv !== "P-256" || !validPoint(jwk)) return fail("proof_header");
  if (typeof r.claims.cnf?.jkt !== "string" || jwkThumbprint(jwk) !== r.claims.cnf.jkt) return fail("proof_key");
  let ok = false;
  try {
    const pub = createPublicKey({ key: { kty: "EC", crv: "P-256", x: jwk.x, y: jwk.y }, format: "jwk" });
    ok = p.sig.length === 64 && cryptoVerify("sha256", p.input, { key: pub, dsaEncoding: "ieee-p1363" }, p.sig);
  } catch {
    ok = false;
  }
  if (!ok) return fail("proof_signature");
  const c = p.claims;
  if (c.ath !== sha256(token)) return fail("proof_ath");
  if (c.htm !== String(method).toUpperCase()) return fail("proof_htm");
  let htu;
  try {
    htu = normaliseHtu(url);
  } catch {
    return fail("proof_htu");
  }
  if (c.htu !== htu) return fail("proof_htu");
  if (!Number.isInteger(c.iat) || Math.abs(t - c.iat) > PROOF_MAX_AGE_S) return fail("proof_age");
  if (seenJti) {
    if (typeof c.jti !== "string" || !c.jti) return fail("proof_malformed");
    if (seenJti.has(c.jti)) return fail("proof_replay");
    seenJti.add(c.jti);
  }
  return { ...r, allow: r.claims.a === "allow" };
}

export class JwksCache {
  constructor({ url = JWKS_URL, fetchJwks, clock } = {}) {
    this.url = url;
    this.fetchJwks = fetchJwks ?? (async (u) => (await fetch(u)).json());
    this.clock = clock ?? (() => Date.now() / 1000);
    this.jwks = null;
    this.fetchedAt = -Infinity;
  }

  async forToken(token) {
    const age = this.clock() - this.fetchedAt;
    const kid = decode(token)?.header.kid;
    const known = this.jwks?.keys?.some((k) => k.kid === kid);
    if (!this.jwks || age > 3600 || (!known && age >= 300)) {
      this.jwks = await this.fetchJwks(this.url);
      this.fetchedAt = this.clock();
    }
    return this.jwks;
  }
}
