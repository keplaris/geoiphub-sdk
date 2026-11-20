# Signed tokens

GeoIPHub signs three kinds of tokens. A customer backend checks them **offline** with our public keys. There
is no shared secret and no call to GeoIPHub.

| `typ` header | Made by | Lifetime | Who verifies | Purpose |
|---|---|---|---|---|
| `gh-verdict+jwt` | `check(action)` | 120 s | Customer backend | Gate one sensitive request (login, payment, ...) |
| `gh-inline+jwt` | Inline mode | 300 s | Customer edge or API middleware, with a proof per request | Gate every API request |
| `gh-link+jwt` | `linkToken()` | 60 s, one use | GeoIPHub only | Join an app session with a web visit |

## 1. Format

- JWS compact serialisation (`header.payload.signature`), RFC 7515 and RFC 7519.
- Algorithm **EdDSA with Ed25519** (RFC 8037). Reasons: short keys and signatures (tokens stay under 1 KiB),
  deterministic signing with no nonce to get wrong, fast verification, and support in the common JOSE
  libraries of Node, Python, Go, Java and PHP.
- Header: `{"alg":"EdDSA","kid":"<key id>","typ":"<typ>"}`. Nothing else (`schemas/token/header.schema.json`).
- Verifiers **must** use an algorithm allow-list of `["EdDSA"]` and **must** check `typ`. Never accept
  `none`, HMAC algorithms, or keys embedded in the header.

## 2. Keys and JWKS

- Public keys: `https://s.geoiphub.com/.well-known/jwks.json` (`schemas/token/jwks.schema.json`), served with
  `Cache-Control: public, max-age=3600`.
- Up to 4 keys. Each is `{"kty":"OKP","crv":"Ed25519","x":"…","kid":"…","use":"sig","alg":"EdDSA"}`.
- Rotation every 90 days. A new key is published at least **7 days before** it signs anything and kept at
  least **7 days after** it last signed. Two keys are always published.
- Verifiers cache the JWKS for up to 1 hour. On an unknown `kid`, refetch at most once per 5 minutes, then
  refuse the token.
- Private keys live only in core. The edge serves the JWKS that core publishes.
- An emergency revocation removes a key from the JWKS at once; tokens signed with it fail at the next refetch.
- Webhooks are signed with the same keys (section 6).

## 3. Verdict token claims

Schema: `schemas/token/verdict-claims.schema.json`.

| Claim | Meaning | Backend must check |
|---|---|---|
| `iss` | `https://s.geoiphub.com` | equals |
| `aud` | App key (`ak_…`) | is one of your app keys |
| `sub` | Session id | store it with the request for support and feedback |
| `iat`, `exp` | Issued and expiry, seconds. `exp - iat` ≤ 120 | `now ≤ exp` (30 s leeway), `exp - iat ≤ 120` |
| `jti` | Unique token id | refuse a `jti` seen in the last 5 minutes |
| `pv` | Claim set version, `1.x` | ignore unknown claims |
| `env` | `live` or `test` | refuse `test` in production |
| `plt`, `app` | Platform and package / bundle id | optional |
| `vid` | Per-app visitor id of the device | optional |
| `act` | Action passed to `check()` | equals the action of this request |
| `nonce` | Value your backend gave the app | equals the value you issued (strongly recommended) |
| `uh` | Account hash, if the app called `identify()` | equals `accountHash(appKey, userId)` of the user in the request |
| `a` | Applied action: `allow` or `block`. Always `allow` in monitor mode | the decision to apply |
| `da` | Decided action: what enforce mode would apply | use it to run your own policy in monitor mode |
| `m` | `monitor` or `enforce` | |
| `v` | Verdict class: `allow`, `challenge`, `block` | step-up auth on `challenge` is a good default |
| `s` | Score 0–100 | |
| `sr` | Scam risk: `none`, `elevated`, `high` | add friction or a cool-off on `high` |
| `ag` | `none`, `undeclared`, `declared:<operator>` | |
| `att` | Platform attestation: `pass`, `fail`, `none`, `error` | |
| `r` | Up to 5 reason codes, only when "reasons in tokens" is on for the app (off by default) | informational; codes are in `reasons/` |
| `cnf.jkt` | Device proof key thumbprint, when the SDK has one | optional |

Recommended flow:

1. Backend creates a nonce for the request (for example a random value stored with the login attempt).
2. App calls `check("login", nonce)` and sends the token with the login request.
3. Backend verifies signature, `iss`, `aud`, `exp`, `typ`, `env`, `act`, `nonce`, `jti`, then applies `a`
   (or its own policy on `da`, `v`, `sr`).
4. **No token, a bad token or an expired token: treat as "not checked".** Decide what that means for you
   (refuse, step up, or allow and log). The SDK fails open, so a real user whose network failed also arrives
   without a token; refusing outright is only right for high-risk actions.

## 4. Inline token and proof

Schemas: `schemas/token/inline-claims.schema.json`, `schemas/token/proof.schema.json`.

The inline token has the verdict claims except `act` and `nonce`, lifetime 300 s, and **always** `cnf.jkt`.
It is bound to a device key, so copying it to another client is useless.

- On first use the SDK creates a P-256 key that cannot be exported (Android Keystore, iOS Secure Enclave, or
  the Keychain when no Secure Enclave), and sends its thumbprint in `inline`.
- For each request to a host the app listed, the SDK adds two headers:
  - `GeoIPHub-Token: <inline token>`
  - `GeoIPHub-Proof: <proof JWS>`, header `{"alg":"ES256","typ":"gh-proof+jwt","jwk":{public key}}`, claims
    `{htm, htu, iat, jti, ath}`, signed with the device key.
- The customer edge verifies:
  1. the inline token as in section 3 (with `typ` `gh-inline+jwt`, no `act` / `nonce` checks);
  2. the proof signature with the `jwk` in its header;
  3. RFC 7638 thumbprint of that `jwk` equals `cnf.jkt`;
  4. `htm` equals the request method, `htu` equals the request URL without query and fragment;
  5. `|now - iat|` ≤ 60 s, and `jti` not seen in the last 60 s (a small cache);
  6. `ath` equals `base64url(SHA-256(token))`.
- This follows RFC 9449 (DPoP), with our own `typ` values so the two are never confused.
- The SDK refreshes the inline token at 80% of its lifetime while the app is in the foreground. A request
  without headers (the SDK has no token yet, or failed open) should be handled like a missing verdict token.

## 5. Link token

`gh-link+jwt`, claims in `schemas/token/link-claims.schema.json`. The app passes it to its own web page as
`?ghl=<token>` or by `postMessage` from a WebView; the web script sends it to us, and core joins the two
sessions inside the same customer account. One use, 60 s. Customers do not verify it.

## 6. Webhooks

Body: `schemas/api/webhook-event.schema.json`. Header:

```
GeoIPHub-Signature: t=<unix seconds>,kid=<kid>,sig=<base64url Ed25519 signature of "<t>." + raw body>
```

Verify with the JWKS key named by `kid`, refuse `t` older than 5 minutes, de-duplicate on `id`.

## 7. Test vectors

`token/vectors/*.json` hold signed tokens with the expected result of a correct verifier, using the
**test-only** keys in `token/test-keys.json` and `token/test-jwks.json` (never trusted by any GeoIPHub
service). Each file has `token`, optional `proof` and `request`, `verify` options (`appKeys`, `now`,
`nonce`, `action`, `allowTest`) and `expect`: `valid` or the error code. `tools/lib/jose.mjs` is the
reference verifier and passes all of them. Every server helper and every docs example must pass them too.

Error codes used by the vectors and the reference verifier: `malformed`, `alg`, `typ`, `kid_unknown`,
`signature`, `iss`, `aud`, `claims`, `lifetime`, `expired`, `not_yet_valid`, `test_env`, `nonce`, `action`,
`proof_malformed`, `proof_header`, `proof_key`, `proof_signature`, `proof_ath`, `proof_htm`, `proof_htu`,
`proof_age`, `proof_replay`.

Regenerate with `node tools/make-token-vectors.mjs` (keeps the committed test keys).

## 8. Size

A verdict token with 5 reasons is about 750 bytes; the limit in every schema is 2,048.
