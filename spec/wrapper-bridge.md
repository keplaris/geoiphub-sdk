# Wrapper bridge format

Every wrapper talks to the native SDKs with the same JSON-shaped values, so the five wrappers map types in
one way. Android wrappers call the Kotlin `@JvmStatic` API and convert; iOS wrappers call the `GHTraffic`
Objective-C facade (`platforms/swift.md`). Keys are camelCase, enum values are the wire strings.

## Options

```json
{
  "collection": "full",
  "consentRequired": false,
  "childDirected": false,
  "monitorOnly": false,
  "blockScreen": false,
  "blockScreenText": { "title": "Access blocked", "message": "Access to this app has been restricted." },
  "modules": {
    "scam": true, "input": true, "motion": true, "networkProbes": true, "attestation": true,
    "touchBehaviour": false, "accessibilitySummary": false, "remoteAccessQuery": false, "hostLocation": false
  },
  "inline": { "hosts": ["api.example.com"] },
  "checkTimeoutMs": 2500,
  "logLevel": "warn",
  "playCloudProjectNumber": 123456789012,
  "endpoint": null
}
```

Unknown keys are ignored. Missing keys take the defaults of `SDK-API.md`. Android-only keys are ignored on iOS.

## Decision

```json
{ "state": "pending", "enforced": false, "decided": null, "mode": "monitor", "verdict": null, "failOpen": false, "error": null }
```

## CheckResult

```json
{
  "action": "allow", "decided": "block", "verdict": "block", "mode": "monitor", "score": 81,
  "scamRisk": "none", "agent": "none", "reasons": [], "token": "eyJ...", "tokenExpiresAtMs": 1795000120000,
  "sessionId": "6f1c2a4e-9b3d-4c5e-8a7f-0123456789ab", "failOpen": false, "error": null
}
```

## SdkError

```json
{ "code": "timeout", "message": "No verdict within 2500 ms.", "retryable": true }
```

## Events

Event names: `sessionStarted` (`{ "sessionId": "…" }`), `decision` (Decision), `blocked` (Decision),
`checkCompleted` (CheckResult), `error` (SdkError).

## Module names (setModuleEnabled)

`scam`, `input`, `motion`, `networkProbes`, `attestation`, `touchBehaviour`, `accessibilitySummary`,
`remoteAccessQuery`, `hostLocation`.

## Rules

- A wrapper never retries, scores or caches; the native SDK does.
- `start` from a wrapper must reach native `start` within the same app launch; a wrapper that initialises
  late (JavaScript loaded after launch) still calls it as soon as it can.
- On a platform without a native SDK (web, desktop, Unity editor) every call is a no-op and every check
  returns `allow` with error `unsupported_platform`.
- Wrappers report themselves in `hello.app.wrap` by calling the internal native entry
  `setWrapper(name, version)` before `start` (Android `GeoIPHubInternal.setWrapper`, iOS
  `GHTraffic.setWrapper(name:version:)`). This is the only non-public native call wrappers may use.
