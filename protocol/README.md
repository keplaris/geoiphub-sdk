# GeoIPHub app SDK protocol 1.0

The wire contract between the app SDKs and the GeoIPHub edge (`s.geoiphub.com`). It extends the website
Traffic Analyzer protocol. A website script and an app SDK talk to the same edge, and both end up as sessions
on the same Traffic page.

This folder is the single source of truth. A change lands here first, then in the server, and only then in
the SDKs (see `VERSIONING.md`).

| Path | What |
|---|---|
| `schemas/` | JSON Schemas (draft 2020-12) for every message, token and API body |
| `samples/` | Valid, invalid and forward-compatibility samples. Every platform and the server run them as contract tests |
| `samples/manifest.json` | Which schema each sample folder is checked against |
| `token/TOKEN-SPEC.md` | Signed verdict tokens, inline proofs, JWKS, rotation |
| `token/vectors/` | Signed test tokens with the expected verification result |
| `reasons/` | Reason catalogue for app sessions (`catalogue.json`, generated `README.md`) |
| `data-map/` | Every field the SDK sends: purpose, retention, permission, store-form category |
| `VERSIONING.md` | Version fields, compatibility window, change rules |

Run the contract check from the repository root:

```bash
node tools/validate-protocol.mjs
```

## 1. Rules for every message

- JSON, UTF-8, one object per message, at most 64 KiB. `fp.d.app` is at most 16 KiB.
- Every message has `t`, its type.
- **Receivers ignore unknown fields and unknown message types.** The schemas are strict, so a producer can
  only send the fields defined here, but a consumer must accept more. The `forward/` samples check this: they
  fail strict validation and must pass lenient validation (unknown properties ignored).
- An unknown enum value from the server is treated as the safe default: unknown decision or verdict means
  `allow`, unknown scam risk means `none`, an unknown `err` code without `id` ends the session.
- The SDK sends raw facts and never decides. Scoring is on the server.
- **Fail open.** Any SDK, network or server error means `allow`. Only a server `block` in `enforce` mode blocks.

## 2. Transports

| Transport | URL | Notes |
|---|---|---|
| WebSocket (default) | `wss://s.geoiphub.com/v1/c?k=<appKey>&v=1` | One socket per session. Server pings for round-trip checks |
| HTTPS fallback | `POST https://s.geoiphub.com/v1/e?k=<appKey>&v=1` | Body `client/batch`, response `server/batch`. Used when the socket fails or is blocked |

- Apps send no `Origin` header. The edge accepts an `ak_` key when `hello.app.platform` and `hello.app.id`
  match the app registered in the dashboard.
- Host names only, never IP literals, so IPv6-only networks work.
- The socket opens when a session starts and closes 30 s after the decision, when the app goes to the
  background, or after a check completes in strict mode. A check reopens it.
- Switching to HTTP mid-session keeps the `sid`: the first batch carries `sid` and repeats `hello` with
  `hello.sid`.
- On HTTP the edge can only answer inside a batch response. An answer that is not ready when the response
  goes out is delivered by `poll`: the SDK sends a batch with one `poll` (open request ids in `ids`, wait in
  `w`, at most 2,000 ms) and the edge holds the request until the decision and every listed answer are ready,
  or until `w` ends, then answers with what it has. Ids not ready yet are left out. One poll in flight at a
  time, at least 250 ms between polls whose response was empty, and no polling once nothing is open or the
  request timeout (`cfg.limits.check_timeout_ms`) has passed. The `decision` may be repeated; the SDK keeps
  the first one per `sid`.

## 3. Messages

Client to edge (`schemas/client/`):

| `t` | When | Answer |
|---|---|---|
| `hello` | Session start, and on resume | `welcome`, then `cfg` when `hello.cfgv` is old |
| `pong` | Right after each `ping` | none |
| `fp` | After `welcome`, and again when a fact group changes (whole object, replaces the last one) | none |
| `udp` | After each raw UDP address check | none |
| `ev` | When a watched fact changes (call, recording, VPN, ...). At most 50 per session | none |
| `account` | After `identify()` | none |
| `check` | `check(action)` | `verdict` or `err` with the same `id` |
| `link` | `linkToken()` | `link` or `err` with the same `id` |
| `inline` | Inline mode on, and at 80% of the token lifetime | `inline` or `err` with the same `id` |
| `poll` | HTTPS fallback only: a batch response had no decision, or a `check`, `link` or `inline` is still open | `decision` (when made) and every ready answer for `poll.ids`, in the same batch response |

Edge to client (`schemas/server/`):

| `t` | Meaning |
|---|---|
| `welcome` | Session accepted: `sid`, `nonce`, server time |
| `ping` | Round-trip probe, answer with `pong` at once |
| `cfg` | Remote configuration (data only, can only switch modules off) |
| `decision` | Session decision, once per session, repeated on resume |
| `verdict` | Answer to a `check`, with a signed token |
| `link`, `inline` | Token answers |
| `err` | Without `id`: the session ends, the SDK fails open. With `id`: only that request failed |

HTTP API bodies (`schemas/api/`): feedback request and response, webhook event, error.

## 4. Session flow

```
SDK                                   edge                         core
 |-- hello (app, sk=ak_...) --------->|                              |
 |<-------------------- welcome ------|-- app key check (cached) --->|
 |<-------------------- cfg ----------|                              |
 |<-------------------- ping x5 ------|                              |
 |-- pong x5 ------------------------>|                              |
 |-- fp ----------------------------->|                              |
 |-- udp ---------------------------->|                              |
 |                                    |-- decide {sid, row} ------->|
 |<-------------------- decision -----|<----------------------------|
 |-- ev (call_start) ---------------->|                              |
 |-- check (id c1, action payment) -->|-- check {sid, ...} -------->|
 |<-------------------- verdict c1 ---|<--- rescored + signed ------|
```

The decision point is the same as for websites: `fp` received plus the decide wait (1.5 s on the edge), or
10 s after `hello`. A `check` before the decision waits for it.

## 5. Check binding

Platform attestation and tokens are bound to one check. The binding is 32 bytes:

```
binding = SHA-256( UTF-8( "gh-check-v1\n" + sid + "\n" + id + "\n" + action + "\n" + (nonce or "") + "\n" + welcome.nonce ) )
```

| Attestation | Where the binding goes |
|---|---|
| Play Integrity standard request | `requestHash` = binding as 64 lower-case hex characters |
| Android key attestation | `setAttestationChallenge(binding)` (raw 32 bytes) on a fresh key |
| App Attest | `clientDataHash` = binding; the server rebuilds it from the session |
| DeviceCheck | not bound (token only) |

The server recomputes the binding from its own session state. A token or assertion made for another session,
check id, action or nonce fails.

## 6. Values the SDK derives

| Value | Formula |
|---|---|
| `fp.app.ids.aid_h`, `vid_h`, `net.proxy.h` | `base64url(HMAC-SHA256(key = UTF-8 app key, message))`, no padding |
| Account hash (`account.h`, `check.acct`, token `uh`) | `base64url(SHA-256(UTF-8("gh-acct-v1\n" + appKey + "\n" + accountId)))` |
| Proof key thumbprint `jkt` | RFC 7638 SHA-256 thumbprint of the P-256 public JWK, base64url |
| Own STUN transaction id | first 12 bytes of the decoded `welcome.nonce` |
| DNS check name | `n` + first 10 bytes of the decoded `welcome.nonce` in hex + `.` + `cfg.dns.zone` |
| IPv4 / IPv6 probe | `GET https://<cfg.dual.v4 or v6>/v1/p?sid=<sid>`, answer 204 |

## 7. Limits

| Limit | Value | Over the limit |
|---|---|---|
| Message size | 64 KiB | `err too_large` |
| `fp.d.app` size | 16 KiB | SDK drops optional groups and sets `trunc` |
| HTTP batch | 32 messages, 256 KiB | `err too_large` |
| `ev` per session | `cfg.limits.ev`, default 50 | SDK drops and counts in `fp.app.ev_dropped` |
| `check` per session | `cfg.limits.checks`, default 20 free; more count as extra visits | `err check_limit` with `id` |
| New sessions per IP | 60 per minute (mobile carriers share IPs) | `err rate_limited` |
| Sessions per app key | 2,000 per minute | `err rate_limited` |
| `check` timeout | `cfg.limits.check_timeout_ms`, default 2,500 ms | SDK fails open with error `timeout` |

## 8. Error codes

| Code | Scope | Meaning | SDK behaviour |
|---|---|---|---|
| `bad_website` | session | App key unknown, disabled, or app id / platform not registered (name kept from the web protocol) | Fail open, error `bad_key`, no retry until next start |
| `rate_limited` | both | Too many sessions or messages | Fail open; retry after `retry_ms` |
| `too_large` | both | Message or batch too large | Fail open; SDK bug, report it |
| `bad_message` | both | Message failed validation | Fail open; SDK bug, report it |
| `unavailable` | both | Server cannot answer now | Fail open; retry after `retry_ms` |
| `check_limit` | request | Too many checks in this session | That check fails open |
| `not_ready` | request | The request needs a decision that is not ready; retry once | Retry once, then fail open |
| `disabled` | both | The app key or this feature is turned off for the account | Fail open, error `disabled` |

## 9. What is not here

Internal routes between the edge and core, scoring weights beyond the public catalogue, and integrity probe
meanings are private. The integrity module reports opaque marker ids (`e01`, `r12`, ...); only the server knows
what they mean.
