# GeoIPHub app SDK: public API 0.9.0 (frozen for the beta)

Status: **frozen for 0.9.x.** Additions need a spec change here first; removals wait for 1.0. Every platform
exposes the same concepts with the same names, adjusted only to the language's case and async style. The
per-language signatures are in `platforms/`. The wire protocol is in `../protocol/`.

Words: **host app** is the customer's app. **Session** is one foreground period (section 4). **Check** is a
verdict request for one moment, such as login.

## 1. Principles

1. **Never crash, never block, never throw.** No public method throws or rejects. Programmer mistakes
   (bad action name, call before `start`) are reported as `SdkError` in the result and through the error
   event, and logged.
2. **Fail open.** Any error gives `allow`. Only a server `block` in `enforce` mode is applied.
3. **Raw facts only.** The SDK never scores. It reports facts and applies the server's decision.
4. **No permission prompts, ever.** Only normal, install-time permissions (section 11).
5. **Server config can only narrow.** Remote config can switch modules off, never on.
6. **Same behaviour everywhere.** A wrapper (React Native, Flutter, Capacitor, KMP, Unity) adds no logic; it
   forwards to the native SDK and maps types.

## 2. Surface at a glance

| Concept | Name | Kind | Section |
|---|---|---|---|
| Start | `start(appKey, options)` | sync, returns at once | 3 |
| Stop | `stop()` | sync | 3 |
| Session decision | `decision` | sync property | 5 |
| Session id | `sessionId` | sync property, null before welcome | 4 |
| Check | `check(action, nonce?, timeout?)` | async → `CheckResult` | 6 |
| Account | `identify(accountId?)` | sync | 7 |
| Account hash helper | `accountHash(appKey, accountId)` | static, pure | 7 |
| Consent | `setConsent(granted)` | sync | 10 |
| Modules | `setModuleEnabled(module, enabled)` | sync | 10 |
| Host location | `setLocation(location?)` | sync | 10 |
| Inline headers | `headers(url, method)` | sync → map (empty when not ready) | 8 |
| Platform HTTP integration | Android `interceptor()`, iOS `sign(request)` / `URLSession` helper, wrappers `fetch` | | 8 |
| Link token | `linkToken()` | async → `String?` | 9 |
| Protect a screen | `protect(window)` | sync (Android real, iOS no-op) | 12 |
| Mark a field | `markSensitive(view)` | sync | 12 |
| Block screen | `showBlockScreen()` / `options.blockScreen` | sync | 13 |
| Events | `addListener(listener)` → `Subscription` | sync | 14 |
| Version | `version` (`"0.9.0"`), `protocolVersion` (`"1.0"`) | constants | |

Nothing else is public. Everything else is internal and may change in any release.

## 3. start and stop

`start(appKey, options)` — call once, as early as possible (Android `Application.onCreate`, iOS
`application(_:didFinishLaunchingWithOptions:)`, wrappers at app start).

- Main-thread work ≤ 5 ms. All collection runs on a background executor.
- Validates the key shape (`^ak_(test_)?[A-Za-z0-9_-]{24}$`). A bad shape: SDK stays dormant, error
  `invalid_argument`, every check returns `allow`.
- A second `start` with the same key is a no-op. With another key: the old one is stopped first.
- Does not open the network until the app is in the foreground and consent allows it.

`stop()` ends the session, closes sockets, cancels pending checks (they complete with `allow` and error
`not_started`) and removes the block screen. Install id and cached config stay.

### Options (`GeoIPHubOptions`)

| Option | Type | Default | Meaning |
|---|---|---|---|
| `collection` | `full` \| `strict` | `full` | `strict`: facts are collected and sent only around `check()` calls (EU "strictly necessary") |
| `consentRequired` | bool | `false` | When true, nothing is collected or sent until `setConsent(true)` |
| `childDirected` | bool | `false` | No identifiers, no hardware model, no account hash, no touch features |
| `monitorOnly` | bool | `false` | Force monitor mode on this device even if the dashboard says enforce (for staged roll-outs and debug builds) |
| `blockScreen` | bool | `false` | Show the built-in block screen on an enforced session block (section 13) |
| `blockScreenText` | `{title, message}` | neutral English | Custom, localised text for the block screen |
| `modules` | `Modules` | see below | Which collectors may run |
| `inline` | `{hosts: [String]}` \| null | null | Turns on inline mode for these exact hosts or `*.domain` patterns (section 8) |
| `checkTimeout` | duration | 2.5 s | Default timeout for `check()`, 0.5–10 s |
| `motionOnCheck` | `sensitive` \| `always` \| `never` | `sensitive` | When `check()` waits for a short motion window (section 6). `sensitive`: only for the sensitive actions; `always`: every check; `never`: no check |
| `logLevel` | `none` \| `error` \| `warn` \| `info` \| `debug` | `warn` | Logs never contain tokens, ids or facts above `debug` |
| `playCloudProjectNumber` | Long? | null | Android: Cloud project number for Play Integrity. Without it attestation is skipped (`pi_err: not_configured`) |
| `endpoint` | URL? | null | Override `wss://s.geoiphub.com` (staging or the self-hosted sensor). Ignored on release builds unless the key is a test key |
| `callbackExecutor` | platform | main thread | Where listener callbacks and async completions run |

`Modules` (all booleans):

| Module | Default | Notes |
|---|---|---|
| `scam` | on | Call active, screen recording / capture, external displays, screenshots |
| `input` | on | Counts of generated, injected and obscured touches. Wraps the host window callback (Android) |
| `motion` | on | A motion window of 1.0 s (hard cap 1.5 s) during `check()` only, and only when `motionOnCheck` asks for it (section 6). Off: no motion at all, whatever `motionOnCheck` says |
| `networkProbes` | on | Own UDP check, DNS resolver check, IPv4 / IPv6 probes, TLS pin check |
| `attestation` | on | Play Integrity, key attestation, App Attest, DeviceCheck at `check()` |
| `touchBehaviour` | **off** | Touch and typing timing features. Needs user consent in the EU and some US states |
| `accessibilitySummary` | **off** | Android: count of accessibility services. Adds an "Installed apps" store declaration |
| `remoteAccessQuery` | **off** | Android: one boolean from a fixed `<queries>` list. Also needs the manifest snippet in the Android guide |
| `hostLocation` | **off** | Use the location passed to `setLocation` |

## 4. Session lifecycle

- A session starts when the app comes to the foreground (after `start`), sends `hello`, gets `welcome`.
- The socket closes 30 s after the decision, and when the app goes to the background. In `strict` mode it
  closes after each check.
- Back in the foreground within `cfg.limits.bg_session_s` (default 30 min): same session, resumed. Later: a
  new session.
- `sessionId` is the `welcome.sid`; null before the first welcome.

Transport: one WebSocket per session; when the socket fails or is blocked, the SDK switches to the HTTPS
fallback and keeps the session id (`../protocol/README.md` section 2). Over HTTPS the edge answers only inside
a batch response, so when a response has no decision yet, or a `check`, `linkToken()` or inline token
request is still open, the SDK sends a batch with one `poll` message listing the open request ids, with a
wait of `min(2000 ms, time left before that request's timeout)`. The edge holds the poll until the decision
and every listed answer are ready, or the wait ends, and returns what it has. The SDK keeps one poll in
flight, waits at least 250 ms after a poll whose response was empty, keeps the first decision per session if
the edge repeats it, and stops polling when nothing is open or every open request has timed out. Timeouts and
results are the same as over the socket.

## 5. Decisions, monitor and enforce

`decision` (sync, never blocks) returns `Decision`:

| Field | Type | Meaning |
|---|---|---|
| `state` | `pending` \| `allow` \| `block` | `pending` until the server answers; `allow` on any failure |
| `enforced` | bool | true only when `state == block` and the effective mode is enforce |
| `decided` | `allow` \| `block` \| null | What the server decided (`da`), also in monitor mode |
| `mode` | `monitor` \| `enforce` | Effective mode (dashboard mode, forced to monitor by `monitorOnly`) |
| `verdict` | `allow` \| `challenge` \| `block` \| null | Risk class |
| `failOpen` | bool | The value is `allow` because of an error |
| `error` | `SdkError?` | Why it failed open |

Monitor vs enforce (new app keys start in monitor; the customer switches in the dashboard):

| Effect | monitor | enforce |
|---|---|---|
| `decision.state`, `CheckResult.action` | always `allow` | server action |
| `decided`, `verdict`, token `da` / `v` | real values | real values |
| `blocked` event | never | on a session block |
| Built-in block screen | never | if `blockScreen` is on |
| Token `a` claim | `allow` | server action |

The SDK itself never blocks the app beyond the optional block screen. Real enforcement is the host's choice
(`blocked` event) and, for API protection, the customer's backend (tokens).

## 6. check

`check(action, nonce = null, timeout = options.checkTimeout) → CheckResult` (async).

- `action`: `^[a-z0-9][a-z0-9_]{0,31}$`. Suggested names: `login`, `signup`, `payment`, `transfer`,
  `payee_add`, `password_reset`, `checkout`, `promo`, `withdrawal`. `test_*` names force verdicts on test keys.
  Names starting with `_` are reserved.
- `nonce`: value from your backend, 1–64 URL-safe characters, echoed in the token.
- Fast by default: the SDK sends `check` at once with the facts it already holds and attestation bound to
  this check, then waits for `verdict`. Attestation is prepared at `start` (Android: the Play Integrity token
  provider is warmed; iOS: the App Attest key is prepared), so a check does not wait for that set-up.
- Motion window: runs only when `motionOnCheck` is `always`, or `sensitive` (the default) and `action` is one
  of the sensitive actions `payment`, `transfer`, `payee_add`, `withdrawal`, `password_reset`. The window is
  1.0 s with a hard cap of 1.5 s and runs in parallel with attestation; `check` is sent when both have
  finished or the cap is reached, whichever comes first. With `motionOnCheck = never`, or `modules.motion`
  off, no window runs. Other action names never wait for motion under `sensitive`.
- Latency target: p95 ≤ 400 ms on 4G from the call to the result, without a motion window and excluding
  an attestation that is not cached yet (the first one after install or key rotation).
- Never takes longer than `timeout` (plus at most 100 ms). On timeout: `allow`, error `timeout`, no token.
- Concurrent checks are allowed (each has its own request id). At most `cfg.limits.checks` per session; more
  return `allow` with error `check_limit`.
- Offline: returns at once with `allow`, error `offline`.
- Before `start` or after `stop`: `allow`, error `not_started`.

`CheckResult`:

| Field | Type | Meaning |
|---|---|---|
| `action` | `allow` \| `block` | Applied action (always `allow` in monitor mode or on failure) |
| `decided` | `allow` \| `block` \| null | Server decision (`da`) |
| `verdict` | `allow` \| `challenge` \| `block` \| null | Risk class |
| `mode` | `monitor` \| `enforce` | |
| `score` | Int? | 0–100 |
| `scamRisk` | `none` \| `elevated` \| `high` | `none` on failure |
| `agent` | String | `none`, `undeclared` or `declared:<id>` |
| `reasons` | [String] | Only when "reasons in tokens" is on for the app; otherwise empty |
| `token` | String? | Signed verdict token for your backend; null on failure |
| `tokenExpiresAt` | timestamp? | |
| `sessionId` | String? | |
| `failOpen` | bool | |
| `error` | `SdkError?` | |

Test keys (`ak_test_…`): magic actions return fixed verdicts and the server stores nothing:
`test_allow`, `test_challenge`, `test_block`, `test_scam_high`, `test_agent_undeclared`,
`test_unavailable` (server answers `err unavailable`), `test_timeout` (server never answers). Any other
action on a test key returns `allow` with a test token (`env: "test"`).

## 7. Accounts

`identify(accountId: String?)`:

- Pass your own stable internal user id (a database id or UUID). **Do not pass an email or phone number**:
  hashing does not hide short, guessable values from someone who knows your app key.
- The SDK computes `accountHash(appKey, accountId)` =
  `base64url(SHA-256(UTF-8("gh-acct-v1\n" + appKey + "\n" + accountId)))` and sends only that.
- `identify(null)` on sign-out. Ignored in child mode.
- Your backend can compute the same hash (`accountHash` in every verifier helper) and compare it with the
  token's `uh` claim.

## 8. Inline mode

Off unless `options.inline.hosts` is set. Then the SDK keeps a device-bound inline token
(`../protocol/token/TOKEN-SPEC.md` section 4) and adds `GeoIPHub-Token` and `GeoIPHub-Proof` to requests:

- `headers(url, method)` returns the two headers for this exact request, or an empty map when the URL's host
  is not listed, there is no valid token yet, or the SDK failed open. It never waits for the network.
- Android: `GeoIPHub.interceptor()` returns an OkHttp `Interceptor`.
- iOS: `GeoIPHub.sign(_ request: inout URLRequest)` and `GeoIPHub.sign(_ request: URLRequest) -> URLRequest`.
- Wrappers: `GeoIPHub.headers(url, method)` (async across the bridge) and a `fetch` helper.
- Headers are **never** added to hosts that are not listed.

## 9. Link token

`linkToken() → String?` (async): a 60 s, one-use token. Open your own web page with `?ghl=<token>` (or post
it to a WebView) and the web script joins the two sessions in your dashboard. null on failure.

## 10. Privacy controls

- `setConsent(granted: Boolean)`: with `consentRequired`, nothing runs until `true`. `false` at any time
  stops collection, closes the session and makes every check return `allow` with error `consent_required`.
  The SDK does not store the user's choice; call it on every start.
- `setModuleEnabled(module, enabled)`: switch a module at run time (for example when the user withdraws
  touch consent). Turning a module on only works if the platform allows it and server config has not
  switched it off.
- `setLocation(location?)`: with `hostLocation` on, the SDK uses this fix (rounded to 0.1 degree, mock
  flag kept). The SDK never asks for location.
- Child mode, strict mode and the data map: `../protocol/data-map/DATA-MAP.md`.

## 11. Permissions

Android manifest merged from the SDK (all normal or install-time): `INTERNET`, `ACCESS_NETWORK_STATE`,
`DETECT_SCREEN_CAPTURE`, `DETECT_SCREEN_RECORDING`, `HIDE_OVERLAY_WINDOWS`, `QUERY_ADVANCED_PROTECTION_MODE`.
Never `QUERY_ALL_PACKAGES`, `READ_PHONE_STATE`, location or `AD_ID`. The remote-access `<queries>` list is
only added when the host adds the documented manifest snippet. iOS needs no entitlement and no
`Info.plist` key.

## 12. Screen helpers

- `protect(window)` (Android): `setHideOverlayWindows(true)` on API 31+, and content sensitivity on API 35+.
  Also wraps the window callback so obscured touches are counted. iOS: no-op.
- `markSensitive(view)`: counts pastes, dwell time and app switches in this field for the next check.
  Never content. Only active with `touchBehaviour`.

## 13. Block screen

Off by default. When `blockScreen` is on and the session decision is an enforced block, the SDK shows a
full-screen, non-dismissible view with:

- title "Access blocked";
- message "Access to this app has been restricted.";
- "Reference: " + first 8 characters of the session id.

`blockScreenText` replaces the title and message. `showBlockScreen()` shows it on demand (also in monitor
mode, for testing). The screen has no buttons and no links; the host can close it with `stop()`.

## 14. Events

`addListener(listener) → Subscription` (`remove()` to stop). Callbacks run on `callbackExecutor` (main
thread by default), never re-entrantly inside an SDK call.

| Event | Payload | When |
|---|---|---|
| `sessionStarted` | `sessionId` | `welcome` received for a new session |
| `decision` | `Decision` | The session decision changed (pending → allow / block, or fail-open) |
| `blocked` | `Decision` | Enforced block only |
| `checkCompleted` | `CheckResult` | Every check, including failed ones |
| `error` | `SdkError` | Non-fatal errors, at most one per code per minute |

A listener added after an event does not get it replayed, except `decision`, which is delivered once at
once with the current value.

## 15. Errors

`SdkError { code, message, retryable }`. `message` is English, for logs only.

| Code | Meaning | retryable |
|---|---|---|
| `not_started` | Called before `start` or after `stop` | no |
| `invalid_argument` | Bad app key shape, action name or nonce | no |
| `consent_required` | Consent required and not given | no |
| `disabled` | Kill switch, module switched off, or key disabled for the account | no |
| `bad_key` | Server refused the key or the app id / platform does not match the dashboard | no |
| `offline` | No network | yes |
| `timeout` | No answer in time | yes |
| `network` | Socket and HTTP both failed | yes |
| `rate_limited` | Server rate limit | yes |
| `check_limit` | Too many checks in this session | no |
| `unavailable` | Server could not answer | yes |
| `protocol` | Server or SDK sent a message the other side refused (`bad_message`, `too_large`) | no |
| `unsupported_platform` | Wrapper running where there is no native SDK (web, Unity editor, desktop) | no |
| `internal` | Unexpected failure inside the SDK (caught) | no |

## 16. Offline and queueing

- Facts and events wait in memory for the current session only (≤ 64 KiB, ≤ 50 events) and are sent when
  the network returns. Nothing collected is written to disk.
- On disk: the install id, the cached `cfg` and its version, App Attest key id, the last SIM and
  accessibility summary (for "changed since last session" flags). Android: no-backup app storage; iOS:
  Keychain (install id, `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`) and `UserDefaults` (config).
- Reconnect: backoff 1 s, 2 s, 4 s, 8 s, 16 s, 30 s with ±20% jitter, at most 6 attempts per foreground
  period, then wait for the next network change or check.
- Tokens need the network. Offline checks return at once with `allow` and no token.

## 17. Threading

- Every public method is safe from any thread.
- `start`, `decision`, `sessionId`, `identify`, `setConsent`, `setModuleEnabled`, `setLocation`, `headers`,
  `protect`, `markSensitive` return without waiting for I/O.
- Async methods complete on `callbackExecutor`. Kotlin `suspend` variants resume in the caller's context.
  Swift `async` variants are non-throwing and `Sendable`.
- Internally: one serial executor for state, one I/O thread for the socket, collectors on a low-priority
  background pool.

## 18. Budgets (checked in CI and in the red-team pass)

Sizes are what a developer gets. Android: the size of the release AAR file as published. iOS: the sum of all
sections (every segment except `__LINKEDIT`) of the arm64 code linked on its own with dead stripping
(`ios/scripts/measure-size.sh`).

| Budget | Limit |
|---|---|
| Android open AAR after R8 | ≤ 150 KB (OkHttp not counted). 0.9.0 is 194.3 KB; CI gate 200 KB until the gap is closed |
| Android integrity AAR | ≤ 150 KB |
| iOS per architecture slice | ≤ 500 KB. 0.9.0 arm64 at -O (Swift Package Manager default): 580.5 KB with the CI runner's Xcode, 566.5 KB with Xcode 27.2. At -Osize (CocoaPods wrappers): 505.5 KB and 491.9 KB. CI gates 600 KB at -O and 520 KB at -Osize |
| `start()` main-thread time | ≤ 5 ms |
| Collector CPU per session | ≤ 50 ms, off the main thread |
| Data sent per session | < 30 KB |
| `check()` latency | p95 ≤ 400 ms on 4G, without a motion window and excluding an uncached attestation (section 6) |
| Battery | < 0.5% per hour of foreground use |
| Memory | ≤ 2 MB heap |
| Minimum OS | Android API 23, iOS 15 |
| Android dependencies | Kotlin stdlib, OkHttp ≥ 4.12, Play Integrity library (`compileOnly` + reflection guard is fine). No coroutines, no Gson |
| iOS dependencies | None outside the OS |

## 19. Versions

`version` is the SDK release (`0.9.0`), `protocolVersion` is the wire protocol (`1.0`). Wrappers report their
own version in `hello.app.wrap` and pin one exact native SDK version.
