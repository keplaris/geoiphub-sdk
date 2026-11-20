# Capacitor and Ionic integration guide

Status: **beta (0.9.0)**. Outline; the full guide is written in W12.

## Install

```bash
npm install @geoiphub/traffic-capacitor@0.9.0
npx cap sync
```

## Start and check

```ts
await GeoIPHub.start({ appKey: "ak_..." });
const r = await GeoIPHub.check({ action: "login", nonce });
```

API: `../../spec/platforms/capacitor.md`. For the web build of the same Ionic app, use the website script.

## Outline still to write (W12)

Ionic Angular / React / Vue snippets, `geoiphubFetch`, sample app.

## Verify on your backend

Optional but the only defence against bots that skip your app: see `../backend/verify-token.md`.

## Test keys

Use an `ak_test_` key and the actions `test_allow`, `test_challenge`, `test_block`, `test_scam_high`,
`test_agent_undeclared`, `test_unavailable`, `test_timeout` to see each result without real traffic.

## Store forms

Answers for Google Play Data safety and Apple privacy: `../privacy/README.md`.

## Troubleshooting

- Sessions do not show up: check the app id and platform in the dashboard match the build; look for
  `bad_key` in the `error` event.
- Every result is `allow`: the app key is in monitor mode (default for new keys), or the SDK failed open;
  read `failOpen` and `error`.
