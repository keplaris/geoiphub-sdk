import { createHash, createPublicKey, verify as cryptoVerify } from "node:crypto";

export const ISSUER = "https://s.geoiphub.com";
export const MAX_LIFETIME_S = { "gh-verdict+jwt": 120, "gh-inline+jwt": 300, "gh-link+jwt": 60 };
export const LEEWAY_S = 30;
export const PROOF_MAX_AGE_S = 60;

export function b64urlDecode(s) {
  if (typeof s !== "string" || !/^[A-Za-z0-9_-]*$/.test(s)) throw new Error("not base64url");
  return Buffer.from(s, "base64url");
}

export function b64url(buf) {
  return Buffer.from(buf).toString("base64url");
}

export function sha256b64url(input) {
  return createHash("sha256").update(input).digest("base64url");
}

export function jwkThumbprint(jwk) {
  const canon = jwk.kty === "EC"
    ? JSON.stringify({ crv: jwk.crv, kty: jwk.kty, x: jwk.x, y: jwk.y })
    : JSON.stringify({ crv: jwk.crv, kty: jwk.kty, x: jwk.x });
  return sha256b64url(canon);
}

export function accountHash(appKey, accountId) {
  return sha256b64url(`gh-acct-v1\n${appKey}\n${accountId}`);
}

export function decode(token) {
  if (typeof token !== "string" || token.length > 4096) throw new Error("malformed");
  const parts = token.split(".");
  if (parts.length !== 3 || !parts[0] || !parts[1]) throw new Error("malformed");
  let header;
  let claims;
  try {
    header = JSON.parse(b64urlDecode(parts[0]).toString("utf8"));
    claims = JSON.parse(b64urlDecode(parts[1]).toString("utf8"));
  } catch {
    throw new Error("malformed");
  }
  if (!header || typeof header !== "object" || !claims || typeof claims !== "object") throw new Error("malformed");
  return { header, claims, signingInput: `${parts[0]}.${parts[1]}`, signature: b64urlDecode(parts[2]) };
}

function fail(error) {
  return { ok: false, error };
}

export function verifyToken(token, opts) {
  const { jwks, appKeys, now = Math.floor(Date.now() / 1000), typ = "gh-verdict+jwt", nonce, action, allowTest = false, leeway = LEEWAY_S } = opts;
  let d;
  try {
    d = decode(token);
  } catch {
    return fail("malformed");
  }
  const { header, claims } = d;
  if (header.alg !== "EdDSA") return fail("alg");
  if (header.typ !== typ) return fail("typ");
  const key = (jwks.keys || []).find((k) => k.kid === header.kid && k.kty === "OKP" && k.crv === "Ed25519");
  if (!key) return fail("kid_unknown");
  let ok = false;
  try {
    const pub = createPublicKey({ key: { kty: "OKP", crv: "Ed25519", x: key.x }, format: "jwk" });
    ok = cryptoVerify(null, Buffer.from(d.signingInput), pub, d.signature);
  } catch {
    ok = false;
  }
  if (!ok) return fail("signature");
  if (claims.iss !== ISSUER) return fail("iss");
  if (!appKeys.includes(claims.aud)) return fail("aud");
  if (!Number.isInteger(claims.iat) || !Number.isInteger(claims.exp)) return fail("claims");
  if (claims.exp - claims.iat > MAX_LIFETIME_S[typ] || claims.exp <= claims.iat) return fail("lifetime");
  if (now > claims.exp + leeway) return fail("expired");
  if (now < claims.iat - leeway) return fail("not_yet_valid");
  if (claims.env !== "live" && !(allowTest && claims.env === "test")) return fail("test_env");
  if (nonce !== undefined && claims.nonce !== nonce) return fail("nonce");
  if (action !== undefined && claims.act !== action) return fail("action");
  return { ok: true, claims, header };
}

export function verifyInline(tokenValue, proofValue, opts) {
  const { method, url, now = Math.floor(Date.now() / 1000), seenJti } = opts;
  const t = verifyToken(tokenValue, { ...opts, typ: "gh-inline+jwt", nonce: undefined, action: undefined });
  if (!t.ok) return t;
  let p;
  try {
    p = decode(proofValue);
  } catch {
    return fail("proof_malformed");
  }
  if (p.header.typ !== "gh-proof+jwt" || p.header.alg !== "ES256" || !p.header.jwk) return fail("proof_header");
  const jwk = p.header.jwk;
  if (jwk.kty !== "EC" || jwk.crv !== "P-256") return fail("proof_header");
  if (!t.claims.cnf || jwkThumbprint(jwk) !== t.claims.cnf.jkt) return fail("proof_key");
  let ok = false;
  try {
    const pub = createPublicKey({ key: { kty: "EC", crv: "P-256", x: jwk.x, y: jwk.y }, format: "jwk" });
    ok = cryptoVerify("sha256", Buffer.from(p.signingInput), { key: pub, dsaEncoding: "ieee-p1363" }, p.signature);
  } catch {
    ok = false;
  }
  if (!ok) return fail("proof_signature");
  const c = p.claims;
  if (c.ath !== sha256b64url(tokenValue)) return fail("proof_ath");
  if (c.htm !== String(method).toUpperCase()) return fail("proof_htm");
  if (c.htu !== normaliseHtu(url)) return fail("proof_htu");
  if (!Number.isInteger(c.iat) || Math.abs(now - c.iat) > PROOF_MAX_AGE_S) return fail("proof_age");
  if (seenJti) {
    if (seenJti.has(c.jti)) return fail("proof_replay");
    seenJti.add(c.jti);
  }
  return { ok: true, claims: t.claims, header: t.header };
}

export function normaliseHtu(url) {
  const u = new URL(url);
  return `${u.protocol}//${u.host}${u.pathname}`;
}
