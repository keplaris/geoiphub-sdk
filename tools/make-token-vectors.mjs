import { createPrivateKey, generateKeyPairSync, sign } from "node:crypto";
import { existsSync, mkdirSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { b64url, jwkThumbprint, sha256b64url } from "./lib/jose.mjs";
import { readJson } from "./lib/schema.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const tokenDir = join(here, "..", "protocol", "token");
const keysFile = join(tokenDir, "test-keys.json");
const vectorsDir = join(tokenDir, "vectors");

function write(file, value) {
  writeFileSync(file, JSON.stringify(value, null, 2) + "\n");
}

mkdirSync(tokenDir, { recursive: true });
if (!existsSync(keysFile)) {
  const signing = generateKeyPairSync("ed25519").privateKey.export({ format: "jwk" });
  const other = generateKeyPairSync("ed25519").privateKey.export({ format: "jwk" });
  const device = generateKeyPairSync("ec", { namedCurve: "P-256" }).privateKey.export({ format: "jwk" });
  const attacker = generateKeyPairSync("ec", { namedCurve: "P-256" }).privateKey.export({ format: "jwk" });
  write(keysFile, {
    warning: "TEST KEYS ONLY. Published on purpose for contract tests. Never trusted by any GeoIPHub service.",
    signing: { ...signing, kid: "test-2026-11-a" },
    unpublished: { ...other, kid: "test-2026-11-b" },
    device,
    attacker_device: attacker,
  });
}

const keys = readJson(keysFile);
const pubOf = (k) => ({ kty: "OKP", crv: "Ed25519", x: k.x, kid: k.kid, use: "sig", alg: "EdDSA" });
const jwks = { keys: [pubOf(keys.signing)] };
write(join(tokenDir, "test-jwks.json"), jwks);

const APP_KEY = "ak_Q2hhbmdlTWVJblRlc3RzMDEx";
const TEST_KEY = "ak_test_Q2hhbmdlTWVJblRlc3RzMDIx";
const NOW = 1795000060;
const IAT = 1795000000;
const SID = "6f1c2a4e-9b3d-4c5e-8a7f-0123456789ab";
const devicePub = { kty: "EC", crv: "P-256", x: keys.device.x, y: keys.device.y };
const attackerPub = { kty: "EC", crv: "P-256", x: keys.attacker_device.x, y: keys.attacker_device.y };

function jws(header, claims, key) {
  const input = `${b64url(JSON.stringify(header))}.${b64url(JSON.stringify(claims))}`;
  const priv = createPrivateKey({ key, format: "jwk" });
  const sig = key.kty === "OKP" ? sign(null, Buffer.from(input), priv) : sign("sha256", Buffer.from(input), { key: priv, dsaEncoding: "ieee-p1363" });
  return `${input}.${b64url(sig)}`;
}

const verdictClaims = {
  iss: "https://s.geoiphub.com",
  aud: APP_KEY,
  sub: SID,
  iat: IAT,
  exp: IAT + 120,
  jti: "vJ3kq9TzR1mXo2Lp",
  pv: "1.0",
  env: "live",
  plt: "android",
  app: "com.example.shop",
  vid: "Zm9vYmFyYmF6cXV4MTIzNA",
  act: "login",
  nonce: "srv-req-7f3a9c",
  a: "allow",
  da: "allow",
  m: "enforce",
  v: "allow",
  s: 12,
  sr: "none",
  ag: "none",
  att: "pass",
};

const verdictHeader = { alg: "EdDSA", kid: keys.signing.kid, typ: "gh-verdict+jwt" };
const signKey = { ...keys.signing };
delete signKey.kid;
const otherKey = { ...keys.unpublished };
delete otherKey.kid;

const good = jws(verdictHeader, verdictClaims, signKey);
const base = { appKeys: [APP_KEY], now: NOW, typ: "gh-verdict+jwt", nonce: "srv-req-7f3a9c", action: "login" };

const inlineClaims = {
  iss: "https://s.geoiphub.com",
  aud: APP_KEY,
  sub: SID,
  iat: IAT,
  exp: IAT + 300,
  jti: "iN7wq2RtY5uPa8Sd",
  pv: "1.0",
  env: "live",
  plt: "ios",
  app: "com.example.shop",
  vid: "Zm9vYmFyYmF6cXV4MTIzNA",
  a: "allow",
  da: "block",
  m: "monitor",
  v: "block",
  s: 81,
  sr: "none",
  ag: "undeclared",
  cnf: { jkt: jwkThumbprint(devicePub) },
};
const inlineToken = jws({ alg: "EdDSA", kid: keys.signing.kid, typ: "gh-inline+jwt" }, inlineClaims, signKey);
const request = { method: "POST", url: "https://api.example.com/v1/orders?id=42" };
const proofFor = (token, jwkPub, privKey, over = {}) =>
  jws(
    { alg: "ES256", typ: "gh-proof+jwt", jwk: jwkPub },
    { htm: "POST", htu: "https://api.example.com/v1/orders", iat: NOW - 2, jti: "pR4f8sK2mZ9xQ1wE", ath: sha256b64url(token), ...over },
    privKey,
  );

const tamperedPayload = (() => {
  const [h, , s] = good.split(".");
  return `${h}.${b64url(JSON.stringify({ ...verdictClaims, a: "allow", v: "allow", s: 1, da: "allow", m: "enforce" , sr: "none", act: "payment" }))}.${s}`;
})();

const noneToken = `${b64url(JSON.stringify({ alg: "none", typ: "gh-verdict+jwt" }))}.${b64url(JSON.stringify(verdictClaims))}.`;

const vectors = {
  "verdict-valid": { description: "Valid verdict token.", token: good, verify: base, expect: "valid" },
  "verdict-expired": { description: "Checked 10 minutes after exp.", token: good, verify: { ...base, now: IAT + 720 }, expect: "expired" },
  "verdict-wrong-aud": { description: "Token for another app key.", token: good, verify: { ...base, appKeys: ["ak_T3RoZXJBcHBLZXlYWVpBQkNE"] }, expect: "aud" },
  "verdict-wrong-nonce": { description: "Backend expected another nonce.", token: good, verify: { ...base, nonce: "other" }, expect: "nonce" },
  "verdict-wrong-action": { description: "Token made for login used for payment.", token: good, verify: { ...base, action: "payment" }, expect: "action" },
  "verdict-tampered": { description: "Payload changed after signing.", token: tamperedPayload, verify: base, expect: "signature" },
  "verdict-alg-none": { description: "Unsigned token with alg none.", token: noneToken, verify: base, expect: "alg" },
  "verdict-unknown-kid": { description: "Signed with a key that is not in the JWKS.", token: jws({ ...verdictHeader, kid: keys.unpublished.kid }, verdictClaims, otherKey), verify: base, expect: "kid_unknown" },
  "verdict-wrong-typ": { description: "An inline token presented as a verdict token.", token: inlineToken, verify: { ...base, nonce: undefined, action: undefined }, expect: "typ" },
  "verdict-long-lifetime": { description: "exp - iat larger than 120 s.", token: jws(verdictHeader, { ...verdictClaims, exp: IAT + 3600 }, signKey), verify: base, expect: "lifetime" },
  "verdict-test-env": { description: "Test key token refused by a production backend.", token: jws(verdictHeader, { ...verdictClaims, aud: TEST_KEY, env: "test" }, signKey), verify: { ...base, appKeys: [TEST_KEY] }, expect: "test_env" },
  "verdict-test-env-allowed": { description: "Test key token accepted when the backend allows test tokens.", token: jws(verdictHeader, { ...verdictClaims, aud: TEST_KEY, env: "test" }, signKey), verify: { ...base, appKeys: [TEST_KEY], allowTest: true }, expect: "valid" },
  "verdict-monitor-block": { description: "Monitor mode: a is allow, da is block. Valid token; the backend decides what to do with da.", token: jws(verdictHeader, { ...verdictClaims, a: "allow", da: "block", m: "monitor", v: "block", s: 88, r: ["app_hooking", "udp_ip_mismatch"] }, signKey), verify: base, expect: "valid" },
  "inline-valid": { description: "Inline token with a valid proof for this request.", token: inlineToken, proof: proofFor(inlineToken, devicePub, keys.device), request, verify: { appKeys: [APP_KEY], now: NOW }, expect: "valid" },
  "inline-proof-other-key": { description: "Proof signed by a key other than cnf.jkt (token copied to another device).", token: inlineToken, proof: proofFor(inlineToken, attackerPub, keys.attacker_device), request, verify: { appKeys: [APP_KEY], now: NOW }, expect: "proof_key" },
  "inline-proof-wrong-url": { description: "Proof made for another URL.", token: inlineToken, proof: proofFor(inlineToken, devicePub, keys.device, { htu: "https://api.example.com/v1/login" }), request, verify: { appKeys: [APP_KEY], now: NOW }, expect: "proof_htu" },
  "inline-proof-wrong-ath": { description: "Proof made for another token.", token: inlineToken, proof: proofFor(inlineToken, devicePub, keys.device, { ath: sha256b64url("other") }), request, verify: { appKeys: [APP_KEY], now: NOW }, expect: "proof_ath" },
  "inline-proof-old": { description: "Proof older than 60 s.", token: inlineToken, proof: proofFor(inlineToken, devicePub, keys.device, { iat: NOW - 120 }), request, verify: { appKeys: [APP_KEY], now: NOW }, expect: "proof_age" },
};

if (existsSync(vectorsDir)) for (const f of readdirSync(vectorsDir)) rmSync(join(vectorsDir, f));
mkdirSync(vectorsDir, { recursive: true });
for (const [name, v] of Object.entries(vectors)) {
  const verify = Object.fromEntries(Object.entries(v.verify).filter(([, x]) => x !== undefined));
  write(join(vectorsDir, `${name}.json`), { name, ...v, verify, jwks: "../test-jwks.json" });
}
console.log(`wrote ${Object.keys(vectors).length} token vectors`);
